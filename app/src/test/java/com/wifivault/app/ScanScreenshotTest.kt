package com.wifivault.app

import com.wifivault.app.core.Fields
import com.wifivault.app.core.NoteParser
import com.wifivault.app.core.ScanMerge
import com.wifivault.app.core.ScanText
import com.wifivault.app.core.Sources
import com.wifivault.app.core.WifiRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The text a real OCR engine returns for the Pixiewps screenshot with the wrapped ESSID
 * (MAC 98:DA:C4:7B:5B:86, PIN 80982647, PSK 01924067473, AP SSID "Allah Meherban").
 *
 * The first text below is the engine's own output for that picture, unchanged: it drops the MAC
 * completely and puts the PSK value on the line under its label. The app must still save the three
 * values it can see, and must never invent the one it cannot.
 */
class ScanScreenshotTest {

    /** The engine's output for the picture at its own size. */
    private val firstRead = listOf(
        "7:05 a t?",
        "] Trying PIN '80982647 'm",
        "] Scanningm",
        "] Associating with",
        "[+] Associated with (ESSID:",
        "Allah Meherban)",
        "Sending EAPOL",
        "Received Identity Request",
        "Sending Identity Response...",
        "Received WPS Message MI",
        "The first half of the PIN is valid",
        "WPS PIN: '80982647'",
        "WPA PSK:",
        "' 01924067473 '",
        "AP SSID: ' Allah Meherban'",
        "\$1"
    ).joinToString("\n")

    /**
     * The same picture at twice the size, again exactly as the engine returned it: the PSK value is
     * gone, the MAC is still missing, and the PIN label is now read with a full stop ("WPS PIN.").
     */
    private val secondRead = listOf(
        "Trying PIN '80982647'\".",
        "[+] Associated with (ESSID:",
        "The first half of the PIN is valid",
        "WPS PIN. '80982647'",
        "WPA PSK:",
        "AP SSID: 'Allah Meherban'"
    ).joinToString("\n")

    /** The same picture when the engine does see the MAC. */
    private val readWithMac = listOf(
        "[+] Associated with 98:DA:C4:7B:5B:86 (ESSID:",
        "Allah Meherban)",
        "WPS PIN: '80982647'",
        "WPA PSK: '01924067473'",
        "AP SSID: 'Allah Meherban'"
    ).joinToString("\n")

    @Test
    fun theScreenshotSavesTheThreeValuesItCanSee() {
        val records = NoteParser.parse(firstRead, Sources.OCR)
        assertEquals(1, records.size)
        assertEquals("80982647", records[0].wps)
        assertEquals("01924067473", records[0].pass)
        assertEquals("Allah Meherban", records[0].ssid)
        // The engine never returned the MAC, so it is honestly empty instead of guessed.
        assertEquals("", records[0].mac)
        assertEquals(
            "MAC ADD: Not found\n" +
                "WPS PIN: 80982647\n" +
                "WPA PSK: 01924067473\n" +
                "AP SSID: Allah Meherban",
            records[0].notes
        )
    }

    @Test
    fun aLabelWhoseValueSitsOnTheNextLineIsStillRead() {
        // "WPA PSK:" alone, then "' 01924067473 '" on the line below it (the real engine output).
        val records = NoteParser.parse(firstRead, Sources.OCR)
        assertEquals("01924067473", records[0].pass)
    }

    @Test
    fun theSecondReadFillsTheMacTheFirstReadMissed() {
        val before = NoteParser.parse(firstRead, Sources.OCR).single()
        val after = NoteParser.parse(readWithMac, Sources.OCR).single()
        assertTrue(ScanMerge.isIncomplete(before))

        val merged = ScanMerge.merge(before, after)!!
        assertEquals("98:DA:C4:7B:5B:86", merged.mac)
        // Everything the first read already had is kept exactly as it was.
        assertEquals("80982647", merged.wps)
        assertEquals("01924067473", merged.pass)
        assertEquals("Allah Meherban", merged.ssid)
        // The four note lines are rewritten to match the fields.
        assertEquals(
            "MAC ADD: 98:DA:C4:7B:5B:86\n" +
                "WPS PIN: 80982647\n" +
                "WPA PSK: 01924067473\n" +
                "AP SSID: Allah Meherban",
            merged.notes
        )
        assertFalse(ScanMerge.isIncomplete(merged))
    }

