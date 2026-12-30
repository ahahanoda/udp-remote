# retroid-remote

**English** | [日本語](日本語.md)

Use an old Android phone as a Wi-Fi remote control for a newer Android device. No root required.

| App | Folder | Runs on | Role |
|---|---|---|---|
| Controller (`controller-legacy.apk`) | `controller-legacy/` | Android 1.0+ | Sends commands |
| Receiver (`target-modern.apk`) | `target-modern/` | Android 9+ | Carries them out |

The two apps talk over UDP (port 5555) on the same local network.

## Download
Get both APKs from [Releases](https://github.com/ahahanoda/retroid-remote/releases).

> These are debug-signed builds. They have been built and API-checked, but not yet verified on real devices.

## Setup

### 1. Receiver (the device to be controlled)
1. Install `target-modern.apk` and open **Remote Receiver**.
2. Tap **Start service**. A persistent notification appears.
3. Tap **Open accessibility settings** and enable **Remote Receiver**.
   - On Android 13+, if you see "Restricted setting": open the app's *App info* screen, then ⋮ → *Allow restricted settings*, and try again.
4. Note the IP address shown on the main screen.
5. Optional: enter the controller's IP in **Allowed controller IP** to ignore other devices.

### 2. Controller (the old phone)
1. Install `controller-legacy.apk` (allow installation from unknown sources) and open **Wi-Fi Remote**.
2. Enter the receiver's IP address and port (default `5555`). Both are saved automatically.
3. Tap **Ping**. `Connected (PONG)` means you are ready.

Android 14+ refuses to install the controller because it targets a very old API level. It is meant for old devices.

## Controls

| Button | Action on the receiver |
|---|---|
| Back / Home / Recents | System navigation |
| Up / Down / Left / Right | Scrolls that way by swiping from the screen center (Down = see content below, so the swipe goes upward) |
| OK | Taps the center of the screen |
| Vol - / Mute / Vol + | Media volume (Mute toggles) |
| Prev / Play/Pause / Next | Media keys for the current player |
| Send | Puts the text into the focused input field |
| Ping | Connection test |

**Text input** replaces the whole content of the focused field (it does not append). If the field cannot be set, or accessibility is off, the text is copied to the clipboard instead. Up to 1000 characters.

### Hardware keys on the controller

| Key | Action |
|---|---|
| D-pad, trackball | Up / Down / Left / Right |
| D-pad center, trackball click, Enter | OK |
| Volume keys | Volume |
| Media keys | Previous / Play/Pause / Next |
| Keyboard | Types text on the receiver |
| Del | Deletes the last typed character |
| Back | Closes the controller app |

While the cursor is in a text box on the controller, direction and character keys are used by that box. Volume and media keys are still sent. Pressing a navigation or direction control, or **Send**, starts a new typing buffer.

## Language
Both apps start in **English** and can be switched to Japanese.
- Controller: **Menu button → Language → 日本語**
- Receiver: the **Language** button on the main screen

The app name in the launcher and the system accessibility screen follow the device language.

## Security
- UDP traffic is **not encrypted or authenticated**. Use it only on a Wi-Fi network you trust.
- The receiver accepts packets only from private, link-local or loopback addresses.
- The allowed-IP setting filters other devices but cannot prevent IP spoofing.
- Stop the service when you are not using it.

## Troubleshooting

| Symptom | Check |
|---|---|
| `No reply` on Ping | Service running? Same Wi-Fi? Correct IP and port? Guest networks and "AP isolation" block device-to-device traffic. |
| Volume works, but navigation does not | Enable the accessibility service (it may need re-enabling after a reinstall or force stop). |
| Stops after a while | Exclude the receiver from battery optimization. Some vendors kill background apps aggressively. |
| Stopped after reboot | The service does not start automatically. Open the app and tap **Start service**. |
| Update fails to install (signature mismatch) | Uninstall the old version first. |

The receiver holds a Wi-Fi lock and a wake lock while the service runs, which uses battery.

## Protocol
One UTF-8 line per datagram, no trailing newline.

| Command | Meaning |
|---|---|
| `NAV:HOME` `NAV:BACK` `NAV:RECENTS` | System navigation |
| `DPAD:UP` `DPAD:DOWN` `DPAD:LEFT` `DPAD:RIGHT` `DPAD:CENTER` | Swipe / tap |
| `VOL:UP` `VOL:DOWN` `VOL:MUTE` | Volume |
| `MEDIA:PLAY_PAUSE` `MEDIA:NEXT` `MEDIA:PREV` | Media |
| `TEXT:<string>` | Text input |
| `PING` | The receiver answers `PONG` |

## Building
GitHub Actions (`.github/workflows/build.yml`) builds both APKs on every push. They are also available as run artifacts.

### Controller
Built without Gradle by `controller-legacy/build.sh` (`aapt` → `javac` → `d8` → `zipalign` → `apksigner`).

- Needs JDK 11, Python 3, build-tools 34.0.0, any recent SDK platform and the API 3 `android.jar` (from [android-1.5_r04-linux.zip](https://dl.google.com/android/repository/android-1.5_r04-linux.zip)).
- Java is compiled against API 3; `check_api.py` then verifies that every referenced class and member exists on API 1.
- `aapt` uses a recent `android.jar`, because `targetSdkVersion` did not exist in API 3.

```bash
ANDROID_HOME=/path/to/sdk ANDROID_JAR=/path/to/api3/android.jar \
JAVA_HOME=/path/to/jdk11 bash controller-legacy/build.sh
# output: controller-legacy/build/controller-legacy.apk
```

### Receiver
Needs JDK 17 and Gradle 8.11.1 (AGP 8.7.3, compileSdk 35, targetSdk 30).

```bash
cd target-modern
gradle wrapper --gradle-version 8.11.1
./gradlew lintDebug assembleDebug
# output: app/build/outputs/apk/debug/app-debug.apk
```

### Releasing
Edit `.github/release-notes.md`, then run **Actions → Build APKs → Run workflow** and enter a tag such as `v1.3`. Both APKs are attached to the new release.

### Signing
CI creates a debug keystore and keeps it in the Actions cache. If the cache expires, a new key is generated and the next APK cannot be installed over the old one.

## Project layout
```
.github/workflows/build.yml
controller-legacy/
  AndroidManifest.xml, build.sh, check_api.py
  res/        layouts (portrait, landscape), strings (en, ja)
  src/        MainActivity.java
target-modern/
  app/src/main/
    java/     MainActivity, RemoteReceiverService,
              RemoteAccessibilityService, Language
    res/      layout, strings (en, ja), accessibility config
```
