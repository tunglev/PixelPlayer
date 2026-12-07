package com.theveloper.pixelplay.data.youtube

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

object YouTubeSearchParser {
    fun first(json: String): YouTubeVideo {
        val root = JsonParser.parseString(json).asJsonObject
        val entries = root.get("entries")
        val first = if (entries == null) root else entries.takeIf { it.isJsonArray }?.asJsonArray?.firstOrNull()
        check(first != null && first.isJsonObject) { "YouTube returned no first video result for this phrase." }
        // Parse only slot one. Filtering the whole result list would silently select a different video.
        return parse(first.toString()).singleOrNull()
            ?: error("The first YouTube result is unavailable, live, or an upcoming premiere.")
    }

    fun parse(json: String): List<YouTubeVideo> {
        val root = JsonParser.parseString(json).asJsonObject
        val entries = root.getAsJsonArray("entries")?.toList() ?: listOf(root)
        return entries.mapNotNull { entry ->
            if (!entry.isJsonObject) return@mapNotNull null
            val item = entry.asJsonObject
            val id = item.text("id") ?: return@mapNotNull null
            if (!YouTubeInput.isVideoId(id)) return@mapNotNull null
            if (item.text("live_status") in setOf("is_live", "is_upcoming", "post_live") ||
                item.get("is_live")?.takeIf { it.isJsonPrimitive }?.asString == "true") return@mapNotNull null
            YouTubeVideo(
                id = id,
                title = item.text("title")?.take(500) ?: id,
                artist = (item.text("artist") ?: item.text("uploader") ?: item.text("channel") ?: "YouTube").take(300),
                durationSeconds = item.get("duration")?.safeLong()?.coerceAtLeast(0) ?: 0,
                thumbnail = item.text("thumbnail") ?: item.getAsJsonArray("thumbnails")
                    ?.lastOrNull { it.isJsonObject }?.asJsonObject?.text("url")
            )
        }.distinctBy { it.id }.take(10)
    }

    private fun JsonObject.text(key: String): String? = get(key)
        ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
        ?.asString?.takeIf { it.isNotBlank() }

    private fun JsonElement.safeLong(): Long? = runCatching { asDouble.toLong() }.getOrNull()
}
