package com.wifivault.app

import com.wifivault.app.core.NoteParser
import com.wifivault.app.core.NoteSync
import com.wifivault.app.core.VaultLogic
import com.wifivault.app.core.WifiQr
import com.wifivault.app.core.WifiRecord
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
        assertEquals("newpass2", list[0].pass)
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
}