    @Test
    fun theWholeScreenshotEndsWithThreeOfItsFourValues() {
        // The two real reads of this one picture, joined the way the scanner joins them.
        val one = NoteParser.parse(firstRead, Sources.OCR).single()
        val two = NoteParser.parse(secondRead, Sources.OCR).single()
        val result = ScanMerge.merge(one, two) ?: one
        assertEquals("80982647", result.wps)
        assertEquals("01924067473", result.pass)
        assertEquals("Allah Meherban", result.ssid)
        assertEquals("", result.mac)
        assertEquals(
            "MAC ADD: Not found\n" +
                "WPS PIN: 80982647\n" +
                "WPA PSK: 01924067473\n" +
                "AP SSID: Allah Meherban",
            result.notes
        )
    }

    @Test
    fun theLargerReadKeepsThePinThatItsLabelNoLongerShows() {
        // At the larger size the PIN label is read with a full stop ("WPS PIN. '80982647'"), which
        // is not the label, and its PSK value is gone: only "Trying PIN" carries the PIN there.
        val before = NoteParser.parse(secondRead, Sources.OCR).single()
        // The PIN still comes from the "Trying PIN '80982647'" line of that read.
        assertEquals("80982647", before.wps)
        // Its own "WPA PSK:" line lost the value, so this read alone has no password.
        assertEquals("", before.pass)

        val withoutPin = listOf(
            "] Trying PIN",
            "[+] Associated with (ESSID:",
            "WPS PIN:",
            "WPA PSK: '01924067473'",
            "AP SSID: 'Allah Meherban'"
        ).joinToString("\n")
        val lost = NoteParser.parse(withoutPin, Sources.OCR).single()
        assertEquals("", lost.wps)
        assertTrue(ScanMerge.isIncomplete(lost))

        val merged = ScanMerge.merge(lost, NoteParser.parse(firstRead, Sources.OCR).single())!!
        assertEquals("80982647", merged.wps)
        assertEquals("01924067473", merged.pass)
        assertEquals("Allah Meherban", merged.ssid)
    }

    @Test
    fun theSecondReadNeverOverwritesAValueAlreadyRead() {
        val before = NoteParser.parse(firstRead, Sources.OCR).single()
        val other = NoteParser.parse(
            "WPS PIN: '11112222'\nWPA PSK: 'aaaa4444'\nAP SSID: 'Other'\nAssociated with 98:DA:C4:7B:5B:86",
            Sources.OCR
        ).single()
        val merged = ScanMerge.merge(before, other)!!
        assertEquals("80982647", merged.wps)
        assertEquals("01924067473", merged.pass)
        assertEquals("Allah Meherban", merged.ssid)
        assertEquals("98:DA:C4:7B:5B:86", merged.mac) // only the blank one is filled
    }

    @Test
    fun nothingIsGainedSoNothingIsMerged() {
        val a = NoteParser.parse(readWithMac, Sources.OCR).single()
        val b = NoteParser.parse(firstRead, Sources.OCR).single()
        assertFalse(ScanMerge.isIncomplete(a))
        assertNull(ScanMerge.merge(a, b))
    }

    @Test
    fun anOrdinaryNoteIsNeverMerged() {
        val note = NoteParser.parse("SSID: Home\nPASS: home123", Sources.NOTE).single()
        assertFalse(ScanMerge.isIncomplete(note))
        assertNull(ScanMerge.merge(note, note))
    }

    @Test
    fun aMacWithSpacesOnBothSidesOfTheColonsIsRead() {
        // A cropped and enlarged read of the same picture returns "98 : DA : C4 : ...".
        assertEquals("98:DA:C4:7B:5B:86", Fields.parseMacValue("98 : DA : C4 : 7B : 5B : 86"))
        val records = NoteParser.parse(readWithMac.replace("98:DA:C4:7B:5B:86", "98 : DA : C4 : 7B : 5B : 86"), Sources.OCR)
        assertEquals("98:DA:C4:7B:5B:86", records[0].mac)
    }

