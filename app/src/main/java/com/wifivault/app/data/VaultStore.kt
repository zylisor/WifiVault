package com.wifivault.app.data

import com.wifivault.app.core.WifiRecord
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Keeps all records in one simple JSON file inside the app's private storage. */
class VaultStore(private val file: File) {

    fun load(): List<WifiRecord> {
        if (!file.exists()) return emptyList()
        try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            val out = ArrayList<WifiRecord>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                var id = o.optString("id", "")
                if (id.isBlank()) id = UUID.randomUUID().toString()
                out.add(
                    WifiRecord(
                        id = id,
                        ssid = o.optString("ssid", ""),
                        pass = o.optString("pass", ""),
                        wps = o.optString("wps", ""),
                        mac = o.optString("mac", ""),
                        source = o.optString("source", ""),
                        timestamp = o.optLong("timestamp", System.currentTimeMillis()),
                        notes = o.optString("notes", ""),
                        favorite = o.optBoolean("favorite", false),
                        imageUri = o.optString("imageUri", ""),
                        imageName = o.optString("imageName", "")
                    )
                )
            }
            return out
        } catch (e: Exception) {
            // The file is damaged. Keep a copy of it and start with an empty list.
            try {
                file.renameTo(File(file.parentFile, file.name + ".bad"))
            } catch (ignored: Exception) {
            }
            return emptyList()
        }
    }

    fun save(records: List<WifiRecord>) {
        val arr = JSONArray()
        for (r in records) {
            val o = JSONObject()
            o.put("id", r.id)
            o.put("ssid", r.ssid)
            o.put("pass", r.pass)
            o.put("wps", r.wps)
            o.put("mac", r.mac)
            o.put("source", r.source)
            o.put("timestamp", r.timestamp)
            o.put("notes", r.notes)
            o.put("favorite", r.favorite)
            o.put("imageUri", r.imageUri)
            o.put("imageName", r.imageName)
            arr.put(o)
        }
        val text = arr.toString()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(text, Charsets.UTF_8)
            tmp.delete()
        }
    }
}
