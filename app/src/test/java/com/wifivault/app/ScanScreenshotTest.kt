package com.wifivault.app

import com.wifivault.app.core.Fields
import com.wifivault.app.core.NoteParser
import com.wifivault.app.core.ScanMerge
import com.wifivault.app.core.Sources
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
        "7:05 a",
        "] Trying PIN '80982647' m",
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

    /** The same picture at a larger size: the PIN value is now lost, the rest is read again. */
    private val secondRead = listOf(
        "] Trying PIN '80982647'\".",
        "[+] Associated with (ESSID:",
        "The first half of the PIN is valid",
        "WPS PIN:",
        "WPA PSK: '01924067473'",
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
    fun theLargerReadKeepsThePinThatItsLabelNoLongerShows() {
        // At the larger size the PIN label keeps no value and the "Trying PIN" line lost its digits,
        // so that read has no PIN at all: the smaller read is what saves it.
        val before = NoteParser.parse(secondRead, Sources.OCR).single()
        assertEquals("80982647", before.wps) // still there, from "Trying PIN '80982647'"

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
}