    @Test
    fun theLooseSeparatorsStillRefuseAFragmentOrASeventhGroup() {
        // The enlarged read does lose groups: "98 : 7B: 5B: 86" is not a MAC and is never completed.
        assertEquals("", Fields.parseMacValue("98 : 7B: 5B: 86"))
        assertEquals("", Fields.parseMacValue("98 5B: 86"))
        assertEquals("", Fields.parseMacValue("98 : DA : C4 : 7B : 5B : 86 : 11"))
        assertEquals("", Fields.parseMacValue("10 : 30 : 45"))
    }

    /*
     * The rest of the folder the app was tested with (688 real screenshots of Pixiewps, oneshot and
     * WPSApp). Every text below is that engine's own output, unchanged.
     */

    private fun scanOf(text: String): WifiRecord = NoteParser.parse(text, Sources.OCR).single()

    private fun ssidOf(text: String): String =
        NoteParser.parse(text, Sources.OCR).firstOrNull()?.ssid ?: ""

    @Test
    fun aLabelWhoseColonWasReadAsABulletStillGivesItsValue() {
        // A colon in a photograph of a screen often comes back as a bullet.
        val text = listOf(
            "WPS PIN: '40522135'",
            "WPA PSK: 'Musab710'",
            ". 'Nirob (Nedasa)'",
            "AP SSID\u2022",
            "Nirob (Nedasa))",
            "( rootkali)- 1/1"
        ).joinToString("\n")
        val r = scanOf(text)
        assertEquals("40522135", r.wps)
        assertEquals("Musab710", r.pass)
        // The name sits on the line under its label and carries the closing bracket of the wrap.
        assertEquals("Nirob (Nedasa)", r.ssid)
    }

    @Test
    fun aColonReadAsAFullStopOrACommaIsStillALabel() {
        assertEquals("80982647", scanOf("WPS PIN. '80982647'").wps)
        assertEquals("Musab710", scanOf("WPA PSK, 'Musab710'").pass)
        assertEquals("Nirob", scanOf("AP SSID; 'Nirob'").ssid)
    }

    @Test
    fun aNameOnTheLineAfterAnEssidLabelIsRead() {
        val text = "Associated with OC:80:63:9C:09:BE\n(ESSID:\nShoaib)\n\u2014roots kali)- (/1"
        val r = scanOf(text)
        assertEquals("Shoaib", r.ssid)
        assertEquals("0C:80:63:9C:09:BE", r.mac) // the read O of an address is a 0, not a guess
    }

    @Test
    fun terminalChatterIsNeverAName() {
        // A bare label followed by the next log line, a shell prompt, or a PIN: all give no name.
        assertEquals("", ssidOf("AP SSID:\nSending EAPOL Start...\nWPS PIN: 12345670"))
        assertEquals("", ssidOf("AP SSID\u2022\n(root@kali)-[~]\nWPS PIN: 12345670"))
        assertEquals("", ssidOf("AP SSID:\n46707024\nWPS PIN: 12345670"))
    }

    @Test
    fun theClosingBracketOfATerminalWrapIsDroppedAndRealOnesStay() {
        assertEquals("Safe House", scanOf("AP SSID: 'Safe House)'").ssid)
        assertEquals("Manik(Home Net)", scanOf("AP SSID: 'Manik(Home Net))'").ssid)
        assertEquals("Noman(Nedasa)", scanOf("AP SSID: 'Noman(Nedasa)'").ssid)
    }

    @Test
    fun theAddressOneshotWasStartedWithIsTheMac() {
        // The command line stays on screen for the whole run and is often the only readable copy.
        val text = "python3 /sdcard/nh_files/modules/oneshot.py -b AC: 15:A2:84:2E:40 -i wlan1 -K\n" +
            "Associated with AC: (ESSID: Boss Departmental Store)"
        val r = scanOf(text)
        assertEquals("AC:15:A2:84:2E:40", r.mac)
        assertEquals("Boss Departmental Store", r.ssid)
    }

    /*
     * The three screenshots of the phone's own run. The engine there did not put the rows in their
     * real order and broke long rows into pieces, so the reads below are given the way that engine
     * returned them: as pieces with the box each one was found in (the picture is 1080 pixels wide).
     */

    private fun reflowOf(vararg pieces: ScanText.Fragment): String =
        ScanText.reflow(pieces.toList())

