package com.wifivault.app.core

import java.util.GregorianCalendar
import java.util.Locale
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
    val favorite: Boolean = false,
    /** The picture this record was read from, kept so the details screen can show it. */
    val imageUri: String = "",
    val imageName: String = ""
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
    private const val MAC_SEPARATORS = ":;.- "

    /** The most letters OCR may have mixed up with digits inside one MAC address. */
    private const val MAX_MAC_FIXES = 3

    private const val ZERO_MAC = "00:00:00:00:00:00"
    private const val BROADCAST_MAC = "FF:FF:FF:FF:FF:FF"

    /*
     * MACs written inside free text (no label). Each pattern must stand alone: it may not start in
     * the middle of a longer run of letters, digits or groups, and it may not continue with another
     * group or digit. That keeps a longer hex dump (10 groups), a 13-digit run or "WIFI-12-34-..."
     * from ever being cut down to something that looks like a MAC.
     */
    // Six pairs of hex digits joined by ':' or '-'.
    private val macStrict = Regex(
        "(?<![0-9A-Za-z])(?<![0-9A-Za-z][:\\-.;])" +
            "[0-9A-Fa-f]{2}(?:[:\\-][0-9A-Fa-f]{2}){5}" +
            "(?![0-9A-Za-z])(?![:\\-.;][0-9A-Za-z])"
    )

    // Cisco style: aabb.ccdd.eeee
    private val macCisco = Regex(
        "(?<![0-9A-Za-z.])[0-9A-Fa-f]{4}\\.[0-9A-Fa-f]{4}\\.[0-9A-Fa-f]{4}" +
            "(?![0-9A-Za-z])(?!\\.[0-9A-Za-z])"
    )

    // Six pairs joined by ':', ';', '.' or '-', where OCR may have read O/l/I/|/S instead of a digit.
    private val macLoose = Regex(
        "(?<![0-9A-Za-z|])(?<![0-9A-Za-z|][:;.\\-])" +
            "[0-9A-Za-z|]{2}(?:[:;.\\-][0-9A-Za-z|]{2}){5}" +
            "(?![0-9A-Za-z|])(?![:;.\\-][0-9A-Za-z|])"
    )

    /*
     * MACs written right after a label such as "MAC:", "BSSID:" or "Associated with". They must start
     * at the beginning of the value. Here spaces and no separator at all are allowed as well.
     */
    // One to three separator characters between the pairs, so an OCR read of "50: D4: F7: ..."
    // (a space after each colon) or "50 : D4 : F7 : ..." (a space on both sides) is still the same
    // twelve hex digits. Only the grouping is loose: the value must still be exactly six pairs.
    private val valueGrouped = Regex("^[0-9A-Za-z|]{2}(?:[ :;.\\-]{1,3}[0-9A-Za-z|]{2}){5}")
    private val valueCisco = Regex("^[0-9A-Za-z|]{4}\\.[0-9A-Za-z|]{4}\\.[0-9A-Za-z|]{4}")
    private val valuePlain = Regex("^[0-9A-Za-z|]{12}")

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

    /** False for the all-zero and the broadcast address: they are never a real access point. */
    fun isRealMac(mac: String): Boolean =
        mac.isNotEmpty() && mac != ZERO_MAC && mac != BROADCAST_MAC

    /**
     * Text from a picture or the clipboard made safe to read: no BOM, no zero-width characters,
     * and every kind of non-breaking or special space turned into a normal space.
     */
    fun cleanText(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (c in raw) {
            when (c) {
                '\uFEFF', '\u200B', '\u200C', '\u200D', '\u2060' -> {}
                '\u00A0', '\u2007', '\u202F', '\u2009', '\u200A', '\u2008', '\u2002', '\u2003' -> sb.append(' ')
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    /** A value without the spaces, quotes (also curly ones), backticks and brackets around it. */
    private fun cleanValue(raw: String): String = raw
        .trim()
        .trim('"', '\'', '`', '\u201C', '\u201D', '\u2018', '\u2019', '[', ']', '(', ')', '<', '>', '{', '}')
        .trim()
        .trimEnd(',', ';', '|')
        .trim()

    private fun isHex(c: Char): Boolean = HEX.indexOf(c.uppercaseChar()) >= 0

    /**
     * Turns the characters of one MAC candidate into AA:BB:CC:DD:EE:FF. The separators are dropped.
     * Only O/o -> 0, l/I/| -> 1 and S/s -> 5 may be corrected (at most [MAX_MAC_FIXES] of them), and
     * only when [correct] is true. Every character must be hex afterwards and there must be exactly
     * 12 of them, so nothing is ever guessed or completed. Returns "" otherwise.
     */
    private fun macFromChars(raw: String, correct: Boolean): String {
        val sb = StringBuilder()
        var fixes = 0
        for (c in raw) {
            if (MAC_SEPARATORS.indexOf(c) >= 0) continue
            if (isHex(c)) {
                sb.append(c.uppercaseChar())
                continue
            }
            if (!correct) return ""
            val fixed = when (c) {
                'O', 'o' -> '0'
                'l', 'I', '|' -> '1'
                'S', 's' -> '5'
                else -> return ""
            }
            sb.append(fixed)
            fixes++
        }
        if (sb.length != 12 || fixes > MAX_MAC_FIXES) return ""
        val mac = sb.chunked(2).joinToString(":")
        return if (isRealMac(mac)) mac else ""
    }

    /** Finds every valid MAC address inside a text (unique, in order). */
    fun findAllMacs(text: String): List<String> {
        val result = LinkedHashSet<String>()
        for (m in macStrict.findAll(text)) {
            val mac = macFromChars(m.value, false)
            if (mac.isNotEmpty()) result.add(mac)
        }
        if (result.isEmpty()) {
            for (m in macCisco.findAll(text)) {
                val mac = macFromChars(m.value, false)
                if (mac.isNotEmpty()) result.add(mac)
            }
        }
        if (result.isEmpty()) {
            for (m in macLoose.findAll(text)) {
                val mac = macFromChars(m.value, true)
                if (mac.isNotEmpty()) result.add(mac)
            }
        }
        return result.toList()
    }

    /** True when the MAC found at the start of [v] stops there (no more groups or digits follow). */
    private fun endsCleanly(v: String, end: Int, usedSpace: Boolean): Boolean {
        if (end >= v.length) return true
        val c = v[end]
        if (c.isLetterOrDigit() || c == '|') return false
        if (c in ":;.-" && end + 1 < v.length && (v[end + 1].isLetterOrDigit() || v[end + 1] == '|')) return false
        if (usedSpace && c == ' ') {
            // A seventh group after a space means there are more than 12 hex digits. The group may
            // also be written after the space with its own separator ("... : 86 : 11").
            val rest = v.substring(end + 1).trimStart(' ', ':', ';', '.', '-')
            if (rest.length >= 2 && isHex(rest[0]) && isHex(rest[1]) &&
                (rest.length == 2 || !rest[2].isLetterOrDigit())
            ) return false
        }
        return true
    }

    /**
     * Reads the value written after a MAC label ("MAC:", "BSSID:", "Associated with"). The MAC must
     * be at the start of the value: AA:BB:CC:DD:EE:FF, aa-bb-cc-dd-ee-ff, AA BB CC DD EE FF,
     * AABBCCDDEEFF or aabb.ccdd.eeee. Returns "" when it is not exactly 12 hex digits.
     */
    fun parseMacValue(value: String): String {
        val v = cleanValue(value)
        if (v.isEmpty()) return ""
        for (rx in listOf(valueGrouped, valueCisco, valuePlain)) {
            val m = rx.find(v) ?: continue
            if (!endsCleanly(v, m.range.last + 1, m.value.contains(' '))) return ""
            return macFromChars(m.value, true)
        }
        // The value does not start with a MAC: use the first clean MAC written inside it.
        return findAllMacs(v).firstOrNull() ?: ""
    }

    /**
     * Reads the value written after a "WPS:" or "WPS PIN:" label. A PIN is valid ONLY when it is
     * exactly 8 digits: "09236837", "0923 6837" or "0923-6837" (quotes are ignored). Words such as
     * "Scanning", "Locked" or "Not found", and any other number of digits, give "".
     * OCR letters are corrected only in a value of exactly 8 characters where every character is a
     * digit or O/o, l/I/|, S/s, B, Z/z, and at least 4 of them are real digits.
     */
    fun parseWpsValue(value: String): String {
        val v = cleanValue(value)
        if (v.isEmpty()) return ""

        // Digits, optionally in groups separated by spaces or dashes.
        var end = 0
        while (end < v.length && (v[end] in '0'..'9' || v[end] == ' ' || v[end] == '-')) end++
        val core = v.substring(0, end).trimEnd(' ', '-')
        val digits = core.filter { it in '0'..'9' }
        if (digits.isNotEmpty() && (core.length >= v.length || !v[core.length].isLetterOrDigit())) {
            return if (digits.length == 8) digits else ""
        }

        // OCR mix-ups in a value that is otherwise 8 characters of mostly digits.
        if (v.length == 8) {
            val sb = StringBuilder()
            var real = 0
            for (c in v) {
                if (c in '0'..'9') {
                    sb.append(c)
                    real++
                } else {
                    val fixed = when (c) {
                        'O', 'o' -> '0'
                        'l', 'I', '|' -> '1'
                        'S', 's' -> '5'
                        'B' -> '8'
                        'Z', 'z' -> '2'
                        else -> return ""
                    }
                    sb.append(fixed)
                }
            }
            if (real >= 4) return sb.toString()
        }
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
 * This is only a text extractor: it copies whatever text follows each label, and a value is kept
 * only when it is valid (a real 12-digit MAC, an exact 8-digit PIN). It never connects to anything
 * and never talks to a network device.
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
         * "Associated with <MAC>" and the text that follows it. Pictures of terminals show the MAC
         * as D8:DA:C4:CF:57:22, d8-da-c4-cf-57-22 or D8 DA C4 CF 57 22.
         */
        private val associated = Regex(
            "associated\\s+with\\s*[:=]?\\s*([^\\r\\n]{0,60})",
            RegexOption.IGNORE_CASE
        )

        /**
         * A label and the punctuation that follows it, anywhere in a line, with extra or missing
         * spaces, "-" or "_" inside the name ("WPS PIN", "WPS-PIN", "WPSPIN"), in any letter case.
         * Terminal prefixes such as [+], [*] and [-] and any other text in front of the label are
         * simply ignored, and so is the layout of the program that printed it. OCR mix-ups (AP SS1D,
         * WPS P1N, WPA P5K) are recognised too.
         *
         * The separator is normally ':' or '=', but a photograph of a screen often turns that colon
         * into a full stop, a comma, a semicolon or a bullet ("AP SSID•", "WPS PIN.", "WPA PSK,").
         * All of those are read as the same label; the value behind it is still checked as strictly
         * as before.
         */
        private val labelHere = Regex(
            "\\b(AP[\\s_\\-]*SS[I1l|]D|WPA[\\s_\\-]*P[S5]K|WPS[\\s_\\-]*P[I1l|]N)\\s*[:=.,;|\u2022\u00B7]+\\s*",
            RegexOption.IGNORE_CASE
        )

        /**
         * The name a terminal prints as "(ESSID:" next to "Associated with". It is read as the SSID
         * too, because many scan screens never print "AP SSID:" at all. Only the scan labels above
         * make a text a scan note, so an ordinary note written "ESSID: Home" still goes to the
         * normal parser and keeps all of its records.
         */
        private val essidLabel = Regex(
            "\\b(ESS[I1l|]D)\\s*[:=.,;|\u2022\u00B7(]\\s*",
            RegexOption.IGNORE_CASE
        )

        /**
         * A shell prompt read as text ("(root@kali)-[~]", "roots kaliA/J", "rootkali"). A name that
         * merely contains "kali" ("Kali Linux") is left alone; only the prompt shape is refused.
         */
        private val promptJunk = Regex("(?i)(root|kali).{0,8}?(kali|[)\\]/@])")

        /** Exactly eight digits is a WPS PIN, never a network name. */
        private val pinShaped = Regex("^[0-9]{8}$")

        /** Terminal chatter that sits next to a label but is never a network name. */
        private val chatter = Regex(
            "^\\[?[*+\\-]?\\s*]?\\s*(sending|received|scanning|associating|associated|running|" +
                "trying|error|pixie|the first|pin saved|use previously|time taken|mode|seed|not found|" +
                "n/a|none|wps|wpa|pin|ssid|essid)\\b",
            RegexOption.IGNORE_CASE
        )

        /** The [+], [*], [-] style marker a terminal puts in front of a line. */
        private val terminalMarker = Regex("^(?:\\[[^\\]]{1,6}]\\s*|[>$#]\\s*)+")

        /**
         * The on-screen key row of a terminal app (ESC / TAB / CTRL / ALT / HOME / END / PGUP / PGDN),
         * which sits right under the output and is picked up as "the next line" of a bare label.
         * A name may hold one of those words ("Home Net"), so two of them are needed to refuse it.
         */
        private val keyBar = Regex("\\b(?:esc|tab|ctrl|alt|home|end|pgup|pgdn)\\b", RegexOption.IGNORE_CASE)

        private fun isKeyBar(v: String): Boolean = keyBar.findAll(v).count() >= 2

        /**
         * The access point address that oneshot / reaver / wpa_supplicant take as their argument:
         * "-b AC:15:A2:84:2E:40" or "--bssid AC:15:A2:84:2E:40". The command line stays on screen
         * for the whole run, so it is often the only place the address is still readable.
         */
        private val bssidArg = Regex(
            "(?:^|[\\s'\"])-{1,2}(?:b|bssid)\\s+([^\\r\\n]{0,60})",
            RegexOption.IGNORE_CASE
        )

        /** A MAC written after a "MAC", "MAC ADD", "MAC ADDRESS" or "BSSID" label, and what follows. */
        private val macLabel = Regex(
            "\\b(?:BSSID|MAC(?:[\\s_\\-]*ADD(?:RESS)?)?)\\s*[:=]\\s*([^\\r\\n]{0,60})",
            RegexOption.IGNORE_CASE
        )

        /** A PIN written anywhere on ONE line as exactly eight digits, like "Trying PIN '20560584'". */
        private val eightDigitPin = Regex(
            "\\b(?:WPS[ \\t]*)?PIN\\b[ \\t]*[:=]?[ \\t]*['\"`]?([0-9]{8})(?![0-9])",
            RegexOption.IGNORE_CASE
        )

        /** A name / password / WPS line of the ordinary note format ("SSID: ...", "PASS: ...", "WPS: ..."). */
        private val noteKeyLine = Regex(
            "^\\s*(?:ssid|essid|password|pass|psk|key|wps)\\s*[:=]",
            setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)
        )

        /** "Not found", "None" and "N/A" are never data. */
        private fun isNoValue(v: String): Boolean =
            v.equals(NOT_FOUND, ignoreCase = true) ||
                v.equals("none", ignoreCase = true) ||
                v.equals("n/a", ignoreCase = true)

        /** A PIN only counts when it really is eight digits (see Fields.parseWpsValue). */
        private fun wpsText(raw: String): String = Fields.parseWpsValue(clean(raw))

        /**
         * The password after "WPA PSK:", kept exactly as written. "Not found" is not a password,
         * and neither is the terminal chatter that ends up under a bare label ("[* Received WPS
         * Message M7", "(root@kali)-[~]"): a wrong password is worse than a missing one. A WPA
         * passphrase is 8 to 63 characters, so anything shorter or longer is not a value.
         *
         * A read of a log line or a hex dump that lands under the label is made mostly of
         * punctuation around single letters (".il.l(73)"), never of words: such a value is
         * refused too. A real password always has more text than punctuation around it.
         */
        private fun pskText(raw: String): String {
            val v = clean(raw)
            if (isNoValue(v) || chatter.containsMatchIn(v) || promptJunk.containsMatchIn(v)) return ""
            if (isKeyBar(v)) return ""
            // A number of digits the read split with spaces ("4321 5678", "01 81 7304027") is one
            // password written on one line; a phrase with spaces ("correct horse battery staple")
            // keeps them.
            val value =
                if (v.any { it == ' ' } && v.all { it == ' ' || it in '0'..'9' }) v.filter { it != ' ' } else v
            if (value.length < 8 || value.length > 63) return ""
            val text = value.count { it.isLetterOrDigit() }
            val punctuation = value.count { !it.isLetterOrDigit() && !it.isWhitespace() }
            if (text == 0) return ""
            if (punctuation >= 2 && punctuation * 2 >= text) return ""
            return value
        }

        /**
         * The network name after "AP SSID:" or "ESSID:", kept exactly as written. "Not found" is not
         * a name, and neither is the chatter a terminal prints on the line under a bare label
         * ("Sending EAPOL Start...", "(root@kali)-[~]") or a name longer than the 32 characters
         * a Wi-Fi name can have. Those give "" instead of a wrong name.
         */
        private fun ssidText(raw: String): String {
            val v = clean(raw)
            if (isNoValue(v) || chatter.containsMatchIn(v) || isKeyBar(v)) return ""
            if (v.length > 32) return ""
            if (v.none { it.isLetterOrDigit() }) return ""
            if (promptJunk.containsMatchIn(v) || pinShaped.matches(v)) return ""
            return v
        }

        /** "AP SSID", "ap-ssid", "AP SS1D", "WPA P5K" all become APSSID / WPAPSK. */
        private fun keyOf(token: String): String =
            token.uppercase().replace('|', 'I').replace(Regex("[^A-Z0-9]"), "")
                .replace('1', 'I').replace('L', 'I').replace('5', 'S')

        /** Drops the quotes ('09236837', "09236837"), the spaces and trailing punctuation. */
        private fun clean(raw: String): String = balance(
            raw
                .trim()
                .trim('"', '\'', '`', '\u201C', '\u201D', '\u2018', '\u2019')
                .trim()
                .trimEnd(',', ';', '|')
                .trim()
        )

        /**
         * A terminal writes the name inside brackets ("[+] Associated with (ESSID: Kamal" on one line,
         * " Kamal (Nedasa))" on the next), and the closing bracket is often left on its own at the end.
         * Closing brackets that have no opening partner are dropped, so "Kamal (Nedasa))" keeps its
         * real bracket while "Allah Meherban)" loses the leftover one. A balanced name is untouched.
         */
        private fun balance(raw: String): String {
            var v = raw
            while (v.isNotEmpty() && (v.last() == ')' || v.last() == ']')) {
                val closer = v.last()
                val opener = if (closer == ')') '(' else '['
                if (v.count { it == closer } <= v.count { it == opener }) break
                v = v.dropLast(1).trimEnd()
            }
            return v
        }

        /**
         * The MAC, with this priority: 1. the MAC after "Associated with", 2. a MAC after a MAC /
         * BSSID label, 3. any MAC written with separators somewhere in the text. The first valid
         * one at the highest priority wins; pieces of different lines are never combined.
         */
        private fun macOf(text: String): String {
            for (m in associated.findAll(text)) {
                val mac = Fields.parseMacValue(m.groupValues[1])
                if (mac.isNotEmpty()) return mac
            }
            for (m in macLabel.findAll(text)) {
                val mac = Fields.parseMacValue(m.groupValues[1])
                if (mac.isNotEmpty()) return mac
            }
            for (m in bssidArg.findAll(text)) {
                val mac = Fields.parseMacValue(m.groupValues[1])
                if (mac.isNotEmpty()) return mac
            }
            return Fields.findAllMacs(text).firstOrNull() ?: ""
        }

        /** The MAC after "Associated with" only (it also decides whether the text is a scan text). */
        private fun associatedMac(text: String): String {
            for (m in associated.findAll(text)) {
                val mac = Fields.parseMacValue(m.groupValues[1])
                if (mac.isNotEmpty()) return mac
            }
            return ""
        }

        /**
         * The value written on the next line, for terminal output that wraps a label and its value:
         * WPS PIN:  then 09236837 on the line below. It is used only when the next line is not empty
         * and holds no other label.
         */
        private fun valueBelow(lines: List<String>, index: Int): String {
            for (i in index + 1 until lines.size) {
                val next = lines[i].trim()
                if (next.isEmpty()) return ""
                if (labelHere.containsMatchIn(next) || essidLabel.containsMatchIn(next) ||
                    macLabel.containsMatchIn(next) || associated.containsMatchIn(next)
                ) return ""
                return clean(next.replace(terminalMarker, ""))
            }
            return ""
        }

        fun extract(rawText: String): LabelNote {
            val text = Fields.cleanText(rawText)

            // One of the scan labels must be there, so ordinary notes (SSID: / PASS: ...) are
            // still read by the normal parser and never turned into a four-line scan note.
            val found = labelHere.findAll(text).toList()
            val strong = associatedMac(text).isNotEmpty() ||
                found.any { keyOf(it.groupValues[1]) != "WPSPIN" } ||
                (essidLabel.containsMatchIn(text) && !noteKeyLine.containsMatchIn(text))
            if (!strong) {
                if (found.isEmpty()) return LabelNote()
                // Only "WPS PIN:" was found. When the text also has SSID / PASS / WPS lines, or the
                // label appears more than once, it is a normal note that uses the WPS PIN alias, so
                // the normal parser reads it (with all of its records).
                if (found.size > 1 || noteKeyLine.containsMatchIn(text)) return LabelNote()
            }

            val mac = macOf(text)
            var wps = ""
            var psk = ""
            // The explicit "AP SSID:" line is the name. The "(ESSID:" printed next to "Associated
            // with" is only a stand-in for the screens that never print "AP SSID:", so it is kept
            // apart and used only when no "AP SSID:" line gave a name - whatever order the two
            // labels came back in.
            var ssid = ""
            var essid = ""

            val lines = text.lines()
            for ((index, line) in lines.withIndex()) {
                val marks = (labelHere.findAll(line).toList() + essidLabel.findAll(line).toList())
                    .sortedBy { it.range.first }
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
                        "ESSID" -> if (essid.isEmpty()) essid = ssidText(value)
                    }
                }
            }
            if (ssid.isEmpty()) ssid = essid
            // A terminal often prints the PIN once more as "Trying PIN '20560584'...". It is used
            // only when no "WPS PIN:" label gave a valid PIN.
            if (wps.isEmpty()) eightDigitPin.find(text)?.let { wps = it.groupValues[1] }
            return LabelNote(mac = mac, wpsPin = wps, psk = psk, ssid = ssid)
        }
    }
}

