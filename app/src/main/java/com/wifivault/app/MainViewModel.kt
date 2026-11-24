package com.wifivault.app

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wifivault.app.core.ImportResult
import com.wifivault.app.core.NoteParser
import com.wifivault.app.core.VaultLogic
import com.wifivault.app.core.WifiRecord
import com.wifivault.app.data.VaultStore
import com.wifivault.app.scan.ImageReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

sealed class Screen {
    data object Menu : Screen()
    data object Scanner : Screen()
    data object Qr : Screen()
    data object Ocr : Screen()
    data object Saved : Screen()
    data class Detail(val id: String) : Screen()
    data object CopyAll : Screen()
    data object Paste : Screen()
    data object Migration : Screen()
    data object Settings : Screen()
}

data class FailedImage(val name: String, val uri: Uri)

data class BulkState(
    val total: Int = 0,
    val done: Int = 0,
    val added: Int = 0,
    val updated: Int = 0,
    val noInfo: Int = 0,
    val failed: Int = 0,
    val noInfoItems: List<FailedImage> = emptyList(),
    val failedItems: List<FailedImage> = emptyList(),
    val running: Boolean = false,
    val finished: Boolean = false
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val appContext: Context = app.applicationContext
    private val prefs = appContext.getSharedPreferences("wifivault_prefs", Context.MODE_PRIVATE)
    private val store = VaultStore(File(appContext.filesDir, "vault.json"))
    private val lock = Any()
    private val saveMutex = Mutex()

    private val _records = MutableStateFlow<List<WifiRecord>>(emptyList())
    val records: StateFlow<List<WifiRecord>> = _records.asStateFlow()

    private val _theme = MutableStateFlow(prefs.getString("theme", "system") ?: "system")
    val theme: StateFlow<String> = _theme.asStateFlow()

    private val _fillMissingWps = MutableStateFlow(prefs.getBoolean("fill_missing_wps", true))
    val fillMissingWps: StateFlow<Boolean> = _fillMissingWps.asStateFlow()

    /** Setting "Wi-Fi + Password Merge": same name AND same password means one record. */
    private val _mergeByNamePassword = MutableStateFlow(prefs.getBoolean("merge_name_password", true))
    val mergeByNamePassword: StateFlow<Boolean> = _mergeByNamePassword.asStateFlow()

    /** How the Saved Wi-Fi list is sorted: "time" (newest first) or "az" (by name). */
    var savedSort: String by mutableStateOf(prefs.getString("saved_sort", "time") ?: "time")
        private set

    /**
     * The scroll position of the Saved Wi-Fi list. It lives here, not in the screen, so opening a
     * record and pressing Back returns to exactly the same place in the list.
     */
    val savedListState = LazyListState()

    private val _bulk = MutableStateFlow(BulkState())
    val bulk: StateFlow<BulkState> = _bulk.asStateFlow()

    private var bulkJob: Job? = null

    /** Which screen is showing. It lives here so it survives screen rotation. */
    var screen: Screen by mutableStateOf<Screen>(Screen.Menu)

    init {
        val loaded = store.load().toMutableList()
        // With the merge setting on, notes that already match are merged once at start-up.
        if (_mergeByNamePassword.value && VaultLogic.mergeSaved(loaded) > 0) {
            _records.value = loaded
            viewModelScope.launch(Dispatchers.IO) { saveNow() }
        } else {
            _records.value = loaded
        }
    }

    fun goBack() {
        screen = if (screen is Screen.Detail) Screen.Saved else Screen.Menu
    }

    /** Set just before opening a blank record, so Detail can start with a helpful note. */
    var pendingNotes: String? = null
        private set

    /** Reads and clears the note set above. Call this once when a new (blank) record screen opens. */
    fun takePendingNotes(): String {
        val n = pendingNotes ?: ""
        pendingNotes = null
        return n
    }

    /** Set just before opening a blank record, so Detail can show the picture that was read. */
    var pendingImage: Uri? = null
        private set

    /** Reads and clears the picture set above. Call this once when a new (blank) record screen opens. */
    fun takePendingImage(): Uri? {
        val u = pendingImage
        pendingImage = null
        return u
    }

    /**
     * Opens a blank record for the user to fill in by hand, showing the picture it came from so
     * the details can be read off the picture and typed in.
     */
    fun openManualAddFor(image: FailedImage) {
        pendingNotes = "From screenshot: ${image.name}"
        pendingImage = image.uri
        screen = Screen.Detail(UUID.randomUUID().toString())
    }

    /* ---------------- settings ---------------- */

    fun setTheme(value: String) {
        _theme.value = value
        prefs.edit().putString("theme", value).apply()
    }

    fun setFillMissingWps(value: Boolean) {
        _fillMissingWps.value = value
        prefs.edit().putBoolean("fill_missing_wps", value).apply()
    }

    fun setMergeByNamePassword(value: Boolean) {
        _mergeByNamePassword.value = value
        prefs.edit().putBoolean("merge_name_password", value).apply()
        if (value) {
            synchronized(lock) {
                val list = _records.value.toMutableList()
                if (VaultLogic.mergeSaved(list) > 0) _records.value = list
            }
            persist()
        }
    }

    fun chooseSavedSort(value: String) {
        savedSort = value
        prefs.edit().putString("saved_sort", value).apply()
    }

    /* ---------------- saving to disk ---------------- */

    suspend fun saveNow() {
        saveMutex.withLock {
            withContext(Dispatchers.IO) { store.save(_records.value) }
        }
    }

    private fun persist() {
        viewModelScope.launch(Dispatchers.IO) { saveNow() }
    }

    /* ---------------- records ---------------- */

    /** Adds records using the strict duplicate rule. Returns (new, updated). */
    fun addIncoming(incoming: List<WifiRecord>, persistNow: Boolean = true): Pair<Int, Int> {
        val fill = _fillMissingWps.value
        val merge = _mergeByNamePassword.value
        val result = synchronized(lock) {
            val working = _records.value.toMutableList()
            val r = VaultLogic.importInto(working, incoming, fill, merge)
            _records.value = working
            Pair(r.added, r.updated)
        }
        if (persistNow) persist()
        return result
    }

    /** Saves an edited record, or adds a new one (new ones follow the duplicate rule). */
    fun saveRecord(record: WifiRecord) {
        val exists = synchronized(lock) {
            val list = _records.value.toMutableList()
            val index = list.indexOfFirst { it.id == record.id }
            if (index >= 0) {
                list[index] = record
                _records.value = list
                true
            } else {
                false
            }
        }
        if (exists) persist() else addIncoming(listOf(record))
    }

    fun delete(id: String) {
        synchronized(lock) {
            _records.value = _records.value.filter { it.id != id }
        }
        persist()
    }

    fun deleteAll() {
        synchronized(lock) { _records.value = emptyList() }
        persist()
    }

    fun toggleFavorite(id: String) {
        synchronized(lock) {
            _records.value = _records.value.map {
                if (it.id == id) it.copy(favorite = !it.favorite) else it
            }
        }
        persist()
    }

    /** Reads note text or CSV text and adds every record. */
    fun importText(text: String, source: String): ImportResult {
        val parsed = VaultLogic.parseAny(text, source)
        val counts = addIncoming(parsed)
        return ImportResult(counts.first, counts.second, parsed.size)
    }

    fun copyAllText(): String = NoteParser.formatAll(_records.value)

    /* ---------------- bulk image import ---------------- */

    /** Lists every image inside a folder (and its sub-folders), sorted by file name. */
    suspend fun listImages(treeUri: Uri): List<Uri> = withContext(Dispatchers.IO) {
        val found = ArrayList<Pair<String, Uri>>()
        val root = DocumentFile.fromTreeUri(appContext, treeUri)
        if (root != null) {
            collectImages(root, 0, found)
        }
        found.sortedBy { it.first.lowercase() }.map { it.second }
    }

    private fun collectImages(dir: DocumentFile, depth: Int, out: MutableList<Pair<String, Uri>>) {
        for (f in dir.listFiles()) {
            if (f.isDirectory) {
                if (depth < 4) collectImages(f, depth + 1, out)
            } else {
                val type = f.type
                if (type != null && type.startsWith("image/")) {
                    out.add(Pair(f.name ?: "", f.uri))
                }
            }
        }
    }

    private fun displayName(uri: Uri): String {
        val fallback = uri.lastPathSegment ?: "image"
        return try {
            val name = appContext.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            name ?: fallback
        } catch (e: Exception) {
            fallback
        }
    }

    /** Processes the images strictly one after another: read, parse, save. */
    fun startBulk(uris: List<Uri>) {
        if (bulkJob?.isActive == true) return
        bulkJob = viewModelScope.launch(Dispatchers.Default) {
            val reader = ImageReader(appContext)
            var s = BulkState(total = uris.size, running = true)
            _bulk.value = s
            try {
                for ((index, uri) in uris.withIndex()) {
                    ensureActive()
                    try {
                        val result = reader.readWifi(uri)
                        if (result.records.isEmpty()) {
                            s = s.copy(
                                noInfo = s.noInfo + 1,
                                noInfoItems = s.noInfoItems + FailedImage(displayName(uri), uri)
                            )
                        } else {
                            val counts = addIncoming(result.records, persistNow = false)
                            s = s.copy(added = s.added + counts.first, updated = s.updated + counts.second)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        s = s.copy(
                            failed = s.failed + 1,
                            failedItems = s.failedItems + FailedImage(displayName(uri), uri)
                        )
                    }
                    s = s.copy(done = index + 1)
                    _bulk.value = s
                    // Save to storage every 25 images so nothing is lost if the app closes.
                    if ((index + 1) % 25 == 0) saveNow()
                }
            } finally {
                withContext(NonCancellable) {
                    saveNow()
                    reader.close()
                }
                _bulk.value = s.copy(running = false, finished = true)
            }
        }
    }

    fun stopBulk() {
        bulkJob?.cancel()
    }
}