    @Test
    fun aReadPutBackInReadingOrderGivesTheValueOfEachLabel() {
        // Rows arrived out of order (PSK last) and the name row came back as two pieces: the value
        // stopped after "Ca" and the rest was a separate piece to the right of it.
        val text = reflowOf(
            ScanText.Fragment("WPS PIN: '75886653'", 40, 900, 640, 926),
            ScanText.Fragment("AP SSID: 'Ca", 40, 934, 258, 960),
            ScanText.Fragment("rnival'", 258, 934, 392, 960),
            ScanText.Fragment("WPA PSK: 'AnU@MoNi1993'", 40, 866, 730, 892)
        )
        assertEquals(
            listOf("WPA PSK: 'AnU@MoNi1993'", "WPS PIN: '75886653'", "AP SSID: 'Carnival'"),
            text.lines()
        )
        val r = scanOf(text)
        assertEquals("AnU@MoNi1993", r.pass)
        assertEquals("75886653", r.wps)
        assertEquals("Carnival", r.ssid)
    }

    @Test
    fun aPasswordSplitInTheMiddleOfItsDigitsStaysOnePassword() {
        // Glyphs of one word sit flush, so the two pieces are joined without a space.
        val text = reflowOf(
            ScanText.Fragment("WPA PSK: '5544", 40, 900, 250, 926),
            ScanText.Fragment("332211'", 251, 900, 384, 926),
            ScanText.Fragment("AP SSID: 'Boss Departmental Store'", 40, 934, 700, 960)
        )
        assertEquals("WPA PSK: '5544332211'", text.lines()[0])
        val r = scanOf(text)
        assertEquals("5544332211", r.pass)
        assertEquals("Boss Departmental Store", r.ssid)
    }

    @Test
    fun aRealSpaceBetweenTwoPiecesOfARowIsKept() {
        val text = reflowOf(
            ScanText.Fragment("AP SSID: 'Boss", 40, 900, 200, 926),
            ScanText.Fragment("Departmental Store'", 216, 900, 462, 926)
        )
        assertEquals("AP SSID: 'Boss Departmental Store'", text.lines()[0])
        assertEquals("Boss Departmental Store", scanOf(text).ssid)
    }

    @Test
    fun terminalChatterIsNeverAPassword() {
        // The read that put the log line under the bare PSK label saves no password at all.
        val text = listOf(
            "AP SSID: 'Carnival Internet>Anamul'",
            "WPS PIN: '75886653'",
            "WPA PSK:",
            "[* Received WPS Message M7"
        ).joinToString("\n")
        val r = scanOf(text)
        assertEquals("", r.pass)
        assertTrue(r.notes.contains("WPA PSK: Not found"))
        assertEquals("Carnival Internet>Anamul", r.ssid)
    }

    @Test
    fun theOtherReadCompletesAValueThatWasCutShort() {
        val cut = scanOf(
            "Associated with AC:15:A2:84:2E:40\nWPS PIN: '74870905'\n" +
                "WPA PSK: '5544332211'\nAP SSID: 'Ca"
        )
        val whole = scanOf("WPS PIN: '74870905'\nWPA PSK: '5544332211'\nAP SSID: 'Carnival'")
        val merged = ScanMerge.merge(cut, whole)!!
        assertEquals("Carnival", merged.ssid)
        assertEquals("5544332211", merged.pass)
        assertEquals("AC:15:A2:84:2E:40", merged.mac)
    }

    @Test
    fun aDifferentValueFromTheOtherReadNeverReplacesTheFirst() {
        val a = scanOf("WPS PIN: '11112222'\nWPA PSK: 'aaaa4444'\nAP SSID: 'Home'")
        val b = scanOf("WPS PIN: '11112222'\nWPA PSK: 'bbbb5555'\nAP SSID: 'Office'")
        val merged = ScanMerge.merge(a, b) ?: a
        assertEquals("Home", merged.ssid)
        assertEquals("aaaa4444", merged.pass)
    }