/* ------------------------------------------------------------------ */
/* Putting one read back in reading order                              */
/* ------------------------------------------------------------------ */

/**
 * One read of a picture, put back in reading order from where every piece of text sits.
 *
 * The OCR engine groups text into blocks and lines of its own choosing, and on a dense terminal
 * screenshot that grouping is often wrong: the values under the labels can come back in another
 * order, and one row can arrive as two pieces ("AP SSID: 'Ca" and "rnival'" side by side). Reading
 * the engine's text in its own order therefore gives a cut or shifted value. Here the pieces are
 * placed by their position instead: same row when their boxes overlap vertically, left to right
 * inside the row, rows from top to bottom. Nothing is added and nothing is repaired - the fragments
 * are only reordered, and joined with a space when the gap between them is wide enough to be a real
 * space in the text.
 */
object ScanText {

    /** One piece of recognized text and the box it was found in (pixel coordinates). */
    data class Fragment(
        val text: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    ) {
        val height: Int get() = maxOf(1, bottom - top)
    }

    /**
     * A gap wider than this share of the row's height is a space in the text; anything narrower is
     * the middle of a word (or of a number), so the two pieces stay together. Monospace glyphs sit
     * flush against each other, while a real space is a visible gap of about a quarter of the height.
     */
    private const val SPACE_SHARE = 0.15

