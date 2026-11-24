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

A MAC address is the hardware, so the same MAC is treated as the same access point:

* same MAC and same 8-digit WPS PIN → duplicate, one record;
* same MAC and different PINs → two records (two different findings);
* same MAC and no PIN on either side → duplicate, never saved twice;
* same MAC with a PIN on one side only → the PIN is filled in (option **Fill missing WPS on same MAC**, default ON);
* identical four-line notes → duplicate, so reading the same picture again never adds a second note.

A network name alone (SSID) never makes a record a duplicate.

## Wi-Fi + Password Merge (option, default ON)

When two saved records have the **same network name AND the same password**, they become one record:
the fuller record is kept, the one with less information is removed, and blanks in the kept record are
filled from the other one. The same name with a different password, or the same password under a
different name, never merges. The option is in Settings and applies to new scans, OCR imports,
pastes, backups and to the list that is already saved (merged once when the option is turned on).

## Choices made where the plan was unclear (simplifications)

* Storage is one JSON file (`vault.json`) in the app's private storage, not Room. Fewest moving parts.
* ACCESS_COARSE_LOCATION is declared next to ACCESS_FINE_LOCATION because Android 12+ requires both to be requested together.
  Wi-Fi scanning itself needs Precise location.
* "Add network to phone" uses WPA2 and needs Android 11+. For WPA3-only networks, add them in Wi-Fi settings.
* The scanner never invents a WPS PIN. It only shows whether the network lists WPS.
* A bulk import runs while the app is open (screen kept awake). Records are saved every 25 images.
* Non-Wi-Fi QR codes are shown with a Copy button and are never stored.
* The INTERNET permission is explicitly removed in the manifest in case a library tries to add it.
* Share-to-app: pictures shared from Google Photos / Gallery / Files (Share button -> Wi-Fi Vault) are read the same way as OCR import.
* Pictures the OCR step could not read are kept in a "Failed" list with a View picture button and an Add manually button, which opens a blank record noting which picture it came from.
* Scan / router text: when the OCR text or the pasted text contains `Associated with <MAC>`, `WPS PIN:`, `WPA PSK:` or `AP SSID:`, the values are saved as ONE note in exactly that four-line form (`MAC ADD`, `WPS PIN`, `WPA PSK`, `AP SSID`), with `Not found` for anything missing. This is plain text copying: nothing is checked, nothing is contacted, no network device is spoken to. Ordinary notes (`SSID: ... / PASS: ...`) are still read by the normal parser.
* A WPS PIN is only accepted when it is exactly eight digits: `WPS PIN: Scanning`, `Trying PIN` or any other text stays `Not found` instead of being stored as a PIN. MACs are only accepted as a real 12-hex-digit address (`AA:BB:CC:DD:EE:FF`, `aa-bb-cc-dd-ee-ff`); anything else is `Not found` and is never guessed.
* Saved Wi-Fi sorts by **A–Z** (network name) or **Time** (newest first), and the list keeps its scroll position, so opening a record and pressing Back returns to the same place.
* Editing a main field (Password, WPS PIN, MAC, SSID) rewrites the matching line of the four-line notes on Save, so the notes never keep an old value.
* One label is enough: a picture showing only `AP SSID:` still becomes a note, the other three lines read `Not found`. Labels are found anywhere in a line, in any letter case, after terminal prefixes like `[+]`, `[*]`, `[-]`, with `:` or `=`, with single or double quotes or no quotes, several on one line, or with the value on the next line. MACs are accepted as `D8:DA:C4:CF:57:22`, `d8-da-c4-cf-57-22` or `D8 DA C4 CF 57 22`, and OCR mix-ups inside a label (`AP SS1D`, `WPS P1N`) are still recognised.
* Terminal / command-line pictures (Kali and similar): a dark screenshot that gave nothing on the first read is read once more from a bigger, inverted copy (dark text on a light background) before the picture is reported as having no Wi-Fi info. Hex dumps and unrelated log lines are never saved on their own, and reading the same picture again does not create a second note.
* CI signs every build with one pinned key taken from the repository secrets `WIFI_KEYSTORE_B64`, `WIFI_STORE_PASSWORD`, `WIFI_KEY_ALIAS` and `WIFI_KEY_PASSWORD`, so a new APK installs straight over the previous one. If those secrets are absent the build falls back to the default debug key (a different key per build, which Android refuses to update over).

## Checklist: feature -> file

| Feature | File |
| --- | --- |
| 5 Note format, parser, formatter | core/WifiVaultCore.kt (NoteParser) |
| 6 Duplicate rule and merge | core/WifiVaultCore.kt (VaultLogic) |
| 7.1 Wi-Fi scanner | ui/ScannerScreen.kt, scan/WifiScanHelper.kt |
| 7.2 QR scanner, torch, zoom, gallery, batch | ui/QrScreen.kt, scan/QrAnalyzer.kt, scan/ImageReader.kt |
| 7.3 OCR / screenshot import | scan/ImageReader.kt, core/WifiVaultCore.kt |
| 7.4 Bulk import of folders | MainViewModel.kt (startBulk), ui/OcrScreen.kt |
| 7.5 Saved list and details | ui/SavedScreen.kt, ui/DetailScreen.kt |
| 7.6 Add network to phone | ui/DetailScreen.kt |
| 7.7 QR generator and share | scan/QrImage.kt, ui/DetailScreen.kt |
| 7.8 Copy All to Note, .txt/.csv export | ui/NoteScreens.kt (CopyAllScreen), core Csv |
| 7.9 Paste / Import from Note | ui/NoteScreens.kt (PasteScreen) |
| 7.10 Wi-Fi Migration | ui/InfoScreens.kt |
| 7.11 Settings | ui/InfoScreens.kt, MainViewModel.kt |
| Storage | data/VaultStore.kt |
| Unit tests | app/src/test/.../CoreTest.kt |
| GitHub build | .github/workflows/build.yml |
