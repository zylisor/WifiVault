package com.wifivault.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.wifivault.app.core.NoteParser
import com.wifivault.app.core.WifiRecord
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** One backup file found in the chosen folder. */
data class BackupEntry(val name: String, val uri: Uri, val modified: Long)

/**
 * Automatic backup: lets the user choose a folder, how often to back up (every 12 or 24 hours,
 * or off), writes one new backup file each time, and keeps only the newest 4 — the 5th oldest
 * is deleted automatically.
 */
object BackupManager {
    private const val PREFS = "wifivault_backup_prefs"
    private const val KEY_FOLDER = "folder_uri"
    private const val KEY_FREQUENCY = "frequency_hours"
    private const val KEY_LAST_BACKUP = "last_backup_time"
    private const val WORK_NAME = "wifivault_backup_work"

    /** How many backups to keep. The oldest one beyond this number is deleted. */
    const val KEEP = 4
    private const val PREFIX = "wifi-vault-backup-"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun getFolder(context: Context): Uri? {
        val raw = prefs(context).getString(KEY_FOLDER, null) ?: return null
        return try {
            Uri.parse(raw)
        } catch (e: Exception) {
            null
        }
    }

    /** The folder's display name, or null if no folder is chosen (or it can no longer be reached). */
    fun folderName(context: Context): String? {
        val uri = getFolder(context) ?: return null
        return try {
            DocumentFile.fromTreeUri(context, uri)?.name
        } catch (e: Exception) {
            null
        }
    }

    /** Remembers the folder and keeps permission to use it later, even after the phone restarts. */
    fun setFolder(context: Context, uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (e: Exception) {
            // Some providers do not keep a lasting permission; the folder can still be used right now.
        }
        prefs(context).edit().putString(KEY_FOLDER, uri.toString()).apply()
    }

    /** 0 = off, 12 = every 12 hours, 24 = every 24 hours. */
    fun getFrequencyHours(context: Context): Int = prefs(context).getInt(KEY_FREQUENCY, 0)

    fun setFrequencyHours(context: Context, hours: Int) {
        prefs(context).edit().putInt(KEY_FREQUENCY, hours).apply()
        scheduleOrCancel(context)
    }

    fun lastBackupTime(context: Context): Long = prefs(context).getLong(KEY_LAST_BACKUP, 0L)

    private fun setLastBackupTime(context: Context, time: Long) {
        prefs(context).edit().putLong(KEY_LAST_BACKUP, time).apply()
    }

    /** Starts, changes, or stops the automatic backup, to match the current setting. Safe to call anytime. */
    fun scheduleOrCancel(context: Context) {
        val hours = getFrequencyHours(context)
        val workManager = WorkManager.getInstance(context)
        if (hours <= 0) {
            workManager.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<BackupWorker>(hours.toLong(), TimeUnit.HOURS).build()
        // UPDATE replaces the old schedule if the frequency changed, without creating a second one.
        workManager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** Lists this app's backup files in the chosen folder, newest first. */
    fun listBackups(context: Context): List<BackupEntry> {
        val folder = openFolder(context) ?: return emptyList()
        return folder.listFiles()
            .filter { it.isFile && (it.name ?: "").startsWith(PREFIX) }
            .map { BackupEntry(it.name ?: "", it.uri, it.lastModified()) }
            .sortedByDescending { it.modified }
    }

    private fun openFolder(context: Context): DocumentFile? {
        val uri = getFolder(context) ?: return null
        return try {
            DocumentFile.fromTreeUri(context, uri)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Writes the current records as one new backup file in the chosen folder, then deletes
     * any backup older than the newest [KEEP]. Returns true when a backup was written.
     * Safe to call from a background worker or from a button in the app.
     */
    fun runBackupNow(context: Context): Boolean {
        val folder = openFolder(context) ?: return false
        if (!folder.canWrite()) return false

        val records: List<WifiRecord> = VaultStore(File(context.filesDir, "vault.json")).load()
        val text = NoteParser.formatAll(records)

        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val newFile = folder.createFile("text/plain", PREFIX + stamp + ".txt") ?: return false
        val wrote = try {
            context.contentResolver.openOutputStream(newFile.uri)?.use {
                it.write(text.toByteArray(Charsets.UTF_8))
            }
            true
        } catch (e: Exception) {
            try {
                newFile.delete()
            } catch (ignored: Exception) {
            }
            false
        }
        if (!wrote) return false

        setLastBackupTime(context, System.currentTimeMillis())

        // Keep only the newest KEEP backups; delete the rest.
        val all = folder.listFiles()
            .filter { it.isFile && (it.name ?: "").startsWith(PREFIX) }
            .sortedByDescending { it.lastModified() }
        if (all.size > KEEP) {
            for (old in all.drop(KEEP)) {
                try {
                    old.delete()
                } catch (ignored: Exception) {
                    // It will be cleaned up on a later backup instead.
                }
            }
        }
        return true
    }
}
