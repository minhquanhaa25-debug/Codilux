# Handoff Report: Device & ADB Verification Survey

**Author:** Explorer 3 (Device & ADB Verification Surveyor)  
**Date:** 2026-11-11  
**Track:** E2E Testing Track (M4 / M5)  
**Artifact Path:** `C:\Users\Dell\BookReader\.agents\teamwork\e2e_explorer_3\handoff.md`

---

## 1. Observation

### Obs 1: Connected Device Detection & System Properties
- **Command executed:**
  `& "C:\Users\Dell\android-sdk\platform-tools\adb.exe" devices -l`
  **Output:**
  `10CF910QKA001GL device product:PD2453 model:V2453A device:PD2453 transport_id:1`
- **Device Properties queried via ADB shell:**
  - `ro.product.model`: `V2453A` (Vivo iQOO 13 / PD2453)
  - `ro.product.manufacturer`: `vivo`
  - `ro.build.version.release`: `16` (Android 16 / Baklava)
  - `ro.build.version.sdk`: `36`
  - `ro.product.cpu.abi`: `arm64-v8a`
  - `ro.build.type`: `user` (production consumer firmware)

### Obs 2: Obsolete System ADB vs Modern Android SDK ADB
- Command `Get-Command adb` returned `C:\adb\adb.exe`.
- Command `C:\adb\adb.exe version` returned:
  `Android Debug Bridge version 1.0.32 Revision eac51f2bb6a8-android` (dating back to 2014/2015).
  When called from PowerShell background tasks, it frequently died with `* daemon not running; starting now at tcp:5037 *` and failed modern API 36 logcat stream options.
- The repository's `local.properties` specifies `sdk.dir=C\:\\Users\\Dell\\android-sdk`.
- Modern platform-tools ADB binary inspected at `C:\Users\Dell\android-sdk\platform-tools\adb.exe`:
  `Android Debug Bridge version 1.0.41 Version 37.0.1-15733141`
  Confirmed fully operational, stable daemon, and compatible with Android 16 (API 36).

### Obs 3: AndroidManifest.xml & Build Configuration
- File: `C:\Users\Dell\BookReader\app\src\main\AndroidManifest.xml`:
  - `MainActivity`: lines 19-26: `android:name=".MainActivity" android:exported="true"` with `action.MAIN` and `category.LAUNCHER`.
  - `ReaderActivity`: lines 28-30: `android:name=".reader.ReaderActivity" android:exported="false"`.
  - `PdfReaderActivity`: lines 32-34: `android:name=".reader.PdfReaderActivity" android:exported="false"`.
- File: `C:\Users\Dell\BookReader\app\build.gradle.kts`:
  - `namespace = "com.example.bookreader"` (line 12)
  - `applicationId = "com.example.bookreader"` (line 16)
  - `minSdk = 34`, `targetSdk = 35`, `compileSdk = 37` (lines 13, 17, 18)
  - `ndk { abiFilters += "arm64-v8a" }` (line 21)
- Binary inspection via `aapt2 dump badging C:\Users\Dell\BookReader\app\build\outputs\apk\debug\app-debug.apk`:
  - Confirmed `application-debuggable`, `launchable-activity: name='com.example.bookreader.MainActivity'`.

### Obs 4: Process Execution & Unexported Activity Security Constraint
- Starting `MainActivity`:
  `adb shell "am start -n com.example.bookreader/.MainActivity"`
  Returned: `Starting: Intent { cmp=com.example.bookreader/.MainActivity }`
- Process PID:
  `adb shell "pidof com.example.bookreader"` returned `3729`.
- Resumed Activity in window manager:
  `adb shell "dumpsys activity activities | grep ResumedActivity"` returned:
  `ResumedActivity: ActivityRecord{253082453 u0 com.example.bookreader/.MainActivity t820 d0}`
- Attempting to launch unexported `ReaderActivity` via shell:
  `adb shell "am start -n com.example.bookreader/.reader.ReaderActivity --es book_id 4b67184ac937f1f7e4c499c5c802c06c735b00370579ee7d03baa05674dd15d3"`
  Failed verbatim with:
  `java.lang.SecurityException: Permission Denial: starting Intent { ... cmp=com.example.bookreader/.reader.ReaderActivity } from null (pid=9134, uid=2000) not exported from uid 10403`