    /** The fragments as text: one line per row, top to bottom, each row left to right. */
    fun reflow(fragments: List<Fragment>): String {
        val pieces = fragments.filter { it.text.isNotBlank() }
            .sortedWith(compareBy({ it.top }, { it.left }))
        if (pieces.isEmpty()) return ""

        val rows = ArrayList<MutableList<Fragment>>()
        val tops = ArrayList<Int>()
        val bottoms = ArrayList<Int>()
        for (f in pieces) {
            var placed = false
            for (i in rows.indices) {
                val overlap = minOf(bottoms[i], f.bottom) - maxOf(tops[i], f.top)
                // The same row when the two boxes overlap by at least half of the shorter one.
                if (overlap * 2 >= minOf(bottoms[i] - tops[i], f.height)) {
                    rows[i].add(f)
                    tops[i] = minOf(tops[i], f.top)
                    bottoms[i] = maxOf(bottoms[i], f.bottom)
                    placed = true
                    break
                }
            }
            if (!placed) {
                rows.add(mutableListOf(f))
                tops.add(f.top)
                bottoms.add(f.bottom)
            }
        }

        val out = ArrayList<String>(rows.size)
        for (i in rows.indices.sortedBy { tops[it] }) {
            val height = maxOf(1, bottoms[i] - tops[i])
            val row = StringBuilder()
            var previousRight = Int.MIN_VALUE
            for (f in rows[i].sortedBy { it.left }) {
                val text = f.text.trim()
                if (text.isEmpty()) continue
                if (row.isNotEmpty() && f.left - previousRight > height * SPACE_SHARE) row.append(' ')
                row.append(text)
                previousRight = f.right
            }
            if (row.isNotEmpty()) out.add(row.toString())
        }
        return out.joinToString("\n")
    }
}

/* ------------------------------------------------------------------ */
/* A second look at the same picture                                   */
/* ------------------------------------------------------------------ */

/**
 * Small terminal text reads differently at another size, so one screenshot is read more than once
 * and the reads are added together: a value the first read missed is taken from the second one.
 * A value that was already read is never replaced, and only the four-line scan note is joined, so
 * ordinary notes, QR records and manual entries are left exactly as they are.
 */
object ScanMerge {

    /** True when this record is the four-line scan note and one of its four values is missing. */
    fun isIncomplete(r: WifiRecord): Boolean =
        NoteSync.hasLabelLines(r.notes) &&
            (r.ssid.isBlank() || r.pass.isBlank() || r.wps.isBlank() || r.mac.isBlank())

    /**
     * True when this scan note is worth reading a second time: a value is missing, or the name is
     * so short that the read almost certainly cut it ("Ca" for "Carnival"). Only the four-line scan
     * notes are ever looked at twice; ordinary notes, QR records and manual entries are read once.
     */
    fun needsAnotherLook(r: WifiRecord): Boolean = isIncomplete(r) || (
        NoteSync.hasLabelLines(r.notes) && r.ssid.length in 1..2)

    /**
     * The value for one field. A blank side is filled from the other one. When both reads have a
     * text, the longer one wins if the shorter one is exactly its beginning: one read cutting a
     * value short ("Ca" for "Carnival") is completed by the read that saw all of it. Two values
     * that are not the same text in that way are never combined or corrected: the first read keeps
     * its own value.
     */
    private fun pick(first: String, second: String): String {
        if (first.isBlank()) return second
        if (second.isBlank()) return first
        if (second.length > first.length && second.startsWith(first)) return second
        return first
    }

