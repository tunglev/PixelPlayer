# PixelPlayer: YouTube build and user guide

This version adds on-device YouTube search, single-video downloads, and automatic song-list audio downloads to the supplied PixelPlayer Android project. For lists, open **Search → YouTube · search & download → Download a song list**.

## What is included

- **Song lists:** paste one search phrase per line; process the list in order, resolve the first YouTube video result for each phrase, and save its M4A audio. Pause/resume and retry failed songs are included.

- Search by title/artist or paste a single YouTube video link. Search shows up to ten results, with title, channel, thumbnail, and duration when available.
- **Audio (M4A)** is the default. It downloads audio into `Music/PixelPlayer/YouTube` and asks the existing library scanner to import it for normal offline playback.
- **Video (MP4)** saves video and audio, at up to 1080p, into `Movies/PixelPlayer/YouTube`. The **Open video** button uses an installed video player.
- Background downloads, progress notifications, cancel, retry, and a queue that remains available across normal app restarts.
- **Update downloader** fetches the official yt-dlp nightly extractor through the Android wrapper. Search, downloads, and updates share one native-engine lock; an update or search may wait for a download to finish.
- The Python, QuickJS and FFmpeg components are bundled through Gradle dependencies. No YouTube API key, server, desktop Python installation, or separate FFmpeg installation is needed for the phone app.

M4A is an audio-only MP4 container. Choose this for songs in PixelPlayer. Choose Video (MP4) when you also want the picture; saved videos are not inserted into the audio-only music library.

## Validation status

The core Kotlin sources compiled with a standalone Kotlin compiler, and **all 25 JUnit tests passed**, including 14 batch-specific tests for exact phrases, first-result selection, sequential ordering, failure continuation, cancellation, resume, retry, checkpoint failures, and saved-state serialization. New Kotlin files passed syntax parsing; new resources, manifest changes, and Gradle catalog entries passed structural checks. The literal options and both format selectors were also checked with yt-dlp 2026.11.23. Four local download/conversion checks passed using the actual Kotlin-generated options: M4A and MP4 with preferred MP4/AAC inputs and with WebM/Opus fallback inputs. These checks used synthetic media and desktop FFmpeg, not a phone or live YouTube.

**The complete Android debug APK build now succeeds.** ARM64 and ARMv7 APKs are provided separately from the source archive. Their signatures, ZIP integrity, alignment, Android requirements, and inclusion of the YouTube downloader components were checked. Android device tests and a live YouTube search/download through the phone app remain unverified; the APK has not been run on a physical phone.

The project includes Android instrumentation tests for completed audio publication, duplicate reuse, cleanup after a copy failure, queue restoration, and stale-worker protection. The device tests have not been run in this environment. A synthetic AAC audio fixture is included; those tests do not contact YouTube.

## 1. Install the build tools

Use a current Android Studio version that supports **Android Gradle Plugin 9.2.1**. The original README's older Android Studio/JDK/SDK requirements do not match the supplied source.

| Item | Required by this source |
| --- | --- |
| Java development kit | JDK 21, any vendor; a JRE alone is insufficient |
| Android SDK platform | Android API 37.0 (`platforms;android-37.0`) |
| Android SDK tools | Platform-Tools and the Build-Tools requested during Gradle sync |
| Android Gradle Plugin | 9.2.1, already pinned |
| Gradle | 9.5.1, downloaded by the included wrapper |
| Kotlin catalog version | 2.4.0, already pinned |
| Android downloader wrapper | 0.18.1, already pinned |
| Phone | Android 11 / API 30 or newer |
| Default APK ABIs | arm64-v8a and armeabi-v7a |

In Android Studio:

1. Open **SDK Manager** and install the **Android API 37** platform and **Android SDK Platform-Tools**. Accept requested SDK licenses.
2. Open **Settings → Build, Execution, Deployment → Build Tools → Gradle**. Set **Gradle JDK** to **JDK 21**. Use **Download JDK** if needed. On macOS, these settings are under Android Studio's Settings/Preferences.
3. For command-line builds, also set `JAVA_HOME` to that JDK 21 installation and add its `bin` directory to your `PATH`. `java -version` and `javac -version` should both report 21.

The daemon configuration has been made vendor-neutral so an installed JDK 21 can be used without fetching the original developer's specific JetBrains toolchain.

## 2. Extract and open the project

1. Download and extract **PixelPlayer_YouTube_Source.zip** to a normal local directory, for example `C:\Projects\PixelPlayer-YouTube`.
2. In Android Studio, choose **Open** and select the **PixelPlayer-YouTube** folder containing `settings.gradle.kts` and `gradlew.bat`.
3. Trust your local project if Android Studio asks, then let Gradle sync finish. Internet access is needed for Maven Central, Google's Android repository, the Gradle distribution, and the original project's JitPack dependencies.
4. Let Android Studio configure the SDK path in `local.properties`. Do not copy another computer's `local.properties`.