    @Test
    fun punctuationLeftOverFromTheColonIsNotPartOfTheValue() {
        // Real reads of these screenshots: the colon came back as "." and a bullet, so the value
        // behind the label started with them ("WPA PSK.• 'jahara5678'", "AP SSID•. 'Mahabub'")
        // and the leftover punctuation was saved with the password and the name.
        val r = scanOf(
            "Associated with (ESSID: Jahara2 (Global IT))\n" +
                "WPA PSK.• 'jahara5678'\n" +
                "AP SSID: 'Jahara2 (Global IT) '"
        )
        assertEquals("jahara5678", r.pass)
        assertEquals("Jahara2 (Global IT)", r.ssid)

        val second = scanOf(
            "Associated with (ESSID: Mahabub)\nWPA PSK: '01783863345'\nAP SSID\u2022. 'Mahabub'"
        )
        assertEquals("01783863345", second.pass)
        assertEquals("Mahabub", second.ssid)
    }

    @Test
    fun theKeyRowOfTheTerminalIsNeverThenameOrThePassword() {
        // Under a bare "AP SSID:" the next line of these screenshots is the app's key row.
        val text = "Associated with 98:25:4A:F1\nWPA PSK: ' 4321 5678 '\nAP SSID:\nESC HOME END PGUP"
        val r = scanOf(text)
        assertEquals("", r.ssid)
        // The password of that screen is one number that the read split with spaces.
        assertEquals("43215678", r.pass)

        assertEquals("", scanOf("WPA PSK: '90807060'\nAP SSID:\nESC / \u2014 HOME \u2191 END PGUP").ssid)
    }

    @Test
    fun aNameWithOneKeyRowWordIsStillAName() {
        assertEquals("Home Net", scanOf("AP SSID: 'Home Net'").ssid)
        assertEquals("correct horse battery staple", scanOf("WPA PSK: 'correct horse battery staple'").pass)
    }

    @Test
    fun theApSsidLineWinsOverTheEssidOfTheScanLine() {
        // The Termux screenshot: the wrapped ESSID next to "Associated with" came out as "rnival"
        // (its first two letters sat at the end of the line above), while the program's own
        // "AP SSID:" line is complete. The explicit label must win, whatever order they arrive in.
        val essidFirst = listOf(
            "[+] Associated with (ESSID:",
            "rnival)",
            "[*] Received WPS Message M7",
            "[+] WPS PIN: '36006175'",
            "[+] WPA PSK: 'mdsabuj4141',",
            "[+] AP SSID : 'Carnival'"
        ).joinToString("\n")
        val r = scanOf(essidFirst)
        assertEquals("Carnival", r.ssid)
        assertEquals("mdsabuj4141", r.pass)
        assertEquals("36006175", r.wps)

        val essidLast = listOf(
            "[+] AP SSID: 'Carnival'",
            "[+] WPA PSK: 'mdsabuj4141'",
            "[+] Associated with (ESSID:",
            "rnival)"
        ).joinToString("\n")
        assertEquals("Carnival", scanOf(essidLast).ssid)
    }

    @Test
    fun theEssidIsStillTheNameWhenThereIsNoApSsidLine() {
        assertEquals("Shoaib", scanOf("Associated with OC:80:63:9C:09:BE\n(ESSID:\nShoaib)").ssid)
        assertEquals("Kamal (Nedasa)", scanOf("Associated with D8:DA:C4:CF:57:22 (ESSID: Kamal (Nedasa))").ssid)
    }

    @Test
    fun aFragmentOfTheLogIsNeverSavedAsThePassword() {
        // The first screenshot of the phone's run: the PSK row lost its value in that read and the
        // log line under the bare label was taken instead. The third one put punctuation between
        // single letters where the password sits. Neither is a password, so both are refused.
        val chatterLine = listOf(
            "AP SSID: 'Carnival Internet>Anamul'",
            "WPS PIN: '75886653'",
            "WPA PSK:",
            "[* Received WPS Message M7"
        ).joinToString("\n")
        assertEquals("", scanOf(chatterLine).pass)

        val punctuationRow = listOf(
            "AP SSID: 'Boss Departmental Store'",
            "WPS PIN: '74870905'",
            "WPA PSK: '.il.l(73)'"
        ).joinToString("\n")
        assertEquals("", scanOf(punctuationRow).pass)
        // The other values of the same picture are untouched.
        assertEquals("Boss Departmental Store", scanOf(punctuationRow).ssid)
        assertEquals("74870905", scanOf(punctuationRow).wps)
    }

