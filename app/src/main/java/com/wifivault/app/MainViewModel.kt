package com.wifivault.app

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wifivault.app.core.AppVersion
import com.wifivault.app.core.ImportResult
import com.wifivault.app.core.NoteParser
import com.wifivault.app.core.PhoneSave
import com.wifivault.app.core.SaveResult
import com.wifivault.app.core.SavedSort
import com.wifivault.app.core.ScreenshotDate
import com.wifivault.app.core.UpdateInfo
import com.wifivault.app.core.VaultLogic
import com.wifivault.app.core.WifiRecord
import com.wifivault.app.data.UpdateManager
import com.wifivault.app.data.VaultStore
import com.wifivault.app.scan.ImageReader
import com.wifivault.app.scan.WifiConnector
import com.wifivault.app.scan.WifiPhoneLink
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
    data object PhoneSave : Screen()
    data object Update : Screen()
    data object Profile : Screen()
    data object Settings : Screen()
}

data class FailedImage(val name: String, val uri: Uri)

/** Where the Saved Wi-Fi list was when a record was opened: the first visible record and its offset. */
data class SavedPosition(val recordId: String?, val offset: Int, val index: Int)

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

/** What the "Check for Update" screen and the start popup show. */
data class UpdateUiState(
    val checking: Boolean = false,
    val checked: Boolean = false,
    val current: AppVersion? = null,
    /** The newer build on GitHub, with the link to its APK; null when there is none. */
    val available: UpdateInfo? = null,
    val downloading: Boolean = false,
    /** Download progress 0..100, or -1 when nothing is being downloaded. */
    val progress: Int = -1,
    val message: String = ""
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
    var savedSort: String by mutableStateOf(SavedSort.normalize(prefs.getString("saved_sort", SavedSort.TIME)))
        private set

    /** True when the chosen sort is turned around: Z-A instead of A-Z, oldest instead of newest first. */
    var savedSortReversed: Boolean by mutableStateOf(prefs.getBoolean("saved_sort_reversed", false))
        private set

    /**
     * The scroll position of the Saved Wi-Fi list. It lives here, not in the screen, so opening a
     * record and pressing Back returns to exactly the same place in the list.
     */
    val savedListState = LazyListState()

    /**
     * The scroll position of the Home list. It lives here, not in the screen, so opening a record
     * and pressing Back returns to the same place in the list instead of jumping to the top.
     */
    val homeListState = LazyListState()

    /**
     * The search text and the Favorites-only filter of the Saved Wi-Fi list. They live here, like the
     * scroll state, so they are still the same after opening a record and pressing Back (and after
     * rotating the phone). Otherwise the scroll position would belong to a different list.
     */
    var savedQuery: String by mutableStateOf("")
        private set
    var savedOnlyFavorites: Boolean by mutableStateOf(false)
        private set

    fun updateSavedQuery(value: String) {
        savedQuery = value
    }

    fun updateSavedOnlyFavorites(value: Boolean) {
        savedOnlyFavorites = value
    }

    /** The search text of the Home list (it searches the network name only). */
    var homeQuery: String by mutableStateOf("")
        private set

    fun updateHomeQuery(value: String) {
        homeQuery = value
    }

    /** True while the user picks records on the Home list with "Select all". */
    var homeSelecting: Boolean by mutableStateOf(false)
        private set

    /** The ids of the records selected on the Home list. */
    var homeSelected: Set<String> by mutableStateOf(emptySet())
        private set

    /** "Select all": turns on selection on the Home list and selects [ids]. */
    fun startHomeSelection(ids: Collection<String>) {
        homeSelecting = true
        homeSelected = ids.toSet()
    }

    fun setHomeSelected(ids: Collection<String>) {
        homeSelected = ids.toSet()
    }

    fun toggleHomeSelected(id: String) {
        homeSelected = if (id in homeSelected) homeSelected - id else homeSelected + id
    }

    /** "Done" or Back: leaves the selection and selects nothing. */
    fun exitHomeSelection() {
        homeSelecting = false
        homeSelected = emptySet()
    }

    /** Set when a record is opened FROM the list, read once when the list comes back. */
    private var savedPosition: SavedPosition? = null

    /** The list calls this just before it opens a record (or "+ Add manually"). */
    fun rememberSavedPosition(recordId: String?, offset: Int, index: Int) {
        savedPosition = SavedPosition(recordId, offset, index)
    }

    /** Returns the remembered position once, and forgets it. */
    fun takeSavedPosition(): SavedPosition? {
        val p = savedPosition
        savedPosition = null
        return p
    }

    /** A new visit of the list: top of the list, empty search, Favorites off (the sort stays). */
    private fun resetSavedView() {
        savedQuery = ""
        savedOnlyFavorites = false
        savedPosition = null
        savedListState.requestScrollToItem(0, 0)
    }

    /** The Menu card "Saved Wi-Fi": a fresh visit. */
    fun openSaved() {
        resetSavedView()
        openFromPanel(Screen.Saved)
    }

    /** True while the side panel (hamburger menu) of the Home screen is open. */
    var homeMenuOpen: Boolean by mutableStateOf(false)
        private set

    /** True when the open screen was picked in the side panel, so Back opens the panel again. */
    private var panelOpensBack = false

    /** The three-line menu button on Home: opens the side panel. */
    fun openHomeMenu() {
        homeMenuOpen = true
    }

    fun closeHomeMenu() {
        homeMenuOpen = false
    }

    /**
     * A tab picked in the side panel: the panel closes, and pressing Back on that screen returns
     * to Home with the panel open again, at the same place.
     */
    fun openFromPanel(target: Screen) {
        homeMenuOpen = false
        panelOpensBack = true
        screen = target
    }

    /** Opens a screen that was not picked in the panel (the Scan QR code button): Back returns to Home with the panel closed. */
    fun openFromHome(target: Screen) {
        panelOpensBack = false
        screen = target
    }

    private val _bulk = MutableStateFlow(BulkState())
    val bulk: StateFlow<BulkState> = _bulk.asStateFlow()

    private var bulkJob: Job? = null

    /** Which screen is showing. It lives here so it survives screen rotation. */
    var screen: Screen by mutableStateOf<Screen>(Screen.Menu)

    init {
        val loaded = store.load().toMutableList()
        // One-time clean-up for builds 2.7 and older. They handed "Save all Wi-Fi" networks to
        // Android as Wi-Fi suggestions and remembered them as saved on the phone, but Android
        // never shows suggestions under Saved networks. Forget those marks once, so "Save all
        // Wi-Fi" sends every record again through Android's add-network dialog, and remove the
        // old suggestions so they cannot fight with the real saved networks.
        if (!prefs.getBoolean("phone_saved_reset_v28", false)) {
            prefs.edit()
                .putStringSet("phone_saved_ssids", emptySet())
                .putBoolean("phone_saved_reset_v28", true)
                .apply()
            val oldPlans = loaded.mapNotNull { PhoneSave.plan(it).plan }
            if (oldPlans.isNotEmpty()) {
                viewModelScope.launch(Dispatchers.IO) {
                    WifiConnector.removeSuggestions(appContext, oldPlans)
                }
            }
        }
        // With the merge setting on, notes that already match are merged once at start-up.
        if (_mergeByNamePassword.value && VaultLogic.mergeSaved(loaded) > 0) {
            _records.value = loaded
            viewModelScope.launch(Dispatchers.IO) { saveNow() }
        } else {
            _records.value = loaded
        }
    }

    fun goBack() {
        if (screen is Screen.Detail) {
            // A record opened from the Home list goes back to Home.
            if (detailFromHome) {
                detailFromHome = false
                screen = Screen.Menu
                return
            }
            // A record opened from the Saved list is a RETURN: the list shows the same search,
            // filter and position again (the list restores them). A record opened from somewhere
            // else (the OCR lists) did not come from the list, so the list is shown fresh.
            if (savedPosition == null) resetSavedView()
            screen = Screen.Saved
        } else {
            screen = Screen.Menu
            // A tab opened from the side panel goes back to Home with the panel still open.
            if (panelOpensBack) {
                panelOpensBack = false
                homeMenuOpen = true
            }
        }
    }

    /** True when the open record was opened from the Home list, so Back returns to Home. */
    private var detailFromHome = false

    /** Opens a record from the Home list; Back from the record returns to Home. */
    fun openDetailFromHome(id: String) {
        detailFromHome = true
        panelOpensBack = false
        savedPosition = null
        screen = Screen.Detail(id)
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

    /** The file name of the picture above, shown next to it on the details screen. */
    var pendingImageName: String = ""
        private set

    /** Reads and clears the picture set above. Call this once when a new (blank) record screen opens. */
    fun takePendingImage(): Uri? {
        val u = pendingImage
        pendingImage = null
        return u
    }

    /** Reads and clears the file name of the picture above. */
    fun takePendingImageName(): String {
        val n = pendingImageName
        pendingImageName = ""
        return n
    }

    /**
     * Opens a blank record for the user to fill in by hand, showing the picture it came from so
     * the details can be read off the picture and typed in.
     */
    fun openManualAddFor(image: FailedImage) {
        pendingNotes = "From screenshot: ${image.name}"
        pendingImage = image.uri
        pendingImageName = image.name
        screen = Screen.Detail(UUID.randomUUID().toString())
    }

    /* ---------------- settings ---------------- */

    fun setTheme(value: String) {
        _theme.value = value
        prefs.edit().putString("theme", value).apply()
    }

    /** The name on the profile and in the home menu. */
    /** The phone's own name (Settings > About phone), used until the user types a name. */
    private fun deviceDefaultName(): String {
        val fromSettings = try {
            Settings.Global.getString(appContext.contentResolver, Settings.Global.DEVICE_NAME)
        } catch (e: Exception) {
            null
        }
        val name = fromSettings?.trim().orEmpty()
        if (name.isNotEmpty()) return name
        return Build.MODEL?.trim().orEmpty().ifEmpty { "My profile" }
    }

    /**
     * The saved profile name, or the phone's own name when there is none. Builds up to 2.9
     * showed "Sakib" as the default on every phone, so that old default is removed once here.
     */
    private fun loadProfileName(): String {
        if (!prefs.getBoolean("profile_name_reset_v210", false)) {
            val stored = prefs.getString("profile_name", null)
            if (stored != null && stored.trim() == "Sakib") prefs.edit().remove("profile_name").apply()
            prefs.edit().putBoolean("profile_name_reset_v210", true).apply()
        }
        return prefs.getString("profile_name", null)?.trim()?.takeIf { it.isNotEmpty() }
            ?: deviceDefaultName()
    }

    private val _profileName = MutableStateFlow(loadProfileName())
    val profileName: StateFlow<String> = _profileName.asStateFlow()

    /** The profile photo chosen by the user (a picture URI), or "" when only the initial is shown. */
    private val _profilePhoto = MutableStateFlow(prefs.getString("profile_photo", "") ?: "")
    val profilePhoto: StateFlow<String> = _profilePhoto.asStateFlow()

    /** True when passwords are masked on the home screen. */
    private val _hidePasswords = MutableStateFlow(prefs.getBoolean("hide_passwords", false))
    val hidePasswords: StateFlow<Boolean> = _hidePasswords.asStateFlow()

    fun setProfileName(value: String) {
        val name = value.trim().ifEmpty { deviceDefaultName() }
        _profileName.value = name
        prefs.edit().putString("profile_name", name).apply()
    }

    fun setProfilePhoto(uri: String) {
        _profilePhoto.value = uri
        prefs.edit().putString("profile_photo", uri).apply()
    }

    fun setHidePasswords(value: Boolean) {
        _hidePasswords.value = value
        prefs.edit().putBoolean("hide_passwords", value).apply()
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

    /**
     * Chooses A-Z or Time. Tapping the sort that is already selected turns it around (Z-A, oldest
     * first); choosing the other one starts again with its normal direction. This only changes how
     * the list is shown: no record is touched and vault.json is not written.
     */
    fun chooseSavedSort(value: String) {
        val chosen = SavedSort.normalize(value)
        if (chosen == savedSort) {
            savedSortReversed = !savedSortReversed
        } else {
            savedSort = chosen
            savedSortReversed = false
        }
        prefs.edit()
            .putString("saved_sort", savedSort)
            .putBoolean("saved_sort_reversed", savedSortReversed)
            .apply()
    }

    /**
     * Sets the exact order picked in the Sort menu of Home / Saved Wi-Fi: A-Z or Time, in the
     * normal or the turned-around direction. Only changes how the lists are shown.
     */
    fun setSavedSort(value: String, reversed: Boolean) {
        savedSort = SavedSort.normalize(value)
        savedSortReversed = reversed
        prefs.edit()
            .putString("saved_sort", savedSort)
            .putBoolean("saved_sort_reversed", savedSortReversed)
            .apply()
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

    /**
     * Adds records using the strict duplicate rule. Returns (new, updated). With [fromScreenshot]
     * on, a record of a Wi-Fi that is already saved updates that record with the screenshot's
     * values (the newer screenshot gives the newest password).
     */
    fun addIncoming(
        incoming: List<WifiRecord>,
        persistNow: Boolean = true,
        fromScreenshot: Boolean = false
    ): Pair<Int, Int> {
        val fill = _fillMissingWps.value
        val merge = _mergeByNamePassword.value
        val result = synchronized(lock) {
            val working = _records.value.toMutableList()
            val r = if (fromScreenshot) {
                VaultLogic.importFromScreenshots(working, incoming, fill, merge)
            } else {
                VaultLogic.importInto(working, incoming, fill, merge)
            }
            _records.value = working
            Pair(r.added, r.updated)
        }
        if (persistNow) persist()
        return result
    }

    /**
     * Saves an edited record, or adds a new one (new ones follow the duplicate rule).
     * Tells the caller what happened: an existing record was edited, a new record was added, or the
     * new record matched a saved one and was merged into it.
     */
    fun saveRecord(record: WifiRecord): SaveResult {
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
        if (exists) {
            persist()
            return SaveResult.EDITED
        }
        val counts = addIncoming(listOf(record))
        return if (counts.second > 0) SaveResult.MERGED else SaveResult.NEW
    }

    fun delete(id: String) {
        synchronized(lock) {
            _records.value = _records.value.filter { it.id != id }
        }
        persist()
    }

    /** Deletes every record whose id is in [ids] (the Delete button of the Home selection). */
    fun deleteRecords(ids: Collection<String>) {
        if (ids.isEmpty()) return
        synchronized(lock) {
            _records.value = _records.value.filter { it.id !in ids }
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

    /* ---------------- one-click save on the phone ---------------- */

    /**
     * Network names this app saved on the phone through Android's add-network dialog. Android does
     * not let a normal app list the phone's saved networks, so this list is what Saved Wi-Fi means
     * on the One-Click Save screen.
     */
    private val _phoneSaved = MutableStateFlow(readPhoneSaved())
    val phoneSaved: StateFlow<Set<String>> = _phoneSaved.asStateFlow()

    /** Connect, reconnect and disconnect through Android's network request. */
    val phoneLink = WifiPhoneLink(appContext)

    private fun readPhoneSaved(): Set<String> =
        prefs.getStringSet("phone_saved_ssids", emptySet())?.toSet() ?: emptySet()

    private fun writePhoneSaved(set: Set<String>) {
        _phoneSaved.value = set
        prefs.edit().putStringSet("phone_saved_ssids", HashSet(set)).apply()
    }

    /** Remembers that Android saved these network names on the phone. */
    fun markPhoneSaved(ssids: Collection<String>) {
        if (ssids.isEmpty()) return
        writePhoneSaved(readPhoneSaved() + ssids)
    }

    /** The user forgot this network in the phone's Wi-Fi settings. */
    fun markPhoneForgotten(ssid: String) {
        writePhoneSaved(readPhoneSaved() - ssid)
    }

    /**
     * "I forgot it" on the One-Click Save screen: removes Wi-Fi Vault's own suggestion for the
     * network (if it was saved that way) and moves the name back to Unsaved Wi-Fi.
     */
    fun forgetPhoneNetwork(record: WifiRecord) {
        val plan = PhoneSave.plan(record).plan
        if (plan != null) WifiConnector.removeSuggestions(appContext, listOf(plan))
        markPhoneForgotten(record.ssid)
    }

    /* ---------------- app update ---------------- */

    private val _update = MutableStateFlow(UpdateUiState())
    val update: StateFlow<UpdateUiState> = _update.asStateFlow()

    /** True while the start-up check found a newer build that the user has not put off. */
    var showUpdatePopup by mutableStateOf(false)
        private set

    /** Opens the "Check for Update" screen and asks GitHub for the latest build. */
    fun openUpdate() {
        screen = Screen.Update
        if (!_update.value.checking) checkForUpdate()
    }

    /** Checks GitHub for a newer build. [fromStart] also shows the popup when one is found. */
    fun checkForUpdate(fromStart: Boolean = false) {
        if (_update.value.checking) return
        _update.value = _update.value.copy(checking = true, message = if (fromStart) _update.value.message else "")
        viewModelScope.launch(Dispatchers.IO) {
            val current = UpdateManager.currentVersion(appContext)
            val result = UpdateManager.check(current)
            when (result) {
                is UpdateManager.CheckResult.Done -> {
                    val info = result.info
                    _update.value = _update.value.copy(
                        checking = false,
                        checked = true,
                        current = current,
                        available = info,
                        progress = -1,
                        message = result.message
                    )
                    if (fromStart && info != null && info.versionCode > prefs.getInt("update_later_code", 0)) {
                        showUpdatePopup = true
                    }
                }
                is UpdateManager.CheckResult.Failed -> {
                    _update.value = _update.value.copy(
                        checking = false,
                        checked = true,
                        current = current,
                        message = result.message
                    )
                }
            }
        }
    }

    /** The popup's "Later": the popup does not show again for this version. */
    fun dismissUpdatePopup() {
        showUpdatePopup = false
        val code = _update.value.available?.versionCode ?: 0
        if (code > 0) prefs.edit().putInt("update_later_code", code).apply()
    }

    /** The popup's "Update now": closes the popup, shows the Update screen and starts the download. */
    fun updateFromPopup() {
        showUpdatePopup = false
        screen = Screen.Update
        updateNow()
    }

    /**
     * Downloads the new APK from GitHub and hands it to Android's installer. The first time,
     * Android asks the user to allow installs from this app; the Update screen then says so,
     * and the next tap on "Update now" opens the installer without downloading again.
     */
    fun updateNow() {
        val info = _update.value.available ?: return
        if (_update.value.downloading) return
        viewModelScope.launch(Dispatchers.IO) {
            _update.value = _update.value.copy(
                downloading = true,
                progress = 0,
                message = "Downloading version ${info.versionName}..."
            )
            val apk = UpdateManager.downloadedApk(appContext, info.versionCode) ?: run {
                val (file, problem) = UpdateManager.downloadApk(appContext, info.apkUrl, info.versionCode) { pct ->
                    _update.value = _update.value.copy(progress = pct)
                }
                if (file == null) {
                    _update.value = _update.value.copy(
                        downloading = false,
                        progress = -1,
                        message = problem
                    )
                    return@launch
                }
                file
            }
            _update.value = _update.value.copy(
                downloading = false,
                progress = 100,
                message = "Downloaded. Opening the Android installer..."
            )
            withContext(Dispatchers.Main) {
                try {
                    if (!UpdateManager.canInstall(appContext)) {
                        _update.value = _update.value.copy(
                            message = "Allow \"install unknown apps\" for Wi-Fi Vault, then tap Update now again."
                        )
                        appContext.startActivity(UpdateManager.unknownSourcesIntent(appContext))
                    } else {
                        appContext.startActivity(UpdateManager.installIntent(appContext, apk))
                    }
                } catch (e: Exception) {
                    _update.value = _update.value.copy(message = "Could not open the Android installer.")
                }
            }
        }
    }

    init {
        // Ask GitHub once at start-up whether a newer build exists; the popup shows on any screen.
        checkForUpdate(fromStart = true)
    }

    override fun onCleared() {
        phoneLink.disconnect(quiet = true)
        super.onCleared()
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

    /**
     * The date of a screenshot: the date written in its file name, otherwise the picture's own
     * modified date from Android. 0 when no date is known.
     */
    private fun imageDate(uri: Uri, name: String): Long {
        val fromName = ScreenshotDate.fromName(name)
        if (fromName > 0L) return fromName
        try {
            val projection = arrayOf(MediaStore.Images.Media.DATE_MODIFIED)
            appContext.contentResolver.query(uri, projection, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val value = c.getLong(0)
                    if (value > 0L) return if (value < 10_000_000_000L) value * 1000L else value
                }
            }
        } catch (e: Exception) {
            // This provider does not give the date that way; the document check below runs next.
        }
        return try {
            DocumentFile.fromSingleUri(appContext, uri)?.lastModified() ?: 0L
        } catch (e: Exception) {
            0L
        }
    }

    /**
     * Processes the images strictly one after another: read, parse, save. The images are read
     * from the oldest screenshot to the newest, so when the same Wi-Fi is in several screenshots
     * the newest screenshot gives the newest password.
     */
    fun startBulk(uris: List<Uri>) {
        if (bulkJob?.isActive == true) return
        bulkJob = viewModelScope.launch(Dispatchers.Default) {
            val reader = ImageReader(appContext)
            val items = withContext(Dispatchers.IO) {
                uris.map {
                    val n = displayName(it)
                    Triple(it, n, imageDate(it, n))
                }
            }.sortedBy { it.third }
            var s = BulkState(total = items.size, running = true)
            _bulk.value = s
            try {
                for ((index, item) in items.withIndex()) {
                    val (uri, name, date) = item
                    ensureActive()
                    // Try to keep the picture readable after a restart, so its record can show it.
                    rememberReadPermission(uri)
                    try {
                        val result = reader.readWifi(uri)
                        // Only records that hold something count; a picture with none is "No info".
                        val usable = result.records.filter { !it.isEmpty }
                        if (usable.isEmpty()) {
                            s = s.copy(
                                noInfo = s.noInfo + 1,
                                noInfoItems = s.noInfoItems + FailedImage(name, uri)
                            )
                        } else {
                            // Remember which picture each record came from, for the details screen.
                            // A known screenshot date becomes the record time.
                            val withImage = usable.map {
                                it.copy(
                                    imageUri = uri.toString(),
                                    imageName = name,
                                    timestamp = if (date > 0L) date else it.timestamp
                                )
                            }
                            val counts = addIncoming(
                                withImage,
                                persistNow = false,
                                fromScreenshot = true
                            )
                            s = s.copy(added = s.added + counts.first, updated = s.updated + counts.second)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        s = s.copy(
                            failed = s.failed + 1,
                            failedItems = s.failedItems + FailedImage(name, uri)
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

    /**
     * Asks Android to keep the picked picture readable after a restart. The picture stays the
     * user's own file: nothing is copied, so deleting it later is visible on the record.
     */
    private fun rememberReadPermission(uri: Uri) {
        try {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (e: Exception) {
            // The picker gave no lasting permission. The picture is still shown right away.
        }
    }
}