No new API key is required. Existing integrations in the original app can remain unconfigured if you do not use them.

## 3. Build a debug APK

Open Android Studio's Terminal at the project root.

**Windows PowerShell:**

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug -Ppixelplay.enableAbiSplits=true
```

**macOS / Linux:**

```bash
chmod +x gradlew
./gradlew :app:testDebugUnitTest :app:assembleDebug -Ppixelplay.enableAbiSplits=true
```

The first build downloads the original app's dependencies and the native downloader components, so allow time and disk space. The existing project's other unit tests run along with the new tests.

When the build succeeds, find:

```text
app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
app/build/outputs/apk/debug/app-armeabi-v7a-debug.apk
```

Use the **arm64-v8a** APK for most current Android phones. Use armeabi-v7a only for a compatible 32-bit phone. To check a connected phone's ABI:

```bash
adb shell getprop ro.product.cpu.abi
```

For a universal debug APK, including emulator architectures supplied by the dependencies, build with:

```powershell
.\gradlew.bat :app:assembleDebug -Ppixelplay.enableAbiSplits=false
```

Its expected output is `app/build/outputs/apk/debug/app-debug.apk`. On macOS/Linux, substitute `./gradlew` for `.\gradlew.bat`. A physical Android phone is the preferred first test target for the native download engine.

## 4. Install and launch

The easiest route is Android Studio:

1. Enable **Developer options** and **USB debugging** on the phone.
2. Connect the phone by USB and accept its debugging prompt.
3. Select the **app** run configuration and your phone, then press **Run**.
4. Complete PixelPlayer's existing first-run setup and grant music access. Allow notifications to see background download progress.

Alternatively, install the built APK:

```bash
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

This build appears as **PixelPlayer Batch** and uses `com.theveloper.pixelplay.batch`. It installs alongside the earlier working app: the earlier APK's signing key was not retained, so a compatible in-place update is unavailable. Your existing installation can stay installed. The new key is included at `.signing/pixelplayer-batch-debug.keystore` in the private source package and is selected automatically by the debug signing configuration, so future builds from this source can update PixelPlayer Batch. Its standard debug alias is `androiddebugkey`, and its store/key passwords are `android`.

## 5. Search and download audio

1. Open **Search** in PixelPlayer.
2. Tap **YouTube · search & download**.
3. Enter a song, artist, or video title, or paste a video link such as `https://www.youtube.com/watch?v=VIDEO_ID` or `https://youtu.be/VIDEO_ID`.
4. Tap **Search**. A pasted video link resolves that video; a text query shows up to ten results.
5. Leave **Audio (M4A)** selected and tap **Download** on the desired result.
6. Scroll to **Downloads** to watch the job. You can leave the screen while downloading. Cancel from the job or its notification; use **Retry** on a failed/cancelled job.
7. When it says **Saved**, tap **Open library**. The existing library scanner imports the audio. After it appears, play it normally, including offline.

The saved audio filename is the stable YouTube video ID, while its embedded metadata and library entry use the video title/channel information. Repeating the same video and format reuses an existing completed MediaStore file instead of creating a second copy. A retry can still perform a new network download before detecting the existing saved file.

If a saved track is missing from the library, allow the scan to finish, check music permissions, folder filters and the app's minimum song duration, then refresh the library. Very short clips can be hidden by the existing duration filter.

## 5a. Download a list of songs automatically

1. Open **Search → YouTube · search & download → Download a song list**.
2. Paste your list, with one song/search phrase per line. For example:

   ```text
   Queen Bohemian Rhapsody
   Daft Punk Get Lucky
   Beyoncé Halo
   ```

3. Tap **Start audio downloads**. Each phrase is sent to YouTube as entered using a one-video search. The first video result returned is selected, and its audio is saved as M4A before the next line starts.
4. Watch **Songs in order**. Every row shows the original phrase, the matched first-result title, and its status. A failed first result is marked **Failed**, and processing continues with the next line.
5. Use **Pause list** and **Resume remaining songs** as needed. Completed rows stay completed; an interrupted row retains its already matched video. The list and per-song checkpoints are stored on the phone. Background work continues when you leave the screen, subject to Android scheduling.
6. Use **Retry failed songs** after correcting a connection/downloader problem. This searches the failed phrases again and keeps successful rows intact.
7. Open **Library** to play saved audio. The same shared `Music/PixelPlayer/YouTube` folder is used, so the earlier player can scan those files too.

Blank lines are ignored. Other phrase contents—including case, punctuation, leading/trailing spaces, and repeated lines—are preserved. Numbering is treated as part of a phrase if you paste it. Up to **500 nonblank lines**, each up to **500 characters**, are supported. Invalid or oversized input shows an error instead of silently dropping songs.