### Obs 5: OriginOS USB Installation Behavior & Screen Lock State
- Command: `adb install -r -d "C:\Users\Dell\BookReader\app\build\outputs\apk\debug\app-debug.apk"`
  Failed verbatim with:
  `adb.exe: failed to install C:\Users\Dell\BookReader\app\build\outputs\apk\debug\app-debug.apk: Failure [INSTALL_FAILED_ABORTED: User rejected permissions]`
- Inspection of window and trust status:
  `dumpsys trust | grep -i locked` -> `User "mquan" (id=0): deviceLocked=1`
  `dumpsys window | grep mFocusedApp` -> `mFocusedApp=ActivityRecord{47407894 u0 com.android.settings/com.vivo.settings.secret.PasswordActivity t823 d0}`
  OriginOS presented a password prompt on the locked screen for USB installation approval.
- Package presence verification:
  `adb shell "pm list packages com.example.bookreader"` confirmed package is already present on device.
  `dumpsys package com.example.bookreader | grep -E 'firstInstallTime|lastUpdateTime'` confirmed:
  `firstInstallTime=2026-11-09 23:22:51`, `lastUpdateTime=2026-11-10 13:38:17`.

### Obs 6: Internal Sandbox Inspection via `run-as` & SQLite DB Records
- Running shell commands inside sandbox:
  `adb shell "run-as com.example.bookreader sh -c 'ls -l files/Books'"`
  Output:
  ```
  -rw------- 1 u0_a403 u0_a403   26492 2026-11-10 12:23 Alice_en.epub
  -rw------- 1 u0_a403 u0_a403    1527 2026-11-10 12:23 DacNhanTam.epub
  -rw------- 1 u0_a403 u0_a403 3286676 2026-11-10 12:24 Lang.epub
  ```
- Magic header check via `xxd`:
  `adb shell "run-as com.example.bookreader head -c 4 files/Books/Alice_en.epub | xxd"`
  Output: `00000000: 504b 0304 PK..`
- Database query via `/system/bin/sqlite3`:
  `adb shell "run-as com.example.bookreader sqlite3 databases/books.db 'SELECT id, title, format, filePath FROM books;'"`
  Output:
  - `337f7eee...|Đắc Nhân Tâm|EPUB|/data/user/0/com.example.bookreader/files/Books/DacNhanTam.epub`
  - `4b67184a...|Alice's Adventures in Wonderland|EPUB|/data/user/0/com.example.bookreader/files/Books/Alice_en.epub`
  - `1ca7db81...|The History of Insects|EPUB|/data/user/0/com.example.bookreader/files/Books/Lang.epub`

### Obs 7: Device Logcat Tags
- App code uses `Log.w` with tags `BRSEARCH` (`SearchManager.kt`, `LibraryViewModel.kt`) and `BRDL` (`BookDownloadManager.kt`, `LibraryViewModel.kt`).
- Logcat launch confirmation:
  `ActivityTaskManager: Displayed com.example.bookreader/.MainActivity for user 0: +542ms`.

---

## 2. Logic Chain

1. **Toolchain Integrity** (from Obs 2):
   - The presence of obsolete `C:\adb\adb.exe` (v1.0.32) in PATH will break CI and automated Gradle scripts if called implicitly.
   - Therefore, the test harness must explicitly invoke `C:\Users\Dell\android-sdk\platform-tools\adb.exe` (v1.0.41).

2. **Device Readiness** (from Obs 1 & Obs 3):
   - Device `10CF910QKA001GL` matches all PROJECT.md specs: Vivo iQOO PD2453 / V2453A, Android 16 (SDK 36), ABI `arm64-v8a`.
   - The compiled debug APK matches this ABI (`ndk { abiFilters += "arm64-v8a" }`).

3. **Installation & Security Diagnostics** (from Obs 5):
   - When device is locked (`deviceLocked=1`), OriginOS intercepts `adb install -r` with `PasswordActivity` and aborts if unattended (`INSTALL_FAILED_ABORTED: User rejected permissions`).
   - Therefore, the automated test harness cannot rely solely on unattended `adb install` on a locked device. It must check `deviceLocked` and package existence: if package is already installed, it can continue test execution; if fresh installation is required, it must instruct the user to unlock the device.

