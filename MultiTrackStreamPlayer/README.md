# MultiTrack Stream Player (Android / Kotlin / Jetpack Compose / Media3)

Production-ready Android media player built with **Kotlin**, **Jetpack Compose (Material 3)**, and **AndroidX Media3 1.5.1 (ExoPlayer)** supporting HLS (`.m3u8`), MPEG-DASH (`.mpd`), muxed multi-audio segment probing, Node-RED endpoints, custom HTTP headers, local `.srt`/`.vtt` subtitles, and an **Open with / v2** external video player chooser.

## Opening & Building an APK in Android Studio

1. **Install Prerequisites**: Android Studio Ladybug (2024.2.1) or newer with **JDK 17** and **Android SDK Platform 35**.
2. **Open Project**: In Android Studio choose **File -> Open...** and select this `MultiTrackStreamPlayer` root folder (containing `settings.gradle.kts`).
3. **Gradle Sync**: Wait for Gradle Sync to finish downloading Media3, Jetpack Compose, and OkHttp dependencies.
4. **Build Debug APK**:
   - Menu: **Build -> Build Bundle(s) / APK(s) -> Build APK(s)**
   - Or CLI: `./gradlew assembleDebug`
   - Output: `app/build/outputs/apk/debug/app-debug.apk`
5. **Build Signed Release APK**:
   - Menu: **Build -> Generate Signed App Bundle / APK -> APK**
   - Create or select your keystore, choose `release`, and click **Create**.
   - Output: `app/release/app-release.apk`

## Node-RED Endpoint Testing

- `AndroidManifest.xml` enables `android:usesCleartextTraffic="true"` and `@xml/network_security_config` so local LAN endpoints like `http://192.168.1.100:1880/api/stream` work immediately.
- When testing on an Android Emulator against Node-RED running on your workstation, use `http://10.0.2.2:1880/...` or run `adb reverse tcp:1880 tcp:1880` and use `http://127.0.0.1:1880/...`.
- Supported Node-RED responses:
  - JSON object: `{"streamUrl": "https://...", "title": "My Stream", "headers": {"Referer": "https://..."}}`
  - JSON array of stream objects or URLs
  - Plain text containing an `http://` or `https://` URL
  - Direct `#EXTM3U` or `<MPD>` playlist response
