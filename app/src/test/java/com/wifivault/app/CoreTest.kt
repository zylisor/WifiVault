package com.wifivault.app

import com.wifivault.app.core.AppUpdate
import com.wifivault.app.core.AppVersion
import com.wifivault.app.core.Feedback
import com.wifivault.app.core.Fields
import com.wifivault.app.core.ImportResult
import com.wifivault.app.core.ManualEntry
import com.wifivault.app.core.NoteParser
import com.wifivault.app.core.NoteSync
import com.wifivault.app.core.PhoneSave
import com.wifivault.app.core.SaveResult
import com.wifivault.app.core.SavedSort
import com.wifivault.app.core.ScreenshotDate
import com.wifivault.app.core.Sources
import com.wifivault.app.core.VaultLogic
import com.wifivault.app.core.WifiConnect
import com.wifivault.app.core.WifiDetails
import com.wifivault.app.core.WifiConnectPlan
import com.wifivault.app.core.WifiQr
import com.wifivault.app.core.WifiRecord
import com.wifivault.app.core.resolveRestoreIndex
import com.wifivault.app.data.UpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {

    private fun rec(ssid: String = "", pass: String = "", wps: String = "", mac: String = "") =
        WifiRecord(ssid = ssid, pass = pass, wps = wps, mac = mac)

    private fun key(r: WifiRecord) = listOf(r.ssid, r.pass, r.wps, r.mac)

    // ---------- parser: the examples from section 5 ----------

    @Test
    fun parsesExampleOne() {
        val r = NoteParser.parse("SSID: ABC WiFi\nPASS: 12345678", "Note")
        assertEquals(1, r.size)
        assertEquals(listOf("ABC WiFi", "12345678", "", ""), key(r[0]))
    }

    @Test
    fun parsesExampleTwo() {
        val r = NoteParser.parse("SSID: XYZ\nPASS: xyz12345\nMAC: 11:22:33:44:55:66", "Note")
        assertEquals(1, r.size)
        assertEquals(listOf("XYZ", "xyz12345", "", "11:22:33:44:55:66"), key(r[0]))
    }

    @Test
    fun parsesExampleThree() {
        val r = NoteParser.parse(
            "SSID: Home\nPASS: home123\nWPS: 87654321\nMAC: AA:BB:CC:DD:EE:FF", "Note"
        )
        assertEquals(1, r.size)
        assertEquals(listOf("Home", "home123", "87654321", "AA:BB:CC:DD:EE:FF"), key(r[0]))
    }

    @Test
    fun parsesAllThreeSeparatedByBlankLines() {
        val text = "SSID: ABC WiFi\nPASS: 12345678\n\n" +
            "SSID: XYZ\nPASS: xyz12345\nMAC: 11:22:33:44:55:66\n\n" +
            "SSID: Home\nPASS: home123\nWPS: 87654321\nMAC: AA:BB:CC:DD:EE:FF"
        assertEquals(3, NoteParser.parse(text, "Note").size)
    }

    @Test
    fun acceptsOtherKeysAndCases() {
        val r = NoteParser.parse("essid = Cafe\npassword=abc12345\nwps: 1234 5678\nbssid: aa-bb-cc-dd-ee-ff", "OCR")
        assertEquals(1, r.size)
        assertEquals(listOf("Cafe", "abc12345", "12345678", "AA:BB:CC:DD:EE:FF"), key(r[0]))
    }

    @Test
    fun newRecordStartsWhenKeyRepeats() {
        val r = NoteParser.parse("SSID: A\nPASS: aaaaaaaa\nSSID: B\nPASS: bbbbbbbb", "OCR")
        assertEquals(2, r.size)
        assertEquals("B", r[1].ssid)
    }

    @Test
    fun keepsMacWhenThereAreNoLabels() {
        val r = NoteParser.parse("some text 11:22:33:44:55:66 more text", "OCR")
        assertEquals(1, r.size)
        assertEquals("11:22:33:44:55:66", r[0].mac)
    }

    @Test
    fun fixesOcrConfusionsOnlyInMacAndWps() {
        val r = NoteParser.parse("SSID: SOS\nWPS: 8765432O\nMAC: AA:BB:CC:DD:EE:FO", "OCR")
        assertEquals(1, r.size)
        assertEquals("SOS", r[0].ssid)
        assertEquals("87654320", r[0].wps)
        assertEquals("AA:BB:CC:DD:EE:F0", r[0].mac) // O became 0, giving a valid MAC
        val r2 = NoteParser.parse("MAC: AA:BB:CC:DD:EE:1O", "OCR")
        assertEquals("AA:BB:CC:DD:EE:10", r2[0].mac)
    }

    // ---------- duplicate rule: every row of the table ----------

    private val fill = true

    @Test
    fun macSameWpsSame_isDuplicate() {
        assertTrue(VaultLogic.isDuplicate(rec(wps = "11111111", mac = "AA:BB:CC:DD:EE:FF"),
            rec(wps = "11111111", mac = "AA:BB:CC:DD:EE:FF"), fill))
    }

    @Test
    fun macSameWpsDifferent_isNew() {
        assertFalse(VaultLogic.isDuplicate(rec(wps = "11111111", mac = "AA:BB:CC:DD:EE:FF"),
            rec(wps = "22222222", mac = "AA:BB:CC:DD:EE:FF"), fill))
    }

    @Test
    fun wpsSameMacDifferent_isNew() {
        assertFalse(VaultLogic.isDuplicate(rec(wps = "11111111", mac = "AA:BB:CC:DD:EE:FF"),
            rec(wps = "11111111", mac = "11:22:33:44:55:66"), fill))
    }

    @Test
    fun sameMacAndNoWpsOnEitherSide_isDuplicate() {
        assertTrue(VaultLogic.isDuplicate(rec(mac = "AA:BB:CC:DD:EE:FF"),
            rec(mac = "AA:BB:CC:DD:EE:FF"), fill))
    }

    @Test
    fun wpsPresentMacMissing_isNew() {
        assertFalse(VaultLogic.isDuplicate(rec(wps = "11111111"), rec(wps = "11111111"), fill))
    }

    @Test
    fun macAndWpsBothMissing_isNew() {
        assertFalse(VaultLogic.isDuplicate(rec(ssid = "A", pass = "x"), rec(ssid = "B", pass = "y"), fill))
    }

    @Test
    fun onlySsidSame_isNotDuplicate() {
        assertFalse(VaultLogic.isDuplicate(rec(ssid = "Home"), rec(ssid = "Home"), fill))
    }

    @Test
    fun ssidAndPassSame_isNotDuplicate() {
        assertFalse(VaultLogic.isDuplicate(rec(ssid = "Home", pass = "pw123456"),
            rec(ssid = "Home", pass = "pw123456"), fill))
    }

    @Test
    fun fillMissingWpsToggle() {
        val old = rec(mac = "AA:BB:CC:DD:EE:FF")
        val incoming = rec(wps = "87654321", mac = "AA:BB:CC:DD:EE:FF")
        assertTrue(VaultLogic.isDuplicate(old, incoming, true))
        assertFalse(VaultLogic.isDuplicate(old, incoming, false))
    }

    @Test
    fun updateKeepsOldValuesAndNeverBlanksFields() {
        val list = mutableListOf(
            rec(ssid = "Home", pass = "oldpass1", wps = "87654321", mac = "AA:BB:CC:DD:EE:FF")
                .copy(source = "OCR")
        )
        val updated = VaultLogic.addOrMerge(
            list,
            rec(ssid = "", pass = "newpass2", wps = "87654321", mac = "AA:BB:CC:DD:EE:FF")
                .copy(source = "QR"),
            true
        )
        assertTrue(updated)
        assertEquals(1, list.size)
        assertEquals("Home", list[0].ssid)
        assertEquals("oldpass1", list[0].pass) // Step 2: the saved value stays, it is not overwritten
        assertEquals("OCR, QR", list[0].source)
    }

    // ---------- QR parse and generate ----------

    @Test
    fun qrRoundTrip() {
        val text = WifiQr.build("My;Net:work", "pa\\ss,word;1")
        val parsed = WifiQr.parse(text)
        assertNotNull(parsed)
        assertEquals("My;Net:work", parsed!!.ssid)
        assertEquals("pa\\ss,word;1", parsed.pass)
    }

    @Test
    fun qrOpenNetworkAndHidden() {
        val open = WifiQr.parse("WIFI:T:nopass;S:Guest;;")
        assertEquals("Guest", open!!.ssid)
        assertEquals("", open.pass)
        val hidden = WifiQr.parse("WIFI:T:WPA;S:Secret;P:abc12345;H:true;;")
        assertTrue(hidden!!.hidden)
        assertNull(WifiQr.parse("https://example.com"))
    }

    // ---------- Copy All -> Paste Import round trip ----------

    @Test
    fun copyAllThenPasteReturnsSameRecords() {
        val original = listOf(
            rec(ssid = "ABC WiFi", pass = "12345678"),
            rec(ssid = "XYZ", pass = "xyz12345", mac = "11:22:33:44:55:66"),
            rec(ssid = "Home", pass = "home123", wps = "87654321", mac = "AA:BB:CC:DD:EE:FF"),
            rec(mac = "22:33:44:55:66:77")
        )
        val text = NoteParser.formatAll(original)
        val restored = ArrayList<WifiRecord>()
        VaultLogic.importInto(restored, VaultLogic.parseAny(text, "Note"), true)
        assertEquals(original.map { key(it) }, restored.map { key(it) })
    }

    @Test
    fun emptyFieldsAreLeftOut() {
        val text = NoteParser.format(rec(ssid = "ABC WiFi", pass = "12345678"))
        assertEquals("SSID: ABC WiFi\nPASS: 12345678", text)
    }

    // ---------- scan / router labels become one plain note ----------

    private val scanText = "Associated with D8:DA:C4:CF:57:22 (ESSID: TP-Link_5722)\n" +
        "WPS PIN: '09236837'\n" +
        "WPA PSK: '09236837'\n" +
        "AP SSID: 'TP-Link_5722'"

    @Test
    fun extractsTheFourLabelsIntoOneNote() {
        val r = NoteParser.parse(scanText, "OCR")
        assertEquals(1, r.size)
        assertEquals("D8:DA:C4:CF:57:22", r[0].mac)
        assertEquals("09236837", r[0].wps)
        assertEquals("09236837", r[0].pass)
        assertEquals("TP-Link_5722", r[0].ssid)
        assertEquals(
            "MAC ADD: D8:DA:C4:CF:57:22\n" +
                "WPS PIN: 09236837\n" +
                "WPA PSK: 09236837\n" +
                "AP SSID: TP-Link_5722",
            r[0].notes
        )
    }

    @Test
    fun missingLabelsReadNotFound() {
        val r = NoteParser.parse("Associated with AA:BB:CC:DD:EE:FF\nno other labels here", "OCR")
        assertEquals(1, r.size)
        assertEquals("AA:BB:CC:DD:EE:FF", r[0].mac)
        assertEquals(
            "MAC ADD: AA:BB:CC:DD:EE:FF\n" +
                "WPS PIN: Not found\n" +
                "WPA PSK: Not found\n" +
                "AP SSID: Not found",
            r[0].notes
        )
    }

    @Test
    fun ordinaryNotesAreNotTreatedAsScanText() {
        val r = NoteParser.parse("SSID: Home\nPASS: home123\nMAC: AA:BB:CC:DD:EE:FF", "Note")
        assertEquals(1, r.size)
        assertEquals("Home", r[0].ssid)
        assertEquals("", r[0].notes)
    }

    @Test
    fun labelNoteSurvivesCopyAllAndPasteBack() {
        val original = NoteParser.parse(scanText, "OCR")
        val restored = VaultLogic.parseAny(NoteParser.formatAll(original), "Note")
        assertEquals(original.map { key(it) }, restored.map { key(it) })
    }

    // ---------- terminal / command-line screenshots ----------

    private val terminalScreenshotOne =
        "root@kali:~# wash -i wlan0mon\n" +
            "[+] BSSID: D8:DA:C4:CF:57:21  channel: 6  RSSI: -47\n" +
            "[*] Associated with D8:DA:C4:CF:57:22 (ESSID: TP-Link_5722)\n" +
            "    WPS PIN: '09236837'\n" +
            "    wpa psk: \"09236837\"\n" +
            "    AP SSID: TP-Link_5722   \n" +
            "[-] 00000000  1a 2b 3c 4d 5e 6f 70 81 92 a3 b4 c5 d6 e7\n" +
            "00000010  f0 e1 d2 c3 b4 a5 96 87 78 69 5a 4b 3c 2d 1e 0f\n" +
            "root@kali:~#"

    private val terminalScreenshotTwo =
        "[*] Running reaver on wlan0mon\n" +
            "[+] Associated with aa:bb:cc:dd:ee:ff\n" +
            "[+] AP SSID :   'Home_Network'  \n" +
            "[!] WPS PIN: 12345670\n" +
            "[*] WPA PSK: correct horse battery staple"

    @Test
    fun terminalScreenshotWithPrefixesAndQuotes() {
        val r = NoteParser.parse(terminalScreenshotOne, "OCR")
        assertEquals(1, r.size)
        assertEquals("D8:DA:C4:CF:57:22", r[0].mac)
        assertEquals("09236837", r[0].wps)
        assertEquals("09236837", r[0].pass)
        assertEquals("TP-Link_5722", r[0].ssid)
        assertEquals(
            "MAC ADD: D8:DA:C4:CF:57:22\n" +
                "WPS PIN: 09236837\n" +
                "WPA PSK: 09236837\n" +
                "AP SSID: TP-Link_5722",
            r[0].notes
        )
    }

    @Test
    fun terminalScreenshotWithOnlySomeLabels() {
        val r = NoteParser.parse(terminalScreenshotTwo, "OCR")
        assertEquals(1, r.size)
        assertEquals("AA:BB:CC:DD:EE:FF", r[0].mac)
        assertEquals("12345670", r[0].wps)
        assertEquals("correct horse battery staple", r[0].pass)
        assertEquals("Home_Network", r[0].ssid)
    }

    @Test
    fun oneFieldAloneStillBecomesANote() {
        val r = NoteParser.parse("[*] AP SSID: 'Only_This'", "OCR")
        assertEquals(1, r.size)
        assertEquals("", r[0].mac)
        assertEquals("Only_This", r[0].ssid)
        assertEquals(
            "MAC ADD: Not found\nWPS PIN: Not found\nWPA PSK: Not found\nAP SSID: Only_This",
            r[0].notes
        )
    }

    @Test
    fun valueOnTheNextLineIsRead() {
        val r = NoteParser.parse("WPS PIN:\n09236837\nWPA PSK:\n'abcdef12'", "OCR")
        assertEquals(1, r.size)
        assertEquals("09236837", r[0].wps)
        assertEquals("abcdef12", r[0].pass)
    }

    @Test
    fun twoLabelsOnOneLineAreBothRead() {
        val r = NoteParser.parse("AP SSID: 'Home'  WPA PSK: 'abcdef12'", "OCR")
        assertEquals(1, r.size)
        assertEquals("Home", r[0].ssid)
        assertEquals("abcdef12", r[0].pass)
    }

    @Test
    fun hexDumpAloneSavesNothing() {
        val hex = "00000000  1a 2b 3c 4d 5e 6f 70 81 92 a3 b4 c5 d6 e7\n" +
            "00000010  f0 e1 d2 c3 b4 a5 96 87 78 69 5a 4b 3c 2d 1e 0f"
        assertTrue(NoteParser.parse(hex, "OCR").isEmpty())
    }

    @Test
    fun sameScreenshotTwiceDoesNotDuplicate() {
        val list = ArrayList<WifiRecord>()
        VaultLogic.importInto(list, NoteParser.parse(terminalScreenshotTwo, "OCR"), true)
        VaultLogic.importInto(list, NoteParser.parse(terminalScreenshotTwo, "OCR"), true)
        assertEquals(1, list.size)
    }

    // ---------- strict MAC / WPS detection ----------

    @Test
    fun scanningIsNeverSavedAsAWpsPin() {
        val r = NoteParser.parse("AP SSID: 'Home'\nWPS PIN: Scanning", "OCR")
        assertEquals(1, r.size)
        assertEquals("", r[0].wps)
        assertEquals(
            "MAC ADD: Not found\nWPS PIN: Not found\nWPA PSK: Not found\nAP SSID: Home",
            r[0].notes
        )
    }

    @Test
    fun onlyEightDigitWpsPinsAreAccepted() {
        assertEquals("12345670", NoteParser.parse("AP SSID: 'H'\nWPS PIN: 12345670", "OCR")[0].wps)
        assertEquals("", NoteParser.parse("AP SSID: 'H'\nWPS PIN: 1234567", "OCR")[0].wps)
        assertEquals("", NoteParser.parse("AP SSID: 'H'\nWPS PIN: 123456789", "OCR")[0].wps)
    }

    @Test
    fun pinPrintedOnATryingPinLineIsRead() {
        val r = NoteParser.parse(
            "AP SSID: 'Kamal (Nedasa)'\nWPS PIN: Scanning\n[*] Trying PIN '20560584'...", "OCR"
        )
        assertEquals("20560584", r[0].wps)
    }

    @Test
    fun macFoundAnywhereInAScanPicture() {
        val r = NoteParser.parse("AP SSID: 'Home'\nMAC: f0-a7-31-1c-b2-46\nWPS PIN: 12345670", "OCR")
        assertEquals("F0:A7:31:1C:B2:46", r[0].mac)
        assertEquals("12345670", r[0].wps)
    }

    @Test
    fun wpsAppDialogIsRead() {
        val text = "SUCCESSFUL CONNECTION\n(VULNERABLE NETWORK)\nSSID = ANWAR WIFI\n" +
            "MAC = F0:A7:31:1C:B2:46\nPIN = 82381301\nKEY = 135436789a"
        val r = NoteParser.parse(text, "OCR")
        assertEquals(1, r.size)
        assertEquals("ANWAR WIFI", r[0].ssid)
        assertEquals("F0:A7:31:1C:B2:46", r[0].mac)
        assertEquals("82381301", r[0].wps)
        assertEquals("135436789a", r[0].pass)
    }

    // ---------- Wi-Fi + Password merge: same name AND same password ----------

    private val noteWithoutMac =
        "MAC ADD: Not found\nWPS PIN: Not found\nWPA PSK: 135436789a\nAP SSID: Allah Meherban!"
    private val noteWithMac =
        "MAC ADD: F0:A7:31:1C:B2:46\nWPS PIN: Not found\nWPA PSK: 135436789a\nAP SSID: Allah Meherban!"

    @Test
    fun sameNameAndPasswordMergesIntoTheFullerRecord() {
        val list = ArrayList<WifiRecord>()
        VaultLogic.importInto(list, NoteParser.parse(noteWithoutMac, "OCR"), true, true)
        VaultLogic.importInto(list, NoteParser.parse(noteWithMac, "OCR"), true, true)
        assertEquals(1, list.size)
        assertEquals("Allah Meherban!", list[0].ssid)
        assertEquals("135436789a", list[0].pass)
        assertEquals("F0:A7:31:1C:B2:46", list[0].mac)
        assertEquals(noteWithMac, list[0].notes)
    }

    @Test
    fun sameNameAndPasswordDoesNotMergeWhenTheSettingIsOff() {
        val list = ArrayList<WifiRecord>()
        VaultLogic.importInto(list, NoteParser.parse(noteWithoutMac, "OCR"), true, false)
        VaultLogic.importInto(list, NoteParser.parse(noteWithMac, "OCR"), true, false)
        assertEquals(2, list.size)
    }

    @Test
    fun sameNameDifferentPasswordDoesNotMerge() {
        val list = ArrayList<WifiRecord>()
        VaultLogic.importInto(list, NoteParser.parse("AP SSID: 'Home'\nWPA PSK: 'aaaaaaaa'", "OCR"), true, true)
        VaultLogic.importInto(list, NoteParser.parse("AP SSID: 'Home'\nWPA PSK: 'bbbbbbbb'", "OCR"), true, true)
        assertEquals(2, list.size)
    }

    @Test
    fun samePasswordDifferentNameDoesNotMerge() {
        val list = ArrayList<WifiRecord>()
        VaultLogic.importInto(list, NoteParser.parse("AP SSID: 'One'\nWPA PSK: 'aaaaaaaa'", "OCR"), true, true)
        VaultLogic.importInto(list, NoteParser.parse("AP SSID: 'Two'\nWPA PSK: 'aaaaaaaa'", "OCR"), true, true)
        assertEquals(2, list.size)
    }

    @Test
    fun mergeSavedMergesTheExistingListAndKeepsTheFullerRecord() {
        val list = arrayListOf(
            WifiRecord(ssid = "Allah Meherban!", pass = "135436789a", notes = noteWithoutMac),
            WifiRecord(
                ssid = "Allah Meherban!", pass = "135436789a", notes = noteWithMac,
                mac = "F0:A7:31:1C:B2:46"
            )
        )
        assertEquals(1, VaultLogic.mergeSaved(list))
        assertEquals(1, list.size)
        assertEquals("F0:A7:31:1C:B2:46", list[0].mac)
        assertEquals(noteWithMac, list[0].notes)
    }

    // ---------- Notes follow the main fields ----------

    @Test
    fun editingThePasswordUpdatesTheNotesLine() {
        val notes = "MAC ADD: AA:BB:CC:DD:EE:FF\nWPS PIN: 12345670\nWPA PSK: oldpass1\nAP SSID: Home"
        val updated = NoteSync.apply(notes, "Home", "newpass2", "12345670", "AA:BB:CC:DD:EE:FF")
        assertTrue(updated.contains("WPA PSK: newpass2"))
        assertFalse(updated.contains("oldpass1"))
    }

    @Test
    fun editingAFieldFillsANotFoundLine() {
        val notes = "MAC ADD: Not found\nWPS PIN: Not found\nWPA PSK: pw\nAP SSID: Home"
        val updated = NoteSync.apply(notes, "Home", "pw", "87654321", "11:22:33:44:55:66")
        assertEquals(
            "MAC ADD: 11:22:33:44:55:66\nWPS PIN: 87654321\nWPA PSK: pw\nAP SSID: Home",
            updated
        )
    }

    @Test
    fun plainNotesAreLeftAlone() {
        val notes = "Bought this router in 2024. Password is on the sticker."
        assertEquals(notes, NoteSync.apply(notes, "Home", "pw", "", ""))
    }

    @Test
    fun sameNoteWithoutMacOrWpsIsNotSavedTwice() {
        val text = "AP SSID: 'Home'\nWPA PSK: 'abcdef12'"
        val list = ArrayList<WifiRecord>()
        VaultLogic.importInto(list, NoteParser.parse(text, "OCR"), true)
        VaultLogic.importInto(list, NoteParser.parse(text, "OCR"), true)
        assertEquals(1, list.size)
    }

    // ---------- Step 1: Wi-Fi + Password Merge (rules in detail) ----------

    private fun fourLine(mac: String, wps: String, psk: String, ssid: String) =
        "MAC ADD: ${mac.ifBlank { "Not found" }}\nWPS PIN: ${wps.ifBlank { "Not found" }}\n" +
            "WPA PSK: ${psk.ifBlank { "Not found" }}\nAP SSID: ${ssid.ifBlank { "Not found" }}"

    @Test
    fun mergeStep1_oneHasMac_notesShowThatMac() {
        val list = arrayListOf(
            WifiRecord(ssid = "Home", pass = "pw12345678", notes = fourLine("", "", "pw12345678", "Home"))
        )
        val incoming = WifiRecord(
            ssid = "Home", pass = "pw12345678", mac = "AA:BB:CC:DD:EE:FF",
            notes = fourLine("AA:BB:CC:DD:EE:FF", "", "pw12345678", "Home")
        )
        VaultLogic.importInto(list, listOf(incoming), true, true)
        assertEquals(1, list.size)
        assertEquals("AA:BB:CC:DD:EE:FF", list[0].mac)
        assertEquals(fourLine("AA:BB:CC:DD:EE:FF", "", "pw12345678", "Home"), list[0].notes)
    }

    @Test
    fun mergeStep1_blankOrNotFoundNeverMerges() {
        assertFalse(VaultLogic.sameNameAndPassword(rec(ssid = "", pass = "x"), rec(ssid = "", pass = "x")))
        assertFalse(VaultLogic.sameNameAndPassword(rec(ssid = "Home"), rec(ssid = "Home")))
        assertFalse(VaultLogic.sameNameAndPassword(rec(ssid = "  ", pass = "x"), rec(ssid = "  ", pass = "x")))
        assertFalse(VaultLogic.sameNameAndPassword(rec(ssid = "Not found", pass = "x"), rec(ssid = "Not found", pass = "x")))
        assertFalse(VaultLogic.sameNameAndPassword(rec(ssid = "Home", pass = "Not found"), rec(ssid = "Home", pass = "Not found")))
        val list = ArrayList<WifiRecord>()
        VaultLogic.importInto(list, listOf(rec(ssid = "Home")), true, true)
        VaultLogic.importInto(list, listOf(rec(ssid = "Home")), true, true)
        assertEquals(2, list.size)
    }

    @Test
    fun mergeStep1_tieKeepsOlderRecordAndFillsBlanks() {
        val old = WifiRecord(
            id = "saved", ssid = "Home", pass = "pw12345678", mac = "AA:BB:CC:DD:EE:FF",
            source = "QR", timestamp = 100L, favorite = false
        )
        val incoming = WifiRecord(
            id = "new", ssid = "HOME", pass = "pw12345678", wps = "12345670",
            source = "OCR", timestamp = 200L, favorite = true
        )
        val list = arrayListOf(old)
        VaultLogic.importInto(list, listOf(incoming), true, true)
        assertEquals(1, list.size)
        assertEquals("saved", list[0].id)
        assertEquals("Home", list[0].ssid)
        assertEquals("AA:BB:CC:DD:EE:FF", list[0].mac)
        assertEquals("12345670", list[0].wps)
        assertEquals("QR, OCR", list[0].source)
        assertEquals(200L, list[0].timestamp)
        assertTrue(list[0].favorite)
    }

    @Test
    fun mergeStep1_threeMatchingRecordsBecomeOne() {
        val list = arrayListOf(
            WifiRecord(ssid = "Home", pass = "pw12345678"),
            WifiRecord(ssid = "Home", pass = "pw12345678", mac = "AA:BB:CC:DD:EE:FF"),
            WifiRecord(ssid = "home", pass = "pw12345678", wps = "12345670")
        )
        assertEquals(2, VaultLogic.mergeSaved(list))
        assertEquals(1, list.size)
        assertEquals("AA:BB:CC:DD:EE:FF", list[0].mac)
        assertEquals("12345670", list[0].wps)
    }

    @Test
    fun mergeStep1_mergeSavedOnEmptyListIsSafe() {
        assertEquals(0, VaultLogic.mergeSaved(ArrayList()))
    }

    @Test
    fun mergeStep1_fullerRecordArrivingLaterKeepsTheSavedId() {
        val list = arrayListOf(WifiRecord(id = "saved-id", ssid = "Home", pass = "pw12345678"))
        val full = WifiRecord(
            ssid = "Home", pass = "pw12345678", wps = "12345670", mac = "AA:BB:CC:DD:EE:FF"
        )
        val updated = VaultLogic.addOrMerge(list, full, true, true)
        assertTrue(updated)
        assertEquals(1, list.size)
        assertEquals("saved-id", list[0].id)
        assertEquals("AA:BB:CC:DD:EE:FF", list[0].mac)
        assertEquals("12345670", list[0].wps)
    }

    @Test
    fun mergeStep1_ssidCaseIgnoredPasswordCaseMatters() {
        val a = ArrayList<WifiRecord>()
        VaultLogic.importInto(a, listOf(rec(ssid = "tp-link", pass = "Pass1234")), true, true)
        VaultLogic.importInto(a, listOf(rec(ssid = "TP-Link", pass = "Pass1234")), true, true)
        assertEquals(1, a.size)
        val b = ArrayList<WifiRecord>()
        VaultLogic.importInto(b, listOf(rec(ssid = "Home", pass = "Pass1234")), true, true)
        VaultLogic.importInto(b, listOf(rec(ssid = "Home", pass = "pass1234")), true, true)
        assertEquals(2, b.size)
    }

    @Test
    fun mergeStep1_notesOfTheThinnerKeptRecordNeverShowNotFoundNextToARealMac() {
        // The saved record has a "Not found" note; the fuller one has no note at all.
        val list = arrayListOf(
            WifiRecord(ssid = "Home", pass = "pw12345678", notes = fourLine("", "", "pw12345678", "Home"))
        )
        val full = WifiRecord(ssid = "Home", pass = "pw12345678", mac = "AA:BB:CC:DD:EE:FF")
        VaultLogic.importInto(list, listOf(full), true, true)
        assertEquals(1, list.size)
        assertEquals(fourLine("AA:BB:CC:DD:EE:FF", "", "pw12345678", "Home"), list[0].notes)
    }

    @Test
    fun mergeStep1_plainNotesAreLeftAsTheyWere() {
        val list = arrayListOf(WifiRecord(ssid = "Home", pass = "pw12345678", notes = "Bought in 2024"))
        VaultLogic.importInto(list, listOf(WifiRecord(ssid = "Home", pass = "pw12345678", mac = "AA:BB:CC:DD:EE:FF")), true, true)
        assertEquals(1, list.size)
        assertEquals("Bought in 2024", list[0].notes)
    }

    // ---------- bug fixes found in the review ----------

    @Test
    fun noteUsingWpsPinAliasKeepsAllRecords() {
        val text = "SSID: A\nPASS: aaaaaaaa\nWPS PIN: 12345670\n\nSSID: B\nPASS: bbbbbbbb\nWPS PIN: 87654321"
        val r = NoteParser.parse(text, "Note")
        assertEquals(2, r.size)
        assertEquals("A", r[0].ssid)
        assertEquals("12345670", r[0].wps)
        assertEquals("B", r[1].ssid)
        assertEquals("87654321", r[1].wps)
        assertEquals("", r[0].notes)
    }

    @Test
    fun singleNoteUsingWpsPinAliasKeepsItsNameAndPassword() {
        val r = NoteParser.parse("SSID: A\nPASS: aaaaaaaa\nWPS PIN: 12345670", "Note")
        assertEquals(1, r.size)
        assertEquals("A", r[0].ssid)
        assertEquals("aaaaaaaa", r[0].pass)
        assertEquals("", r[0].notes)
    }

    @Test
    fun macAndWpsPinLabelAloneStillBecomesAFourLineNote() {
        val r = NoteParser.parse("MAC: f0-a7-31-1c-b2-46\nWPS PIN: 12345670", "OCR")
        assertEquals(1, r.size)
        assertEquals(fourLine("F0:A7:31:1C:B2:46", "12345670", "", ""), r[0].notes)
    }

    @Test
    fun sameFreeTextNoteDoesNotMakeTwoNetworksDuplicates() {
        val list = ArrayList<WifiRecord>()
        VaultLogic.importInto(list, listOf(WifiRecord(ssid = "A", pass = "p1", notes = "guest")), true, false)
        VaultLogic.importInto(list, listOf(WifiRecord(ssid = "B", pass = "p2", notes = "guest")), true, false)
        assertEquals(2, list.size)
    }

    // ---------- Step 2: duplicate detection on MAC + WPS ----------

    private val macA = "AA:BB:CC:DD:EE:FF"
    private val macB = "11:22:33:44:55:66"

    /** Adds records one call at a time, with the Step 1 merge OFF so it cannot interfere. */
    private fun addAll(list: MutableList<WifiRecord>, vararg r: WifiRecord, fillWps: Boolean = true): List<Boolean> =
        r.map { VaultLogic.addOrMerge(list, it, fillWps, false) }

    @Test
    fun dup2_sameMacSamePin_oneRecord() {
        val list = ArrayList<WifiRecord>()
        addAll(list, rec(mac = macA, wps = "12345670"), rec(mac = macA, wps = "12345670"))
        assertEquals(1, list.size)
    }

    @Test
    fun dup2_sameMacDifferentPins_twoRecords() {
        val list = ArrayList<WifiRecord>()
        addAll(list, rec(mac = macA, wps = "12345670"), rec(mac = macA, wps = "87654321"))
        assertEquals(2, list.size)
    }

    @Test
    fun dup2_sameMacNoPinOnBothSides_oneRecord() {
        val list = ArrayList<WifiRecord>()
        addAll(list, rec(mac = macA), rec(mac = macA))
        assertEquals(1, list.size)
    }

    @Test
    fun dup2_pinOnOneSide_fillSettingOnFillsAndOffKeepsTwo() {
        val on = ArrayList<WifiRecord>()
        addAll(on, rec(mac = macA), rec(mac = macA, wps = "12345670"), fillWps = true)
        assertEquals(1, on.size)
        assertEquals("12345670", on[0].wps)
        val off = ArrayList<WifiRecord>()
        addAll(off, rec(mac = macA), rec(mac = macA, wps = "12345670"), fillWps = false)
        assertEquals(2, off.size)
    }

    @Test
    fun dup2_macInAnyFormatOrCaseIsTheSameMac() {
        val colon = rec(mac = "AA:BB:CC:DD:EE:FF")
        assertTrue(VaultLogic.isDuplicate(colon, rec(mac = "aa-bb-cc-dd-ee-ff"), true))
        assertTrue(VaultLogic.isDuplicate(colon, rec(mac = "aabbccddeeff"), true))
        assertTrue(VaultLogic.isDuplicate(rec(mac = "aa-bb-cc-dd-ee-ff"), colon, true))
        assertTrue(VaultLogic.isDuplicate(rec(mac = "aabbccddeeff"), rec(mac = "AA BB CC DD EE FF"), true))
        // an older saved record in another format is found too
        val list = arrayListOf(rec(mac = "aa-bb-cc-dd-ee-ff"))
        addAll(list, rec(mac = macA))
        assertEquals(1, list.size)
    }

    @Test
    fun dup2_sameSsidAndPasswordButDifferentMacs_notDuplicates() {
        val list = ArrayList<WifiRecord>()
        addAll(list, rec(ssid = "Home", pass = "pw12345678", mac = macA), rec(ssid = "Home", pass = "pw12345678", mac = macB))
        assertEquals(2, list.size)
    }

    @Test
    fun dup2_blankMacOnBothSides_notDuplicatesEvenWithSameEverythingElse() {
        val list = ArrayList<WifiRecord>()
        addAll(list, rec(ssid = "Home", pass = "pw12345678", wps = "12345670"), rec(ssid = "Home", pass = "pw12345678", wps = "12345670"))
        assertEquals(2, list.size)
        // an invalid MAC counts as no MAC
        assertFalse(VaultLogic.isDuplicate(rec(mac = "not-a-mac"), rec(mac = "not-a-mac"), true))
    }

    @Test
    fun dup2_samePinDifferentMacs_twoRecords() {
        val list = ArrayList<WifiRecord>()
        addAll(list, rec(mac = macA, wps = "12345670"), rec(mac = macB, wps = "12345670"))
        assertEquals(2, list.size)
    }

    @Test
    fun dup2_identicalFourLineNotesReadTwice_oneRecordAndCountedAsUpdated() {
        val list = ArrayList<WifiRecord>()
        val first = VaultLogic.importInto(list, NoteParser.parse(scanText, "OCR"), true, false)
        val second = VaultLogic.importInto(list, NoteParser.parse(scanText, "OCR"), true, false)
        assertEquals(1, list.size)
        assertEquals(1, first.added)
        assertEquals(0, second.added)
        assertEquals(1, second.updated)
    }

    @Test
    fun dup2_duplicateMergeLeavesExactlyOneFourLineBlockMatchingTheFields() {
        val list = arrayListOf(
            WifiRecord(ssid = "Home", pass = "pw12345678", mac = macA, notes = fourLine(macA, "", "pw12345678", "Home"))
        )
        val incoming = WifiRecord(
            ssid = "Home", pass = "pw12345678", mac = macA, wps = "12345670",
            notes = fourLine(macA, "12345670", "pw12345678", "Home")
        )
        assertTrue(VaultLogic.addOrMerge(list, incoming, true, false))
        assertEquals(1, list.size)
        assertEquals("12345670", list[0].wps)
        assertEquals(fourLine(macA, "12345670", "pw12345678", "Home"), list[0].notes)
        assertEquals(1, list[0].notes.lines().count { it.startsWith("MAC ADD") })
        assertEquals(1, list[0].notes.lines().count { it.startsWith("WPS PIN") })
    }

    @Test
    fun dup2_bulkLikeSequence_oneRecordPinFilledOneNewTwoUpdated() {
        val list = ArrayList<WifiRecord>()
        var added = 0
        var updated = 0
        for (r in listOf(rec(mac = macA), rec(mac = macA), rec(mac = macA, wps = "12345670"))) {
            if (VaultLogic.addOrMerge(list, r, true, false)) updated++ else added++
        }
        assertEquals(1, list.size)
        assertEquals("12345670", list[0].wps)
        assertEquals(1, added)
        assertEquals(2, updated)
    }

    @Test
    fun dup2_notFoundOrNonDigitWpsIsNoPin() {
        assertTrue(VaultLogic.isDuplicate(rec(mac = macA, wps = "Not found"), rec(mac = macA, wps = ""), false))
        assertTrue(VaultLogic.isDuplicate(rec(mac = macA, wps = "None"), rec(mac = macA, wps = "abc"), false))
        // "Not found" on the saved side is filled with a real PIN
        val list = arrayListOf(rec(mac = macA, wps = "Not found"))
        addAll(list, rec(mac = macA, wps = "12345670"))
        assertEquals(1, list.size)
        assertEquals("12345670", list[0].wps)
        // and a real PIN never equals a "Not found" PIN when the fill setting is OFF
        assertFalse(VaultLogic.isDuplicate(rec(mac = macA, wps = "Not found"), rec(mac = macA, wps = "12345670"), false))
    }

    @Test
    fun dup2_pinsCompareAsDigitsOnly() {
        assertTrue(VaultLogic.isDuplicate(rec(mac = macA, wps = "1234-5670"), rec(mac = macA, wps = "12345670"), false))
    }

    @Test
    fun dup2_savedValuesAreNeverOverwrittenOrBlanked() {
        val saved = WifiRecord(id = "keep", ssid = "Home", pass = "oldpass1", mac = macA, source = "OCR", timestamp = 100L)
        val list = arrayListOf(saved)
        val incoming = WifiRecord(ssid = "Other", pass = "newpass2", mac = macA, source = "QR", timestamp = 50L, favorite = true)
        assertTrue(VaultLogic.addOrMerge(list, incoming, true, false))
        assertEquals(1, list.size)
        assertEquals("keep", list[0].id)
        assertEquals("Home", list[0].ssid)
        assertEquals("oldpass1", list[0].pass)
        assertEquals("OCR, QR", list[0].source)
        assertEquals(100L, list[0].timestamp)
        assertTrue(list[0].favorite)
        // blank fields of the saved record are filled
        val thin = arrayListOf(WifiRecord(mac = macA))
        VaultLogic.addOrMerge(thin, WifiRecord(ssid = "Home", pass = "pw12345678", mac = macA), true, false)
        assertEquals("Home", thin[0].ssid)
        assertEquals("pw12345678", thin[0].pass)
    }

    @Test
    fun dup2_duplicatesInsideOneBatchCollapse() {
        val list = ArrayList<WifiRecord>()
        val text = "SSID: A\nMAC: aa-bb-cc-dd-ee-ff\n\nSSID: A\nMAC: AA:BB:CC:DD:EE:FF\nWPS: 12345670\n\nSSID: B\nMAC: $macB"
        val result = VaultLogic.importInto(list, VaultLogic.parseAny(text, "Note"), true, false)
        assertEquals(2, list.size)
        assertEquals(2, result.added)
        assertEquals(1, result.updated)
        assertEquals("12345670", list.first { it.ssid == "A" }.wps)
    }

    @Test
    fun dup2_freeTextNotesAppendedOnlyWhenNew() {
        val list = arrayListOf(WifiRecord(mac = macA, notes = "Bought in 2024"))
        VaultLogic.addOrMerge(list, WifiRecord(mac = macA, notes = "Bought in 2024"), true, false)
        VaultLogic.addOrMerge(list, WifiRecord(mac = macA, notes = "Office router"), true, false)
        assertEquals("Bought in 2024\nOffice router", list[0].notes)
    }

    // ---------- Step 3: strict parser (valid MAC, exact 8-digit PIN, flexible labels) ----------

    private fun scan(text: String) = NoteParser.parse(text, "OCR")

    /** The PIN of the one record that "AP SSID: H" plus this PIN line gives. */
    private fun pinOf(wpsLine: String): String {
        val r = scan("AP SSID: 'H'\n$wpsLine")
        assertEquals(1, r.size)
        return r[0].wps
    }

    private fun macOfScan(macLine: String): String {
        val r = scan("AP SSID: 'H'\n$macLine")
        assertEquals(1, r.size)
        return r[0].mac
    }

    @Test
    fun step3_wps_statusWordsAreNeverAPin() {
        assertEquals("", pinOf("WPS PIN: Scanning"))
        assertEquals("", pinOf("WPS PIN: Trying PIN"))
        assertEquals("", pinOf("WPS PIN: Locked"))
        assertEquals("", pinOf("WPS PIN: Not found"))
        assertEquals("", pinOf("WPS PIN: N/A"))
        assertEquals("", pinOf("WPS PIN: -"))
        val r = scan("AP SSID: 'H'\nWPS PIN: Scanning")
        assertTrue(r[0].notes.contains("WPS PIN: Not found"))
        for (word in listOf("Scanning", "Trying PIN", "Not found", "None", "N/A", "Locked", "Unknown", "-", "")) {
            assertEquals(word, "", Fields.parseWpsValue(word))
        }
    }

    @Test
    fun step3_wps_validPinInEveryWrittenForm() {
        for (v in listOf("09236837", "'09236837'", "\"09236837\"", "0923 6837", "0923-6837", "`09236837`")) {
            assertEquals(v, "09236837", pinOf("WPS PIN: $v"))
        }
    }

    @Test
    fun step3_wps_onlyExactlyEightDigitsInBothPaths() {
        for (digits in listOf("1234", "1234567", "123456789", "1234567890123")) {
            assertEquals(digits, "", pinOf("WPS PIN: $digits"))
            val normal = NoteParser.parse("SSID: H\nWPS: $digits", "Note")
            assertEquals(1, normal.size)
            assertEquals(digits, "", normal[0].wps)
        }
        assertEquals("12345670", NoteParser.parse("SSID: H\nWPS: 12345670", "Note")[0].wps)
        assertEquals("", NoteParser.parse("SSID: H\nWPS: Scanning", "Note")[0].wps)
    }

    @Test
    fun step3_wps_labelSpellingsAndSpacing() {
        for (line in listOf(
            "WPS pin : 12345670", "wps  PIN=12345670", "WPS-PIN: 12345670", "WPS_PIN: 12345670",
            "WPSPIN: 12345670", "WPS Pin: 12345670", "[+] WPS PIN: 12345670", "WPS\u00A0PIN: 12345670"
        )) {
            val r = scan(line)
            assertEquals(line, 1, r.size)
            assertEquals(line, "12345670", r[0].wps)
        }
    }

    @Test
    fun step3_wps_ocrLookalikesOnlyInEightMostlyDigitValues() {
        assertEquals("12345670", pinOf("WPS PIN: 1234567O"))
        assertEquals("12345670", pinOf("WPS PIN: l2345670"))
        assertEquals("", pinOf("WPS PIN: OOOOOOOO"))
        assertEquals("", pinOf("WPS PIN: SSSSSSSS"))
        assertEquals("", pinOf("WPS PIN: 1234567OO"))
        assertEquals("", pinOf("WPS PIN: Scanning"))
    }

    @Test
    fun step3_wps_valueOnTheNextLineOnlyWhenSafe() {
        assertEquals("09236837", scan("AP SSID: H\nWPS PIN:\n09236837")[0].wps)
        val r = scan("WPS PIN:\nWPA PSK: abc12345")
        assertEquals(1, r.size)
        assertEquals("", r[0].wps)
        assertEquals("abc12345", r[0].pass)
        // an empty line in between: nothing is taken
        assertEquals("", scan("AP SSID: H\nWPS PIN:\n\n09236837")[0].wps)
    }

    @Test
    fun step3_wps_tryingPinLineOnlyWhenTheLabelGaveNoValidPin() {
        assertEquals("20560584", pinOf("WPS PIN: 1234567\n[*] Trying PIN '20560584'..."))
        assertEquals("11111111", pinOf("WPS PIN: 11111111\n[*] Trying PIN '22222222'..."))
    }

    @Test
    fun step3_mac_everyWrittenFormIsReadAndStoredWithColons() {
        val want = "D8:DA:C4:CF:57:22"
        assertEquals(want, scan("Associated with D8:DA:C4:CF:57:22")[0].mac)
        assertEquals(want, scan("Associated with d8-da-c4-cf-57-22")[0].mac)
        assertEquals(want, scan("Associated with D8 DA C4 CF 57 22")[0].mac)
        assertEquals(want, scan("Associated with D8DAC4CF5722")[0].mac)
        assertEquals(want, macOfScan("MAC: D8DAC4CF5722"))
        assertEquals(want, macOfScan("MAC ADD: d8da.c4cf.5722"))
        assertEquals(want, macOfScan("MAC ADDRESS: D8.DA.C4.CF.57.22"))
        assertEquals(want, macOfScan("BSSID: d8:da:c4:cf:57:22"))
        assertEquals(want, macOfScan("MAC: 'D8:DA:C4:CF:57:22'"))
    }

    @Test
    fun step3_mac_invalidShapesStayNotFound() {
        for (bad in listOf(
            "D8DAC4CF572", "D8DAC4CF57221", "ZZ:DA:C4:CF:57:22", "D8:DA:C4:CF:57",
            "D8:DA:C4:CF:57:22:33", "D8:DA:C4:CF:57:2", "D8:DA:C4:CF:57:222", "D8 DA C4 CF 57 22 33"
        )) {
            val r = scan("AP SSID: 'H'\nMAC: $bad")
            assertEquals(bad, 1, r.size)
            assertEquals(bad, "", r[0].mac)
            assertTrue(bad, r[0].notes.contains("MAC ADD: Not found"))
        }
    }

    @Test
    fun step3_mac_zeroAndBroadcastAreNotRealMacs() {
        assertEquals("", macOfScan("MAC: 00:00:00:00:00:00"))
        assertEquals("", macOfScan("MAC: FF:FF:FF:FF:FF:FF"))
        assertEquals("", macOfScan("MAC: ff-ff-ff-ff-ff-ff"))
        assertTrue(scan("Associated with 00:00:00:00:00:00").isEmpty())
        assertTrue(NoteParser.parse("MAC: 00:00:00:00:00:00", "Note").isEmpty())
    }

    @Test
    fun step3_mac_datesTimesIpsVersionsAndNumbersAreNeverAMac() {
        for (text in listOf("2026-11-24", "10:30:45", "192.168.100.200", "v1.2.3.4", "123456789012345", "00000000  1a 2b 3c 4d 5e 6f 70 81")) {
            assertTrue(text, scan(text).isEmpty())
            assertEquals(text, "", macOfScan("Built $text ok"))
        }
        // wrong group counts and sizes
        assertTrue(scan("00:11:22:33:44:55:66:77:88:99").isEmpty())
        assertTrue(scan("WIFI-12-34-56-78-90-AB").isEmpty())
        assertTrue(scan("SO:SO:SO:SO:SO:SO").isEmpty())
    }

    @Test
    fun step3_mac_priorityAssociatedThenLabelThenAnyMac() {
        val a = scan("BSSID: 11:22:33:44:55:66\nAssociated with D8:DA:C4:CF:57:22\nMAC: AA:BB:CC:DD:EE:01")
        assertEquals("D8:DA:C4:CF:57:22", a[0].mac)
        val b = scan("seen 11:22:33:44:55:66 here\nMAC: AA:BB:CC:DD:EE:01\nAP SSID: H")
        assertEquals("AA:BB:CC:DD:EE:01", b[0].mac)
        val c = scan("seen 11:22:33:44:55:66 here\nAP SSID: H")
        assertEquals("11:22:33:44:55:66", c[0].mac)
    }

    @Test
    fun step3_labels_terminalPrefixesAndTwoLabelsOnOneLine() {
        val r = scan("[+] WPS PIN: '09236837'\n[*] AP SSID: 'TP-Link_5722'\n[+] WPA PSK: 'abc12345'")
        assertEquals(1, r.size)
        assertEquals("09236837", r[0].wps)
        assertEquals("TP-Link_5722", r[0].ssid)
        assertEquals("abc12345", r[0].pass)
        val two = scan("WPS PIN: 09236837 WPA PSK: abc12345")
        assertEquals("09236837", two[0].wps)
        assertEquals("abc12345", two[0].pass)
        val other = scan("[!] AP-SSID: Home\n> WPA-PSK: pw123456\n\$ WPSPIN: 12345670\n# WPA PSK2: x")
        assertEquals("Home", other[0].ssid)
        assertEquals("pw123456", other[0].pass)
        assertEquals("12345670", other[0].wps)
    }

    @Test
    fun step3_labels_oneLabelAloneIsStillAFourLineNote() {
        val r = scan("AP SSID: 'Only_This'")
        assertEquals(1, r.size)
        assertEquals(fourLine("", "", "", "Only_This"), r[0].notes)
    }

    @Test
    fun step3_labels_ocrMixUpsInsideLabelNames() {
        val r = scan("AP SS1D: Home\nWPS P1N: 12345670\nWPA P5K: abc12345")
        assertEquals("Home", r[0].ssid)
        assertEquals("12345670", r[0].wps)
        assertEquals("abc12345", r[0].pass)
        val l = scan("AP SSlD: Home2\nWPS PlN: 87654321")
        assertEquals("Home2", l[0].ssid)
        assertEquals("87654321", l[0].wps)
    }

    @Test
    fun step3_labels_windowsLineEndingsBomAndSpecialSpaces() {
        val text = "\uFEFFAP SSID: 'Home'\r\nWPS PIN: 12345670\r\nWPA PSK: abc12345\r\nAssociated with D8:DA:C4:CF:57:22\r\n"
        val r = scan(text)
        assertEquals(1, r.size)
        assertEquals("Home", r[0].ssid)
        assertEquals("12345670", r[0].wps)
        assertEquals("abc12345", r[0].pass)
        assertEquals("D8:DA:C4:CF:57:22", r[0].mac)
        assertEquals(fourLine("D8:DA:C4:CF:57:22", "12345670", "abc12345", "Home"), r[0].notes)
        val nb = scan("AP\u00A0SSID:\u00A0Home\nWPA\u00A0PSK:\u00A0pw123456")
        assertEquals("Home", nb[0].ssid)
        assertEquals("pw123456", nb[0].pass)
    }

    @Test
    fun step3_normalNote_usesTheSameStrictChecks() {
        val r = NoteParser.parse("SSID: Home\nPASS: x\nWPS: 12345\nMAC: AA:BB:CC:DD:EE:FF", "Note")
        assertEquals(1, r.size)
        assertEquals("Home", r[0].ssid)
        assertEquals("x", r[0].pass)
        assertEquals("", r[0].wps)
        assertEquals("AA:BB:CC:DD:EE:FF", r[0].mac)
        assertEquals("", r[0].notes)
        // invalid MACs in a normal note stay empty
        assertEquals("", NoteParser.parse("SSID: Home\nMAC: AA:BB:CC:DD:EE", "Note")[0].mac)
        assertEquals("", NoteParser.parse("SSID: Home\nMAC: 00:00:00:00:00:00", "Note")[0].mac)
    }

    @Test
    fun step3_sameTextTwiceGivesIdenticalRecords() {
        val text = "Associated with D8:DA:C4:CF:57:22\nWPS PIN: 09236837\nWPA PSK: abc12345\nAP SSID: Home"
        val a = NoteParser.parse(text, "OCR", 5L).map { it.copy(id = "") }
        val b = NoteParser.parse(text, "OCR", 5L).map { it.copy(id = "") }
        assertEquals(a, b)
        assertEquals(1, a.size)
    }

    @Test
    fun step3_notFoundAndNaAreNeverAPasswordOrAName() {
        assertTrue(scan("WPA PSK: Not found\nAP SSID: Not found").isEmpty())
        val r = scan("AP SSID: Not found\nWPA PSK: N/A\nMAC: AA:BB:CC:DD:EE:01")
        assertEquals(1, r.size)
        assertEquals("", r[0].ssid)
        assertEquals("", r[0].pass)
        assertEquals(fourLine("AA:BB:CC:DD:EE:01", "", "", ""), r[0].notes)
        assertTrue(scan("AP SSID: None\nWPA PSK: none").isEmpty())
    }

    @Test
    fun step3_passwordAndNameAreKeptExactlyAsWritten() {
        val r = scan("AP SSID: 'Kamal (Nedasa)'\nWPA PSK: MiXed Case  Pass-1")
        assertEquals("Kamal (Nedasa)", r[0].ssid)
        assertEquals("MiXed Case  Pass-1", r[0].pass)
    }

    @Test
    fun step3_hexDumpAndLogLinesWithoutLabelsSaveNothing() {
        val dump = "00000000  1a 2b 3c 4d 5e 6f 70 81 92 a3 b4 c5 d6 e7\n" +
            "00:11:22:33:44:55:66:77:88:99\n12345678\n[*] Running reaver 87654321"
        assertTrue(scan(dump).isEmpty())
    }

    // ---------- Step 4: the 5 input types ----------

    private val step4Scan =
        "Associated with D8:DA:C4:CF:57:22\nWPS PIN: 09236837\nWPA PSK: abc12345\nAP SSID: Home"

    // --- QR text (types 1 and 2) ---

    @Test
    fun step4_qr_basicWifiQr() {
        val q = WifiQr.parse("WIFI:T:WPA;S:Home;P:pass123;;")!!
        assertEquals("Home", q.ssid)
        assertEquals("pass123", q.pass)
    }

    @Test
    fun step4_qr_openNetworksHaveNoPassword() {
        for (t in listOf("WIFI:T:nopass;S:Cafe;;", "WIFI:S:Cafe;;", "WIFI:T:;S:Cafe;;", "WIFI:T:nopass;S:Cafe;P:ignored;;")) {
            val q = WifiQr.parse(t)!!
            assertEquals(t, "Cafe", q.ssid)
            assertEquals(t, "", q.pass)
        }
    }

    @Test
    fun step4_qr_fieldsInAnyOrder() {
        val q = WifiQr.parse("WIFI:S:x;P:y;T:WPA;;")!!
        assertEquals("x", q.ssid)
        assertEquals("y", q.pass)
        assertEquals("WPA", q.security)
    }

    @Test
    fun step4_qr_prefixCaseAndSurroundingWhitespace() {
        for (t in listOf("wifi:T:WPA;S:Home;P:pw;;", "  WIFI:T:WPA;S:Home;P:pw;;\n", "\nWiFi:S:Home;P:pw;;  ")) {
            val q = WifiQr.parse(t)!!
            assertEquals(t, "Home", q.ssid)
            assertEquals(t, "pw", q.pass)
        }
    }

    @Test
    fun step4_qr_escapesAreRemoved() {
        val q = WifiQr.parse("WIFI:T:WPA;S:My\\;Net;P:a\\:b\\\\c;;")!!
        assertEquals("My;Net", q.ssid)
        assertEquals("a:b\\c", q.pass)
    }

    @Test
    fun step4_qr_hiddenFlag() {
        assertTrue(WifiQr.parse("WIFI:T:WPA;S:A;P:pw;H:true;;")!!.hidden)
        assertFalse(WifiQr.parse("WIFI:T:WPA;S:A;P:pw;H:false;;")!!.hidden)
        assertFalse(WifiQr.parse("WIFI:T:WPA;S:A;P:pw;;")!!.hidden)
    }

    @Test
    fun step4_qr_notAWifiQr() {
        for (t in listOf("WIFI:T:WPA;P:pw;;", "WIFI:T:WPA;S:;P:pw;;", "WIFI:", "https://example.com", "hello world", "")) {
            assertNull(t, WifiQr.parse(t))
        }
    }

    @Test
    fun step4_qr_securityTypesAreAcceptedAndNoPasswordIsInvented() {
        for (type in listOf("SAE", "WPA3", "WEP", "WPA", "WPA2")) {
            val q = WifiQr.parse("WIFI:T:$type;S:Net;P:pw123456;;")!!
            assertEquals(type, q.security)
            assertEquals("pw123456", q.pass)
            assertEquals("", WifiQr.parse("WIFI:T:$type;S:Net;;")!!.pass)
        }
    }

    @Test
    fun step4_qr_toRecordSetsTheSourceAndLeavesWpsAndMacBlank() {
        val q = WifiQr.parse("WIFI:T:WPA;S:Home;P:pw123456;;")!!
        for (source in listOf(Sources.QR, Sources.IMAGE_QR)) {
            val r = q.toRecord(source)
            assertEquals(source, r.source)
            assertEquals("Home", r.ssid)
            assertEquals("pw123456", r.pass)
            assertEquals("", r.wps)
            assertEquals("", r.mac)
            assertEquals("", r.notes)
        }
    }

    // --- pasted text, files and CSV (type 4) ---

    @Test
    fun step4_paste_fourLineScanTextGivesOneFilledRecord() {
        val r = VaultLogic.parseAny(step4Scan, Sources.NOTE)
        assertEquals(1, r.size)
        assertEquals("Home", r[0].ssid)
        assertEquals("abc12345", r[0].pass)
        assertEquals("09236837", r[0].wps)
        assertEquals("D8:DA:C4:CF:57:22", r[0].mac)
        assertEquals(fourLine("D8:DA:C4:CF:57:22", "09236837", "abc12345", "Home"), r[0].notes)
        assertEquals(Sources.NOTE, r[0].source)
    }

    @Test
    fun step4_paste_notFoundValuesLeaveTheMainFieldsBlank() {
        val r = VaultLogic.parseAny("MAC ADD: Not found\nWPS PIN: Not found\nWPA PSK: abc12345\nAP SSID: Not found", Sources.NOTE)
        assertEquals(1, r.size)
        assertEquals("", r[0].ssid)
        assertEquals("", r[0].wps)
        assertEquals("", r[0].mac)
        assertEquals("abc12345", r[0].pass)
        assertEquals(fourLine("", "", "abc12345", ""), r[0].notes)
    }

    @Test
    fun step4_paste_twoNormalBlocksAreStrictlyChecked() {
        val r = VaultLogic.parseAny("SSID: A\nWPS: 12345\nMAC: AA BB CC DD EE FF\n\nSSID: B\nPASS: pw12345678", Sources.NOTE)
        assertEquals(2, r.size)
        assertEquals("A", r[0].ssid)
        assertEquals("", r[0].wps)
        assertEquals("AA:BB:CC:DD:EE:FF", r[0].mac)
        assertEquals("B", r[1].ssid)
        assertEquals("pw12345678", r[1].pass)
    }

    @Test
    fun step4_paste_csvRowsAreValidatedLikeEverythingElse() {
        val csv = listOf(
            "ssid,pass,wps,mac,source,timestamp,notes,favorite",
            "Good,pw1,12345670,AA:BB:CC:DD:EE:01,QR,5,,false",
            "FiveDigits,pw2,12345,AA:BB:CC:DD:EE:02,,,,",
            "BadMac,pw3,12345670,AA:BB:CC:DD,,,,",
            ",,,,,,,",
            ",,123,ZZ,,,,"
        ).joinToString("\n")
        val r = VaultLogic.parseAny(csv, Sources.NOTE)
        assertEquals(3, r.size)
        assertEquals("12345670", r[0].wps)
        assertEquals("AA:BB:CC:DD:EE:01", r[0].mac)
        assertEquals("", r[1].wps)
        assertEquals("AA:BB:CC:DD:EE:02", r[1].mac)
        assertEquals("12345670", r[2].wps)
        assertEquals("", r[2].mac)
    }

    @Test
    fun step4_paste_csvKeepsItsSourceColumnOrUsesNote() {
        val r = VaultLogic.parseAny("ssid,pass,source\nA,pw1,OCR\nB,pw2,", Sources.NOTE)
        assertEquals(2, r.size)
        assertEquals("OCR", r[0].source)
        assertEquals(Sources.NOTE, r[1].source)
    }

    @Test
    fun step4_paste_textWithNoInformationSavesNothing() {
        assertTrue(VaultLogic.parseAny("Hello world, nothing to see here 2026-11-24.", Sources.NOTE).isEmpty())
        val list = ArrayList<WifiRecord>()
        val result = VaultLogic.importInto(list, VaultLogic.parseAny("just words", Sources.NOTE), true, true)
        assertEquals(0, result.found)
        assertTrue(list.isEmpty())
    }

    @Test
    fun step4_paste_scanningAloneGivesNoRecord() {
        assertTrue(VaultLogic.parseAny("WPS PIN: Scanning", Sources.NOTE).isEmpty())
    }

    @Test
    fun step4_paste_sameScanTextTwiceIsOneRecordAndTheSecondIsUpdated() {
        val list = ArrayList<WifiRecord>()
        val first = VaultLogic.importInto(list, VaultLogic.parseAny(step4Scan, Sources.NOTE), true, true)
        val second = VaultLogic.importInto(list, VaultLogic.parseAny(step4Scan, Sources.NOTE), true, true)
        assertEquals(1, list.size)
        assertEquals(1, first.added)
        assertEquals(0, second.added)
        assertEquals(1, second.updated)
    }

    @Test
    fun step4_paste_documentedToday_twoNetworksInOneScanTextGiveOneRecord() {
        val r = VaultLogic.parseAny("AP SSID: A\nWPA PSK: aaaaaaaa\n\nAP SSID: B\nWPA PSK: bbbbbbbb", Sources.NOTE)
        assertEquals(1, r.size)
        assertEquals("A", r[0].ssid)
        assertEquals("aaaaaaaa", r[0].pass)
    }

    @Test
    fun step4_paste_documentedToday_normalNotesPlusScanLabelsGiveOneScanRecord() {
        val r = VaultLogic.parseAny("SSID: Home\nPASS: x\n\nAP SSID: Other\nWPA PSK: y\nWPS PIN: 12345670", Sources.NOTE)
        assertEquals(1, r.size)
        assertEquals("Other", r[0].ssid)
        assertTrue(r[0].notes.contains("AP SSID: Other"))
    }

    // --- the one common pipeline ---

    @Test
    fun step4_pipeline_everyInputTypeKeepsItsSourceLabel() {
        val list = ArrayList<WifiRecord>()
        val incoming = listOf(
            WifiQr.parse("WIFI:T:WPA;S:LiveQr;P:pwqr1234;;")!!.toRecord(Sources.QR),
            WifiQr.parse("WIFI:T:WPA;S:PicQr;P:pwpic1234;;")!!.toRecord(Sources.IMAGE_QR),
            *NoteParser.parse("AP SSID: OcrNet\nWPA PSK: pwocr1234", Sources.OCR).toTypedArray(),
            *VaultLogic.parseAny("SSID: PasteNet\nPASS: pwpaste12", Sources.NOTE).toTypedArray(),
            WifiRecord(ssid = "HandNet", pass = "pwhand123", source = Sources.MANUAL),
            WifiRecord(ssid = "ScanNet", mac = "11:22:33:44:55:66", source = Sources.SCANNER)
        )
        val result = VaultLogic.importInto(list, incoming, true, true)
        assertEquals(6, result.added)
        assertEquals(
            listOf("QR", "Image QR", "OCR", "Note", "Manual", "Scanner"),
            list.map { it.source }
        )
    }

    @Test
    fun step4_pipeline_aRecordWithAllMainFieldsBlankIsNeverAdded() {
        val list = ArrayList<WifiRecord>()
        val result = VaultLogic.importInto(
            list,
            listOf(WifiRecord(notes = "only a note"), WifiRecord(ssid = "   ", pass = " ")),
            true, true
        )
        assertEquals(0, result.added)
        assertEquals(0, result.updated)
        assertTrue(list.isEmpty())
    }

    @Test
    fun step4_pipeline_sameMacFromTwoInputTypesJoinsTheSources() {
        val list = ArrayList<WifiRecord>()
        VaultLogic.importInto(list, listOf(WifiRecord(ssid = "Home", mac = macA, source = Sources.SCANNER)), true, true)
        val result = VaultLogic.importInto(
            list,
            listOf(WifiRecord(ssid = "Home", pass = "pw12345678", mac = macA, source = Sources.OCR)),
            true, true
        )
        assertEquals(1, list.size)
        assertEquals(1, result.updated)
        assertEquals("Scanner, OCR", list[0].source)
        assertEquals("pw12345678", list[0].pass)
    }

    // --- manual entry (type 5) ---

    @Test
    fun step4_manual_wpsMustBeEmptyOrExactlyEightDigits() {
        assertEquals(ManualEntry.MSG_WPS, ManualEntry.check("Home", "", "1234", "").error)
        assertEquals(ManualEntry.MSG_WPS, ManualEntry.check("Home", "", "1234567", "").error)
        assertEquals(ManualEntry.MSG_WPS, ManualEntry.check("Home", "", "123456789", "").error)
        assertEquals(ManualEntry.MSG_WPS, ManualEntry.check("Home", "", "abcdefgh", "").error)
        assertEquals("12345678", ManualEntry.check("Home", "", "12345678", "").wps)
        assertEquals("12345678", ManualEntry.check("Home", "", "1234 5678", "").wps)
        assertEquals("12345678", ManualEntry.check("Home", "", "1234-5678", "").wps)
        val empty = ManualEntry.check("Home", "", "", "")
        assertNull(empty.error)
        assertEquals("", empty.wps)
    }

    @Test
    fun step4_manual_anOldPinThatTheUserDidNotChangeDoesNotBlockSaving() {
        val same = ManualEntry.check("Home", "", "12345", "", savedWps = "12345")
        assertNull(same.error)
        assertEquals("12345", same.wps)
        assertEquals(ManualEntry.MSG_WPS, ManualEntry.check("Home", "", "123456", "", savedWps = "12345").error)
    }

    @Test
    fun step4_manual_macIsNormalizedOrRejected() {
        assertEquals("AA:BB:CC:DD:EE:FF", ManualEntry.check("", "", "", "aa-bb-cc-dd-ee-ff").mac)
        assertEquals("AA:BB:CC:DD:EE:FF", ManualEntry.check("", "", "", "aabbccddeeff").mac)
        assertEquals("AA:BB:CC:DD:EE:FF", ManualEntry.check("", "", "", "AA BB CC DD EE FF").mac)
        for (bad in listOf("AA:BB:CC", "00:00:00:00:00:00", "FF:FF:FF:FF:FF:FF", "ZZ:BB:CC:DD:EE:FF", "AA:BB:CC:DD:EE:FF:11")) {
            assertEquals(bad, ManualEntry.MSG_MAC, ManualEntry.check("Home", "", "", bad).error)
        }
    }

    @Test
    fun step4_manual_atLeastOneFieldAndValuesKeptAsTyped() {
        assertEquals(ManualEntry.MSG_EMPTY, ManualEntry.check("", "", "", "").error)
        assertEquals(ManualEntry.MSG_EMPTY, ManualEntry.check("   ", "  ", " ", " ").error)
        val c = ManualEntry.check("  My  Net ", " PaSs  Word ", "", "")
        assertNull(c.error)
        assertEquals("My  Net", c.ssid)
        assertEquals("PaSs  Word", c.pass)
    }

    @Test
    fun step4_manual_aNewRecordMatchingASavedMacIsUpdatedNotNew() {
        val list = arrayListOf(WifiRecord(ssid = "Home", mac = macA, source = Sources.SCANNER))
        val checked = ManualEntry.check("", "pw12345678", "", "aa-bb-cc-dd-ee-ff")
        assertNull(checked.error)
        val manual = WifiRecord(pass = checked.pass, mac = checked.mac, source = Sources.MANUAL)
        val result = VaultLogic.importInto(list, listOf(manual), true, true)
        assertEquals(0, result.added)
        assertEquals(1, result.updated)
        assertEquals(1, list.size)
        assertEquals("pw12345678", list[0].pass)
        assertEquals("Scanner, Manual", list[0].source)
    }

    // --- scanner and messages ---

    @Test
    fun step4_scanner_bssidIsValidatedLikeAnyMac() {
        assertEquals("AA:BB:CC:DD:EE:FF", Fields.parseMacValue("aa:bb:cc:dd:ee:ff"))
        assertEquals("", Fields.parseMacValue("00:00:00:00:00:00"))
        assertEquals("", Fields.parseMacValue(""))
        // a hidden network (no name) with a valid MAC is a real record; no name and no MAC is not
        assertFalse(WifiRecord(ssid = "", mac = Fields.parseMacValue("aa:bb:cc:dd:ee:ff"), source = Sources.SCANNER).isEmpty)
        assertTrue(WifiRecord(ssid = "", mac = Fields.parseMacValue(""), source = Sources.SCANNER).isEmpty)
    }

    @Test
    fun step4_feedback_messagesAreTruthful() {
        assertEquals("Saved.", Feedback.single(1, 0))
        assertEquals(Feedback.ALREADY_SAVED, Feedback.single(0, 1))
        assertEquals(Feedback.NOTHING_SAVED, Feedback.single(0, 0))
        assertEquals("2 new, 3 updated", Feedback.counts(2, 3))
        assertEquals(Feedback.NOTHING_SAVED, Feedback.counts(0, 0))
        assertEquals("No Wi-Fi information found in this text.", Feedback.importMessage(ImportResult(0, 0, 0)))
        assertEquals("Found 3: 1 new, 2 updated.", Feedback.importMessage(ImportResult(1, 2, 3)))
        assertEquals("Saved.", Feedback.manual(SaveResult.NEW))
        assertEquals("Saved.", Feedback.manual(SaveResult.EDITED))
        assertEquals(Feedback.ALREADY_SAVED, Feedback.manual(SaveResult.MERGED))
    }

    // --- extra checks recorded in Step 4 (they document today's behavior) ---

    @Test
    fun step4_qr_aPasswordWithoutATypeIsKeptButNopassHasNone() {
        // Many generators leave T out; the password they print is real and must not be lost.
        assertEquals("y", WifiQr.parse("WIFI:S:x;P:y;;")!!.pass)
        assertEquals("", WifiQr.parse("WIFI:T:nopass;S:x;P:y;;")!!.pass)
    }

    @Test
    fun step4_documentedToday_sameNameAndPasswordTwiceWithMergeOffGivesTwoRecords() {
        val list = ArrayList<WifiRecord>()
        val qr = WifiQr.parse("WIFI:T:WPA;S:Home;P:pw123456;;")!!
        VaultLogic.importInto(list, listOf(qr.toRecord(Sources.QR)), true, false)
        VaultLogic.importInto(list, listOf(qr.toRecord(Sources.QR)), true, false)
        assertEquals(2, list.size)
        // with the Wi-Fi + Password Merge ON the second one is merged
        val on = ArrayList<WifiRecord>()
        VaultLogic.importInto(on, listOf(qr.toRecord(Sources.QR)), true, true)
        val result = VaultLogic.importInto(on, listOf(qr.toRecord(Sources.QR)), true, true)
        assertEquals(1, on.size)
        assertEquals(1, result.updated)
    }

    @Test
    fun step4_paste_whenNothingIsFoundTheMessageSaysSo() {
        val list = ArrayList<WifiRecord>()
        val parsed = VaultLogic.parseAny("WPS PIN: Scanning", Sources.NOTE)
        val result = VaultLogic.importInto(list, parsed, true, true)
        assertEquals(Feedback.NO_INFO_IN_TEXT, Feedback.importMessage(ImportResult(result.added, result.updated, parsed.size)))
        assertTrue(list.isEmpty())
    }

    // ---------- Step 5: Saved Wi-Fi sorting ----------

    private fun named(ssid: String, ts: Long = 0L, id: String = ssid) =
        WifiRecord(id = id, ssid = ssid, timestamp = ts)

    private fun azNames(vararg names: String, reversed: Boolean = false) =
        SavedSort.sort(names.map { named(it) }, SavedSort.AZ, reversed).map { it.ssid }

    @Test
    fun step5_az_exampleNames() {
        assertEquals(
            listOf("Allah Meherban!", "Nafisa Rayyan", "Orionpharma", "TP-Link"),
            azNames("TP-Link", "Orionpharma", "Allah Meherban!", "Nafisa Rayyan")
        )
    }

    @Test
    fun step5_az_letterCaseIsIgnored() {
        assertEquals(listOf("Apple", "banana", "cherry"), azNames("banana", "Apple", "cherry"))
    }

    @Test
    fun step5_az_leadingAndTrailingSpacesAreIgnored() {
        assertEquals(listOf("alpha ", " Zed"), azNames(" Zed", "alpha "))
    }

    @Test
    fun step5_az_emptyAndBlankNamesGoLastEvenWhenNewest() {
        val list = listOf(
            named("", ts = 900, id = "e1"),
            named("Zed", ts = 1, id = "z"),
            named("   ", ts = 800, id = "e2"),
            named("Alpha", ts = 2, id = "a")
        )
        assertEquals(listOf("a", "z", "e1", "e2"), SavedSort.sort(list, SavedSort.AZ).map { it.id })
    }

    @Test
    fun step5_az_digitsAndSymbolsComeBeforeLettersInPlainCharacterOrder() {
        assertEquals(listOf("5G-Home", "_guest", "Alpha"), azNames("Alpha", "_guest", "5G-Home"))
        // "!" (0x21) comes before the digits in plain character order; letters come after all of them
        assertEquals(listOf("!x", "1net", "9net", "Alpha"), azNames("Alpha", "9net", "!x", "1net"))
    }

    @Test
    fun step5_az_sameNameIgnoringCaseNewestFirstThenById() {
        val list = listOf(
            named("Home", ts = 1, id = "a"),
            named("home", ts = 2, id = "b"),
            named("HOME", ts = 2, id = "c")
        )
        assertEquals(listOf("b", "c", "a"), SavedSort.sort(list, SavedSort.AZ).map { it.id })
        val shuffled = listOf(list[2], list[0], list[1])
        assertEquals(listOf("b", "c", "a"), SavedSort.sort(shuffled, SavedSort.AZ).map { it.id })
    }

    @Test
    fun step5_time_newestFirstThenNameThenId() {
        val list = listOf(
            named("Old", ts = 1, id = "o"),
            named("Beta", ts = 5, id = "b2"),
            named("Alpha", ts = 5, id = "a2"),
            named("Alpha", ts = 5, id = "a1"),
            named("New", ts = 9, id = "n")
        )
        assertEquals(listOf("n", "a1", "a2", "b2", "o"), SavedSort.sort(list, SavedSort.TIME).map { it.id })
    }

    @Test
    fun step5_nonLatinNamesDoNotCrashAndGiveAStableOrder() {
        val emoji = "\uD83D\uDE00 wifi"
        val arabic = "\u0639\u0631\u0628\u0649"
        val bangla = "\u09AC\u09BE\u0982\u09B2\u09BE"
        val accent = "\u00E9cole"
        val names = listOf(bangla, "Zed", accent, arabic, emoji)
        val a = azNames(*names.toTypedArray())
        val b = azNames(*names.reversed().toTypedArray())
        assertEquals(a, b)
        // symbols and emoji first, then letters by plain character order
        assertEquals(listOf(emoji, "Zed", accent, arabic, bangla), a)
    }

    @Test
    fun step5_emptyAndOneItemListsWork() {
        assertTrue(SavedSort.sort(emptyList(), SavedSort.AZ).isEmpty())
        assertTrue(SavedSort.sort(emptyList(), SavedSort.TIME).isEmpty())
        val one = listOf(named("Only"))
        assertEquals(one, SavedSort.sort(one, SavedSort.AZ))
        assertEquals(one, SavedSort.sort(one, SavedSort.TIME, true))
    }

    @Test
    fun step5_sortingReturnsANewListAndChangesNothing() {
        val input = listOf(named("b", 1), named("a", 2), named("", 3))
        val copy = input.map { it.copy() }
        val sorted = SavedSort.sort(input, SavedSort.AZ)
        assertEquals(copy, input)
        assertEquals(setOf("a", "b", ""), sorted.map { it.ssid }.toSet())
        assertEquals(input.map { it.id }.toSet(), sorted.map { it.id }.toSet())
        // the records themselves are the same objects with the same fields
        assertTrue(sorted.all { s -> input.any { it === s } })
    }

    @Test
    fun step5_reversedIsTheExactReverseAndBlankNamesStayLast() {
        val names = arrayOf("TP-Link", "Orionpharma", "Allah Meherban!", "Nafisa Rayyan")
        assertEquals(azNames(*names).reversed(), azNames(*names, reversed = true))
        val withBlank = listOf(named("", 9, "e"), named("b", 1, "b"), named("a", 2, "a"))
        assertEquals(listOf("b", "a", "e"), SavedSort.sort(withBlank, SavedSort.AZ, true).map { it.id })
        val times = listOf(named("x", 3, "x"), named("y", 1, "y"), named("z", 2, "z"))
        val newest = SavedSort.sort(times, SavedSort.TIME).map { it.id }
        assertEquals(newest.reversed(), SavedSort.sort(times, SavedSort.TIME, true).map { it.id })
    }

    @Test
    fun step5_unknownOrMissingSavedValueMeansTimeNewestFirst() {
        assertEquals(SavedSort.TIME, SavedSort.normalize(null))
        assertEquals(SavedSort.TIME, SavedSort.normalize(""))
        assertEquals(SavedSort.TIME, SavedSort.normalize("something"))
        assertEquals(SavedSort.AZ, SavedSort.normalize("az"))
        val list = listOf(named("a", 1), named("b", 2))
        assertEquals(listOf("b", "a"), SavedSort.sort(list, "garbage").map { it.ssid })
    }

    // ---------- Step 6: where the Saved Wi-Fi list scrolls to after Back ----------

    @Test
    fun step6_anchorStillThereAtTheSameIndex() {
        val ids = listOf("a", "b", "c", "d", "e")
        assertEquals(3, resolveRestoreIndex(ids, "d", 3))
    }

    @Test
    fun step6_anchorMovedBecauseARecordWasInsertedAbove() {
        val before = listOf("a", "b", "c", "d")
        val after = listOf("new", "a", "b", "c", "d")
        assertEquals(2, resolveRestoreIndex(before, "c", 2))
        assertEquals(3, resolveRestoreIndex(after, "c", 2))
        // the edited record itself moved to the end (name changed in A-Z): found at its new place
        assertEquals(3, resolveRestoreIndex(listOf("a", "b", "d", "c"), "c", 2))
    }

    @Test
    fun step6_anchorMissingUsesTheFallbackIndexInsideTheList() {
        assertEquals(2, resolveRestoreIndex(listOf("a", "b", "c", "d"), "gone", 2))
        assertEquals(0, resolveRestoreIndex(listOf("a", "b", "c", "d"), "gone", 0))
    }

    @Test
    fun step6_anchorMissingAndFallbackBeyondTheEndGivesTheLastIndex() {
        assertEquals(3, resolveRestoreIndex(listOf("a", "b", "c", "d"), "gone", 40))
        assertEquals(0, resolveRestoreIndex(listOf("only"), "gone", 7))
    }

    @Test
    fun step6_emptyListAndNullAnchorNeverCrash() {
        assertEquals(0, resolveRestoreIndex(emptyList(), "a", 5))
        assertEquals(0, resolveRestoreIndex(emptyList(), null, 5))
        assertEquals(2, resolveRestoreIndex(listOf("a", "b", "c", "d"), null, 2))
        assertEquals(3, resolveRestoreIndex(listOf("a", "b", "c", "d"), null, 99))
    }

    @Test
    fun step6_negativeFallbackIndexGivesZero() {
        assertEquals(0, resolveRestoreIndex(listOf("a", "b", "c"), "gone", -4))
        assertEquals(0, resolveRestoreIndex(listOf("a", "b", "c"), null, -1))
    }

    @Test
    fun step6_everyIdIsFoundExactlyWhereItIs() {
        val ids = listOf("x", "y", "z", "w")
        for ((i, id) in ids.withIndex()) {
            // a wrong fallback index must not matter when the id exists
            assertEquals(id, i, resolveRestoreIndex(ids, id, (i + 2) % ids.size))
        }
    }

    @Test
    fun step6_largeListWorks() {
        val ids = (0 until 500).map { "id$it" }
        assertEquals(321, resolveRestoreIndex(ids, "id321", 0))
        assertEquals(499, resolveRestoreIndex(ids, "id499", 0))
        assertEquals(499, resolveRestoreIndex(ids, "missing", 100000))
        assertEquals(0, resolveRestoreIndex(ids, "id0", 250))
    }

    // ---------- Step 7: Notes stay in sync with the main fields ----------

    private val s7Mac = "AA:BB:CC:DD:EE:FF"
    private val s7Other = "11:22:33:44:55:66"

    private fun sync(notes: String, ssid: String, pass: String, wps: String, mac: String) =
        NoteSync.apply(notes, ssid, pass, wps, mac)

    @Test
    fun step7_passwordChangedOnlyTheWpaPskLineChanges() {
        val notes = fourLine(s7Mac, "12345670", "oldpass1", "Home")
        val out = sync(notes, "Home", "newpass2", "12345670", s7Mac)
        assertEquals(fourLine(s7Mac, "12345670", "newpass2", "Home"), out)
        val before = notes.lines()
        val after = out.lines()
        assertEquals(before[0], after[0])
        assertEquals(before[1], after[1])
        assertEquals(before[3], after[3])
    }

    @Test
    fun step7_eachOtherFieldChangesOnlyItsOwnLine() {
        val notes = fourLine(s7Mac, "12345670", "oldpass1", "Home")
        assertEquals(fourLine(s7Mac, "12345670", "oldpass1", "Home2"), sync(notes, "Home2", "oldpass1", "12345670", s7Mac))
        assertEquals(fourLine(s7Mac, "87654321", "oldpass1", "Home"), sync(notes, "Home", "oldpass1", "87654321", s7Mac))
        assertEquals(fourLine(s7Other, "12345670", "oldpass1", "Home"), sync(notes, "Home", "oldpass1", "12345670", s7Other))
    }

    @Test
    fun step7_clearedFieldsReadNotFound() {
        val notes = fourLine(s7Mac, "12345670", "oldpass1", "Home")
        val out = sync(notes, "Home", "", "12345670", "")
        assertTrue(out.contains("WPA PSK: Not found"))
        assertTrue(out.contains("MAC ADD: Not found"))
        assertTrue(out.contains("WPS PIN: 12345670"))
        assertTrue(out.contains("AP SSID: Home"))
    }

    @Test
    fun step7_missingLabelLineIsAddedInTheStandardOrder() {
        val out = sync("MAC ADD: $s7Mac\nAP SSID: Home", "Home", "pw", "12345670", s7Mac)
        assertEquals(fourLine(s7Mac, "12345670", "pw", "Home"), out)
        assertEquals(4, out.lines().size)
        // lines in another order are put in the standard order
        val shuffled = sync("AP SSID: Home\nWPA PSK: pw\nWPS PIN: 1\nMAC ADD: x", "Home", "pw", "12345670", s7Mac)
        assertEquals(fourLine(s7Mac, "12345670", "pw", "Home"), shuffled)
    }

    @Test
    fun step7_duplicateLabelLinesBecomeOne() {
        val notes = "WPA PSK: a\nWPA PSK: b\nAP SSID: x\nAP SSID: y\nMAC ADD: m\nMAC ADD: n"
        val out = sync(notes, "Home", "pw", "", s7Mac)
        assertEquals(fourLine(s7Mac, "", "pw", "Home"), out)
    }

    @Test
    fun step7_freeTextAroundTheFourLinesIsKeptInPlace() {
        val before = "From screenshot: a.png\n" + fourLine(s7Mac, "", "old", "Home")
        assertEquals(
            "From screenshot: a.png\n" + fourLine(s7Mac, "", "new", "Home"),
            sync(before, "Home", "new", "", s7Mac)
        )
        val after = fourLine(s7Mac, "", "old", "Home") + "\nMy own sentence."
        assertEquals(
            fourLine(s7Mac, "", "new", "Home") + "\nMy own sentence.",
            sync(after, "Home", "new", "", s7Mac)
        )
    }

    @Test
    fun step7_notesWithoutLabelLinesAreReturnedExactlyUnchanged() {
        for (n in listOf("", "   ", "hello", "From screenshot: a.png", "line one\nline two  ")) {
            assertEquals(n, sync(n, "Home", "pw", "12345670", s7Mac))
        }
    }

    @Test
    fun step7_syncingTwiceGivesTheSameTextAndNeverGrows() {
        val notes = "From screenshot: a.png\n" + fourLine(s7Mac, "", "old", "Home")
        val once = sync(notes, "Home", "new", "", s7Mac)
        var again = once
        repeat(5) { again = sync(again, "Home", "new", "", s7Mac) }
        assertEquals(once, again)
        val windows = "MAC ADD: a\r\nWPS PIN: b\r\nWPA PSK: c\r\nAP SSID: d\r\n\r\n"
        val out = sync(windows, "Home", "pw", "12345670", s7Mac)
        assertFalse(out.contains("\r"))
        assertFalse(out.endsWith("\n"))
        assertEquals(fourLine(s7Mac, "12345670", "pw", "Home"), out)
        assertEquals(out, sync(out, "Home", "pw", "12345670", s7Mac))
    }

    @Test
    fun step7_lowerCaseEqualsSignAndExtraSpacesAreRecognised() {
        val notes = "wpa psk = old\nap ssid=Home\nMAC ADD :x\n  wps   pin  :   1  "
        assertEquals(fourLine(s7Mac, "12345670", "new", "Home"), sync(notes, "Home", "new", "12345670", s7Mac))
    }

    @Test
    fun step7_specialCharactersAreWrittenUnchangedAndLineBreaksBecomeOneLine() {
        val weird = "a:b;c\"d' e"
        val out = sync(fourLine("", "", "x", "Home"), "Home", weird, "", "")
        assertTrue(out.contains("WPA PSK: $weird"))
        assertEquals(4, out.lines().size)
        val broken = sync(fourLine("", "", "x", "Home"), "Home\r\nNet", "p\nq", "", "")
        assertEquals(4, broken.lines().size)
        assertTrue(broken.contains("AP SSID: Home Net"))
        assertTrue(broken.contains("WPA PSK: p q"))
        // letter case and inner spaces are kept
        assertTrue(sync(fourLine("", "", "x", "h"), "My  WiFi", "PaSs  W0rd", "", "").contains("AP SSID: My  WiFi"))
    }

    private fun reconcileWith(
        openNotes: String, notes: String,
        saved: Array<String> = arrayOf("Home", "old", "12345670", s7Mac),
        now: Array<String> = saved
    ) = NoteSync.reconcile(
        saved[0], saved[1], saved[2], saved[3], openNotes,
        now[0], now[1], now[2], now[3], notes
    )

    @Test
    fun step7_caseB_validPskTypedInNotesIsReadBackIntoTheField() {
        val open = fourLine(s7Mac, "12345670", "old", "Home")
        val typed = fourLine(s7Mac, "12345670", "newpw", "Home")
        val r = reconcileWith(open, typed)
        assertEquals("newpw", r.pass)
        assertEquals(typed, r.notes)
        assertTrue(r.rejected.isEmpty())
        // a valid PIN with a space, and a valid MAC with dashes, typed in the notes
        val r2 = reconcileWith(open, fourLine("aa-bb-cc-dd-ee-01", "1234 5678", "old", "Home"))
        assertEquals("12345678", r2.wps)
        assertEquals("AA:BB:CC:DD:EE:01", r2.mac)
        assertEquals(fourLine("AA:BB:CC:DD:EE:01", "12345678", "old", "Home"), r2.notes)
    }

    @Test
    fun step7_caseB_invalidPinOrMacTypedInNotesKeepsTheOldValueAndIsReported() {
        val open = fourLine(s7Mac, "12345670", "old", "Home")
        val badPin = reconcileWith(open, fourLine(s7Mac, "1234567", "old", "Home"))
        assertEquals("12345670", badPin.wps)
        assertEquals(open, badPin.notes)
        assertEquals(listOf("WPS PIN"), badPin.rejected)
        assertEquals("Notes line for WPS PIN was not valid, kept the old value.", NoteSync.rejectedMessage(badPin.rejected))
        val badMac = reconcileWith(open, fourLine("AA:BB:CC", "12345670", "old", "Home"))
        assertEquals(s7Mac, badMac.mac)
        assertEquals(open, badMac.notes)
        assertEquals(listOf("MAC ADD"), badMac.rejected)
        val zero = reconcileWith(open, fourLine("00:00:00:00:00:00", "12345670", "old", "Home"))
        assertEquals(s7Mac, zero.mac)
        assertEquals("", NoteSync.rejectedMessage(emptyList()))
    }

    @Test
    fun step7_caseC_fieldAndNoteLineBothChangedTheFieldWins() {
        val open = fourLine(s7Mac, "12345670", "old", "Home")
        val typed = fourLine(s7Mac, "12345670", "typedpw", "Home")
        val r = reconcileWith(open, typed, now = arrayOf("Home", "fieldpw", "12345670", s7Mac))
        assertEquals("fieldpw", r.pass)
        assertEquals(fourLine(s7Mac, "12345670", "fieldpw", "Home"), r.notes)
        assertTrue(r.rejected.isEmpty())
    }

    @Test
    fun step7_caseA_changedFieldWinsAndAnOldStaleNoteIsNeverReadBack() {
        // the saved notes were already out of date when the page opened: the field is the truth
        val stale = fourLine(s7Mac, "12345670", "stalepw", "Home")
        val r = reconcileWith(stale, stale)
        assertEquals("old", r.pass)
        assertEquals(fourLine(s7Mac, "12345670", "old", "Home"), r.notes)
        assertTrue(r.rejected.isEmpty())
    }

    @Test
    fun step7_clearingALineInTheNotesClearsTheFieldButANewNotFoundLineDoesNot() {
        val open = fourLine(s7Mac, "12345670", "old", "Home")
        val cleared = reconcileWith(open, fourLine(s7Mac, "12345670", "Not found", "Home"))
        assertEquals("", cleared.pass)
        // a note that had no label lines, where the user typed "WPA PSK: Not found": nothing is cleared
        val added = reconcileWith("From screenshot: a.png", "From screenshot: a.png\nWPA PSK: Not found")
        assertEquals("old", added.pass)
    }

    @Test
    fun step7_fieldsTypedWithSpacesOrDashesAreWrittenCleanInTheNotes() {
        val c = ManualEntry.check("Home", "pw", "1234 5678", "aa-bb-cc-dd-ee-ff", savedWps = null)
        assertEquals(null, c.error)
        val open = fourLine("", "", "pw", "Home")
        val r = NoteSync.reconcile("Home", "pw", "", "", open, c.ssid, c.pass, c.wps, c.mac, open)
        assertEquals(fourLine("AA:BB:CC:DD:EE:FF", "12345678", "pw", "Home"), r.notes)
        assertEquals("12345678", r.wps)
        assertEquals("AA:BB:CC:DD:EE:FF", r.mac)
    }

    @Test
    fun step7_afterAMergeOrADuplicateFillInThereIsOneBlockEqualToTheFields() {
        // Step 1: same name and password
        val a = WifiRecord(ssid = "Home", pass = "pw12345678", notes = fourLine("", "", "pw12345678", "Home"))
        val b = WifiRecord(ssid = "Home", pass = "pw12345678", mac = s7Mac, wps = "12345670",
            notes = fourLine(s7Mac, "12345670", "pw12345678", "Home"))
        val list = arrayListOf(a)
        VaultLogic.importInto(list, listOf(b), true, true)
        assertEquals(1, list.size)
        assertEquals(fourLine(list[0].mac, list[0].wps, list[0].pass, list[0].ssid), list[0].notes)
        assertEquals(1, list[0].notes.lines().count { it.startsWith("MAC ADD") })
        // Step 2: same MAC, the PIN is filled in
        val x = WifiRecord(ssid = "Home", mac = s7Mac, notes = fourLine(s7Mac, "", "", "Home"))
        val y = WifiRecord(mac = s7Mac, wps = "87654321", notes = fourLine(s7Mac, "87654321", "", ""))
        val second = arrayListOf(x)
        VaultLogic.importInto(second, listOf(y), true, false)
        assertEquals(1, second.size)
        assertEquals(fourLine(s7Mac, "87654321", "", "Home"), second[0].notes)
        assertEquals(1, second[0].notes.lines().count { it.startsWith("WPS PIN") })
    }

    @Test
    fun step7_csvRowNotesAreBroughtInLineWithTheCleanedFields() {
        val csv = "ssid,pass,wps,mac,source,timestamp,notes,favorite\n" +
            "Home,pw,1234567,aa-bb-cc-dd-ee-ff,Note,5,\"MAC ADD: x\nWPS PIN: 1234567\nWPA PSK: stale\nAP SSID: Home\",false"
        val r = VaultLogic.parseAny(csv, "Note")
        assertEquals(1, r.size)
        assertEquals("", r[0].wps)
        assertEquals(fourLine("AA:BB:CC:DD:EE:FF", "", "pw", "Home"), r[0].notes)
        // plain notes in a CSV row stay exactly as they are
        val plain = "ssid,pass,wps,mac,source,timestamp,notes,favorite\nHome,pw,,,Note,5,Bought in 2024,false"
        assertEquals("Bought in 2024", VaultLogic.parseAny(plain, "Note")[0].notes)
    }

    @Test
    fun step7_roundTripChangePasswordThenCopyAllAndPasteBack() {
        val record = WifiRecord(
            ssid = "Home", pass = "oldpass1", wps = "12345670", mac = s7Mac,
            notes = fourLine(s7Mac, "12345670", "oldpass1", "Home")
        )
        val r = NoteSync.reconcile(
            "Home", "oldpass1", "12345670", s7Mac, record.notes,
            "Home", "brandnew9", "12345670", s7Mac, record.notes
        )
        val updated = record.copy(ssid = r.ssid, pass = r.pass, wps = r.wps, mac = r.mac, notes = r.notes)
        assertEquals(fourLine(s7Mac, "12345670", "brandnew9", "Home"), updated.notes)
        val text = NoteParser.formatAll(listOf(updated))
        assertFalse(text.contains("oldpass1"))
        val back = NoteParser.parse(text, "Note")
        assertEquals(1, back.size)
        assertEquals("Home", back[0].ssid)
        assertEquals("brandnew9", back[0].pass)
        assertEquals("12345670", back[0].wps)
        assertEquals(s7Mac, back[0].mac)
    }

    // ---------- Step 8: end-to-end flows (raw input -> parse -> importInto -> final list) ----------

    private val e2eMac = "D8:DA:C4:CF:57:22"
    private val e2eScan =
        "Associated with D8:DA:C4:CF:57:22\nWPS PIN: '09236837'\nWPA PSK: 'abc12345'\nAP SSID: 'TP-Link_5722'"

    /** The whole flow for one raw text: parse, then the same importInto every screen uses. */
    private fun flow(
        list: MutableList<WifiRecord>, text: String, source: String = Sources.OCR,
        merge: Boolean = true, fill: Boolean = true
    ) = VaultLogic.importInto(list, VaultLogic.parseAny(text, source), fill, merge)

    private fun fieldsOf(r: WifiRecord) = listOf(r.ssid, r.pass, r.wps, r.mac)

    @Test
    fun e2e_01_scanTextAllFieldsFilled() {
        val list = ArrayList<WifiRecord>()
        val result = flow(list, e2eScan)
        assertEquals(1, list.size)
        assertEquals(1, result.added)
        assertEquals(listOf("TP-Link_5722", "abc12345", "09236837", e2eMac), fieldsOf(list[0]))
        assertEquals(fourLine(e2eMac, "09236837", "abc12345", "TP-Link_5722"), list[0].notes)
    }

    @Test
    fun e2e_02_scanningIsNeverSavedAsAPin() {
        val list = ArrayList<WifiRecord>()
        flow(list, "Associated with D8:DA:C4:CF:57:22\nWPS PIN: Scanning\nWPA PSK: 'abc12345'\nAP SSID: 'TP-Link_5722'")
        assertEquals(1, list.size)
        assertEquals(listOf("TP-Link_5722", "abc12345", "", e2eMac), fieldsOf(list[0]))
        assertEquals(fourLine(e2eMac, "", "abc12345", "TP-Link_5722"), list[0].notes)
    }

    @Test
    fun e2e_03_invalidPinLengthsAndAnInvalidMacAreNeverInvented() {
        for (pin in listOf("1234567", "123456789")) {
            val list = ArrayList<WifiRecord>()
            flow(list, "Associated with D8:DA:C4:CF:57:22\nWPS PIN: $pin\nWPA PSK: 'abc12345'\nAP SSID: 'Net'")
            assertEquals(pin, 1, list.size)
            assertEquals(pin, "", list[0].wps)
            assertTrue(pin, list[0].notes.contains("WPS PIN: Not found"))
            assertEquals(pin, e2eMac, list[0].mac)
        }
        val list = ArrayList<WifiRecord>()
        flow(list, "Associated with D8DAC4CF572\nWPS PIN: '09236837'\nWPA PSK: 'abc12345'\nAP SSID: 'Net'")
        assertEquals(1, list.size)
        assertEquals("", list[0].mac)
        assertTrue(list[0].notes.contains("MAC ADD: Not found"))
        assertEquals("09236837", list[0].wps)
    }

    @Test
    fun e2e_04_oneLabelAloneIsStillOneRecordWithThreeNotFoundLines() {
        val list = ArrayList<WifiRecord>()
        flow(list, "[*] AP SSID: 'Only'")
        assertEquals(1, list.size)
        assertEquals(fourLine("", "", "", "Only"), list[0].notes)
    }

    @Test
    fun e2e_05_textWithoutValidInformationSavesNothing() {
        val list = ArrayList<WifiRecord>()
        val result = flow(list, "Status OK, uptime 12:30:45 on 2026-11-24, ip 192.168.1.1, v1.2.3.4, WPS PIN: Scanning")
        assertTrue(list.isEmpty())
        assertEquals(0, result.added + result.updated)
    }

    @Test
    fun e2e_06_theSamePictureTwiceIsOneRecord() {
        for (merge in listOf(true, false)) {
            val list = ArrayList<WifiRecord>()
            val first = flow(list, e2eScan, merge = merge)
            val second = flow(list, e2eScan, merge = merge)
            assertEquals(1, list.size)
            assertEquals(1, first.added)
            assertEquals(0, second.added)
            assertEquals(1, second.updated)
        }
    }

    @Test
    fun e2e_07_sameMacAndTheWpsRules() {
        val m = e2eMac
        // different PINs: two records
        val diff = ArrayList<WifiRecord>()
        VaultLogic.importInto(diff, listOf(WifiRecord(ssid = "A", mac = m, wps = "11111111"), WifiRecord(ssid = "A", mac = m, wps = "22222222")), true, false)
        assertEquals(2, diff.size)
        // no PIN on both sides: one record
        val none = ArrayList<WifiRecord>()
        VaultLogic.importInto(none, listOf(WifiRecord(ssid = "A", mac = m), WifiRecord(ssid = "A", mac = m)), true, false)
        assertEquals(1, none.size)
        // PIN on one side: filled when the option is ON, two records when OFF
        val on = ArrayList<WifiRecord>()
        VaultLogic.importInto(on, listOf(WifiRecord(ssid = "A", mac = m), WifiRecord(ssid = "A", mac = m, wps = "11111111")), true, false)
        assertEquals(1, on.size)
        assertEquals("11111111", on[0].wps)
        val off = ArrayList<WifiRecord>()
        VaultLogic.importInto(off, listOf(WifiRecord(ssid = "A", mac = m), WifiRecord(ssid = "A", mac = m, wps = "11111111")), false, false)
        assertEquals(2, off.size)
    }

    @Test
    fun e2e_08_theSameMacWrittenInThreeWaysIsOneMac() {
        val list = ArrayList<WifiRecord>()
        flow(list, "AP SSID: 'H'\nMAC: d8-da-c4-cf-57-22", merge = false)
        flow(list, "AP SSID: 'H'\nMAC: D8DAC4CF5722", merge = false)
        flow(list, "AP SSID: 'H'\nAssociated with D8:DA:C4:CF:57:22", merge = false)
        assertEquals(1, list.size)
        assertEquals(e2eMac, list[0].mac)
    }

    @Test
    fun e2e_09_aNetworkNameAloneNeverMakesADuplicate() {
        val list = ArrayList<WifiRecord>()
        VaultLogic.importInto(
            list,
            listOf(
                WifiRecord(ssid = "Home", pass = "pass0001", mac = "AA:BB:CC:DD:EE:01"),
                WifiRecord(ssid = "Home", pass = "pass0002", mac = "AA:BB:CC:DD:EE:02")
            ),
            true, true
        )
        assertEquals(2, list.size)
    }

    private val noteNoMac = "MAC ADD: Not found\nWPS PIN: Not found\nWPA PSK: X1234567\nAP SSID: Allah Meherban!"
    private val noteWithMacSpec = "MAC ADD: AA:BB:CC:DD:EE:FF\nWPS PIN: Not found\nWPA PSK: X1234567\nAP SSID: Allah Meherban!"

    @Test
    fun e2e_10_theSpecExample_bothOrdersGiveTheSameRecord() {
        val a = ArrayList<WifiRecord>()
        flow(a, noteNoMac, Sources.NOTE)
        flow(a, noteWithMacSpec, Sources.NOTE)
        val b = ArrayList<WifiRecord>()
        flow(b, noteWithMacSpec, Sources.NOTE)
        flow(b, noteNoMac, Sources.NOTE)
        for (list in listOf(a, b)) {
            assertEquals(1, list.size)
            assertEquals(listOf("Allah Meherban!", "X1234567", "", "AA:BB:CC:DD:EE:FF"), fieldsOf(list[0]))
            assertEquals(noteWithMacSpec, list[0].notes)
            assertEquals(1, list[0].notes.lines().count { it.startsWith("MAC ADD") })
        }
        assertEquals(a[0].notes, b[0].notes)
    }

    @Test
    fun e2e_11_mergeRules() {
        val diffPass = ArrayList<WifiRecord>()
        VaultLogic.importInto(diffPass, listOf(WifiRecord(ssid = "Home", pass = "pass0001"), WifiRecord(ssid = "Home", pass = "pass0002")), true, true)
        assertEquals(2, diffPass.size)
        val diffName = ArrayList<WifiRecord>()
        VaultLogic.importInto(diffName, listOf(WifiRecord(ssid = "Home", pass = "samepass1"), WifiRecord(ssid = "Office", pass = "samepass1")), true, true)
        assertEquals(2, diffName.size)
        val off = ArrayList<WifiRecord>()
        VaultLogic.importInto(
            off,
            listOf(
                WifiRecord(ssid = "Home", pass = "samepass1", mac = "AA:BB:CC:DD:EE:01"),
                WifiRecord(ssid = "Home", pass = "samepass1", mac = "AA:BB:CC:DD:EE:02")
            ),
            true, false
        )
        assertEquals(2, off.size)
    }

    @Test
    fun e2e_12_chainOfThreeMatchingRecordsBecomesOne() {
        val list = ArrayList<WifiRecord>()
        VaultLogic.importInto(list, listOf(WifiRecord(ssid = "Home", pass = "pw12345678")), true, true)
        VaultLogic.importInto(list, listOf(WifiRecord(ssid = "Home", pass = "pw12345678", mac = e2eMac)), true, true)
        VaultLogic.importInto(list, listOf(WifiRecord(ssid = "Home", pass = "pw12345678", wps = "12345670")), true, true)
        assertEquals(1, list.size)
        assertEquals(e2eMac, list[0].mac)
        assertEquals("12345670", list[0].wps)
    }

    @Test
    fun e2e_13_documentedToday_mergeOnJoinsSameMacDifferentPinsWhenNameAndPasswordMatch_theFirstPinIsKept() {
        val records = listOf(
            WifiRecord(ssid = "Home", pass = "pw12345678", mac = e2eMac, wps = "11111111"),
            WifiRecord(ssid = "Home", pass = "pw12345678", mac = e2eMac, wps = "22222222")
        )
        val on = ArrayList<WifiRecord>()
        val result = VaultLogic.importInto(on, records, true, true)
        assertEquals(1, on.size)
        assertEquals("11111111", on[0].wps)
        assertEquals(1, result.updated)
        // with the merge option OFF the Step 2 rule applies: two findings, two records
        val off = ArrayList<WifiRecord>()
        VaultLogic.importInto(off, records.map { it.copy(id = java.util.UUID.randomUUID().toString()) }, true, false)
        assertEquals(2, off.size)
    }

    @Test
    fun e2e_14_theSameWifiQrTwice() {
        val qr = WifiQr.parse("WIFI:T:WPA;S:Home;P:pass123;;")!!
        val on = ArrayList<WifiRecord>()
        VaultLogic.importInto(on, listOf(qr.toRecord(Sources.QR)), true, true)
        val second = VaultLogic.importInto(on, listOf(qr.toRecord(Sources.QR)), true, true)
        assertEquals(1, on.size)
        assertEquals(1, second.updated)
        assertEquals("QR", on[0].source)
        assertEquals("Home", on[0].ssid)
        assertEquals("pass123", on[0].pass)
        // a QR has no MAC, so with the merge option OFF nothing can tell the two apart: two records
        val off = ArrayList<WifiRecord>()
        VaultLogic.importInto(off, listOf(qr.toRecord(Sources.IMAGE_QR)), true, false)
        VaultLogic.importInto(off, listOf(qr.toRecord(Sources.IMAGE_QR)), true, false)
        assertEquals(2, off.size)
        assertEquals("Image QR", off[0].source)
    }

    @Test
    fun e2e_15_csvRowKeepsItsNameWhenPinAndMacAreInvalidAndEmptyRowsAreSkipped() {
        val csv = "ssid,pass,wps,mac,source,timestamp,notes,favorite\n" +
            "Home,pw12345678,12345,AA:BB:CC:DD,Note,5,,false\n" +
            ",,,,,,,"
        val list = ArrayList<WifiRecord>()
        val result = flow(list, csv, Sources.NOTE)
        assertEquals(1, list.size)
        assertEquals(1, result.added)
        assertEquals(listOf("Home", "pw12345678", "", ""), fieldsOf(list[0]))
    }

    @Test
    fun e2e_16_manualEntry() {
        val ok = ManualEntry.check("Home", "pw12345678", "12345670", "aa-bb-cc-dd-ee-ff", savedWps = null)
        assertEquals(null, ok.error)
        assertEquals("12345670", ok.wps)
        assertEquals("AA:BB:CC:DD:EE:FF", ok.mac)
        assertTrue(ManualEntry.check("Home", "pw12345678", "1234567", "", savedWps = null).error != null)
        val list = arrayListOf(WifiRecord(ssid = "Home", mac = "AA:BB:CC:DD:EE:FF"))
        val result = VaultLogic.importInto(
            list, listOf(WifiRecord(ssid = "Home", pass = "pw12345678", mac = ok.mac, source = Sources.MANUAL)), true, true
        )
        assertEquals(1, result.updated)
        assertEquals(0, result.added)
        assertEquals(1, list.size)
        assertEquals("pw12345678", list[0].pass)
    }

    @Test
    fun e2e_17_editThePasswordThenCopyAllAndPasteBack() {
        val list = ArrayList<WifiRecord>()
        flow(list, e2eScan)
        val before = list[0]
        val r = NoteSync.reconcile(
            before.ssid, before.pass, before.wps, before.mac, before.notes,
            before.ssid, "brandnew9", before.wps, before.mac, before.notes
        )
        list[0] = before.copy(ssid = r.ssid, pass = r.pass, wps = r.wps, mac = r.mac, notes = r.notes)
        assertEquals(fourLine(e2eMac, "09236837", "brandnew9", "TP-Link_5722"), list[0].notes)
        val text = NoteParser.formatAll(list)
        assertFalse(text.contains("abc12345"))
        val back = ArrayList<WifiRecord>()
        VaultLogic.importInto(back, VaultLogic.parseAny(text, Sources.NOTE), true, true)
        assertEquals(1, back.size)
        assertEquals(fieldsOf(list[0]), fieldsOf(back[0]))
    }

    @Test
    fun e2e_18_sortingAndScrollRestoreAfterAMergeDeletedARecord() {
        val r1 = WifiRecord(id = "r1", ssid = "Zed", pass = "pwzzzzzz", timestamp = 100)
        val r2 = WifiRecord(id = "r2", ssid = "Alpha", pass = "pwaaaaaa", timestamp = 200)
        val r3 = WifiRecord(id = "r3", ssid = "zed", pass = "pwzzzzzz", mac = "AA:BB:CC:DD:EE:FF", timestamp = 300)
        val list = ArrayList<WifiRecord>()
        VaultLogic.importInto(list, listOf(r1, r2, r3), true, true)
        assertEquals(listOf("r1", "r2"), list.map { it.id }) // r3 was merged into r1, which keeps its id
        val az = SavedSort.sort(list, SavedSort.AZ)
        assertEquals(listOf("r2", "r1"), az.map { it.id })
        assertEquals(az, SavedSort.sort(list.reversed(), SavedSort.AZ))
        val time = SavedSort.sort(list, SavedSort.TIME)
        assertEquals(listOf("r1", "r2"), time.map { it.id }) // the merge kept the newer time
        assertEquals(time, SavedSort.sort(list.reversed(), SavedSort.TIME))
        // the scroll anchor was the record that no longer exists
        assertEquals(1, resolveRestoreIndex(az.map { it.id }, "r3", 5))
        assertEquals(0, resolveRestoreIndex(az.map { it.id }, "r3", 0))
    }

    @Test
    fun e2e_19_olderLooserDataDoesNotCrashAndLosesNoRecord() {
        // an old backup text and an old CSV: the 4-digit PIN becomes blank, the dashed MAC is normalized
        val txt = "SSID: Old\nPASS: pw12345678\nWPS: 1234\nMAC: aa-bb-cc-dd-ee-ff"
        val csv = "ssid,pass,wps,mac\nOld2,pw12345678,1234,aa-bb-cc-dd-ee-ff"
        for (text in listOf(txt, csv)) {
            val list = ArrayList<WifiRecord>()
            flow(list, text, Sources.NOTE)
            assertEquals(1, list.size)
            assertEquals("", list[0].wps)
            assertEquals("AA:BB:CC:DD:EE:FF", list[0].mac)
            assertEquals("pw12345678", list[0].pass)
        }
        // records already stored with older data stay as they are until something touches them
        val legacy = WifiRecord(
            ssid = "H", mac = "aa-bb-cc-dd-ee-ff", wps = "1234",
            notes = fourLine("AA:BB:CC:DD:EE:FF", "", "x", "H") + "\n" + fourLine("AA:BB:CC:DD:EE:FF", "", "y", "H")
        )
        val list = arrayListOf(legacy)
        assertEquals(0, VaultLogic.mergeSaved(list))
        assertEquals(2, SavedSort.sort(list + WifiRecord(ssid = "Z"), SavedSort.AZ).size)
        // a new scan of the same access point is found as a duplicate and the two note blocks become one
        VaultLogic.importInto(list, listOf(WifiRecord(ssid = "H", mac = "AA:BB:CC:DD:EE:FF")), true, true)
        assertEquals(1, list.size)
        assertEquals("1234", list[0].wps)
        assertEquals("aa-bb-cc-dd-ee-ff", list[0].mac) // a stored value is never repaired
        assertEquals(1, list[0].notes.lines().count { it.startsWith("MAC ADD") })
        assertEquals(1, list[0].notes.lines().count { it.startsWith("WPA PSK") })
    }

    private fun bulkRecords(): List<WifiRecord> {
        val incoming = ArrayList<WifiRecord>()
        // 6 copies of one record: 1 stays, 5 are exact duplicates (same MAC, same PIN)
        repeat(6) { incoming.add(WifiRecord(ssid = "Exact", pass = "pwexact01", wps = "10000000", mac = "AA:00:00:00:00:00")) }
        // 4 pairs with the same MAC and different PINs (different names and passwords): 8 stay
        for (k in 1..4) {
            incoming.add(WifiRecord(ssid = "Pa$k", pass = "ppa0000$k", wps = "2000000$k", mac = "BB:00:00:00:00:0$k"))
            incoming.add(WifiRecord(ssid = "Pb$k", pass = "ppb0000$k", wps = "3000000$k", mac = "BB:00:00:00:00:0$k"))
        }
        // 3 pairs with the same name and password (the second one has a MAC): 3 stay
        for (k in 1..3) {
            incoming.add(WifiRecord(ssid = "Q$k", pass = "pq00000$k"))
            incoming.add(WifiRecord(ssid = "Q$k", pass = "pq00000$k", mac = "CC:00:00:00:00:0$k"))
        }
        // 10 different records: 10 stay
        for (k in 1..10) incoming.add(WifiRecord(ssid = "Uniq$k", pass = "puniq$k"))
        return incoming
    }

    @Test
    fun e2e_20_bulkLikeSequenceOfThirtyRecords() {
        val incoming = bulkRecords()
        assertEquals(30, incoming.size) // 6 + 8 + 6 + 10
        val list = ArrayList<WifiRecord>()
        val result = VaultLogic.importInto(list, incoming, true, true)
        // by hand: 1 (Exact) + 8 (pairs with different PINs) + 3 (merged name+password pairs) + 10 = 22
        assertEquals(22, list.size)
        assertEquals(22, result.added)
        assertEquals(8, result.updated) // 5 exact duplicates + 3 name+password merges
        assertEquals(30, result.found)
    }

    @Test
    fun e2e_21_runningThePipelineAgainOnTheCopyAllTextChangesNothing() {
        val list = ArrayList<WifiRecord>()
        VaultLogic.importInto(list, bulkRecords(), true, true)
        val before = list.map { fieldsOf(it) }.toSet()
        val again = VaultLogic.importInto(list, VaultLogic.parseAny(NoteParser.formatAll(list), Sources.NOTE), true, true)
        assertEquals(22, list.size)
        assertEquals(0, again.added)
        assertEquals(before, list.map { fieldsOf(it) }.toSet())
    }

    @Test
    fun mergeKeepsTheSourceImage() {
        val withPicture = WifiRecord(
            ssid = "Home", pass = "12345678", mac = "AA:BB:CC:DD:EE:FF",
            imageUri = "content://media/1", imageName = "shot1.png"
        )
        val withoutPicture = WifiRecord(ssid = "Home", pass = "12345678")

        // The fuller record has the picture; it survives.
        val merged = VaultLogic.mergeKeepingMore(withoutPicture, withPicture)
        assertEquals("content://media/1", merged.imageUri)
        assertEquals("shot1.png", merged.imageName)

        // A record that already has a picture never has it replaced by another one.
        val other = WifiRecord(
            ssid = "Home", pass = "12345678",
            imageUri = "content://media/2", imageName = "shot2.png"
        )
        assertEquals("content://media/1", VaultLogic.mergeKeepingMore(withPicture, other).imageUri)
    }

    // ---------- Step 9: the Details page's Save, in one place ----------

    private val fourLineBlock =
        "MAC ADD: AA:BB:CC:DD:EE:FF\nWPS PIN: 12345678\nWPA PSK: secret123\nAP SSID: Home"

    @Test
    fun submitSavesAFourLineBlockPastedOnlyIntoTheNotes() {
        // Every main field is still empty: the block in the Notes is the record.
        val s = ManualEntry.submit("", "", "", "", fourLineBlock, openNotes = "")
        assertEquals(null, s.error)
        assertEquals("Home", s.ssid)
        assertEquals("secret123", s.pass)
        assertEquals("12345678", s.wps)
        assertEquals("AA:BB:CC:DD:EE:FF", s.mac)
        assertEquals(fourLineBlock, s.notes)
        assertEquals(emptyList<String>(), s.rejected)
    }

    @Test
    fun submitRefusesAnEmptyPage() {
        assertEquals(ManualEntry.MSG_EMPTY, ManualEntry.submit("", "", "", "", "", "").error)
    }

    @Test
    fun submitRefusesABadMacTypedInTheField() {
        assertEquals(
            ManualEntry.MSG_MAC,
            ManualEntry.submit("Home", "secret123", "", "AA:BB:CC:DD:EE", "", openNotes = "").error
        )
    }

    @Test
    fun submitLetsTheFieldWinOverItsNoteLine() {
        val open = "MAC ADD: Not found\nWPS PIN: Not found\nWPA PSK: p1\nAP SSID: Old"
        val typed = "MAC ADD: Not found\nWPS PIN: Not found\nWPA PSK: p1\nAP SSID: Other"
        val s = ManualEntry.submit(
            ssid = "New", pass = "p1", wps = "", mac = "",
            notes = typed, openNotes = open,
            savedSsid = "Old", savedPass = "p1"
        )
        assertEquals(null, s.error)
        assertEquals("New", s.ssid)
        assertEquals(
            "MAC ADD: Not found\nWPS PIN: Not found\nWPA PSK: p1\nAP SSID: New",
            s.notes
        )
    }

    @Test
    fun submitReadsBackAValidPinTypedOnlyInTheNotes() {
        val open = "MAC ADD: Not found\nWPS PIN: Not found\nWPA PSK: pw1\nAP SSID: Home"
        val typed = "MAC ADD: Not found\nWPS PIN: 09236837\nWPA PSK: pw1\nAP SSID: Home"
        val s = ManualEntry.submit(
            ssid = "Home", pass = "pw1", wps = "", mac = "",
            notes = typed, openNotes = open,
            savedSsid = "Home", savedPass = "pw1"
        )
        assertEquals(null, s.error)
        assertEquals("09236837", s.wps)
        assertEquals(emptyList<String>(), s.rejected)
    }

    @Test
    fun submitKeepsAnOldPinThatIsNotChanged() {
        // An old record may hold a PIN that would not pass today's rule; leaving it alone saves fine.
        val s = ManualEntry.submit(
            ssid = "Home", pass = "pw1", wps = "1234", mac = "",
            notes = "", openNotes = "", savedSsid = "Home", savedPass = "pw1", savedWps = "1234"
        )
        assertEquals(null, s.error)
        assertEquals("1234", s.wps)
    }

    // ---------- Step 10: the Termux / Pixiewps screenshot ----------

    /** The lines that screenshot prints, in the order they appear (terminal chrome left out). */
    private val termuxPixiewps = listOf(
        "E9DC2",
        "[P] AuthKey: CB7F0B68D762D28926853BEDF0DFB7CF4CA1B2529EDB662857F57CC4E0605F33",
        "[*] Received WPS Message M3",
        "[P] E-Hash1: 891536F342530B3363BFF6BD686635A7BC34AAE2C4CB3EADAA900E6E67717215D",
        "[P] E-Hash2: 270C65ED6E9AD01ED6198C665376308C64FD5A7F9DA00DB07E75519D22F5F6E8",
        "[*] Sending WPS Message M4...",
        "[*] Received WSC NACK",
        "[-] Error: wrong PIN code",
        "[*] Running Pixiewps...",
        "Pixiewps 1.4",
        "[?] Mode:     1 (RT/MT/CL)",
        "[*] Seed N1:  0x3d4b3a6c",
        "[*] Seed ES1: 0xa65e6d4e",
        "[*] Seed ES2: 0x0699dce1",
        "[*] PSK1:     9b7e040d0d6d2088d75294343bbdaa9bdb",
        "[*] PSK2:     d563704cd0a651e2d7e6d729f61eee4a",
        "[*] ES1:      bcb5bbc9abf6f9a2854c9aee7722",
        "[*] ES2:      d77bd44307e7a06ea0ea50967f44e6b9",
        "[+] WPS pin:  20560584",
        "[*] Time taken: 0 s 175 ms",
        "[*] Trying PIN '20560584'...",
        "[*] Scanning...",
        "[*] Associating with AP...",
        "[+] Associated with 50:D4:F7:AC:B9:EC (ESSID: Kamal (Nedasa))",
        "[*] Sending EAPOL Start...",
        "[*] Received Identity Request",
        "[*] Sending Identity Response...",
        "[*] Received WPS Message M1",
        "[*] Received WPS Message M2",
        "[*] Received WPS Message M3",
        "[*] Received WPS Message M4",
        "[*] Received WPS Message M5",
        "[+] The first half of the PIN is valid",
        "[*] Received WPS Message M6",
        "[*] Received WPS Message M7",
        "[+] WPS PIN: '20560584'",
        "[+] AP SSID: 'Kamal (Nedasa)'"
    )

    @Test
    fun termuxPixiewpsScreenshotGivesMacPinAndName() {
        val records = NoteParser.parse(termuxPixiewps.joinToString("\n"), Sources.OCR)
        assertEquals(1, records.size)
        assertEquals("50:D4:F7:AC:B9:EC", records[0].mac)
        assertEquals("20560584", records[0].wps)
        assertEquals("Kamal (Nedasa)", records[0].ssid)
        // That run never printed a WPA PSK, so there is no password to save.
        assertEquals("", records[0].pass)
        assertEquals(
            "MAC ADD: 50:D4:F7:AC:B9:EC\n" +
                "WPS PIN: 20560584\n" +
                "WPA PSK: Not found\n" +
                "AP SSID: Kamal (Nedasa)",
            records[0].notes
        )
    }

    @Test
    fun termuxTextWithThePskLineFillsTheFourthLineToo() {
        val text = (termuxPixiewps + "[+] WPA PSK: 'amir1234'").joinToString("\n")
        val records = NoteParser.parse(text, Sources.OCR)
        assertEquals(1, records.size)
        assertEquals("amir1234", records[0].pass)
        assertEquals(
            "MAC ADD: 50:D4:F7:AC:B9:EC\n" +
                "WPS PIN: 20560584\n" +
                "WPA PSK: amir1234\n" +
                "AP SSID: Kamal (Nedasa)",
            records[0].notes
        )
    }

    // ---------- Step 11: MAC detection on the real screenshots ----------

    @Test
    fun termuxMacWithAnOcrMistakeStillGivesTheRightMac() {
        // OCR often reads a 0 as O. Only O/o, l/I/| and S/s may be corrected, at most 3 per MAC.
        val text = "[+] Associated with 5O:D4:F7:AC:B9:EC (ESSID: Kamal (Nedasa))"
        val records = NoteParser.parse(text, Sources.OCR)
        assertEquals(1, records.size)
        assertEquals("50:D4:F7:AC:B9:EC", records[0].mac)
        assertEquals("MAC ADD: 50:D4:F7:AC:B9:EC", records[0].notes.lines()[0])
    }

    @Test
    fun wpsAppScreenshotKeepsTheDialogMacAndIgnoresTheListBehindIt() {
        // The dialog prints "MAC = ..."; the network list behind it shows other MACs that must not
        // be used. "SSID" appears twice (behind and inside the dialog), and the documented rule is
        // that a key appearing a second time starts a new record, so the name-only line is its own
        // record; only one record carries the MAC and the other values.
        val text = listOf(
            "WPSApp Pro",
            "NETWORKS  DEVICES  CHANNELS",
            "WPS Filter",
            "INFORMATION",
            "SSID: ANWAR WIFI",
            "SUCCESSFUL CONNECTION",
            "(VULNERABLE NETWORK)",
            "SSID = ANWAR WIFI",
            "MAC = F0:A7:31:1C:B2:46",
            "PIN = 82381301",
            "KEY = 135436789a",
            "Share  Copy  Rate",
            "Fiver Line",
            "C0:B1:01:D8:23:B4",
            "MODERN FARMECY",
            "40:ED:00:3E:87:1E"
        ).joinToString("\n")

        val records = NoteParser.parse(text, Sources.OCR)
        assertEquals(2, records.size)
        val full = records.first { it.mac.isNotEmpty() }
        assertEquals("F0:A7:31:1C:B2:46", full.mac)
        assertEquals("ANWAR WIFI", full.ssid)
        assertEquals("82381301", full.wps)
        assertEquals("135436789a", full.pass)
        // The two MACs of the list behind the dialog are never picked up.
        assertEquals(1, records.count { it.mac.isNotEmpty() })
    }

    @Test
    fun hexDumpsAloneNeverBecomeAMac() {
        // The first half of the Termux run (before associating) prints only hex hashes and seeds.
        val text = listOf(
            "[P] AuthKey: CB7F0B68D762D28926853BEDF0DFB7CF4CA1B2529EDB662857F57CC4E0605F33",
            "[P] E-Hash1: 891536F342530B3363BFF6BD686635A7BC34AAE2C4CB3EADAA900E6E67717215D",
            "[P] E-Hash2: 270C65ED6E9AD01ED6198C665376308C64FD5A7F9DA00DB07E75519D22F5F6E8",
            "[*] PSK1:     9b7e040d0d6d2088d75294343bbdaa9bdb",
            "[*] Seed N1:  0x3d4b3a6c",
            "[*] Seed ES1: 0xa65e6d4e"
        ).joinToString("\n")
        assertTrue(NoteParser.parse(text, Sources.OCR).isEmpty())
    }

    @Test
    fun aLabelledMacWithASpaceAfterEachColonIsStillRead() {
        // OCR often keeps a space after every colon of a terminal line.
        val spaced = NoteParser.parse(
            "[+] Associated with 50: D4: F7: AC: B9: EC (ESSID: Kamal (Nedasa))",
            Sources.OCR
        )
        assertEquals(1, spaced.size)
        assertEquals("50:D4:F7:AC:B9:EC", spaced[0].mac)

        val labelled = NoteParser.parse("MAC ADD: F0: A7: 31: 1C: B2: 46", Sources.NOTE)
        assertEquals(1, labelled.size)
        assertEquals("F0:A7:31:1C:B2:46", labelled[0].mac)
    }

    @Test
    fun theSpaceToleranceStillRefusesDatesAAndASeventhGroup() {
        // A date, a time and a MAC label followed by a seventh group stay Not found.
        assertEquals("", Fields.parseMacValue("2025-11-26 10:00"))
        assertEquals("", Fields.parseMacValue("10:30:45 2025-11-26"))
        assertEquals("", Fields.parseMacValue("AA BB CC DD EE FF 00"))
        assertEquals("", Fields.parseMacValue("AA:BB:CC:DD:EE:FF:00"))
        // A MAC whose grouping is broken by a missing separator is still never repaired.
        assertEquals("", Fields.parseMacValue("50:D4:F7AC:B9:EC"))
    }

    @Test
    fun aShortenedFourLineBlockKeepsItsMac() {
        // Pasting only the MAC and PIN lines of the four-line note used to drop the MAC, because the
        // note parser knew "MAC:" and "MAC ADDRESS:" but not the app's own "MAC ADD:".
        val text = listOf("MAC ADD: F0:A7:31:1C:B2:46", "WPS PIN: 12345678").joinToString("\n")
        val records = NoteParser.parse(text, Sources.NOTE)
        assertEquals(1, records.size)
        assertEquals("F0:A7:31:1C:B2:46", records[0].mac)
        assertEquals("12345678", records[0].wps)
    }

    // ---------- connecting the phone to a Wi-Fi QR code ----------

    @Test
    fun qrConnect_plainWpa2IsReady() {
        val d = WifiConnect.plan(WifiQr.parse("WIFI:T:WPA;S:HomeNet;P:12345678;;")!!)
        assertTrue(d.ok)
        assertEquals("", d.message)
        assertEquals(WifiConnectPlan("HomeNet", "12345678", WifiConnect.WPA2, false), d.plan)
    }

    @Test
    fun qrConnect_wpa3AndSaeUseWpa3Passphrase() {
        val sae = WifiConnect.plan(WifiQr.parse("WIFI:T:SAE;S:HomeNet;P:12345678;;")!!)
        assertEquals(WifiConnect.WPA3, sae.plan?.kind)
        val wpa3 = WifiConnect.plan(WifiQr.parse("WIFI:T:WPA3;S:HomeNet;P:12345678;;")!!)
        assertEquals(WifiConnect.WPA3, wpa3.plan?.kind)
    }

    @Test
    fun qrConnect_openNetworkHasNoPassword() {
        val d = WifiConnect.plan(WifiQr.parse("WIFI:T:nopass;S:Cafe;P:ignored;;")!!)
        assertEquals(WifiConnectPlan("Cafe", "", WifiConnect.OPEN, false), d.plan)
    }

    @Test
    fun qrConnect_missingTypeUsesThePasswordItHas() {
        val open = WifiConnect.plan(WifiQr.parse("WIFI:S:Lobby;;")!!)
        assertEquals(WifiConnectPlan("Lobby", "", WifiConnect.OPEN, false), open.plan)
        val keyed = WifiConnect.plan(WifiQr.parse("WIFI:S:Lobby;P:12345678;;")!!)
        assertEquals(WifiConnect.WPA2, keyed.plan?.kind)
    }

    @Test
    fun qrConnect_hiddenAndEnhancedOpenAreKept() {
        val hidden = WifiConnect.plan(WifiQr.parse("WIFI:T:WPA;S:Secret;P:12345678;H:true;;")!!)
        assertEquals(WifiConnectPlan("Secret", "12345678", WifiConnect.WPA2, true), hidden.plan)
        val owe = WifiConnect.plan(WifiQr.parse("WIFI:T:OWE;S:OpenButSafe;;")!!)
        assertEquals(WifiConnectPlan("OpenButSafe", "", WifiConnect.OWE, false), owe.plan)
    }

    @Test
    fun qrConnect_wepAndEnterpriseAreRefusedWithAReason() {
        val wep = WifiConnect.plan(WifiQr.parse("WIFI:T:WEP;S:Old;P:12345;;")!!)
        assertFalse(wep.ok)
        assertNull(wep.plan)
        assertTrue(wep.message.contains("WEP"))
        val eap = WifiConnect.plan(WifiQr.parse("WIFI:T:WPA2-EAP;S:Office;P:whatever1;;")!!)
        assertFalse(eap.ok)
        assertTrue(eap.message.contains("enterprise"))
    }

    @Test
    fun qrConnect_badPasswordIsRefusedNeverGuessed() {
        val short = WifiConnect.plan(WifiQr.parse("WIFI:T:WPA;S:HomeNet;P:1234567;;")!!)
        assertFalse(short.ok)
        assertTrue(short.message.contains("8 to 63"))
        val rawKey = WifiConnect.plan(WifiQr.parse("WIFI:T:WPA;S:HomeNet;P:" + "ab12".repeat(16) + ";;")!!)
        assertFalse(rawKey.ok)
        assertTrue(rawKey.message.contains("64-character"))
        val long = WifiConnect.plan(WifiQr.parse("WIFI:T:WPA;S:HomeNet;P:" + "x".repeat(64) + ";;")!!)
        assertFalse(long.ok)
        assertTrue(long.message.contains("8 to 63"))
        val empty = WifiConnect.plan(WifiQr.parse("WIFI:T:WPA;S:HomeNet;;")!!)
        assertFalse(empty.ok)
        assertTrue(empty.message.contains("no password"))
    }

    @Test
    fun qrConnect_longNameIsRefused() {
        val d = WifiConnect.plan(WifiQr.parse("WIFI:T:WPA;S:" + "n".repeat(33) + ";P:12345678;;")!!)
        assertFalse(d.ok)
        assertTrue(d.message.contains("too long"))
    }

    // ---------- result card details and type label ----------

    @Test
    fun qrTypeLabelsAreShortAndReadable() {
        assertEquals("WPA", WifiQr.parse("WIFI:T:WPA;S:A;P:12345678;;")!!.typeLabel())
        assertEquals("WPA2", WifiQr.parse("WIFI:T:WPA2;S:A;P:12345678;;")!!.typeLabel())
        assertEquals("WPA3", WifiQr.parse("WIFI:T:SAE;S:A;P:12345678;;")!!.typeLabel())
        assertEquals("WPA3", WifiQr.parse("WIFI:T:WPA3;S:A;P:12345678;;")!!.typeLabel())
        assertEquals("WEP", WifiQr.parse("WIFI:T:WEP;S:A;P:12345;;")!!.typeLabel())
        assertEquals("Open", WifiQr.parse("WIFI:T:nopass;S:A;;")!!.typeLabel())
        assertEquals("Open", WifiQr.parse("WIFI:S:A;;")!!.typeLabel())
        assertEquals("WPA/WPA2", WifiQr.parse("WIFI:S:A;P:12345678;;")!!.typeLabel())
        assertEquals("Enhanced Open", WifiQr.parse("WIFI:T:OWE;S:A;;")!!.typeLabel())
        assertEquals("WPA2-EAP", WifiQr.parse("WIFI:T:WPA2-EAP;S:A;P:whatever1;;")!!.typeLabel())
    }

    @Test
    fun wifiDetailsLinesShowNameTypePasswordAndOnlyTheExtraFieldsItHas() {
        assertEquals(
            listOf("Network Name: Net lagbo?", "Type: WPA", "Password: 123454321"),
            WifiDetails.lines("Net lagbo?", "WPA", "123454321")
        )
        assertEquals(
            listOf(
                "Network Name: Kamal", "Type: WPA", "Password: 12345678",
                "WPS PIN: 09236837", "MAC: AA:BB:CC:DD:EE:FF"
            ),
            WifiDetails.lines("Kamal", "WPA", "12345678", "09236837", "AA:BB:CC:DD:EE:FF")
        )
        assertEquals("Network Name: Cafe\nType: Open\nPassword: (none)", WifiDetails.text("Cafe", "Open", ""))
        // A Termux / scan screenshot can have no name or no password: the card never shows a blank.
        assertEquals(
            listOf("Network Name: (not found)", "Type: Unknown", "Password: (none)", "MAC: AA:BB:CC:DD:EE:FF"),
            WifiDetails.lines("", "Unknown", "", "", "AA:BB:CC:DD:EE:FF")
        )
    }

    @Test
    fun qrConnect_aScreenshotWithoutNameOrPasswordIsRefusedWithAReason() {
        val noName = WifiConnect.plan(WifiQr("", "12345678", "WPA", false))
        assertFalse(noName.ok)
        assertTrue(noName.message.contains("No network name"))
        val noPass = WifiConnect.plan(WifiQr("Kamal", "", "WPA", false))
        assertFalse(noPass.ok)
        assertTrue(noPass.message.contains("no password"))
    }

    // ---------- one-click save (PhoneSave) ----------

    @Test
    fun phoneSave_planUsesWpa2AndRefusesWhatAndroidCannotAdd() {
        val ok = PhoneSave.plan(WifiRecord(ssid = "Home", pass = "12345678"))
        assertTrue(ok.ok)
        assertEquals(WifiConnect.WPA2, ok.plan!!.kind)
        assertEquals("Home", ok.plan!!.ssid)
        assertEquals("12345678", ok.plan!!.pass)

        val noPass = PhoneSave.plan(WifiRecord(ssid = "Home", pass = ""))
        assertFalse(noPass.ok)
        assertEquals(PhoneSave.NO_PASSWORD_MESSAGE, noPass.message)

        val noName = PhoneSave.plan(WifiRecord(ssid = "", pass = "12345678"))
        assertFalse(noName.ok)
        assertEquals(PhoneSave.NO_NAME_MESSAGE, noName.message)

        assertFalse(PhoneSave.plan(WifiRecord(ssid = "Home", pass = "1234")).ok)
        assertFalse(PhoneSave.plan(WifiRecord(ssid = "Home", pass = "a".repeat(64))).ok)
        assertFalse(PhoneSave.plan(WifiRecord(ssid = "n".repeat(33), pass = "12345678")).ok)
    }

    @Test
    fun phoneSave_bucketsSplitSavedUnsavedAndUnrecognized() {
        val a = WifiRecord(id = "a", ssid = "Home", pass = "12345678")
        val b = WifiRecord(id = "b", ssid = "Office", pass = "abcdefgh")
        val c = WifiRecord(id = "c", ssid = "Cafe", pass = "")
        val d = WifiRecord(id = "d", ssid = "Home", pass = "87654321")
        val e = WifiRecord(id = "e", ssid = "Short", pass = "123")

        val r = PhoneSave.buckets(listOf(a, b, c, d, e), setOf("Home"))
        assertEquals(listOf("a", "d"), r.saved.map { it.id })
        assertEquals(listOf("b"), r.unsaved.map { it.id })
        assertEquals(listOf("c", "e"), r.unrecognized.map { it.record.id })
        assertEquals(PhoneSave.NO_PASSWORD_MESSAGE, r.unrecognized[0].reason)
        assertTrue(r.unrecognized[1].reason.contains("8 to 63"))
        assertEquals(listOf("Office"), r.plans.map { it.ssid })
    }

    @Test
    fun phoneSave_sendsOnePlanPerNameAndOnlyUnsavedNetworks() {
        val a = WifiRecord(id = "a", ssid = "Home", pass = "12345678")
        val b = WifiRecord(id = "b", ssid = "Home", pass = "12345679")
        val c = WifiRecord(id = "c", ssid = "Cafe", pass = "")
        val r = PhoneSave.buckets(listOf(a, b, c), emptySet())
        assertEquals(listOf("a", "b"), r.unsaved.map { it.id })
        assertEquals(1, r.plans.size)
        assertEquals("Home", r.plans[0].ssid)
        assertEquals("12345678", r.plans[0].pass)
        assertTrue(r.saved.isEmpty())

        // A saved name is never sent again, and a name without a password never becomes "open".
        val again = PhoneSave.buckets(listOf(a, b, c), setOf("Home"))
        assertTrue(again.plans.isEmpty())
        assertTrue(again.unsaved.isEmpty())
        assertEquals(2, again.saved.size)
    }

    @Test
    fun phoneSave_resultCodesDecideWhichNetworksWereSaved() {
        assertTrue(PhoneSave.savedFromCodes(null, 2).all { it })
        assertEquals(
            listOf(true, false, true),
            PhoneSave.savedFromCodes(
                listOf(PhoneSave.RESULT_SUCCESS, PhoneSave.RESULT_FAILED, PhoneSave.RESULT_ALREADY_EXISTS),
                3
            ).toList()
        )
        // No list at all: the user accepted the dialog, so every network counts as saved.
        assertTrue(PhoneSave.savedFromCodes(emptyList(), 2).all { it })
        // A short list: a network without a code does not count as saved.
        assertEquals(
            listOf(true, false),
            PhoneSave.savedFromCodes(listOf(PhoneSave.RESULT_SUCCESS), 2).toList()
        )
        // Extra codes are ignored.
        assertEquals(listOf(true), PhoneSave.savedFromCodes(listOf(0, 0), 1).toList())
        // A rejected entry (RESULT_CANCELED = -1) does not count as saved.
        assertEquals(listOf(false), PhoneSave.savedFromCodes(listOf(-1), 1).toList())
    }

    @Test
    fun phoneSave_batchesSplitThePlansIntoGroupsOfFive() {
        assertEquals(5, PhoneSave.MAX_PER_DIALOG)
        val plans = (1..12).map { WifiConnectPlan("Net$it", "12345678", WifiConnect.WPA2, false) }
        val batches = PhoneSave.batches(plans)
        assertEquals(listOf(5, 5, 2), batches.map { it.size })
        assertEquals(plans, batches.flatten())
        // Exactly five fit in one dialog; six need two.
        assertEquals(listOf(5), PhoneSave.batches(plans.take(5)).map { it.size })
        assertEquals(listOf(5, 1), PhoneSave.batches(plans.take(6)).map { it.size })
        assertTrue(PhoneSave.batches(emptyList()).isEmpty())
    }

    @Test
    fun phoneSave_suggestionsCountAsSavedOnlyOnSuccessOrDuplicate() {
        // Values of WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS / _ERROR_ADD_DUPLICATE.
        assertEquals(0, PhoneSave.SUGGEST_SUCCESS)
        assertEquals(3, PhoneSave.SUGGEST_DUPLICATE)
        assertTrue(PhoneSave.suggestionsSaved(PhoneSave.SUGGEST_SUCCESS))
        assertTrue(PhoneSave.suggestionsSaved(PhoneSave.SUGGEST_DUPLICATE))
        // Any other answer from Android (not allowed, too many, invalid, internal, or -1 when the
        // call itself failed) means the networks are not saved.
        assertFalse(PhoneSave.suggestionsSaved(1))
        assertFalse(PhoneSave.suggestionsSaved(2))
        assertFalse(PhoneSave.suggestionsSaved(4))
        assertFalse(PhoneSave.suggestionsSaved(6))
        assertFalse(PhoneSave.suggestionsSaved(7))
        assertFalse(PhoneSave.suggestionsSaved(-1))
    }

    // ---------- app update check (AppUpdate / UpdateManager) ----------

    @Test
    fun update_comparesTheRemoteVersionWithTheApp() {
        // The build number decides when both sides have one.
        assertTrue(AppUpdate.isNewer(AppVersion("2.1", 12), AppVersion("2.0", 11)))
        assertFalse(AppUpdate.isNewer(AppVersion("2.0", 11), AppVersion("2.1", 12)))
        assertFalse(AppUpdate.isNewer(AppVersion("2.1", 12), AppVersion("2.1", 12)))
        assertFalse(AppUpdate.isNewer(AppVersion("2.0", 11), AppVersion("2.1", 11)))
        // Without a build number the version names are compared part by part.
        assertTrue(AppUpdate.isNewer(AppVersion("2.10", 0), AppVersion("2.9", 0)))
        assertFalse(AppUpdate.isNewer(AppVersion("2.0", 0), AppVersion("2.1", 12)))
        assertTrue(AppUpdate.isNewer(AppVersion("3.0", 0), AppVersion("2.1", 12)))
        assertEquals(0, AppUpdate.compareNames("2.1", "2.1.0"))
        assertTrue(AppUpdate.compareNames("2.1.1", "2.1") > 0)
    }

    @Test
    fun update_parsesTheVersionFileOfTheRelease() {
        assertEquals(AppVersion("2.1", 12), UpdateManager.parseVersionFile("""{"versionName":"2.1","versionCode":12}"""))
        assertEquals(AppVersion("3.0.1", 130), UpdateManager.parseVersionFile("""{"versionCode":130,"versionName":"3.0.1"}"""))
        // A build number and a name are both needed.
        assertNull(UpdateManager.parseVersionFile("""{"versionName":"2.1"}"""))
        assertNull(UpdateManager.parseVersionFile("""{"versionCode":12}"""))
        assertNull(UpdateManager.parseVersionFile("""{"versionName":"","versionCode":12}"""))
        assertNull(UpdateManager.parseVersionFile("""{"versionName":"2.1","versionCode":0}"""))
        // The GitHub "not found" page and other text are not a version file.
        assertNull(UpdateManager.parseVersionFile("Not Found"))
        assertNull(UpdateManager.parseVersionFile(""))
    }

    @Test
    fun update_linksPointAtTheLatestRelease() {
        assertEquals(
            "https://github.com/zylisor/WifiVault/releases/latest/download/version.json",
            UpdateManager.VERSION_URL
        )
        assertEquals(
            "https://github.com/zylisor/WifiVault/releases/latest/download/app-debug.apk",
            UpdateManager.APK_URL
        )
    }

    // ---------- newer screenshot updates the password (2.11) ----------

    @Test
    fun screenshotDate_readsTheDateFromTheFileName() {
        val a = ScreenshotDate.fromName("Screenshot_2025-03-15-10-20-30.png")
        val b = ScreenshotDate.fromName("Screenshot_2026-01-02-08-00-00.png")
        assertTrue(a > 0L)
        assertTrue(b > a)
        assertEquals(
            ScreenshotDate.fromName("Screenshot_20250315_102030.jpg"),
            ScreenshotDate.fromName("Screenshot_2025-03-15-10-20-30.jpg")
        )
        assertEquals(0L, ScreenshotDate.fromName("photo.png"))
        assertEquals(0L, ScreenshotDate.fromName(""))
        // An impossible date is not used.
        assertEquals(0L, ScreenshotDate.fromName("Screenshot_2025-13-40-10-20-30.png"))
    }

    @Test
    fun screenshotImport_newerScreenshotUpdatesThePasswordOfTheSameWifi() {
        val old = WifiRecord(ssid = "Home", pass = "oldpass123", source = Sources.OCR)
        val list = mutableListOf(old)
        val newer = WifiRecord(ssid = "home", pass = "newpass456", source = Sources.OCR)
        val result = VaultLogic.importFromScreenshots(list, listOf(newer), fillMissingWps = true)
        assertEquals(0, result.added)
        assertEquals(1, result.updated)
        assertEquals(1, list.size)
        assertEquals(old.id, list[0].id)
        assertEquals("newpass456", list[0].pass)
        assertEquals("home", list[0].ssid)
    }

    @Test
    fun screenshotImport_aBlankOrNotFoundValueNeverErasesTheOldOne() {
        val old = WifiRecord(
            ssid = "Home", pass = "oldpass123", wps = "12345678", mac = "AA:BB:CC:DD:EE:FF",
            source = Sources.OCR
        )
        val list = mutableListOf(old)
        val newer = WifiRecord(ssid = "Home", pass = "", wps = "Not found", mac = "", source = Sources.OCR)
        VaultLogic.importFromScreenshots(list, listOf(newer), fillMissingWps = true)
        assertEquals(1, list.size)
        assertEquals("oldpass123", list[0].pass)
        assertEquals("12345678", list[0].wps)
        assertEquals("AA:BB:CC:DD:EE:FF", list[0].mac)
    }

    @Test
    fun screenshotImport_twoDifferentMacesStayTwoRecords() {
        val old = WifiRecord(ssid = "Home", pass = "oldpass123", mac = "AA:BB:CC:DD:EE:01", source = Sources.OCR)
        val list = mutableListOf(old)
        val other = WifiRecord(ssid = "Home", pass = "otherpass1", mac = "AA:BB:CC:DD:EE:02", source = Sources.OCR)
        val result = VaultLogic.importFromScreenshots(list, listOf(other), fillMissingWps = true)
        assertEquals(1, result.added)
        assertEquals(2, list.size)
        assertEquals("oldpass123", list[0].pass)
    }

    @Test
    fun screenshotImport_oldestFirstThenNewestGivesTheNewestPassword() {
        val list = mutableListOf<WifiRecord>()
        // The two screenshots are read in date order: the older one first, the newer one last.
        val older = WifiRecord(ssid = "Home", pass = "passold11", source = Sources.OCR)
        val newer = WifiRecord(ssid = "Home", pass = "passnew22", source = Sources.OCR)
        VaultLogic.importFromScreenshots(list, listOf(older, newer), fillMissingWps = true)
        assertEquals(1, list.size)
        assertEquals("passnew22", list[0].pass)
    }

    @Test
    fun screenshotImport_sameMacUpdatesEvenWhenTheNameChanged() {
        val old = WifiRecord(
            ssid = "Old Name", pass = "oldpass123", mac = "AA:BB:CC:DD:EE:FF", source = Sources.OCR
        )
        val list = mutableListOf(old)
        val newer = WifiRecord(
            ssid = "New Name", pass = "newpass456", mac = "aa-bb-cc-dd-ee-ff", source = Sources.OCR
        )
        VaultLogic.importFromScreenshots(list, listOf(newer), fillMissingWps = true)
        assertEquals(1, list.size)
        assertEquals("New Name", list[0].ssid)
        assertEquals("newpass456", list[0].pass)
    }
}
