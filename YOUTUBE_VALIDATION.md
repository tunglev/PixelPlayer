# Batch audio update validation — 2026-12-05

The batch version is **PixelPlayer Batch**, package `com.theveloper.pixelplay.batch`, version `0.7.6-batch` (code 10). It installs alongside the earlier app because that build's signing key is unavailable. The current debug signing key is retained in `.signing/pixelplayer-batch-debug.keystore` in the source package and selected by Gradle for compatible future batch builds.

| Check | Result |
| --- | --- |
| Complete Android build | `:app:assembleDebug` succeeded for ARM64 and ARMv7 |
| Core JVM tests | 25/25 passed: 14 new batch tests plus the 11 earlier YouTube tests |
| Batch policy coverage | Verbatim phrases, blank lines, bounds validation, first-slot selection, sequential order, continue after search/download failure, cancellation, resume, retry failed rows, checkpoint failure, metadata serialization and reuse status |
| JVM test setup | Standalone Kotlin 2.3.20 / JDK 21 / JUnit 4.13.2; upstream 0.18.1 request-builder sources; not the full Gradle unit-test suite |
| Hilt worker registration | Generated batch-worker factory and worker-map module are present |
| APK verification | Both signatures, archive integrity, ABI, package/version, minimum Android version, native extraction setting and ZIP alignment passed |
| Signing continuity | Each APK's certificate matches the debug keystore included with this source |
| Contents | Batch worker, repository, processor, screen resource, Python, QuickJS and FFmpeg confirmed in APKs |

The new batch screen, MediaStore queue-restoration tests, OS-managed background behavior, and end-to-end live YouTube list downloading have not been run on a physical Android device in this environment. Two new Android instrumentation tests cover persisted queue restoration and stale-worker protection; they are included but not executed. The earlier single-video build was reported working by the user.

The batch uses `ytsearch1:` with the unchanged line as its query, then selects only the first returned slot. It does not substitute a later result after a failure. Successful/failed rows and resolved-video metadata are checkpointed; interrupted matched rows reuse their video on resume. Staging directories include the worker ID so a stopped attempt cannot remove a new attempt's files.

## Batch APK artifacts

- `PixelPlayer_Batch_ARM64.apk`: 228909799 bytes; SHA-256 `ae7210f83bf3de81327be4c8d42e2db1ca5c522c4682221765145eb9c15aa719`.
- `PixelPlayer_Batch_ARMv7.apk`: 220895243 bytes; SHA-256 `9aedb7265d73b5189ae816f9d1ef36e125bd12025c5672a82999fbf6a6a87e88`.

Certificate SHA-256: `baa64eb203046d2b44c39be02751f4a2369acf78e288f878eee5ba0b62596c8f`.

---

# YouTube integration validation — 2026-12-03

## Passed

| Check | Result |
| --- | --- |
| Complete Android debug build | `:app:assembleDebug` succeeded with Gradle 9.5.1, JDK 21, AGP 9.2.1 and Android SDK 37.0 |
| APK signatures and alignment | ARM64 and ARMv7 APKs verified with Android Build-Tools `apksigner` and `zipalign -c -P 16 4` |
| APK contents | Confirmed YouTube worker, UI resource entry, yt-dlp resource, Python, QuickJS and FFmpeg components are present |
| New core JVM tests | 11/11 passed under JUnit 4.13.2 |
| Core Kotlin compilation | `YouTubeInput`, `YouTubeRequests`, `YouTubeSearchParser` and their tests compiled with Kotlin 2.4.0-dev-6891 on Java 21 |
| Wrapper request API | Used unmodified `YoutubeDLRequest` and `YoutubeDLOptions` sources from the upstream 0.18.1 tag for the standalone test run |
| Option validation | yt-dlp 2026.11.23 accepted all 20 literal option declarations; both production format selectors compiled |
| Live/upcoming filter | Non-live accepted; live and explicitly upcoming metadata rejected |
| Audio, preferred input | AAC/M4A downloaded and saved as audio-only M4A |
| Audio, fallback input | WebM/Opus downloaded, converted, and saved as AAC in M4A |
| Video, preferred input | Separate H.264/MP4 and AAC/M4A inputs merged into MP4 with video and audio |
| Video, fallback input | Separate VP9/WebM and Opus/WebM inputs produced an MP4 with video and audio |
| Syntax/resource checks | New Kotlin files and navigation edits parsed; added XML and TOML parsed; new resource references resolved in source |
| Gradle distribution | Downloaded Gradle 9.5.1 through a separate route and verified the SHA-256 against the included wrapper configuration |

The media checks used a local HTTP server and synthetic 64×64 video / sine-wave audio. The command options were exported by running the actual Kotlin `YouTubeRequests.download()` implementation. yt-dlp was given local fixture metadata to avoid a live service dependency. `ffprobe` verified the resulting container and audio/video streams.

## Not verified

- Release/R8 build and the original app's full test suite. The 11 new JVM tests were run standalone during the earlier validation.
- The Compose screen on a phone, native wrapper initialization on Android, notification lifecycle, and OS-managed background cancellation/restart behavior.
- Live YouTube search, signature solving, and downloads through the Android wrapper.
- The two new device instrumentation tests in `YouTubeMediaPublisherTest`: publication/duplicate reuse and pending-row cleanup on failure.

A full JDK 21 and Android SDK 37.0 were installed, and local proxy/certificate settings were configured for the build environment. Complete Android compilation and debug APK packaging then succeeded. The source archive contains source and tests; signed APKs are separate deliverables. Package verification establishes that the APK is signed and structurally valid; it does not replace a device or live-service test.

## Reproduce on a development computer

Follow `YOUTUBE_BUILD_AND_USER_GUIDE.md` to install JDK 21 and API 37, then run:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug -Ppixelplay.enableAbiSplits=true
.\gradlew.bat :app:connectedDebugAndroidTest -Ppixelplay.enableAbiSplits=false -Pandroid.testInstrumentationRunnerArguments.class=com.theveloper.pixelplay.data.youtube.YouTubeMediaPublisherTest
```

On macOS/Linux use `./gradlew`. Run the device acceptance sequence described in the user guide before relying on the downloader for regular use.
