# Wi-Fi Vault

A personal, fully offline Android app. It scans Wi-Fi, reads Wi-Fi QR codes, reads Wi-Fi details from
screenshots (OCR, including folders of 200-300+ images), and keeps every record in one simple note format
that you can copy out and paste back in.

* No internet permission, no ads, no analytics, no encryption.
* Kotlin, Jetpack Compose (Material 3), CameraX, ML Kit (barcode + text, bundled models), ZXing.
* minSdk 29 (Android 10), compileSdk/targetSdk 36. Works on Android 12 and on Android 16+.
* The SDK numbers are in one place: `app/build.gradle.kts` (top of the file).

## Build the APK with GitHub (no installation)

1. Put all these files in a GitHub repository (the `.github` folder must be included).
2. Open the **Actions** tab, choose **Build debug APK**, press **Run workflow**.
3. When it turns green, open the run and download **WifiVault-debug-apk** from "Artifacts".
4. Unzip it. Inside is `app-debug.apk`. Copy that file to your phone and install it.

## Build on your own computer (optional)

Install Android Studio, open this folder, wait for the first sync, then Build > Build APK(s).
The APK appears in `app/build/outputs/apk/debug/`. (There is no Gradle wrapper in this project; Android Studio
will offer to create one, or use Gradle 8.11.1 with JDK 17.)

## The note format

```
SSID: ABC WiFi
PASS: 12345678
WPS: 87654321
MAC: AA:BB:CC:DD:EE:FF
```

Empty fields are left out. Records are separated by one blank line. MAC is upper case, WPS is digits only.

## Duplicate rule (strict)

A MAC address is the hardware, so the same MAC is treated as the same access point. The rules run in this order:

1. identical four-line notes (ignoring letter case and outer spaces) → duplicate, so reading the same picture
   again never adds a second note (identical free-text notes such as "guest" do not make two networks duplicates);
2. no valid MAC on either side → never a duplicate (a blank MAC never equals another blank MAC);
3. different MACs → not a duplicate;
4. same MAC and a WPS PIN on both sides: same PIN → duplicate, different PINs → two records (two findings);
5. same MAC and no PIN on either side → duplicate, never saved twice;
6. same MAC with a PIN on one side only → duplicate and the PIN is filled in (option **Fill missing WPS on same
   MAC**, default ON); with the option OFF → two records.

MACs are compared as 12 hex digits, so `AA:BB:CC:DD:EE:FF`, `aa-bb-cc-dd-ee-ff` and `aabbccddeeff` are the same MAC.
A WPS PIN is compared as digits only; blank, "Not found", "None" or other text means no PIN.
A network name, password, source or time never decides a duplicate.

When a duplicate is found the saved record is kept (with its id): only its blanks are filled from the new one, a
saved value is never overwritten, sources are joined, the newer time is used and favorite is kept if either was a
favorite. Four-line notes are rebuilt once from the final fields (never two blocks); free-text notes are appended
only when the new text is not already inside. It counts as "updated", not "new". The check always runs against the
list already in memory, so pictures of the same router in one bulk import collapse too.

## Wi-Fi + Password Merge (option, default ON)

When two saved records have the **same network name AND the same password**, they become one record:

* Name is compared trimmed and ignoring letter case; password exactly (case-sensitive, outer spaces trimmed).
* A blank value or the text "Not found" never merges (blank does not equal blank).
* The record with more real information (name, password, WPS PIN, MAC; notes are not counted) is kept.
  On a tie the older, already saved record is kept. The kept record keeps its original id.
* Blanks in the kept record are filled from the other one (a real value is never overwritten); sources are
  joined, the newer time is used, and favorite is kept if either was a favorite.
* The four-line notes of the kept record are rewritten from its final fields, so a MAC from one record never
  sits next to "MAC ADD: Not found" from the other. Notes without those four lines are left as they were.
* The same name with a different password, or the same password under a different name, never merges.
* Runs only when the option is ON: for every new record (scanner, QR, OCR single / bulk / share, paste, import,
  backup restore, manual add), once at start-up, and once when the option is switched from OFF to ON.
  Switching it OFF does not split records that were already merged. Editing a saved record by hand does not
  trigger a merge by itself.

