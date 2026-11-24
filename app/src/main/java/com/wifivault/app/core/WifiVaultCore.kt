package com.wifivault.app.core

import java.util.UUID

/*
 * Wi-Fi Vault core logic.
 * This file uses no Android classes, so it can be unit tested on a normal computer.
 */

object Sources {
    const val SCANNER = "Scanner"
    const val QR = "QR"
    const val OCR = "OCR"
    const val IMAGE_QR = "Image QR"
    const val NOTE = "Note"
    const val MANUAL = "Manual"
}

data class WifiRecord(
    val id: String = UUID.randomUUID().toString(),
    val ssid: String = "",
    val pass: String = "",
    val wps: String = "",
    val mac: String = "",
    val source: String = Sources.MANUAL,
    val timestamp: Long = System.currentTimeMillis(),
    val notes: String = "",
    val favorite: Boolean = false
) {
    /** True when the record holds no Wi-Fi information at all. */
    val isEmpty: Boolean
        get() = ssid.isBlank() && pass.isBlank() && wps.isBlank() && mac.isBlank()
}

/* ------------------------------------------------------------------ */
/* Field cleaning: MAC address and WPS PIN                             */
/* ------------------------------------------------------------------ */

object Fields {
    private const val HEX = "0123456789ABCDEF"

    private val macStrict = Regex("[0-9A-Fa-f]{2}(?:[:\\-][0-9A-Fa-f]{2}){5}")
    private val macLoose = Regex("[0-9A-Za-z|]{2}(?:[:;.\\-][0-9A-Za-z|]{2}){5}")
    private val eightDigits = Regex("(?<![0-9])[0-9]{8}(?![0-9])")

    /** Returns AA:BB:CC:DD:EE:FF, or "" when the text is not a valid MAC address. */
    fun normalizeMac(raw: String): String {
        val hex = raw.filter { it.isLetterOrDigit() }.uppercase()
        if (hex.length != 12) return ""
        for (c in hex) {
            if (HEX.indexOf(c) < 0) return ""
        }
        return hex.chunked(2).joinToString(":")
    }

    /** Keeps digits only. */
    fun normalizeWps(raw: String): String = raw.filter { it in '0'..'9' }

