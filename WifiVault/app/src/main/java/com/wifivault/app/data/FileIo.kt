package com.wifivault.app.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads and writes text files chosen with the system file picker. */
object FileIo {

    suspend fun writeText(context: Context, uri: Uri, text: String): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val stream = context.contentResolver.openOutputStream(uri, "wt")
                if (stream == null) {
                    false
                } else {
                    stream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    true
                }
            } catch (e: Exception) {
                false
            }
        }

    suspend fun readText(context: Context, uri: Uri): String? =
        withContext(Dispatchers.IO) {
            try {
                val stream = context.contentResolver.openInputStream(uri)
                if (stream == null) {
                    null
                } else {
                    stream.use { String(it.readBytes(), Charsets.UTF_8) }
                }
            } catch (e: Exception) {
                null
            }
        }
}