## Choices made where the plan was unclear (simplifications)

* Storage is one JSON file (`vault.json`) in the app's private storage, not Room. Fewest moving parts.
* ACCESS_COARSE_LOCATION is declared next to ACCESS_FINE_LOCATION because Android 12+ requires both to be requested together.
  Wi-Fi scanning itself needs Precise location.
* "Add network to phone" uses WPA2 and needs Android 11+. For WPA3-only networks, add them in Wi-Fi settings.
* **Several Wi-Fi blocks in one picture (a Notes list):** a screenshot, shared picture or pasted text that holds several Wi-Fi blocks (one under the other, each with its own name, password, WPS PIN and MAC) gives one record for each block, not one mixed record. The labels `Wifi Name:`, `Wifi Mac --:`, `Wifi Wps--:` and `Now pass:` are read like `SSID:`, `MAC:`, `WPS:` and `PASS:` (a space, one dash or two dashes may sit between the label and its colon). A block starts at a blank line or when a label repeats, so a block whose title line was unreadable still starts its own record. On the QR Scanner's **Select photo**, a picture with several blocks lists every block and saves all of them with **Save All**. A dark picture whose first read lost a name, a password or a whole block is read a second time from a bigger copy, and the two reads are joined block by block (matched by MAC, then by name): a blank value is filled from the second read, and a block only the second read found is added; a value already read is never replaced.
* **Select photo (top of the QR Scanner):** pick a picture of a Wi-Fi QR code or a Termux / scan screenshot. The picture runs through the readers the app already has: QR codes first; when the picture has no QR code, the OCR reader of screenshot import (so Termux / scan details appear here too). The result card then shows the details (`Network Name`, `Type`, `Password`, plus `WPS PIN` and `MAC` when the screenshot has them, and `Hidden network` for `H:true`) and the actions **Connect**, **Copy Password**, **Share**, **Copy**, plus Save and Scan again. Connect opens Android's own "Connect to network?" dialog once, the user taps Connect, and the phone joins the network; Android 10 and newer do not let an app connect to Wi-Fi without that one confirmation. Copy Password copies only the password (a message says so on an open network); Share sends the details lines to another app; Copy copies the details lines; Save stores the record in the vault. A Termux / scan screenshot with no password shows `Type: Unknown` and `Password: (none)`; Connect then says the network has no password instead of adding it as an open network, and a missing name reads `Network Name: (not found)`. The same card with Connect, Copy Password, Share and Copy also appears for a Wi-Fi QR code found by the live camera. A non-Wi-Fi QR code is still shown with Copy and is never stored. `T:WPA` / `T:WPA2` (or no `T:` with a password) uses a WPA2 passphrase, `T:SAE` / `T:WPA3` a WPA3 passphrase, `T:nopass` (or no `T:` with no password) an open network, `T:OWE` Enhanced Open, and `H:true` a hidden name. WEP, enterprise (`...-EAP`), a password shorter than 8 or longer than 63 characters (including a raw 64-character hex key) and a network name longer than 32 bytes are refused with a message that says why, and nothing is sent to Android. Android 10 has no add-network dialog: the app says connecting needs Android 11 or newer. Batch mode (or a picture with several codes) only lists the codes, as before.* The scanner never invents a WPS PIN. It only shows whether the network lists WPS.
* A bulk import runs while the app is open (screen kept awake). Records are saved every 25 images.
* Non-Wi-Fi QR codes are shown with a Copy button and are never stored.
* The INTERNET permission is explicitly removed in the manifest in case a library tries to add it.
* Share-to-app: pictures shared from Google Photos / Gallery / Files (Share button -> Wi-Fi Vault) are read the same way as OCR import.
* Pictures the OCR step could not read are kept in a "Failed" list with a View picture button and an Add manually button, which opens a blank record noting which picture it came from.
* **The 5 input types all end in the same pipeline** (parse, validate, drop empty results, duplicate check, Wi-Fi + Password Merge if ON, save): every new record goes through `MainViewModel.addIncoming`. Source labels: live camera QR = `QR`; QR read from a picture (Select photo button, or inside an OCR / folder / shared picture) = `Image QR`; OCR screenshots = `OCR`; pasted text, a .txt/.csv file or a backup restore = `Note` (a CSV row keeps its own source column); Add manually = `Manual`; nearby scanner = `Scanner`. A Wi-Fi QR needs a name (`S:`); `T:nopass` means no password, and a missing `T:` keeps the password that is printed. A QR that is not Wi-Fi is shown with Copy and never stored (also in the Batch list). Messages say what really happened: `Saved.`, `Already saved. Your details were added to the existing record.`, `N new, M updated`, `No Wi-Fi information found in this text.`. A picture that only shows something like `WPS PIN: Scanning` gives no record and counts as "No info". Editing an existing record in Detail saves it in place (it is not checked against other records). If a picture holds a Wi-Fi QR and also text with a MAC or PIN, only the QR is read. One pasted scan text is one record, and normal notes mixed with scan labels in one paste give one scan record. With Wi-Fi + Password Merge OFF the same name and password saved twice gives two records.
* Scan / router text: when the OCR text or the pasted text contains `Associated with <MAC>`, `WPS PIN:`, `WPA PSK:` or `AP SSID:`, the values are saved as ONE note in exactly that four-line form (`MAC ADD`, `WPS PIN`, `WPA PSK`, `AP SSID`), with `Not found` for anything missing. This is plain text copying: nothing is checked, nothing is contacted, no network device is spoken to. Ordinary notes (`SSID: ... / PASS: ...`) are still read by the normal parser, also when they use the `WPS PIN:` alias (a lone `WPS PIN:` label next to SSID / PASS / WPS lines, or repeated, is not a scan note). A colon photographed on a screen often comes back as a full stop, a comma or a bullet (`AP SSID•`, `WPA PSK•`, `WPS PIN.`), and those are read as the same label. A name printed after an `ESSID:` label (the terminal's `Associated with (ESSID: Kamal (Nedasa)`, also when the name is on the line below it) is saved as the SSID only when no `AP SSID:` line gave one: the explicit label always wins, whatever order the two came back in (the scan line's name is often cut by a line wrap, `(ESSID: Ca` / `rnival)`).
* **WPS PIN (strict):** valid only when it is exactly 8 digits (`09236837`, `'09236837'`, `0923 6837` or `0923-6837`). Fewer or more digits, `Scanning`, `Trying PIN`, `Locked`, `None`, `N/A`, `-` or any other word stays `Not found` (or empty in a normal note); a status word is never stored as a PIN. OCR letters (O, l, I, |, S, B, Z) are corrected only in a value of exactly 8 characters where every character is a digit or one of those letters and at least 4 are real digits (`1234567O` becomes `12345670`; `Scanning` never becomes digits). A `Trying PIN '20560584'` line (on one line) is used only when no `WPS PIN:` label gave a valid PIN. Typing a PIN by hand in the Detail screen follows the same rule (spaces and dashes are removed, then it must be empty or exactly 8 digits); an old PIN already stored on a record you do not change does not block saving.
* **MAC (strict):** valid only with exactly 12 hex digits, stored as `AA:BB:CC:DD:EE:FF`. Accepted separators: `:` `-` `.` or a single space (spaces around the colon, `50: D4: F7: AC: B9: EC` and `50 : D4 : F7 : AC : B9 : EC`, are the same MAC and are read too); with no separator or in Cisco style (`aabb.ccdd.eeee`) it is accepted too, and 12 characters in a row or spaces only after a MAC label (`MAC`, `MAC ADD`, `MAC ADDRESS`, `BSSID`, `Associated with`, and the address oneshot / reaver are started with, `-b AC:15:A2:84:2E:40` or `--bssid AC:15:A2:84:2E:40`). Fewer or more than 12 digits, a wrong group size, a non-hex character, `00:00:00:00:00:00` and `FF:FF:FF:FF:FF:FF` stay `Not found`. OCR letters O, l, I, | and S are corrected (at most 3 per MAC) only when every character is hex afterwards. A longer hex dump, a date, a time, an IP address or a version number is never cut down to a MAC. Outside a label only `:` / `-` groups (and Cisco style) are read, and `;` / `.` groups only when they clearly make six pairs. Priority: 1. `Associated with`, 2. a MAC / BSSID label, 3. any MAC written with separators; the first valid one at the highest priority wins.
* Saved Wi-Fi sorts by **A–Z** or **Time** (default: newest first); the choice is remembered (`saved_sort`). Tap the chosen chip again to reverse it (Z–A, oldest first; key `saved_sort_reversed`). The order is applied after Search and Favorites and only changes what is shown: no record is touched and Copy All, CSV and backups keep the stored order. A–Z compares the trimmed name in lower case, independent of the phone language: names that start with a digit or a symbol (emoji too) come first in plain character order (`!x`, `1net`, `5G-Home`, `_guest`), then names that start with a letter (any script) in plain character order; empty names always go last; equal names are ordered newest first, then by id, so rows never jump. Time ties: name A–Z, then id. Changing the sort scrolls the list to the top. Opening a record and pressing Back (header arrow, gesture, after Save or Delete) returns to the same place: the search text, the Favorites-only filter, the sort and the first visible record with its offset are kept in the view model, and the list scrolls back to that record by its id, so the place is right even if the list changed meanwhile (a renamed record moved, a record was added, deleted or merged); if the record is gone the old position is used, kept inside the list. Opening Saved Wi-Fi from the Menu is a fresh visit: top of the list, empty search, Favorites off (the sort stays). Changing the search, the Favorites filter or the sort scrolls to the top; pressing a star never moves the list. A record opened from the OCR "No info" / "Failed" lists goes back to a fresh Saved list.
* **Notes follow the main fields.** The main fields (SSID, Password, WPS PIN, MAC) are the source of truth: on Save every one of the four lines in the Notes (AP SSID, WPA PSK, WPS PIN, MAC ADD) shows the saved, cleaned value ("Not found" when blank), so the Notes never keep an old value. A note that has at least one of the four label lines (any letter case, `:` or `=`, extra spaces) ends with exactly one line of each, in the order MAC ADD, WPS PIN, WPA PSK, AP SSID, where the first label line was; every other line of text stays as written, in its place. Notes with none of the four labels (QR, manual, CSV, free text, empty) are never changed and never get a four-line block. A value is always written on one line (a line break becomes a space); the four fields on the Details page are single-line. Saving twice gives the same notes. If you edit a label line in the Notes but leave its main field alone, the typed value is read back into the field when it is valid — also when the four fields are still empty, so a four-line block pasted into the Notes saves as a record (a page with nothing at all still says `Enter at least one field first.`) (MAC = 12 hex digits, WPS = exactly 8 digits, "Not found" / "None" / "N/A" / blank = empty); if it is not valid the old value stays, the line is restored and a message says so. If you change both the field and its line, the field wins. CSV rows with four-line notes are brought in line with their cleaned fields when imported. Pressing Back without Save changes nothing. The Details page keeps this order: SSID, Password, WPS PIN, MAC, Notes, Favorite, Source and time, Save, Add network to phone, Generate Wi-Fi QR (colors, Share QR as image), Delete this record.
* One label is enough: a picture showing only `AP SSID:` still becomes a note, the other three lines read `Not found`. Labels are found anywhere in a line, in any letter case, with extra or missing spaces, `-` or `_` inside the name (`WPS PIN`, `WPS-PIN`, `WPSPIN`, `WPA-PSK`, `AP-SSID`), after terminal prefixes like `[+]`, `[*]`, `[-]`, `[!]`, `>`, `$`, `#`, with `:`, `=` or the punctuation a photograph of a screen turns a colon into (`.`, `,`, `;`, `|`, `•`), also when several of those are left over together (`WPA PSK.• 'jahara5678'`, `AP SSID•. 'Mahabub'`), with single, double or curly quotes or no quotes, several on one line (each value stops where the next label starts), or with the value on the next line (only when the label line has no value and the next line is not empty and holds no other label). OCR mix-ups inside a label (`AP SS1D`, `WPS P1N`, `WPA P5K`) are still recognised. A BOM, Windows line endings and non-breaking spaces do not matter. `Not found`, `None` and `N/A` are never saved as a password or a name; any other text is kept exactly as written, except for a password: a WPA passphrase is 8 to 63 characters, and a value that is mostly punctuation around single letters (`.il.l(73)`, a piece of a log line or a hex dump that landed under a bare `WPA PSK:` label) is refused and reads `Not found`, because a wrong password is worse than a missing one. A password that is only digits and that the read split with spaces (`4321 5678`, `01 81 7304027`) is saved as the one number the screen shows; a phrase with spaces (`correct horse battery staple`) keeps them. A name is never taken from terminal noise: a bare label followed by the next log line (`Sending EAPOL Start...`), a shell prompt (`(root@kali)-[~]`), exactly eight digits (a PIN), or more than the 32 characters a Wi-Fi name can have, gives no name at all. The on-screen key row of a terminal app (`ESC HOME END PGUP`, `CTTEL ALT → PGDN`), which sits right under a bare `AP SSID:`, is never a name or a password either; one such word inside a real name (`Home Net`) is kept. The closing bracket left over from a terminal wrap is dropped (`Kamal (Nedasa))` becomes `Kamal (Nedasa)`, `Safe House)` becomes `Safe House`), while a bracket that belongs to the name is kept.
* Terminal / command-line pictures (Kali and similar): a dark screenshot that gave nothing on the first read is read once more from a bigger, inverted copy (dark text on a light background) before the picture is reported as having no Wi-Fi info. A four-line scan note that came back with a value missing (`Not found`) or with a name cut to one or two letters (`Ca` for `Carnival`) is read a second time the same way, and the two reads are added together: a value the first read missed (a PIN whose line lost its digits, a MAC the engine skipped) is filled from the second read, and a name the first read stopped short is completed when the second read starts with the same letters (`Ca` + `Carnival`), while any other value that was already read is never replaced. Only the four-line scan note is joined, so ordinary notes, QR records and manual entries are unaffected. A value no read ever returned (for example a MAC the engine did not see at all) stays `Not found` — it is never guessed or completed. A photo taken in the hand is read the right way up (the picture's EXIF orientation is honoured for both the QR and the text); a screenshot has no EXIF rotation and is read exactly as before. Hex dumps and unrelated log lines are never saved on their own, and reading the same picture again does not create a second note.
* **One-Click Save (menu card "One-Click Save"):** the button **Save all Wi-Fi (N)** sends every record that Android can add to the phone's own add-network dialog at once (one dialog, one tap on Connect there). A record with a name and a password is sent as WPA/WPA2; a record without a name or without a password is never guessed to be an open network: it goes to **Unrecognized Wi-Fi** with the reason (a password shorter than 8 or longer than 63 characters, including a raw 64-character hex key, and a name longer than 32 bytes are refused the same way). One record per network name is sent, so the same name is never sent twice. Android returns one result code per network: `Saved` and `Already exists` count as saved on the phone, `Failed` and a cancelled dialog do not. After the dialog the screen shows three sections: **Saved Wi-Fi** (networks this app saved on the phone; Android does not let a normal app list the phone's other saved networks), **Unsaved Wi-Fi** (records that can still be saved, with **Save on phone** and **Connect**), and **Unrecognized Wi-Fi** (Android cannot add it, with the reason). Each Saved row has **Connect**, **Forget**, and when connected **Reconnect** and **Disconnect**. Connect / Reconnect use Android's network request (the system asks once, then connects the phone to that network while Wi-Fi Vault keeps the request); Disconnect (or leaving the app) lets go of the network again. **Forget** opens a dialog that explains the Android limit and has an **Open Wi-Fi settings** button (Android does not let apps forget a saved network) and an **I forgot it** button that moves the name to Unsaved Wi-Fi. The screen remembers the names saved on the phone in `phone_saved_ssids`; the current Wi-Fi name is shown when Location permission is allowed. Android 10 has no add-network dialog: Save says it needs Android 11 or newer.
* CI signs every build with one pinned key taken from the repository secrets `WIFI_KEYSTORE_B64`, `WIFI_STORE_PASSWORD`, `WIFI_KEY_ALIAS` and `WIFI_KEY_PASSWORD`, so a new APK installs straight over the previous one. If those secrets are absent the build falls back to the default debug key (a different key per build, which Android refuses to update over).