    // Letters that OCR often confuses with hex digits (none of them are hex letters).
    private fun fixHexLookalikes(s: String): String {
        val sb = StringBuilder()
        for (c in s) {
            when (c) {
                'O', 'o' -> sb.append('0')
                'l', 'I', '|' -> sb.append('1')
                'S', 's' -> sb.append('5')
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    // Letters that OCR often confuses with decimal digits.
    private fun fixDigitLookalikes(s: String): String {
        val sb = StringBuilder()
        for (c in s) {
            when (c) {
                'O', 'o' -> sb.append('0')
                'l', 'I', '|' -> sb.append('1')
                'S', 's' -> sb.append('5')
                'B' -> sb.append('8')
                'Z', 'z' -> sb.append('2')
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    /** Finds every valid MAC address inside a text (unique, in order). */
    fun findAllMacs(text: String): List<String> {
        val result = LinkedHashSet<String>()
        for (m in macStrict.findAll(text)) {
            val mac = normalizeMac(m.value)
            if (mac.isNotEmpty()) result.add(mac)
        }
        if (result.isEmpty()) {
            for (m in macLoose.findAll(text)) {
                val mac = normalizeMac(fixHexLookalikes(m.value))
                if (mac.isNotEmpty()) result.add(mac)
            }
        }
        return result.toList()
    }

    /** Reads the value written after a "MAC:" label. Returns "" when it is not a valid MAC. */
    fun parseMacValue(value: String): String {
        val found = findAllMacs(value)
        if (found.isNotEmpty()) return found[0]
        val direct = normalizeMac(value)
        if (direct.isNotEmpty()) return direct
        return normalizeMac(fixHexLookalikes(value))
    }

    private fun isDigitsOnly(s: String): Boolean {
        for (c in s) {
            if (c !in '0'..'9' && c != ' ' && c != '-') return false
        }
        return true
    }

    /** Reads the value written after a "WPS:" label. Returns digits only, or "". */
    fun parseWpsValue(value: String): String {
        val v = value.trim()
        if (v.isEmpty()) return ""
        val eight = eightDigits.find(v)
        if (eight != null) return eight.value
        if (isDigitsOnly(v)) return normalizeWps(v)
        val fixed = fixDigitLookalikes(v)
        val digits = normalizeWps(fixed)
        val hadRealDigit = v.any { it in '0'..'9' }
        if (isDigitsOnly(fixed) && digits.length >= 4 && hadRealDigit) return digits
        return ""
    }
}

/* ------------------------------------------------------------------ */
/* Scan / router labels: MAC, WPS PIN, WPA PSK, AP SSID  ->  one note  */
/* ------------------------------------------------------------------ */

/**
 * Reads four labels out of raw text (a picture read by OCR, or text typed/pasted by the user)
 * and writes them as ONE plain note.
 *
 * This is only a text extractor: it copies whatever text follows each label. It never checks a
 * value, never connects to anything and never talks to a network device.
 *
 * Input it understands (label, then ':' or '='):
 *   Associated with D8:DA:C4:CF:57:22   -> MAC ADD
 *   WPS PIN: '09236837'                 -> WPS PIN
 *   WPA PSK: '09236837'                 -> WPA PSK
 *   AP SSID: 'TP-Link_5722'             -> AP SSID
 */
data class LabelNote(
    val mac: String = "",
    val wpsPin: String = "",
    val psk: String = "",
    val ssid: String = ""
) {
    /**
     * True as soon as ANY of the four labels was found, so a picture that shows only one of them
     * still becomes a note (the missing ones read "Not found"). Ordinary notes such as
     * "SSID: Home / PASS: ..." have none of the four labels and go to the normal note parser.
     */
    val isFound: Boolean
        get() = mac.isNotBlank() || wpsPin.isNotBlank() || psk.isNotBlank() || ssid.isNotBlank()

    /** The note, exactly the four lines asked for. Missing values read "Not found". */
    fun text(): String = listOf(
        "MAC ADD: " + mac.ifBlank { NOT_FOUND },
        "WPS PIN: " + wpsPin.ifBlank { NOT_FOUND },
        "WPA PSK: " + psk.ifBlank { NOT_FOUND },
        "AP SSID: " + ssid.ifBlank { NOT_FOUND }
    ).joinToString("\n")

    /** One saved record: values in the normal fields, the four lines above in Notes. */
    fun toRecord(source: String, timestamp: Long): WifiRecord = WifiRecord(
        ssid = ssid,
        pass = psk,
        wps = Fields.normalizeWps(wpsPin),
        mac = Fields.parseMacValue(mac),
        source = source,
        timestamp = timestamp,
        notes = text()
    )

    companion object {
        const val NOT_FOUND = "Not found"

        /**
         * The MAC after "Associated with". Pictures of terminals show it as
         * D8:DA:C4:CF:57:22, d8-da-c4-cf-57-22 or D8 DA C4 CF 57 22.
         */
        private val associated = Regex(
            "associated\\s+with\\s*[:=]?\\s*([0-9A-Fa-f]{2}(?:[ :.\\-][0-9A-Fa-f]{2}){5})",
            RegexOption.IGNORE_CASE
        )

        /**
         * A label and its ':' or '=', anywhere in a line. Terminal prefixes such as [+], [*]
         * and [-] and any other text in front of the label are simply ignored, and so is the
         * layout of the program that printed it.
         */
        private val labelHere = Regex(
            "\\b(AP\\s*SS[I1l]D|WPA\\s*PSK|WPS\\s*P[I1l]N)\\s*[:=]\\s*",
            RegexOption.IGNORE_CASE
        )

        /** The [+], [*], [-] style marker a terminal puts in front of a line. */
        private val terminalMarker = Regex("^(?:\\[[^\\]]{1,6}]\\s*|[>$#]\\s*)+")

        /** A MAC written after a "MAC", "MAC ADD" or "BSSID" label. */
        private val macLabel = Regex(
            "\\b(?:BSSID|MAC(?:\\s*ADD(?:RESS)?)?)\\s*[:=]\\s*" +
                "([0-9A-Fa-f]{2}(?:[ :.\\-][0-9A-Fa-f]{2}){5})",
            RegexOption.IGNORE_CASE
        )

        /** Any MAC written with ':' or '-' separators anywhere in the text. */
        private val colonMac = Regex(
            "(?<![0-9A-Fa-f])([0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5})(?![0-9A-Fa-f])"
        )

        /** A PIN written anywhere as exactly eight digits, like "Trying PIN '20560584'". */
        private val eightDigitPin = Regex(
            "\\b(?:WPS\\s*)?PIN\\b\\s*[:=]?\\s*['\"`]?([0-9]{8})(?![0-9])",
            RegexOption.IGNORE_CASE
        )

        private val eightDigitRun = Regex("(?<![0-9])[0-9]{8}(?![0-9])")

        /** Letters OCR often mixes up with digits (only used for eight-digit PINs and MACs). */
        private fun lookalikeDigits(raw: String): String = buildString {
            for (c in raw) {
                when (c) {
                    'O', 'o', 'D' -> append('0')
                    'l', 'I', 'i', '|' -> append('1')
                    'S', 's' -> append('5')
                    'B' -> append('8')
                    'Z', 'z' -> append('2')
                    else -> append(c)
                }
            }
        }

        /**
         * A WPS PIN only counts when it really is eight digits. Text such as "Scanning",
         * "Trying PIN" or "Not found" is never stored as a PIN.
         */
        private fun wpsText(raw: String): String {
            val v = clean(raw)
            if (v.isEmpty()) return ""
            val run = eightDigitRun.find(v)
            if (run != null) return run.value
            val fixed = lookalikeDigits(v)
            if (fixed.length == 8 && fixed.all { it in '0'..'9' }) return fixed
            return ""
        }

        /** The password after "WPA PSK:"; "Not found" is not a password. */
        private fun pskText(raw: String): String {
            val v = clean(raw)
            if (v.isEmpty()) return ""
            if (v.equals(NOT_FOUND, ignoreCase = true)) return ""
            if (v.equals("none", ignoreCase = true)) return ""
            return v
        }

        /** The network name after "AP SSID:"; "Not found" is not a name. */
        private fun ssidText(raw: String): String {
            val v = clean(raw)
            if (v.isEmpty()) return ""
            if (v.equals(NOT_FOUND, ignoreCase = true)) return ""
            return v
        }

        /** "AP SSID", "ap ssid", "AP SS1D" all become APSSID. */
        private fun keyOf(token: String): String =
            token.uppercase().replace(Regex("[^A-Z0-9]"), "").replace('1', 'I')

        /** Drops the quotes ('09236837', "09236837"), the spaces and trailing punctuation. */
        private fun clean(raw: String): String = raw
            .trim()
            .trim('"', '\'', '`', '\u201C', '\u201D', '\u2018', '\u2019')
            .trim()
            .trimEnd(',', ';', '|')
            .trim()

        /** AA:BB:CC:DD:EE:FF out of any separator style, or "" when it is not a MAC. */
        private fun macText(raw: String): String {
            val hex = raw.replace(Regex("[^0-9A-Fa-f]"), "").uppercase()
            if (hex.length != 12) return ""
            return hex.chunked(2).joinToString(":")
        }

        /**
         * The value written on the next line, for terminal output that wraps a label and its
         * value:  WPS PIN:  then 09236837 on the line below.
         */
        private fun valueBelow(lines: List<String>, index: Int): String {
            for (i in index + 1 until lines.size) {
                val next = lines[i].replace("\uFEFF", "").trim()
                if (next.isEmpty()) return ""
                if (labelHere.containsMatchIn(next)) return ""
                return clean(next.replace(terminalMarker, ""))
            }
            return ""
        }

        fun extract(text: String): LabelNote {
            // One of the scan labels must be there, so ordinary notes (SSID: / PASS: ...) are
            // still read by the normal parser and never turned into a four-line scan note.
            val hasScanLabel = associated.containsMatchIn(text) || labelHere.containsMatchIn(text)
            if (!hasScanLabel) return LabelNote()

            var mac = ""
            var wps = ""
            var psk = ""
            var ssid = ""

            // MAC ADD: first the MAC that follows "Associated with", then a MAC / BSSID label,
            // then any MAC written with ':' or '-' separators somewhere in the text.
            associated.find(text)?.let { mac = macText(it.groupValues[1]) }
            if (mac.isEmpty()) macLabel.find(text)?.let { mac = macText(it.groupValues[1]) }
            if (mac.isEmpty()) colonMac.find(text)?.let { mac = macText(it.groupValues[1]) }

            val lines = text.lines()
            for ((index, rawLine) in lines.withIndex()) {
                val line = rawLine.replace("\uFEFF", "")
                val marks = labelHere.findAll(line).toList()
                for ((n, mark) in marks.withIndex()) {
                    val stop = if (n + 1 < marks.size) marks[n + 1].range.first else line.length
                    if (mark.range.last + 1 > stop) continue
                    var value = clean(line.substring(mark.range.last + 1, stop))
                    if (value.isEmpty()) value = valueBelow(lines, index)
                    if (value.isEmpty()) continue
                    when (keyOf(mark.groupValues[1])) {
                        "WPSPIN" -> if (wps.isEmpty()) wps = wpsText(value)
                        "WPAPSK" -> if (psk.isEmpty()) psk = pskText(value)
                        "APSSID" -> if (ssid.isEmpty()) ssid = ssidText(value)
                    }
                }
            }
            // A terminal often prints the PIN once more as "Trying PIN '20560584'...".
            if (wps.isEmpty()) eightDigitPin.find(text)?.let { wps = it.groupValues[1] }
            return LabelNote(mac = mac, wpsPin = wps, psk = psk, ssid = ssid)
        }
    }
}

/* ------------------------------------------------------------------ */
/* The one text format: reading and writing                            */
/* ------------------------------------------------------------------ */

object NoteParser {
    private enum class Kind { SSID, PASS, WPS, MAC }

    private val keyLine = Regex(
        "^\\s*(ssid|essid|password|pass|psk|key|wps[\\s_\\-]*pin|wps|pin|mac(?:[\\s_\\-]*addr(?:ess)?)?|bssid)\\s*[:=]\\s*(.*)$",
        RegexOption.IGNORE_CASE
    )

    private fun kindOf(key: String): Kind {
        return when {
            key == "ssid" || key == "essid" -> Kind.SSID
            key.startsWith("wps") || key == "pin" -> Kind.WPS
            key.startsWith("mac") || key == "bssid" -> Kind.MAC
            else -> Kind.PASS
        }
    }

    /**
     * Reads the note format (also used for OCR text).
     * A new record starts at a blank line, or when a key appears a second time.
     * If the text has no labels at all but contains MAC addresses, each MAC becomes a record.
     */
    fun parse(text: String, source: String, timestamp: Long = System.currentTimeMillis()): List<WifiRecord> {
        // Raw scan / router text with those four labels becomes one plain note (see LabelNote).
        val labels = LabelNote.extract(text)
        if (labels.isFound) return listOf(labels.toRecord(source, timestamp))

        val out = ArrayList<WifiRecord>()
        var ssid = ""
        var pass = ""
        var wps = ""
        var mac = ""
        val seen = HashSet<Kind>()
        var labelCount = 0

        fun flush() {
            if (ssid.isNotBlank() || pass.isNotBlank() || wps.isNotBlank() || mac.isNotBlank()) {
                out.add(
                    WifiRecord(
                        ssid = ssid,
                        pass = pass,
                        wps = wps,
                        mac = mac,
                        source = source,
                        timestamp = timestamp
                    )
                )
            }
            ssid = ""
            pass = ""
            wps = ""
            mac = ""
            seen.clear()
        }

        for (rawLine in text.lines()) {
            val line = rawLine.replace("\uFEFF", "").trim()
            if (line.isEmpty()) {
                flush()
                continue
            }
            val m = keyLine.matchEntire(line) ?: continue
            labelCount++
            val kind = kindOf(m.groupValues[1].lowercase())
            val value = m.groupValues[2].trim()
            if (seen.contains(kind)) flush()
            seen.add(kind)
            when (kind) {
                Kind.SSID -> ssid = value
                Kind.PASS -> pass = value
                Kind.WPS -> wps = Fields.parseWpsValue(value)
                Kind.MAC -> mac = Fields.parseMacValue(value)
            }
        }
        flush()

        if (labelCount == 0) {
            for (found in Fields.findAllMacs(text)) {
                out.add(WifiRecord(mac = found, source = source, timestamp = timestamp))
            }
        }
        return out
    }

    fun format(r: WifiRecord): String {
        val lines = ArrayList<String>()
        if (r.ssid.isNotBlank()) lines.add("SSID: " + r.ssid)
        if (r.pass.isNotBlank()) lines.add("PASS: " + r.pass)
        if (r.wps.isNotBlank()) lines.add("WPS: " + r.wps)
        if (r.mac.isNotBlank()) lines.add("MAC: " + r.mac)
        return lines.joinToString("\n")
    }

    /** Every record in the note format, separated by one blank line. */
    fun formatAll(records: List<WifiRecord>): String {
        val parts = ArrayList<String>()
        for (r in records) {
            val s = format(r)
            if (s.isNotEmpty()) parts.add(s)
        }
        return parts.joinToString("\n\n")
    }
}

/* ------------------------------------------------------------------ */
/* Keeping Notes in step with the four main fields                     */
/* ------------------------------------------------------------------ */

/**
 * When the user edits a main field (Password, WPS PIN, MAC or SSID), the same value must show in
 * the four-line notes, so the notes never keep stale information. Notes that do not use those
 * lines are left exactly as they were typed.
 */
object NoteSync {
    private val labelLine = Regex(
        "^\\s*(MAC\\s*ADD|WPS\\s*PIN|WPA\\s*PSK|AP\\s*SSID)\\s*[:=]\\s*(.*)$",
        RegexOption.IGNORE_CASE
    )

    private val titles = linkedMapOf(
        "MACADD" to "MAC ADD",
        "WPSPIN" to "WPS PIN",
        "WPAPSK" to "WPA PSK",
        "APSSID" to "AP SSID"
    )

    private fun valueOrNotFound(value: String): String =
        if (value.isBlank()) LabelNote.NOT_FOUND else value

    /** Returns the notes with the four label lines rewritten from the current field values. */
    fun apply(notes: String, ssid: String, pass: String, wps: String, mac: String): String {
        if (notes.isBlank()) return notes
        val wanted = mapOf(
            "MACADD" to valueOrNotFound(mac),
            "WPSPIN" to valueOrNotFound(wps),
            "WPAPSK" to valueOrNotFound(pass),
            "APSSID" to valueOrNotFound(ssid)
        )
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        var touched = false
        for (line in notes.lines()) {
            val m = labelLine.matchEntire(line.trim())
            if (m == null) {
                out.add(line)
            } else {
                touched = true
                val key = m.groupValues[1].uppercase().replace(Regex("[^A-Z]"), "")
                val title = titles[key]
                if (title != null && seen.add(key)) out.add("$title: ${wanted.getValue(key)}")
            }
        }
        if (!touched) return notes
        for ((key, title) in titles) {
            if (key !in seen) out.add("$title: ${wanted.getValue(key)}")
        }
        return out.joinToString("\n").trim()
    }
}

/* ------------------------------------------------------------------ */
/* Wi-Fi QR codes:  WIFI:T:WPA;S:name;P:pass;;                          */
/* ------------------------------------------------------------------ */

data class WifiQr(
    val ssid: String,
    val pass: String,
    val security: String,
    val hidden: Boolean
) {
    fun toRecord(source: String): WifiRecord = WifiRecord(ssid = ssid, pass = pass, source = source)

    companion object {
        /** Returns null when the text is not a Wi-Fi QR code. */
        fun parse(text: String): WifiQr? {
            val t = text.trim()
            if (!t.startsWith("WIFI:", ignoreCase = true)) return null
            val body = t.substring(5)

            // Split on ";" that are not escaped with "\" and remove the escapes.
            val fields = ArrayList<String>()
            val sb = StringBuilder()
            var i = 0
            while (i < body.length) {
                val c = body[i]
                if (c == '\\' && i + 1 < body.length) {
                    sb.append(body[i + 1])
                    i += 2
                } else if (c == ';') {
                    fields.add(sb.toString())
                    sb.setLength(0)
                    i++
                } else {
                    sb.append(c)
                    i++
                }
            }
            if (sb.isNotEmpty()) fields.add(sb.toString())

            var ssid = ""
            var pass = ""
            var security = ""
            var hidden = false
            for (f in fields) {
                val idx = f.indexOf(':')
                if (idx < 1) continue
                val key = f.substring(0, idx).uppercase()
                val value = f.substring(idx + 1)
                when (key) {
                    "S" -> ssid = value
                    "P" -> pass = value
                    "T" -> security = value
                    "H" -> hidden = value.equals("true", ignoreCase = true)
                }
            }
            if (ssid.isEmpty()) return null
            return WifiQr(ssid, pass, security, hidden)
        }

        private fun escape(s: String): String {
            val sb = StringBuilder()
            for (c in s) {
                if (c == '\\' || c == ';' || c == ',' || c == ':' || c == '"') sb.append('\\')
                sb.append(c)
            }
            return sb.toString()
        }

        /** Builds the text for a Wi-Fi QR code that another phone can scan to connect. */
        fun build(ssid: String, pass: String, hidden: Boolean = false): String {
            val sb = StringBuilder("WIFI:")
            if (pass.isBlank()) {
                sb.append("T:nopass;")
            } else {
                sb.append("T:WPA;")
            }
            sb.append("S:").append(escape(ssid)).append(';')
            if (pass.isNotBlank()) sb.append("P:").append(escape(pass)).append(';')
            if (hidden) sb.append("H:true;")
            sb.append(';')
            return sb.toString()
        }
    }
}

/* ------------------------------------------------------------------ */
/* CSV export / import                                                 */
/* ------------------------------------------------------------------ */

object Csv {
    private val header = listOf("ssid", "pass", "wps", "mac", "source", "timestamp", "notes", "favorite")

    private fun esc(s: String): String {
        val needsQuotes = s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuotes) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    fun export(records: List<WifiRecord>): String {
        val sb = StringBuilder()
        sb.append(header.joinToString(",")).append("\r\n")
        for (r in records) {
            val cells = listOf(
                r.ssid, r.pass, r.wps, r.mac, r.source,
                r.timestamp.toString(), r.notes, r.favorite.toString()
            )
            sb.append(cells.joinToString(",") { esc(it) }).append("\r\n")
        }
        return sb.toString()
    }

    /** True when the first non-empty line looks like our CSV header. */
    fun looksLikeCsv(text: String): Boolean {
        for (line in text.lines()) {
            val t = line.replace("\uFEFF", "").trim()
            if (t.isEmpty()) continue
            return t.lowercase().startsWith("ssid,")
        }
        return false
    }

    private fun parseRows(input: String): List<List<String>> {
        val text = input.replace("\uFEFF", "")
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        cell.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    cell.append(c)
                }
            } else {
                if (c == '"') {
                    inQuotes = true
                } else if (c == ',') {
                    row.add(cell.toString())
                    cell.setLength(0)
                } else if (c == '\n') {
                    row.add(cell.toString())
                    cell.setLength(0)
                    rows.add(row)
                    row = ArrayList()
                } else if (c != '\r') {
                    cell.append(c)
                }
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) {
            row.add(cell.toString())
            rows.add(row)
        }
        return rows
    }

    fun parse(text: String, defaultSource: String): List<WifiRecord> {
        val rows = parseRows(text)
        if (rows.isEmpty()) return emptyList()
        val names = rows[0].map { it.trim().lowercase() }
        fun col(row: List<String>, name: String): String {
            val idx = names.indexOf(name)
            return if (idx >= 0 && idx < row.size) row[idx] else ""
        }
        val out = ArrayList<WifiRecord>()
        for (n in 1 until rows.size) {
            val row = rows[n]
            val ssid = col(row, "ssid").trim()
            val pass = col(row, "pass").trim()
            val wps = Fields.normalizeWps(col(row, "wps"))
            val mac = Fields.normalizeMac(col(row, "mac"))
            if (ssid.isEmpty() && pass.isEmpty() && wps.isEmpty() && mac.isEmpty()) continue
            val source = col(row, "source").trim().ifEmpty { defaultSource }
            val ts = col(row, "timestamp").trim().toLongOrNull() ?: System.currentTimeMillis()
            val fav = col(row, "favorite").trim().equals("true", ignoreCase = true)
            out.add(
                WifiRecord(
                    ssid = ssid, pass = pass, wps = wps, mac = mac,
                    source = source, timestamp = ts,
                    notes = col(row, "notes").trim(), favorite = fav
                )
            )
        }
        return out
    }
}

/* ------------------------------------------------------------------ */
/* Duplicate rule (strict) and merging                                 */
/* ------------------------------------------------------------------ */

data class ImportResult(val added: Int, val updated: Int, val found: Int)

object VaultLogic {

    /**
     * The same MAC address means the same access point, so:
     * - same MAC and same WPS PIN -> duplicate; same MAC and different PINs -> two records;
     * - same MAC with no PIN on either side -> duplicate (never saved twice);
     * - same MAC with a PIN on one side only -> duplicate when "Fill missing WPS on same MAC" is ON;
     * - identical notes -> duplicate, so one picture never becomes two notes.
     * A network name alone never makes a record a duplicate.
     */
    fun isDuplicate(old: WifiRecord, incoming: WifiRecord, fillMissingWps: Boolean): Boolean {
        // The same picture read twice produces exactly the same four-line note: keep one record.
        if (old.notes.isNotBlank() && old.notes.equals(incoming.notes, ignoreCase = true)) return true
        // A MAC address is the hardware, so the same MAC is the same access point.
        if (old.mac.isBlank() || incoming.mac.isBlank()) return false
        if (!old.mac.equals(incoming.mac, ignoreCase = true)) return false
        // Same MAC: two different PINs are two different findings, so they stay separate records.
        if (old.wps.isNotBlank() && incoming.wps.isNotBlank()) return old.wps == incoming.wps
        // Same MAC and no PIN on either side: the very same record saved twice.
        if (old.wps.isBlank() && incoming.wps.isBlank()) return true
        // Same MAC with a PIN on one side only: fill it in instead of saving a second record.
        return fillMissingWps
    }

    /** True when both records carry a network name and a password, and both are the same. */
    fun sameNameAndPassword(a: WifiRecord, b: WifiRecord): Boolean {
        if (a.ssid.isBlank() || b.ssid.isBlank()) return false
        if (a.pass.isBlank() || b.pass.isBlank()) return false
        return a.ssid.trim().equals(b.ssid.trim(), ignoreCase = true) && a.pass == b.pass
    }

    /** How much information a record holds; the fuller record survives a merge. */
    private fun information(record: WifiRecord): Int {
        var score = 0
        if (record.ssid.isNotBlank()) score++
        if (record.pass.isNotBlank()) score++
        if (record.wps.isNotBlank()) score++
        if (record.mac.isNotBlank()) score++
        if (record.notes.isNotBlank()) score++
        return score
    }

    /**
     * Merges two records of the same network: the fuller record is kept and the other one is gone.
     * Blanks in the kept record are filled from the other one, so nothing that was found is lost.
     */
    fun mergeKeepingMore(old: WifiRecord, incoming: WifiRecord): WifiRecord {
        val keepNew = information(incoming) > information(old)
        val base = if (keepNew) incoming.copy(id = old.id) else old
        val other = if (keepNew) old else incoming
        return base.copy(
            ssid = pick(base.ssid, other.ssid),
            pass = pick(base.pass, other.pass),
            wps = pick(base.wps, other.wps),
            mac = pick(base.mac, other.mac),
            source = appendSource(old.source, incoming.source),
            timestamp = maxOf(old.timestamp, incoming.timestamp),
            notes = if (base.notes.isNotBlank()) base.notes else other.notes,
            favorite = old.favorite || incoming.favorite
        )
    }

    /**
     * Merges every pair of saved records that has the same name and the same password
     * (setting "Wi-Fi + Password Merge"). Returns how many records were removed.
     */
    fun mergeSaved(list: MutableList<WifiRecord>): Int {
        var removed = 0
        var i = 0
        while (i < list.size) {
            var j = i + 1
            while (j < list.size) {
                if (sameNameAndPassword(list[i], list[j])) {
                    list[i] = mergeKeepingMore(list[i], list[j])
                    list.removeAt(j)
                    removed++
                } else {
                    j++
                }
            }
            i++
        }
        return removed
    }

    private fun pick(newValue: String, oldValue: String): String =
        if (newValue.isNotBlank()) newValue else oldValue

    fun appendSource(old: String, new: String): String {
        val parts = old.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        for (p in new.split(",").map { it.trim() }) {
            if (p.isNotEmpty() && !parts.contains(p)) parts.add(p)
        }
        return parts.joinToString(", ")
    }

    private fun mergeNotes(old: String, new: String): String {
        if (new.isBlank() || old.contains(new)) return old
        if (old.isBlank()) return new
        return old + "\n" + new
    }

    /** Keeps all old values, fills or overwrites only with non-blank new values. */
    fun merge(old: WifiRecord, incoming: WifiRecord): WifiRecord = old.copy(
        ssid = pick(incoming.ssid, old.ssid),
        pass = pick(incoming.pass, old.pass),
        wps = pick(incoming.wps, old.wps),
        mac = pick(incoming.mac, old.mac),
        source = appendSource(old.source, incoming.source),
        timestamp = maxOf(old.timestamp, incoming.timestamp),
        notes = mergeNotes(old.notes, incoming.notes),
        favorite = old.favorite || incoming.favorite
    )

    /** Returns true when an old record was updated, false when a new record was added. */
    fun addOrMerge(
        list: MutableList<WifiRecord>,
        incoming: WifiRecord,
        fillMissingWps: Boolean,
        mergeByNameAndPassword: Boolean = false
    ): Boolean {
        for (i in list.indices) {
            if (isDuplicate(list[i], incoming, fillMissingWps)) {
                list[i] = merge(list[i], incoming)
                return true
            }
        }
        // Setting "Wi-Fi + Password Merge": same name AND same password means one record.
        if (mergeByNameAndPassword) {
            for (i in list.indices) {
                if (sameNameAndPassword(list[i], incoming)) {
                    list[i] = mergeKeepingMore(list[i], incoming)
                    return true
                }
            }
        }
        list.add(incoming)
        return false
    }

    /** Reads note text or CSV text into records. */
    fun parseAny(text: String, source: String): List<WifiRecord> =
        if (Csv.looksLikeCsv(text)) Csv.parse(text, source) else NoteParser.parse(text, source)

    /** Adds many records to a list using the duplicate rule. */
    fun importInto(
        list: MutableList<WifiRecord>,
        incoming: List<WifiRecord>,
        fillMissingWps: Boolean,
        mergeByNameAndPassword: Boolean = false
    ): ImportResult {
        var added = 0
        var updated = 0
        for (r in incoming) {
            if (r.isEmpty) continue
            if (addOrMerge(list, r, fillMissingWps, mergeByNameAndPassword)) updated++ else added++
        }
        return ImportResult(added, updated, incoming.size)
    }
}
