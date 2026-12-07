package com.theveloper.pixelplay.data.youtube

import java.net.URI
import java.net.URLDecoder

/** Only video IDs cross the download boundary; never pass arbitrary URLs or flags to yt-dlp. */
object YouTubeInput {
    private val videoIdPattern = Regex("[A-Za-z0-9_-]{11}")
    private val hosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com")

    fun isVideoId(value: String): Boolean = videoIdPattern.matches(value)

    fun videoUrl(id: String): String {
        require(isVideoId(id)) { "Invalid YouTube video ID." }
        return "https://www.youtube.com/watch?v=$id"
    }

    fun searchTarget(input: String): String {
        val text = input.trim()
        require(text.isNotEmpty() && text.length <= 500 && text.none { it.isISOControl() }) {
            "Enter a search or a YouTube video link (up to 500 characters)."
        }
        val looksLikeUrl = text.contains("://") ||
            Regex("^(?:www\\.|m\\.|music\\.)?(?:youtube\\.com|youtu\\.be)(?:/|$)", RegexOption.IGNORE_CASE)
                .containsMatchIn(text)
        return if (looksLikeUrl) canonicalVideoUrl(text) else "ytsearch10:$text"
    }

    fun canonicalVideoUrl(input: String): String {
        val text = input.trim()
        require(text.length <= 2000 && text.none { it.isISOControl() }) { "Invalid YouTube link." }
        val uri = try {
            URI(if (text.contains("://")) text else "https://$text")
        } catch (_: Exception) {
            throw IllegalArgumentException("Invalid YouTube link.")
        }
        require(uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) {
            "Use an http or https YouTube video link."
        }
        val host = uri.host?.lowercase().orEmpty()
        require(uri.userInfo == null && uri.port == -1 && (host in hosts || host == "youtu.be" || host == "www.youtu.be")) {
            "Use a youtube.com or youtu.be video link."
        }
        val segments = uri.path.orEmpty().trim('/').split('/')
        val id = when {
            host == "youtu.be" || host == "www.youtu.be" -> segments.singleOrNull()
            segments == listOf("watch") -> uri.rawQuery.orEmpty().split('&')
                .firstOrNull { it.substringBefore('=') == "v" }
                ?.substringAfter('=')?.let { URLDecoder.decode(it, "UTF-8") }
            segments.size == 2 && segments[0] in setOf("shorts", "live", "embed") -> segments[1]
            else -> null
        }
        require(id != null && isVideoId(id)) { "Paste a single YouTube video link, not a playlist or channel." }
        return videoUrl(id)
    }
}

enum class YouTubeDownloadFormat(val extension: String, val mimeType: String) {
    AUDIO("m4a", "audio/mp4"),
    VIDEO("mp4", "video/mp4")
}

data class YouTubeVideo(
    val id: String,
    val title: String,
    val artist: String,
    val durationSeconds: Long = 0,
    val thumbnail: String? = null
) {
    val url: String get() = YouTubeInput.videoUrl(id)
}