## Known behaviors (choices, not bugs)

These are how the app behaves today. They are listed so nothing is a surprise.

* **Same MAC, different PINs, same name and password (Merge ON):** the PIN rule keeps them apart, then the Wi-Fi + Password Merge joins them into one record that keeps the first PIN. With Merge OFF they stay two records.
* **Merge OFF:** the same name and password saved twice (for example the same QR) gives two records, because a QR has no MAC.
* **One pasted scan text** is one record (the first value of each label is used), and normal notes mixed with scan labels in one paste give one scan record.
* **A picture with a Wi-Fi QR and text:** only the QR is read (QR first).
* **Editing a saved record by hand** saves it in place; it is not checked against other records, so changing its MAC to equal another record's MAC leaves two records until a new scan merges them.
* **Back from a record opened through the OCR "No info" / "Failed" lists** goes to a fresh Saved Wi-Fi list.
* **A merge or duplicate keeps the newer time**, so a record you scan again moves to the top in Time order.
* **Backups and Copy All in note format** hold SSID, password, WPS PIN and MAC only (CSV also holds notes, source, time and favorite). A PIN that is not exactly 8 digits is dropped when such a file is read back; the stored list is never changed by loading.

## Checklist: feature -> file

| Feature | File |
| --- | --- |
| 5 Note format, parser, formatter | core/WifiVaultCore.kt (NoteParser, Fields, LabelNote) |
| 5.1 Strict MAC / WPS PIN reading, scan labels | core/WifiVaultCore.kt (Fields.parseMacValue, Fields.parseWpsValue, LabelNote) |
| 6 Duplicate rule (MAC + WPS) and Wi-Fi + Password Merge | core/WifiVaultCore.kt (VaultLogic.isDuplicate, merge, mergeKeepingMore, mergeSaved, addOrMerge, importInto) |
| 6.1 Notes follow the main fields | core/WifiVaultCore.kt (NoteSync), ui/DetailScreen.kt |
| 6.2 Manual entry checks and messages | core/WifiVaultCore.kt (ManualEntry, Feedback), ui/DetailScreen.kt |
| 6.3 Saved list order (A-Z / Time) | core/WifiVaultCore.kt (SavedSort), MainViewModel.kt (chooseSavedSort), ui/SavedScreen.kt |
| 6.4 Scroll position after Back | core/WifiVaultCore.kt (resolveRestoreIndex), MainViewModel.kt (savedPosition, openSaved, goBack), ui/SavedScreen.kt |
| 7.1 Wi-Fi scanner | ui/ScannerScreen.kt, scan/WifiScanHelper.kt |
| 7.2 QR scanner, torch, zoom, select photo (QR or Termux screenshot) result actions, batch | ui/QrScreen.kt, scan/QrAnalyzer.kt, scan/ImageReader.kt, scan/WifiConnector.kt, core WifiConnect, WifiDetails |
| 7.3 OCR / screenshot import | scan/ImageReader.kt, core/WifiVaultCore.kt |
| 7.4 Bulk import of folders | MainViewModel.kt (startBulk), ui/OcrScreen.kt |
| 7.5 Saved list and details | ui/SavedScreen.kt, ui/DetailScreen.kt |
| 7.6 Add network to phone | ui/DetailScreen.kt |
| 7.7 QR generator and share | scan/QrImage.kt, ui/DetailScreen.kt |
| 7.8 Copy All to Note, .txt/.csv export | ui/NoteScreens.kt (CopyAllScreen), core Csv |
| 7.9 Paste / Import from Note | ui/NoteScreens.kt (PasteScreen) |
| 7.10 Wi-Fi Migration | ui/InfoScreens.kt |
| 7.11 Settings | ui/InfoScreens.kt, MainViewModel.kt |
| 7.12 One-Click Save: save all, saved/unsaved/unrecognized, connect/reconnect/disconnect/forget | ui/PhoneSaveScreen.kt, scan/WifiPhone.kt, scan/WifiConnector.kt, core PhoneSave, MainViewModel.kt |
| Storage | data/VaultStore.kt |
| Unit tests | app/src/test/.../CoreTest.kt |
| GitHub build | .github/workflows/build.yml |
