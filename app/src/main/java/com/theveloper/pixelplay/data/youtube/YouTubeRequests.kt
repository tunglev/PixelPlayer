package com.theveloper.pixelplay.data.youtube

import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File

object YouTubeRequests {
    private fun base(target: String) = YoutubeDLRequest(target).apply {
        addOption("--ignore-config")
        addOption("--no-playlist")
        addOption("--no-color")
        addOption("--socket-timeout", 30)
        addOption("--retries", 3)
        addOption("--extractor-retries", 2)
        // The Android wrapper supplies QuickJS. Official EJS scripts are needed by YouTube.
        addOption("--remote-components", "ejs:github")
    }

    fun search(input: String) = base(YouTubeInput.searchTarget(input)).apply {
        addOption("--dump-single-json")
        addOption("--flat-playlist")
        addOption("--skip-download")
        addOption("--playlist-end", 10)
        addOption("--no-warnings")
    }

    fun firstSearch(phrase: String): YoutubeDLRequest {
        YouTubeBatchInput.validateQuery(phrase)
        // The ytsearch extractor returns video results in YouTube's order. Do not rewrite the query.
        return base("ytsearch1:$phrase").apply {
            addOption("--dump-single-json")
            addOption("--flat-playlist")
            addOption("--skip-download")
            addOption("--playlist-end", 1)
            addOption("--no-warnings")
        }
    }

    fun download(video: YouTubeVideo, format: YouTubeDownloadFormat, directory: File) = base(video.url).apply {
        // Keep filenames independent of the title and URL. Publish through MediaStore after success.
        addOption("-o", File(directory, "media.%(ext)s").absolutePath)
        addOption("--no-simulate")
        addOption("--newline")
        addOption("--no-mtime")
        addOption("--embed-metadata")
        addOption("--match-filters", "!is_live & !is_upcoming")
        when (format) {
            YouTubeDownloadFormat.AUDIO -> {
                addOption("-f", "bestaudio[ext=m4a]/bestaudio/best")
                addOption("-x")
                addOption("--audio-format", "m4a")
                addOption("--audio-quality", "0")
            }
            YouTubeDownloadFormat.VIDEO -> {
                // Bound storage use. FFmpeg converts incompatible codecs when necessary.
                addOption("-f", "bv*[height<=1080][ext=mp4]+ba[ext=m4a]/b[height<=1080][ext=mp4]/bv*[height<=1080]+ba/b[height<=1080]")
                addOption("--merge-output-format", "mp4")
                addOption("--recode-video", "mp4")
            }
        }
    }
}