    @Test
    fun theBiggerLookGivesThePasswordTheFirstReadCouldNotRead() {
        // The PIN confirmed by reaver was there in every read, but the password row only came out
        // whole in the bigger one, so that is where the password comes from.
        val first = scanOf(
            "[+] Associated with \n[+] WPS PIN: '74870905'\n[+] WPA PSK: '.il.l(73)'\n" +
                "[+] AP SSID: 'Boss Departmental Store'"
        )
        assertEquals("", first.pass)
        assertTrue(ScanMerge.needsAnotherLook(first))

        val second = scanOf("WPS PIN: '74870905'\nWPA PSK: '5544332211'\nAP SSID: 'Boss Departmental Store'")
        val merged = ScanMerge.merge(first, second)!!
        assertEquals("5544332211", merged.pass)
        assertEquals("74870905", merged.wps)
        assertEquals("Boss Departmental Store", merged.ssid)
    }

    @Test
    fun aNameCutToTwoLettersIsReadAgain() {
        // The second screenshot: every value looks complete, but the name stopped after two letters.
        val cut = scanOf(
            "Associated with 40:AE:30:B0:BD:E0\nWPS PIN: '36006175'\n" +
                "WPA PSK: 'mdsabuj4141'\nAP SSID: 'Ca"
        )
        assertEquals("Ca", cut.ssid)
        assertFalse(ScanMerge.isIncomplete(cut))
        assertTrue(ScanMerge.needsAnotherLook(cut))

        val whole = scanOf("WPS PIN: '36006175'\nWPA PSK: 'mdsabuj4141'\nAP SSID: 'Carnival'")
        val merged = ScanMerge.merge(cut, whole)!!
        assertEquals("Carnival", merged.ssid)
        assertEquals("mdsabuj4141", merged.pass)
        assertEquals("40:AE:30:B0:BD:E0", merged.mac)
        assertEquals(
            "MAC ADD: 40:AE:30:B0:BD:E0\n" +
                "WPS PIN: 36006175\n" +
                "WPA PSK: mdsabuj4141\n" +
                "AP SSID: Carnival",
            merged.notes
        )
    }

    @Test
    fun aCompleteScanNoteIsNotLookedAtTwice() {
        val whole = scanOf(
            "Associated with 40:AE:30:B0:BD:E0\nWPS PIN: '36006175'\n" +
                "WPA PSK: 'mdsabuj4141'\nAP SSID: 'Carnival'"
        )
        assertFalse(ScanMerge.isIncomplete(whole))
        assertFalse(ScanMerge.needsAnotherLook(whole))
    }

    @Test
    fun anOrdinaryNoteWithAnEssidLineStillGoesToTheNoteParser() {
        // "ESSID: Home" is a normal note, not a scan screen: it must keep its own notes.
        val records = NoteParser.parse("ESSID: Home\nPASS: home123", Sources.NOTE)
        assertEquals(1, records.size)
        assertEquals("Home", records[0].ssid)
        assertEquals("home123", records[0].pass)
        assertEquals("", records[0].notes)
    }

    /** The "WIFI HACKED" Notes screenshot with four Wi-Fi blocks, as OCR reads it. */
    private val notesListFour = listOf(
        "11:49 AM",
        "Notes",
        "WIFI HACKED",
        "",
        "Wifi Name :Allahmeherban (Nedasa)",
        "Wifi Mac --:98:DA:C4:7B:58:86",
        "Wifi Wps--:80982647",
        "Now pass: 01924067473",
        "",
        "Wifi Name :Orionpharma",
        "Wifi Mac --:50:D4:F7:AC:89: EC",
        "Wifi Wps--:20560584",
        "Now pass: abdullah",
        "",
        "Wifi Name :Nirob (Nedasa)",
        "Wifi Mac --:50:04:F7:E5:92:68",
        "Wifi Wps--:40522135",
        "Now pass: Musab710",
        "",
        "Wifi Name :Nafisa Rayyan",
        "Wifi Mac --:A0:36:BC:9D:26:C4",
        "Wifi Wps--:35830627",
        "Now pass: j01912215492*"
    ).joinToString("\n")