    /**
     * Two reads of one picture that holds several networks (a list of Wi-Fi blocks, one under the
     * other). A block is matched with the block of the second read that has the same MAC, or the
     * same network name when no MAC is there; when both reads hold the same number of blocks and
     * nothing matched, the blocks at the same place are matched. Only a blank value of a block is
     * filled from its partner, and a name one read cut short is completed by the longer one; a
     * value already read is never replaced. A block only the second read found is added at the
     * end. The order of the first read is kept.
     */
    fun mergeLists(first: List<WifiRecord>, second: List<WifiRecord>): List<WifiRecord> {
        if (first.isEmpty()) return second
        if (second.isEmpty()) return first
        val used = BooleanArray(second.size)
        val sameCount = first.size == second.size
        val out = ArrayList<WifiRecord>(first.size + second.size)
        for ((i, a) in first.withIndex()) {
            var j = -1
            val mac = Fields.normalizeMac(a.mac)
            if (mac.isNotEmpty()) {
                j = second.indices.firstOrNull {
                    !used[it] && Fields.normalizeMac(second[it].mac) == mac
                } ?: -1
            }
            if (j < 0 && a.ssid.isNotBlank()) {
                j = second.indices.firstOrNull {
                    !used[it] && second[it].ssid.isNotBlank() &&
                        second[it].ssid.trim().equals(a.ssid.trim(), ignoreCase = true)
                } ?: -1
            }
            if (j < 0 && sameCount && !used[i]) j = i
            if (j < 0) {
                out.add(a)
            } else {
                used[j] = true
                out.add(mergedBlock(a, second[j]))
            }
        }
        for (j in second.indices) if (!used[j]) out.add(second[j])
        return out
    }

    /** [first] with its blank values filled from [second]; a four-line scan note goes through [merge]. */
    private fun mergedBlock(first: WifiRecord, second: WifiRecord): WifiRecord {
        if (NoteSync.hasLabelLines(first.notes)) return merge(first, second) ?: first
        if (NoteSync.hasLabelLines(second.notes)) return first
        val ssid = pick(first.ssid, second.ssid)
        val pass = pick(first.pass, second.pass)
        val wps = first.wps.ifBlank { second.wps }
        val mac = first.mac.ifBlank { second.mac }
        if (ssid == first.ssid && pass == first.pass && wps == first.wps && mac == first.mac) return first
        return first.copy(ssid = ssid, pass = pass, wps = wps, mac = mac)
    }

    /**
     * [first] with every blank value filled from [second], its four note lines rewritten to match,
     * or null when nothing was gained (so the caller can keep the record it already has).
     */
    fun merge(first: WifiRecord, second: WifiRecord): WifiRecord? {
        if (!NoteSync.hasLabelLines(first.notes)) return null
        if (!NoteSync.hasLabelLines(second.notes)) return null
        val ssid = pick(first.ssid, second.ssid)
        val pass = pick(first.pass, second.pass)
        val wps = first.wps.ifBlank { second.wps }
        val mac = first.mac.ifBlank { second.mac }
        if (ssid == first.ssid && pass == first.pass && wps == first.wps && mac == first.mac) {
            return null
        }
        return first.copy(
            ssid = ssid,
            pass = pass,
            wps = wps,
            mac = mac,
            notes = NoteSync.apply(first.notes, ssid, pass, wps, mac)
        )
    }
}

/* ------------------------------------------------------------------ */
/* The one text format: reading and writing                            */
/* ------------------------------------------------------------------ */

object NoteParser {
    private enum class Kind { SSID, PASS, WPS, MAC }

    // "MAC ADD" is the app's own label in the four-line notes, so the note parser must read it
    // too: pasting only "MAC ADD: ..." (or a shortened four-line block) keeps its MAC.
    // The labels other apps and screenshots use are read as well: "Wifi Name:", "Wifi Mac --:",
    // "Wifi Wps--:", "Now pass:" (a space, a dash or two dashes often sits between the label and
    // its colon in a photographed screen, and the colon itself may come back as ";" or "=").
    private val keyLine = Regex(
        "^\\s*(?:(?:wifi|network|now|new)\\s+)?" +
            "(ssid|essid|name|password|pass|psk|key|wps[\\s_\\-]*pin|wps|pin|" +
            "mac(?:[\\s_\\-]*(?:addr(?:ess)?|add))?|bssid)" +
            "(?:\\s*[\\-\\u2013\\u2014_.\\u2022\\u00b7=]*\\s*[:;=]|\\s*[\\-\\u2013\\u2014]{2,})" +
            "\\s*(.*)$",
        RegexOption.IGNORE_CASE
    )

    private fun kindOf(key: String): Kind {
        return when {
            key == "ssid" || key == "essid" || key == "name" -> Kind.SSID
            key.startsWith("wps") || key == "pin" -> Kind.WPS
            key.startsWith("mac") || key == "bssid" -> Kind.MAC
            else -> Kind.PASS
        }
    }

