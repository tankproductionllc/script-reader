# Script Reader

A teleprompter for Android that listens to you read and scrolls the script at your speaking pace.
Mount the phone beside your lens, tap Start and talk. Stop, and it waits. Skip a few words, and it catches up.

**[Download the APK](https://github.com/tankproductionllc/script-reader/releases/latest/download/script-reader.apk)** (Android 8 or newer)

- Jump far ahead and four matching words in a row bring it to your place
- Follows your voice (US English), or rolls at a set speed from 1 to 10
- Drag to any line, text size 18 to 56, mirror mode for teleprompter glass
- Share text from any app to load it as your script
- One permission, the microphone. No ads, analytics or accounts

The app stores your script on the phone and has no internet access of its own. Speech is turned into text by
the phone's own recognizer: on the device when the English (US) language pack is installed, otherwise by the
phone's default speech service, which may use the network.

## Build

Needs JDK 21 and Android SDK 37.

    ./gradlew testDebugUnitTest assembleRelease

Release signing reads `~/keystores/script-reader/keystore.properties`, or the file named in
`SCRIPT_READER_SIGNING`. Without it the release APK is unsigned.

The word matching is in `Matcher.kt`, with its tests in `MatcherTest.kt`. To watch it follow over adb:

    adb shell setprop log.tag.ScriptReader DEBUG
    adb logcat -s ScriptReader VoiceFollow

Archivo and JetBrains Mono are used under the SIL Open Font License. See `licenses/`.