    @Test
    fun aNotesListWithFourBlocksSavesFourRecords() {
        val records = NoteParser.parse(notesListFour, Sources.OCR)
        assertEquals(4, records.size)

        assertEquals("Allahmeherban (Nedasa)", records[0].ssid)
        assertEquals("98:DA:C4:7B:58:86", records[0].mac)
        assertEquals("80982647", records[0].wps)
        assertEquals("01924067473", records[0].pass)

        assertEquals("Orionpharma", records[1].ssid)
        assertEquals("50:D4:F7:AC:89:EC", records[1].mac)
        assertEquals("20560584", records[1].wps)
        assertEquals("abdullah", records[1].pass)

        assertEquals("Nirob (Nedasa)", records[2].ssid)
        assertEquals("50:04:F7:E5:92:68", records[2].mac)
        assertEquals("40522135", records[2].wps)
        assertEquals("Musab710", records[2].pass)

        assertEquals("Nafisa Rayyan", records[3].ssid)
        assertEquals("A0:36:BC:9D:26:C4", records[3].mac)
        assertEquals("35830627", records[3].wps)
        assertEquals("j01912215492*", records[3].pass)

        for (r in records) assertEquals(Sources.OCR, r.source)
        // Every block is its own network, so none of them merges into another one.
        val list = ArrayList<WifiRecord>()
        assertEquals(4, com.wifivault.app.core.VaultLogic.importInto(list, records, true, true).added)
    }

    @Test
    fun aDashOrNoColonBetweenLabelAndValueIsStillRead() {
        val text = "Wifi Name - : Home Net\nWifi Mac --AA:BB:CC:DD:EE:FF\n" +
            "Wifi Wps - : 1234 5678\nNow password = home1234"
        val r = NoteParser.parse(text, Sources.OCR)
        assertEquals(1, r.size)
        assertEquals("Home Net", r[0].ssid)
        assertEquals("AA:BB:CC:DD:EE:FF", r[0].mac)
        assertEquals("12345678", r[0].wps)
        assertEquals("home1234", r[0].pass)
    }

    @Test
    fun aSecondReadFillsBlanksAndAddsABlockTheFirstReadMissed() {
        val first = NoteParser.parse(
            "Wifi Name :Orionpharma\nWifi Mac --:50:D4:F7:AC:89:EC\nWifi Wps--:20560584\nNow pass: abdullah\n\n" +
                "Wifi Name :Nirob (Nedasa)\nWifi Mac --:50:04:F7:E5:92:68\nWifi Wps--:40522135\n\n" +
                "Wifi Name :Nafisa Rayyan\nWifi Mac --:A0:36:BC:9D:26:C4\nWifi Wps--:35830627\nNow pass: j01912215492*",
            Sources.OCR
        )
        assertEquals(3, first.size)
        assertEquals("", first[1].pass)
        val second = NoteParser.parse(
            "Wifi Name :Allahmeherban (Nedasa)\nWifi Mac --:98:DA:C4:7B:58:86\nWifi Wps--:80982647\nNow pass: 01924067473\n\n" +
                "Wifi Name :Orionpharma\nWifi Mac --:50:D4:F7:AC:89:EC\nWifi Wps--:20560584\nNow pass: abdullah\n\n" +
                "Wifi Name :Nirob (Nedasa)\nWifi Mac --:50:04:F7:E5:92:68\nWifi Wps--:40522135\nNow pass: Musab710\n\n" +
                "Wifi Name :Nafisa Rayyan\nWifi Mac --:A0:36:BC:9D:26:C4\nWifi Wps--:35830627\nNow pass: j01912215492*",
            Sources.OCR
        )
        val merged = ScanMerge.mergeLists(first, second)
        assertEquals(4, merged.size)
        // The order of the first read is kept, and its blank password is filled from the second.
        assertEquals("Orionpharma", merged[0].ssid)
        assertEquals("abdullah", merged[0].pass)
        assertEquals("Nirob (Nedasa)", merged[1].ssid)
        assertEquals("Musab710", merged[1].pass)
        assertEquals("Nafisa Rayyan", merged[2].ssid)
        assertEquals("j01912215492*", merged[2].pass)
        // The block only the second read found is added at the end.
        assertEquals("Allahmeherban (Nedasa)", merged[3].ssid)
        assertEquals("01924067473", merged[3].pass)
        // Reading the same blocks twice never gives more records than the picture holds.
        assertEquals(4, ScanMerge.mergeLists(merged, second).size)
    }
}