    /**
     * Reads the note format (also used for OCR text).
     * A new record starts at a blank line, or when a key appears a second time, so a picture or a
     * paste that holds several Wi-Fi blocks (a Notes list under a title, for example) gives one
     * record for each block.
     * If the text has no labels at all but contains MAC addresses, each MAC becomes a record.
     */
    fun parse(input: String, source: String, timestamp: Long = System.currentTimeMillis()): List<WifiRecord> {
        // No BOM, zero-width characters or non-breaking spaces get in the way of reading.
        val text = Fields.cleanText(input)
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

    private val lineBreaks = Regex("[\\r\\n]+")

    /** The four fields, in the order of the four note lines. */
    private enum class Field(val key: String, val title: String) {
        MAC("MACADD", "MAC ADD"),
        WPS("WPSPIN", "WPS PIN"),
        PSK("WPAPSK", "WPA PSK"),
        SSID("APSSID", "AP SSID")
    }

    private fun keyOf(label: String): String =
        label.uppercase().replace(Regex("[^A-Z]"), "")

    /** A value written into a note line: one line only (line breaks become a space). */
    private fun oneLine(value: String): String = value.replace(lineBreaks, " ").trim()

    private fun valueOrNotFound(value: String): String =
        oneLine(value).ifEmpty { LabelNote.NOT_FOUND }

    private fun isNoValue(v: String): Boolean =
        v.isBlank() || v.equals(LabelNote.NOT_FOUND, ignoreCase = true) ||
            v.equals("none", ignoreCase = true) || v.equals("n/a", ignoreCase = true)

    /** True when the notes contain at least one of the four label lines. */
    fun hasLabelLines(notes: String): Boolean =
        notes.lines().any { labelLine.matchEntire(it.trim()) != null }

    /**
     * Returns the notes with the four label lines rewritten from the field values: exactly one line
     * of each, in the order MAC ADD, WPS PIN, WPA PSK, AP SSID, written as "MAC ADD: value" (a blank
     * field reads "Not found"). The block sits where the first label line was. Any other text is kept
     * as it was, in its place. Notes without any of the four labels (QR, manual, CSV, free text,
     * empty) are returned exactly unchanged: no block is ever created for them. Applying it twice
     * gives the same text as once.
     */
    fun apply(notes: String, ssid: String, pass: String, wps: String, mac: String): String {
        if (notes.isBlank()) return notes
        if (!hasLabelLines(notes)) return notes
        val wanted = mapOf(
            Field.MAC.key to valueOrNotFound(mac),
            Field.WPS.key to valueOrNotFound(wps),
            Field.PSK.key to valueOrNotFound(pass),
            Field.SSID.key to valueOrNotFound(ssid)
        )
        val block = Field.values().map { "${it.title}: ${wanted.getValue(it.key)}" }
        val out = ArrayList<String>()
        var placed = false
        for (line in notes.lines()) {
            if (labelLine.matchEntire(line.trim()) != null) {
                if (!placed) {
                    out.addAll(block)
                    placed = true
                }
            } else {
                out.add(line)
            }
        }
        // No trailing blank lines (and \r\n input becomes \n).
        return out.joinToString("\n").trimEnd()
    }

    /** What the first label line of this field says, or null when the notes have no such line. */
    private fun lineValue(notes: String, field: Field): String? {
        for (line in notes.lines()) {
            val m = labelLine.matchEntire(line.trim()) ?: continue
            if (keyOf(m.groupValues[1]) == field.key) return m.groupValues[2]
        }
        return null
    }

    /** The comparable form of a text from a note line: one line, and "Not found" and friends = "". */
    private fun comparable(raw: String): String {
        val v = oneLine(raw)
        return if (isNoValue(v)) "" else v
    }

    /**
     * A value typed into a note line, checked with the strict rules (never guessed): the normalized
     * value ("" for none), or null when it is not valid. A MAC needs 12 hex digits (and must not be
     * all-zero or all-FF); a WPS PIN needs exactly 8 digits (spaces and dashes are removed first);
     * a name or password is any other text.
     */
    private fun typedValue(field: Field, raw: String): String? {
        val v = oneLine(raw)
        if (isNoValue(v)) return ""
        return when (field) {
            Field.SSID, Field.PSK -> v
            Field.MAC -> Fields.normalizeMac(v).takeIf { Fields.isRealMac(it) }
            Field.WPS -> {
                val digits = v.filter { it != ' ' && it != '-' }
                if (digits.length == 8 && digits.all { it in '0'..'9' }) digits else null
            }
        }
    }

    private fun sameValue(field: Field, a: String, b: String): Boolean =
        if (field == Field.MAC) {
            Fields.normalizeMac(a).ifEmpty { a.trim() } == Fields.normalizeMac(b).ifEmpty { b.trim() }
        } else {
            a.trim() == b.trim()
        }

    /** The result of [reconcile]: the final fields, the synced notes, and which note lines were refused. */
    data class Reconciled(
        val ssid: String,
        val pass: String,
        val wps: String,
        val mac: String,
        val notes: String,
        val rejected: List<String>
    )

    /**
     * Decides, field by field, what is saved when the user presses Save on the Details page.
     *  - Field changed (also when the note line was changed too): the main field wins.
     *  - Field NOT changed but its label line in the Notes was edited: the typed value is read back
     *    into the field if it is valid; if it is not valid the old value stays, the line is restored
     *    and the field is listed in [Reconciled.rejected].
     *  - Nothing changed: nothing changes.
     * "Changed" is judged against the values the page had when it was opened: [saved*] are the saved
     * field values (blank for a new record) and [openNotes] the notes at that time, so an old note
     * that was already out of date is never read back by mistake. The notes are then synced with
     * [apply] using the final values, so notes and fields can never disagree.
     */
    fun reconcile(
        savedSsid: String, savedPass: String, savedWps: String, savedMac: String,
        openNotes: String,
        ssid: String, pass: String, wps: String, mac: String,
        notes: String
    ): Reconciled {
        val saved = mapOf(Field.SSID to savedSsid, Field.PSK to savedPass, Field.WPS to savedWps, Field.MAC to savedMac)
        val now = mapOf(Field.SSID to ssid, Field.PSK to pass, Field.WPS to wps, Field.MAC to mac)
        val result = HashMap<Field, String>()
        val rejected = ArrayList<String>()
        for (f in Field.values()) {
            val field = now.getValue(f)
            result[f] = field
            val fieldChanged = !sameValue(f, field, saved.getValue(f))
            if (fieldChanged) continue // the main field wins
            val typed = lineValue(notes, f) ?: continue
            val before = lineValue(openNotes, f)
            // A line that was not there before and says "Not found" is not a request to clear the field.
            val lineChanged = if (before == null) comparable(typed).isNotEmpty() else comparable(typed) != comparable(before)
            if (!lineChanged) continue
            val checked = typedValue(f, typed)
            if (checked == null) rejected.add(f.title) else result[f] = checked
        }
        val finalSsid = result.getValue(Field.SSID)
        val finalPass = result.getValue(Field.PSK)
        val finalWps = result.getValue(Field.WPS)
        val finalMac = result.getValue(Field.MAC)
        return Reconciled(
            ssid = finalSsid, pass = finalPass, wps = finalWps, mac = finalMac,
            notes = apply(notes, finalSsid, finalPass, finalWps, finalMac),
            rejected = rejected
        )
    }

    /** "Notes line for WPS PIN was not valid, kept the old value." (empty when nothing was refused). */
    fun rejectedMessage(rejected: List<String>): String = when (rejected.size) {
        0 -> ""
        1 -> "Notes line for ${rejected[0]} was not valid, kept the old value."
        else -> "Notes lines for ${rejected.joinToString(" and ")} were not valid, kept the old values."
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

    /** Short name of the security type, for the result card: WPA, WPA2, WPA3, WEP, Enhanced Open or Open. */
    fun typeLabel(): String {
        val s = security.trim().lowercase()
        return when {
            s == "nopass" || s == "open" -> "Open"
            s == "owe" -> "Enhanced Open"
            s == "wep" -> "WEP"
            s == "sae" || s == "wpa3" -> "WPA3"
            s == "wpa2" -> "WPA2"
            s == "wpa" -> "WPA"
            s.isEmpty() -> if (pass.isBlank()) "Open" else "WPA/WPA2"
            else -> security.trim().uppercase()
        }
    }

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
            // No name: not a Wi-Fi QR. T:nopass is an open network, so any P field is ignored.
            if (ssid.isBlank()) return null
            if (security.trim().equals("nopass", ignoreCase = true)) pass = ""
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
/* Connecting the phone to the network in a Wi-Fi QR code             */
/* ------------------------------------------------------------------ */

/**
 * What Android needs to add the network from a Wi-Fi QR code. The kind is one of
 * [WifiConnect.OPEN], [WifiConnect.OWE], [WifiConnect.WPA2] or [WifiConnect.WPA3]. Hidden means the
 * network does not broadcast its name.
 */
data class WifiConnectPlan(val ssid: String, val pass: String, val kind: String, val hidden: Boolean)

/** The result of [WifiConnect.plan]: a plan to use, or a message that says why there is none. */
data class WifiConnectDecision(val plan: WifiConnectPlan?, val message: String) {
    val ok: Boolean get() = plan != null
}

/**
 * Turns a parsed Wi-Fi QR code into the details the phone needs to connect. Nothing here connects
 * by itself: the UI hands the plan to Android's own "add network" dialog. A password is never
 * guessed: when the QR cannot be used, a message says why.
 */
object WifiConnect {
    const val OPEN = "open"
    const val OWE = "owe"
    const val WPA2 = "wpa2"
    const val WPA3 = "wpa3"

    private const val NO_NAME_MESSAGE = "No network name was found. Add it in Wi-Fi settings."
    private const val LONG_NAME_MESSAGE =
        "This network name is too long for Android. Add it in Wi-Fi settings."
    private const val WEP_MESSAGE =
        "This QR code uses WEP. Android cannot add a WEP network from an app. Use Wi-Fi settings."
    private const val ENTERPRISE_MESSAGE =
        "This QR code is for an enterprise network. Add it in Wi-Fi settings."
    private const val NO_PASS_MESSAGE =
        "This network has no password. Add it in Wi-Fi settings."
    private const val PASS_LENGTH_MESSAGE =
        "A Wi-Fi password needs 8 to 63 characters. Add the network in Wi-Fi settings."
    private const val RAW_KEY_MESSAGE =
        "This password is a raw 64-character key. Android cannot add it from an app. Use Wi-Fi settings."

    fun plan(qr: WifiQr): WifiConnectDecision {
        val ssid = qr.ssid
        if (ssid.isBlank()) return WifiConnectDecision(null, NO_NAME_MESSAGE)
        if (ssid.toByteArray(Charsets.UTF_8).size > 32) {
            return WifiConnectDecision(null, LONG_NAME_MESSAGE)
        }
        val security = qr.security.trim().lowercase()
        if (security == "nopass") {
            return WifiConnectDecision(WifiConnectPlan(ssid, "", OPEN, qr.hidden), "")
        }
        if (security == "owe") {
            return WifiConnectDecision(WifiConnectPlan(ssid, "", OWE, qr.hidden), "")
        }
        if (security == "wep") return WifiConnectDecision(null, WEP_MESSAGE)
        if (security.contains("eap")) return WifiConnectDecision(null, ENTERPRISE_MESSAGE)

        val pass = qr.pass
        // No T: field and no password: an open network. No T: field with a password: WPA/WPA2.
        if (pass.isEmpty()) {
            if (security.isEmpty()) {
                return WifiConnectDecision(WifiConnectPlan(ssid, "", OPEN, qr.hidden), "")
            }
            return WifiConnectDecision(null, NO_PASS_MESSAGE)
        }
        if (pass.length < 8) return WifiConnectDecision(null, PASS_LENGTH_MESSAGE)
        if (pass.length > 63) {
            val hex = pass.length == 64 && pass.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
            return WifiConnectDecision(null, if (hex) RAW_KEY_MESSAGE else PASS_LENGTH_MESSAGE)
        }
        val wpa3 = security == "sae" || security == "wpa3"
        val kind = if (wpa3) WPA3 else WPA2
        return WifiConnectDecision(WifiConnectPlan(ssid, pass, kind, qr.hidden), "")
    }
}

/** The lines the result card shows, copies and shares for one network. */
object WifiDetails {
    fun lines(ssid: String, type: String, pass: String, wps: String = "", mac: String = ""): List<String> {
        val out = ArrayList<String>()
        out.add("Network Name: " + if (ssid.isBlank()) "(not found)" else ssid)
        out.add("Type: $type")
        out.add("Password: " + if (pass.isBlank()) "(none)" else pass)
        if (wps.isNotBlank()) out.add("WPS PIN: $wps")
        if (mac.isNotBlank()) out.add("MAC: $mac")
        return out
    }

    fun text(ssid: String, type: String, pass: String, wps: String = "", mac: String = "") =
        lines(ssid, type, pass, wps, mac).joinToString("\n")
}

/* ------------------------------------------------------------------ */
/* One-click save: which vault records can go to the phone, and how    */
/* ------------------------------------------------------------------ */

/** A record Android cannot save from an app, with the reason shown under it. */
data class PhoneUnrecognized(val record: WifiRecord, val reason: String)

/**
 * The result of [PhoneSave.buckets]: records the app already saved on the phone, records that can
 * still be saved, and records that Android cannot save. [plans] holds one plan per unique network
 * name in [unsaved], in list order: these go to Android in one dialog.
 */
data class PhoneBuckets(
    val saved: List<WifiRecord>,
    val unsaved: List<WifiRecord>,
    val unrecognized: List<PhoneUnrecognized>,
    val plans: List<WifiConnectPlan>
)

/**
 * One-click save. Stored records hold a name and a password but no security type, so a record with
 * a password is a WPA/WPA2 network; a record without a name or without a password is never guessed
 * to be an open network: it is reported as unrecognized with the reason.
 */
object PhoneSave {
    const val NO_NAME_MESSAGE = "No network name is saved for this record."
    const val NO_PASSWORD_MESSAGE = "No password is saved for this network."

    /** The result codes Android sends back, one per network, for the add-network dialog. */
    const val RESULT_SUCCESS = 0
    const val RESULT_FAILED = 1
    const val RESULT_ALREADY_EXISTS = 2

    /**
     * The most networks one Android add-network dialog accepts. Android closes the dialog at once
     * and saves nothing when the list holds more than five, so a longer list goes in several
     * dialogs, one after the other.
     */
    const val MAX_PER_DIALOG = 5

    /** Android's addNetworkSuggestions status when every suggestion was stored. */
    const val SUGGEST_SUCCESS = 0

    /** Android 10's addNetworkSuggestions status when the same networks were already suggested. */
    const val SUGGEST_DUPLICATE = 3

    /** True when the addNetworkSuggestions status means every network is stored on the phone. */
    fun suggestionsSaved(status: Int): Boolean =
        status == SUGGEST_SUCCESS || status == SUGGEST_DUPLICATE

    /** Splits [plans] into lists of at most [MAX_PER_DIALOG], in the same order. */
    fun batches(plans: List<WifiConnectPlan>): List<List<WifiConnectPlan>> {
        if (plans.isEmpty()) return emptyList()
        val out = ArrayList<List<WifiConnectPlan>>()
        var i = 0
        while (i < plans.size) {
            out.add(plans.subList(i, minOf(i + MAX_PER_DIALOG, plans.size)).toList())
            i += MAX_PER_DIALOG
        }
        return out
    }

    /** What Android needs to save [record], or a message that says why it cannot be saved. */
    fun plan(record: WifiRecord): WifiConnectDecision {
        if (record.ssid.isBlank()) return WifiConnectDecision(null, NO_NAME_MESSAGE)
        if (record.pass.isBlank()) return WifiConnectDecision(null, NO_PASSWORD_MESSAGE)
        return WifiConnect.plan(WifiQr(record.ssid, record.pass, "WPA", false))
    }

    /**
     * Splits the vault into saved (name in [savedOnPhone]), unsaved (can be saved now) and
     * unrecognized (Android cannot save it). [PhoneBuckets.plans] has one plan per unique name in
     * [unsaved], so the same network is never sent to Android twice.
     */
    fun buckets(records: List<WifiRecord>, savedOnPhone: Set<String>): PhoneBuckets {
        val saved = ArrayList<WifiRecord>()
        val unsaved = ArrayList<WifiRecord>()
        val unrecognized = ArrayList<PhoneUnrecognized>()
        val plans = ArrayList<WifiConnectPlan>()
        val seen = HashSet<String>()
        for (r in records) {
            val decision = plan(r)
            val p = decision.plan
            if (p == null) {
                unrecognized.add(PhoneUnrecognized(r, decision.message))
            } else if (r.ssid in savedOnPhone) {
                saved.add(r)
            } else {
                unsaved.add(r)
                if (seen.add(r.ssid)) plans.add(p)
            }
        }
        return PhoneBuckets(saved, unsaved, unrecognized, plans)
    }

    /**
     * Which networks of one add-network dialog were saved on the phone. [codes] is the result list
     * Android returns, one code per network; null or empty when Android sent no list (the user
     * accepted the dialog, so every network counts as saved). A missing code counts as not saved.
     */
    fun savedFromCodes(codes: List<Int>?, count: Int): BooleanArray {
        if (codes == null || codes.isEmpty()) return BooleanArray(count) { true }
        return BooleanArray(count) { i ->
            val c = codes.getOrNull(i)
            c == RESULT_SUCCESS || c == RESULT_ALREADY_EXISTS
        }
    }
}

/* ------------------------------------------------------------------ */
/* App update: read the version of the latest build on GitHub          */
/* ------------------------------------------------------------------ */

/** The version of the app, or of a build on GitHub: a name like 2.1 and a build number. */
data class AppVersion(val versionName: String, val versionCode: Int)

/** A newer build found on GitHub, with the link to its APK file ("" when GitHub gave none). */
data class UpdateInfo(val versionName: String, val versionCode: Int, val apkUrl: String)

/**
 * Compares the version of the latest build on GitHub with the app on the phone. The build number
 * decides; when one side has no build number, the version names are compared part by part
 * ("2.10" is higher than "2.9").
 */
object AppUpdate {
    /** True when [remote] is a newer build than [current]. */
    fun isNewer(remote: AppVersion, current: AppVersion): Boolean {
        if (remote.versionCode > 0 && current.versionCode > 0) {
            return remote.versionCode > current.versionCode
        }
        return compareNames(remote.versionName, current.versionName) > 0
    }

    /** Compares two dotted version names part by part: "2.10" is higher than "2.9". */
    fun compareNames(a: String, b: String): Int {
        val pa = a.trim().split(".")
        val pb = b.trim().split(".")
        val n = maxOf(pa.size, pb.size)
        for (i in 0 until n) {
            val x = pa.getOrNull(i)?.toIntOrNull() ?: 0
            val y = pb.getOrNull(i)?.toIntOrNull() ?: 0
            if (x != y) return x.compareTo(y)
        }
        return 0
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
            // An invalid MAC or a PIN that is not exactly 8 digits becomes blank (never repaired).
            val wps = Fields.parseWpsValue(col(row, "wps"))
            val mac = Fields.parseMacValue(col(row, "mac"))
            if (ssid.isEmpty() && pass.isEmpty() && wps.isEmpty() && mac.isEmpty()) continue
            val source = col(row, "source").trim().ifEmpty { defaultSource }
            val ts = col(row, "timestamp").trim().toLongOrNull() ?: System.currentTimeMillis()
            val fav = col(row, "favorite").trim().equals("true", ignoreCase = true)
            out.add(
                WifiRecord(
                    ssid = ssid, pass = pass, wps = wps, mac = mac,
                    source = source, timestamp = ts,
                    // Notes that carry the four label lines are brought in line with the cleaned fields.
                    notes = NoteSync.apply(col(row, "notes").trim(), ssid, pass, wps, mac), favorite = fav
                )
            )
        }
        return out
    }
}

/* ------------------------------------------------------------------ */
/* Duplicate rule (strict) and merging                                 */
/* ------------------------------------------------------------------ */

/**
 * The date a screenshot carries in its file name, such as "Screenshot_2025-03-15-10-20-30.png"
 * or "Screenshot_20250315_102030.jpg". The screenshots of one import are read from the oldest to
 * the newest, so when several screenshots show the same Wi-Fi the newest one gives the password.
 */
object ScreenshotDate {
    private val stamp = Regex(
        "(20\\d{2})[-_.]?(\\d{2})[-_.]?(\\d{2})(?:[_ T-]+|\\s+at\\s+)(\\d{2})[-_.:]?(\\d{2})(?:[-_.:]?(\\d{2}))?"
    )

    /** The date in the file name in milliseconds, or 0 when the name has no date. */
    fun fromName(name: String): Long {
        val m = stamp.find(name) ?: return 0L
        val year = m.groupValues[1].toInt()
        val month = m.groupValues[2].toInt()
        val day = m.groupValues[3].toInt()
        val hour = m.groupValues[4].toInt()
        val minute = m.groupValues[5].toInt()
        val second = m.groupValues[6].toIntOrNull() ?: 0
        if (month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) {
            return 0L
        }
        val cal = GregorianCalendar(Locale.US)
        cal.isLenient = false
        cal.clear()
        cal.set(year, month - 1, day, hour, minute, second)
        return try {
            cal.timeInMillis
        } catch (e: Exception) {
            0L
        }
    }
}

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
        // 1. The same picture read twice produces exactly the same four-line note: keep one record.
        //    Only four-line scan notes count: two different networks that both carry a note such as
        //    "guest" must never be merged just because their free text is the same.
        val oldNotes = old.notes.trim()
        if (oldNotes.isNotEmpty() && oldNotes.equals(incoming.notes.trim(), ignoreCase = true) &&
            NoteSync.hasLabelLines(oldNotes)
        ) return true
        // 2./3. The MAC is the only identity. Both sides are compared as 12 hex digits, whatever the
        //    separator or letter case; a blank or invalid MAC is no MAC and never equals another.
        val oldMac = Fields.normalizeMac(old.mac)
        val newMac = Fields.normalizeMac(incoming.mac)
        if (oldMac.isEmpty() || newMac.isEmpty()) return false
        if (oldMac != newMac) return false
        // 4. Same MAC, a PIN on both sides: the same PIN is a duplicate, two different PINs are two
        //    different findings and stay separate records.
        val oldPin = pinOf(old.wps)
        val newPin = pinOf(incoming.wps)
        if (oldPin.isNotEmpty() && newPin.isNotEmpty()) return oldPin == newPin
        // 5. Same MAC and no PIN on either side: the very same record saved twice.
        if (oldPin.isEmpty() && newPin.isEmpty()) return true
        // 6. Same MAC with a PIN on one side only: fill it in instead of saving a second record.
        return fillMissingWps
    }