Batch input is always interpreted as search text. Use the original single-video screen for a pasted link you want to resolve directly. Public YouTube video search results are used in their returned order. If the first result is unavailable, live, or sign-in-only, the row fails; the next song is then processed. Repeated matches reuse an existing saved audio file where available.

**Start a new list** replaces the currently displayed queue. Previously saved audio files remain in the music folder. The current queue remains available across normal app restarts. A force-stopped app must be reopened before Android can schedule its work again.

## 6. Download an MP4

1. Search or paste a link as above.
2. Select **Video (MP4)**, then tap **Download**.
3. Wait for **Saved** and tap **Open video**. Or find the file in `Movies/PixelPlayer/YouTube` using the Files app.

MP4 downloads include audio when the source provides it. The video resolution is limited to 1080p. FFmpeg merges separate video/audio streams and converts the container when needed. Processing may continue after network progress reaches its maximum; a job is complete only when it says **Saved**.

## 7. Update or troubleshoot the downloader

| Situation | Action |
| --- | --- |
| Search or download begins failing after it previously worked | Tap **Update downloader**, wait for completion, then search/retry. |
| Update or search appears to wait | The native engine finishes its current download first. Cancel that download if you need the search/update immediately. |
| Job stays queued/waiting | Check internet connectivity and available storage. Android can defer background work. |
| Sign-in or bot-check message | Try a different public video or network. This implementation has no account/cookie sign-in flow. |
| No results | Try a more specific query or a direct public video link. Live streams and upcoming premieres are omitted. |
| File does not open | Check it in the Files app. For MP4, install a compatible video player. If the file was deleted, download it again. |
| Native initialization fails | Rebuild with the provided native-packaging settings and the correct ABI. Keep `extractNativeLibs=true` and `jniLibs.useLegacyPackaging=true`. |
| Build says JDK 21/toolchain is missing | Install a full JDK 21 and select it as the Gradle JDK; verify `javac -version`, then restart Gradle sync. |
| Build says API 37 is missing | Install the API 37 SDK platform. Do not lower compileSdk to the README's old SDK level. |
| Dependency resolution fails | Check access to Google's Maven repository, Maven Central and the original JitPack dependencies. Do not change pinned versions at random. |

Interrupted work may restart when Android schedules it again. Explicit cancellation removes the private staged download; retrying a cancelled job starts a new attempt. Files are published only after download/conversion succeeds. Normal failures/cancellation remove partial staging and pending publication rows; abrupt process termination can leave private staging until that job next runs. Completed media remains in the shared Music/Movies folders.

Only single public videos are supported. Playlist/channel links, active live streams, upcoming premieres, DRM-protected media, and sign-in-only content are outside this feature. Download content you own or have permission to save.

## Developer checks

Run only the new JVM tests:

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.theveloper.pixelplay.data.youtube.*"
```

Run the new MediaStore tests with a connected Android device:

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest -Ppixelplay.enableAbiSplits=false -Pandroid.testInstrumentationRunnerArguments.class=com.theveloper.pixelplay.data.youtube.YouTubeMediaPublisherTest
```

For the first device acceptance check, use a short public video you control: search by text, resolve its link, download M4A, verify offline playback in Library, download MP4, verify both picture and sound, cancel an in-progress job, retry, and repeat after leaving/reopening the screen. Also verify the updater and notification cancel action. Device/OS background restrictions can vary.

## Implementation and upstream references

| Part | Location |
| --- | --- |
| Validated input, request construction, parsing, native engine | `app/src/main/java/com/theveloper/pixelplay/data/youtube/` |
| Persistent worker and MediaStore publication | `YouTubeDownloadWorker.kt`, `YouTubeMediaPublisher.kt` in that directory |
| Screen and state | `app/src/main/java/com/theveloper/pixelplay/presentation/youtube/` |
| Navigation and entry point | `Screen.kt`, `AppNavigation.kt`, `SearchScreen.kt` |
| Dependencies and native packaging | `gradle/libs.versions.toml`, `app/build.gradle.kts`, manifest, ProGuard rules |
| Tests | New `data/youtube` directories under `app/src/test` and `app/src/androidTest` |

Upstream documentation: [yt-dlp](https://github.com/yt-dlp/yt-dlp), [Android wrapper 0.18.1](https://github.com/yausername/youtubedl-android/tree/0.18.1), [YouTube JavaScript runtime setup](https://github.com/yt-dlp/yt-dlp/wiki/EJS), [WorkManager foreground downloads](https://developer.android.com/develop/background-work/background-tasks/persistent/how-to/long-running), and [Android shared media storage](https://developer.android.com/training/data-storage/shared/media).

The original project's `LICENSE` and notices are retained. Added component notices are in `THIRD_PARTY_NOTICES.md`; review the original project and dependency licenses before any distribution.