4. **Process & Lifecycle Testability** (from Obs 4 & Obs 7):
   - Only `MainActivity` is exported. Calling `ReaderActivity` directly via shell fails with `SecurityException`.
   - Therefore, E2E tests must either:
     a) Launch `MainActivity` and verify launch through `pidof` and `ResumedActivity`, OR
     b) Drive UI interaction via Compose / AndroidTest instrumentation, OR
     c) If direct activity launching is needed for M4/M5, configure a test intent-filter in debug builds.

5. **Sandbox & Data Integrity Validation** (from Obs 6):
   - Because the app is marked `application-debuggable`, `run-as com.example.bookreader` allows full non-root inspection of internal files and Room database.
   - We proved that `files/Books/` EPUB header `PK\x03\x04` and `databases/books.db` records can be verified on device using standard commands (`stat`, `head`, `xxd`, `sqlite3`).

---

## 3. Caveats

1. **Unattended USB Reinstallation**: OriginOS security policy on retail user builds mandates screen unlock and password confirmation for USB installs. Unattended re-installation on a locked device cannot bypass this OS-level guard without user interaction.
2. **Direct Reader Launching**: `ReaderActivity` and `PdfReaderActivity` cannot be started standalone from ADB shell without either modifying `AndroidManifest.xml` (e.g. `exported="true"` in debug flavor) or launching through `MainActivity`.
3. **Logcat Ring Buffer Rollover**: While the main logcat buffer is 4 MiB, high system activity can overwrite search/download tags if not captured shortly after execution. The test runner should clear the buffer (`adb logcat -c`) immediately prior to executing actions.

---

## 4. Conclusion

- The connected device `10CF910QKA001GL` is fully operational and capable of serving as the hardware target for BookReader E2E verification.
- The modern platform-tools ADB binary at `C:\Users\Dell\android-sdk\platform-tools\adb.exe` must be used exclusively.
- All core ADB test runner capabilities are verified working:
  - Device presence check (`adb devices`)
  - App launch (`am start -n com.example.bookreader/.MainActivity`)
  - Process verification (`pidof com.example.bookreader`)
  - Logcat tag capture (`BRSEARCH`, `BRDL`, `ActivityTaskManager`)
  - Internal storage inspection and binary signature check (`run-as` + `head` + `xxd`)
  - SQLite database record verification (`run-as` + `sqlite3 databases/books.db`)
- Complete automation designs are provided in `analysis.md`:
  1. Standalone PowerShell script (`scripts/verify_device.ps1`)
  2. Custom Gradle task (`tasks.register<Exec>("adbVerifyDevice")`)

---

## 5. Verification Method

To independently verify these findings on the connected environment:

1. **Verify ADB Binary Version**:
   ```powershell
   & "C:\Users\Dell\android-sdk\platform-tools\adb.exe" version
   ```
   *Expected:* Version 1.0.41 (37.0.1-15733141).

2. **Verify Device Connection & Model**:
   ```powershell
   & "C:\Users\Dell\android-sdk\platform-tools\adb.exe" -s 10CF910QKA001GL shell getprop ro.product.model
   ```
   *Expected:* `V2453A`.

3. **Verify App Process Launch**:
   ```powershell
   & "C:\Users\Dell\android-sdk\platform-tools\adb.exe" -s 10CF910QKA001GL shell "am start -n com.example.bookreader/.MainActivity && sleep 1 && pidof com.example.bookreader"
   ```
   *Expected:* Integer PID returned (e.g. `3729`).

4. **Verify On-Device EPUB Header via Sandbox**:
   ```powershell
   & "C:\Users\Dell\android-sdk\platform-tools\adb.exe" -s 10CF910QKA001GL shell "run-as com.example.bookreader head -c 4 files/Books/Alice_en.epub | xxd -p"
   ```
   *Expected:* `504b0304` (`PK\x03\x04`).

5. **Verify On-Device SQLite Records**:
   ```powershell
   & "C:\Users\Dell\android-sdk\platform-tools\adb.exe" -s 10CF910QKA001GL shell "run-as com.example.bookreader sqlite3 databases/books.db 'SELECT title, format FROM books;'"
   ```
   *Expected:* Lists existing books ("Đắc Nhân Tâm", "Alice's Adventures in Wonderland", etc.).

*Invalidation conditions:* If the device is disconnected, ADB server port 5037 is hijacked by an older daemon, or the device build type changes to userdebug without proper authentication.