    /**
     * The WPS PIN as digits only. Blank, "Not found", "None" or any text that is not digits means
     * there is no PIN (""). Spaces and dashes between digits are allowed ("1234-5678").
     */
    private fun pinOf(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return ""
        for (c in t) {
            if (c !in '0'..'9' && c != ' ' && c != '-') return ""
        }
        return Fields.normalizeWps(t)
    }

    /** A value that really holds information: not blank and not the text "Not found". */
    private fun real(value: String): Boolean =
        value.isNotBlank() && !value.trim().equals(LabelNote.NOT_FOUND, ignoreCase = true)

    /**
     * True when both records carry a real network name and a real password, and both are the same.
     * The name is compared trimmed and ignoring letter case; the password is compared exactly
     * (case-sensitive, outer spaces trimmed). Blank or "Not found" never matches anything.
     */
    fun sameNameAndPassword(a: WifiRecord, b: WifiRecord): Boolean {
        if (!real(a.ssid) || !real(b.ssid)) return false
        if (!real(a.pass) || !real(b.pass)) return false
        return a.ssid.trim().equals(b.ssid.trim(), ignoreCase = true) &&
            a.pass.trim() == b.pass.trim()
    }

    /**
     * How much real information a record holds (name, password, PIN, MAC). Notes are not counted,
     * so a four-line note full of "Not found" never looks like more information.
     */
    private fun information(record: WifiRecord): Int {
        var score = 0
        if (real(record.ssid)) score++
        if (real(record.pass)) score++
        if (real(record.wps)) score++
        if (real(record.mac)) score++
        return score
    }

    /** Keeps the kept record's real value; only a blank (or "Not found") is filled from the other. */
    private fun fill(kept: String, other: String): String = if (real(kept)) kept else other

    /**
     * Merges two records of the same network: the fuller record is kept and the other one is gone.
     * On a tie the older (already saved) record is kept. The kept record keeps the saved id.
     * Blanks in the kept record are filled from the other one, so nothing that was found is lost,
     * and a real value is never overwritten. The four-line notes are rewritten from the final
     * field values, so they can never show a MAC or PIN that differs from the fields.
     */
    fun mergeKeepingMore(old: WifiRecord, incoming: WifiRecord): WifiRecord {
        val keepNew = information(incoming) > information(old)
        val base = if (keepNew) incoming.copy(id = old.id) else old
        val other = if (keepNew) old else incoming
        val ssid = fill(base.ssid, other.ssid)
        val pass = fill(base.pass, other.pass)
        val wps = fill(base.wps, other.wps)
        val mac = fill(base.mac, other.mac)
        // Notes without the four label lines are left as they were (NoteSync changes nothing then).
        val notes = NoteSync.apply(mergeNotes(base.notes, other.notes), ssid, pass, wps, mac)
        return base.copy(
            ssid = ssid,
            pass = pass,
            wps = wps,
            mac = mac,
            source = appendSource(old.source, incoming.source),
            timestamp = maxOf(old.timestamp, incoming.timestamp),
            notes = notes,
            favorite = old.favorite || incoming.favorite,
            // A record that has no picture takes the other one's, so the source is never lost.
            imageUri = fill(base.imageUri, other.imageUri),
            imageName = fill(base.imageName, other.imageName)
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

    /**
     * Merges a duplicate into the saved record. The saved record is kept (and keeps its id); only
     * its blanks are filled from the incoming one, and a saved value is never overwritten, not even
     * by a different one. The WPS PIN is filled when the saved record has none. The four-line notes
     * are rebuilt once from the final fields, so two blocks with different values never appear.
     */
    fun merge(old: WifiRecord, incoming: WifiRecord): WifiRecord {
        val ssid = fill(old.ssid, incoming.ssid)
        val pass = fill(old.pass, incoming.pass)
        val mac = if (Fields.normalizeMac(old.mac).isNotEmpty()) {
            old.mac
        } else {
            Fields.normalizeMac(incoming.mac).ifEmpty { old.mac }
        }
        val wps = if (pinOf(old.wps).isNotEmpty()) {
            old.wps
        } else {
            pinOf(incoming.wps).ifEmpty { old.wps }
        }
        // The notes show the MAC and PIN in the same clean form as the note format.
        val macShown = Fields.normalizeMac(mac).ifEmpty { mac }
        val wpsShown = pinOf(wps).ifEmpty { wps }
        // Free-text notes are appended only when the new text is not already inside; notes without
        // the four label lines are left exactly as typed (NoteSync changes nothing then).
        val notes = NoteSync.apply(mergeNotes(old.notes, incoming.notes), ssid, pass, wpsShown, macShown)
        return old.copy(
            ssid = ssid,
            pass = pass,
            wps = wps,
            mac = mac,
            source = appendSource(old.source, incoming.source),
            timestamp = maxOf(old.timestamp, incoming.timestamp),
            notes = notes,
            favorite = old.favorite || incoming.favorite,
            // The saved picture is kept; a record without one takes the new record's picture.
            imageUri = fill(old.imageUri, incoming.imageUri),
            imageName = fill(old.imageName, incoming.imageName)
        )
    }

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

    /**
     * True when [a] and [b] are the same Wi-Fi for a newer screenshot: the same real MAC
     * address, or (without two different real MACs) the same network name, trimmed and in any
     * letter case. Two different real MACs are two different access points.
     */
    fun sameWifi(a: WifiRecord, b: WifiRecord): Boolean {
        val aMac = Fields.normalizeMac(a.mac)
        val bMac = Fields.normalizeMac(b.mac)
        if (aMac.isNotEmpty() && bMac.isNotEmpty()) return aMac == bMac
        return real(a.ssid) && real(b.ssid) &&
            a.ssid.trim().equals(b.ssid.trim(), ignoreCase = true)
    }

    /**
     * A newer screenshot of a Wi-Fi that is already saved updates the saved record: the password,
     * WPS PIN, MAC, name and picture it shows replace the old ones, because a newer screenshot
     * carries the newest password. A blank ("Not found") value in the newer screenshot never
     * erases a value that is already there. The saved id, favorite flag and source list stay.
     */
    fun updateFromNewer(old: WifiRecord, incoming: WifiRecord): WifiRecord {
        val ssid = if (real(incoming.ssid)) incoming.ssid else old.ssid
        val pass = if (real(incoming.pass)) incoming.pass else old.pass
        val wps = if (real(incoming.wps)) incoming.wps else old.wps
        val mac = Fields.normalizeMac(incoming.mac).ifEmpty { old.mac }
        val macShown = Fields.normalizeMac(mac).ifEmpty { mac }
        val wpsShown = pinOf(wps).ifEmpty { wps }
        val notes = if (NoteSync.hasLabelLines(incoming.notes)) {
            NoteSync.apply(incoming.notes, ssid, pass, wpsShown, macShown)
        } else {
            NoteSync.apply(mergeNotes(old.notes, incoming.notes), ssid, pass, wpsShown, macShown)
        }
        return old.copy(
            ssid = ssid,
            pass = pass,
            wps = wps,
            mac = mac,
            source = appendSource(old.source, incoming.source),
            timestamp = maxOf(old.timestamp, incoming.timestamp),
            notes = notes,
            imageUri = incoming.imageUri.ifBlank { old.imageUri },
            imageName = incoming.imageName.ifBlank { old.imageName }
        )
    }

    /**
     * Adds records read from screenshots. A record whose Wi-Fi is already saved (same name or
     * same MAC, see [sameWifi]) updates that record with the newer screenshot's values. Every
     * other record goes through the normal duplicate rule.
     */
    fun importFromScreenshots(
        list: MutableList<WifiRecord>,
        incoming: List<WifiRecord>,
        fillMissingWps: Boolean,
        mergeByNameAndPassword: Boolean = false
    ): ImportResult {
        var added = 0
        var updated = 0
        for (r in incoming) {
            if (r.isEmpty) continue
            val i = list.indexOfFirst { sameWifi(it, r) }
            if (i >= 0) {
                list[i] = updateFromNewer(list[i], r)
                updated++
            } else if (addOrMerge(list, r, fillMissingWps, mergeByNameAndPassword)) {
                updated++
            } else {
                added++
            }
        }
        return ImportResult(added, updated, incoming.size)
    }
}

/* ------------------------------------------------------------------ */
/* Saved Wi-Fi order: A-Z or Time                                      */
/* ------------------------------------------------------------------ */

/**
 * The one rule for the order of the Saved Wi-Fi list. It only decides the order shown: it never
 * changes a record and returns a new list.
 *
 * A-Z compares the network name (SSID) trimmed and in lower case (never the phone language):
 *  - names that start with a digit or a symbol (emoji included) come first, in plain character
 *    order ("5G-Home" before "_guest");
 *  - names that start with a letter (any script) come after them, in plain character order, so
 *    "allah" and "Allah" sort together;
 *  - records with an empty or blank name always go LAST, also in Z-A;
 *  - the same name (ignoring case): newest first, then by id, so rows never jump around.
 * Time compares the timestamp, newest first; equal timestamps: name A-Z, then id.
 * [reversed] turns the order around: Z-A, or oldest first.
 */
object SavedSort {
    const val AZ = "az"
    const val TIME = "time"

    /** Any missing or unknown saved value means Time (newest first). */
    fun normalize(value: String?): String = if (value == AZ) AZ else TIME

    private fun nameKey(r: WifiRecord): String = r.ssid.trim().lowercase()

    /** 0 = starts with a digit or a symbol, 1 = starts with a letter. [key] is not empty. */
    private fun group(key: String): Int = if (Character.isLetter(key.codePointAt(0))) 1 else 0

    private fun compareKeys(a: String, b: String): Int {
        val ga = group(a)
        val gb = group(b)
        return if (ga != gb) ga.compareTo(gb) else a.compareTo(b)
    }

    /** Blank names last. [descending] reverses only the names that exist. */
    private fun byName(descending: Boolean) = Comparator<WifiRecord> { x, y ->
        val a = nameKey(x)
        val b = nameKey(y)
        when {
            a.isEmpty() && b.isEmpty() -> 0
            a.isEmpty() -> 1
            b.isEmpty() -> -1
            descending -> compareKeys(b, a)
            else -> compareKeys(a, b)
        }
    }

    private val newestFirst = Comparator<WifiRecord> { x, y -> y.timestamp.compareTo(x.timestamp) }
    private val oldestFirst = Comparator<WifiRecord> { x, y -> x.timestamp.compareTo(y.timestamp) }
    private val byId = Comparator<WifiRecord> { x, y -> x.id.compareTo(y.id) }

    fun comparator(mode: String?, reversed: Boolean = false): Comparator<WifiRecord> =
        if (normalize(mode) == AZ) {
            byName(reversed).then(newestFirst).then(byId)
        } else {
            (if (reversed) oldestFirst else newestFirst).then(byName(false)).then(byId)
        }

    /** A new, sorted list. The list that was passed in and its records are not changed. */
    fun sort(records: List<WifiRecord>, mode: String?, reversed: Boolean = false): List<WifiRecord> =
        records.sortedWith(comparator(mode, reversed))
}

/* ------------------------------------------------------------------ */
/* Saved Wi-Fi list: where to scroll when coming back from a record    */
/* ------------------------------------------------------------------ */

/**
 * The list index to scroll to when the user comes back to the Saved Wi-Fi list.
 * [ids] are the record ids of the list as it is shown now (ids are unique), [anchorId] is the id of
 * the first visible record when the user left, and [fallbackIndex] is the index it had then.
 * The record is looked up by id, so the place stays right when the list changed meanwhile (a record
 * was edited and moved, added, deleted or merged). If it is gone, the old index is used, kept
 * inside the list. An empty list gives 0. Never negative, never beyond the last item.
 */
fun resolveRestoreIndex(ids: List<String>, anchorId: String?, fallbackIndex: Int): Int {
    if (ids.isEmpty()) return 0
    if (anchorId != null) {
        val found = ids.indexOf(anchorId)
        if (found >= 0) return found
    }
    return fallbackIndex.coerceIn(0, ids.size - 1)
}

/* ------------------------------------------------------------------ */
/* Manual entry: the checks behind the Detail screen's Save button     */
/* ------------------------------------------------------------------ */

/** What happened when the Detail screen saved a record. */
enum class SaveResult {
    /** An existing record was edited in place. */
    EDITED,

    /** A new record was added. */
    NEW,

    /** A new record matched a saved one (duplicate rule), so its details went into that record. */
    MERGED
}

object ManualEntry {
    const val MSG_EMPTY = "Enter at least one field first."
    const val MSG_WPS = "WPS PIN must be exactly 8 digits."
    const val MSG_MAC = "The MAC must look like AA:BB:CC:DD:EE:FF."

    /** The cleaned values to save, or [error] with the message to show (and nothing is saved). */
    data class Checked(
        val ssid: String = "",
        val pass: String = "",
        val wps: String = "",
        val mac: String = "",
        val error: String? = null
    )

    /**
     * Checks what the user typed. Name and password are kept as typed (only the outer spaces go,
     * and a value of spaces only is blank). The MAC may use any separator and is stored as
     * AA:BB:CC:DD:EE:FF; the PIN may contain spaces or dashes and must then be exactly 8 digits.
     * [savedWps] is the PIN already stored on the record being edited: if the user did not change
     * it, it is kept even when it is an old value that would not pass today's rule.
     */
    fun check(
        ssid: String,
        pass: String,
        wps: String,
        mac: String,
        savedWps: String? = null
    ): Checked {
        val macOut = if (mac.isBlank()) {
            ""
        } else {
            val normalized = Fields.normalizeMac(mac)
            if (normalized.isEmpty() || !Fields.isRealMac(normalized)) return Checked(error = MSG_MAC)
            normalized
        }

        val wpsDigits = wps.filter { !it.isWhitespace() && it != '-' }
        val wpsOut = when {
            wpsDigits.isEmpty() -> ""
            savedWps != null && wps.trim() == savedWps.trim() -> savedWps.trim()
            wpsDigits.length == 8 && wpsDigits.all { it in '0'..'9' } -> wpsDigits
            else -> return Checked(error = MSG_WPS)
        }

        val name = ssid.trim()
        val password = pass.trim()
        if (name.isEmpty() && password.isEmpty() && wpsOut.isEmpty() && macOut.isEmpty()) {
            return Checked(error = MSG_EMPTY)
        }
        return Checked(name, password, wpsOut, macOut)
    }

    /** What the Details page should save, or [error] with the message to show instead. */
    data class Submission(
        val ssid: String = "",
        val pass: String = "",
        val wps: String = "",
        val mac: String = "",
        val notes: String = "",
        val rejected: List<String> = emptyList(),
        val error: String? = null
    )

    /**
     * The whole Save of the Details page, in one place: the typed fields are checked first (a MAC
     * or a PIN that is not valid is refused), then a valid value typed only in a four-line Notes
     * block is read back into its field (see [NoteSync.reconcile]) — also when every main field is
     * still empty, which is how a four-line block pasted into the Notes becomes a record. The Notes
     * are rewritten from the final fields last, so they can never disagree with them.
     * A page with nothing in the fields and nothing to read back is refused with [MSG_EMPTY].
     */
    fun submit(
        ssid: String,
        pass: String,
        wps: String,
        mac: String,
        notes: String,
        openNotes: String,
        savedSsid: String = "",
        savedPass: String = "",
        savedWps: String? = null,
        savedMac: String = ""
    ): Submission {
        val checked = check(ssid, pass, wps, mac, savedWps)
        val problem = checked.error
        // Only "nothing was typed at all" may still be rescued from the Notes. A bad MAC or PIN is
        // refused here, so an invalid value never reaches a record.
        if (problem != null && problem != MSG_EMPTY) return Submission(error = problem)
        val synced = NoteSync.reconcile(
            savedSsid = savedSsid, savedPass = savedPass,
            savedWps = savedWps ?: "", savedMac = savedMac,
            openNotes = openNotes,
            ssid = checked.ssid, pass = checked.pass, wps = checked.wps, mac = checked.mac,
            notes = notes
        )
        val final = check(synced.ssid, synced.pass, synced.wps, synced.mac, savedWps)
        val finalProblem = final.error
        if (finalProblem != null) return Submission(error = finalProblem)
        return Submission(
            ssid = final.ssid,
            pass = final.pass,
            wps = final.wps,
            mac = final.mac,
            notes = synced.notes,
            rejected = synced.rejected
        )
    }
}

/* ------------------------------------------------------------------ */
/* Messages shown after saving, so every input says the same, true thing */
/* ------------------------------------------------------------------ */

object Feedback {
    const val NO_INFO_IN_TEXT = "No Wi-Fi information found in this text."
    const val ALREADY_SAVED = "Already saved. Your details were added to the existing record."
    const val NOTHING_SAVED = "Nothing was saved: no valid Wi-Fi information."

    /** One record was saved: new, or it matched a saved one. */
    fun single(added: Int, updated: Int): String = when {
        added > 0 -> "Saved."
        updated > 0 -> ALREADY_SAVED
        else -> NOTHING_SAVED
    }

    /** Several records were saved (batch QR). */
    fun counts(added: Int, updated: Int): String =
        if (added + updated == 0) NOTHING_SAVED else "$added new, $updated updated"

    /** Pasted text or a file was imported. */
    fun importMessage(result: ImportResult): String =
        if (result.found == 0) NO_INFO_IN_TEXT
        else "Found ${result.found}: ${result.added} new, ${result.updated} updated."

    /** The Detail screen's Save button. */
    fun manual(result: SaveResult): String =
        if (result == SaveResult.MERGED) ALREADY_SAVED else "Saved."
}
