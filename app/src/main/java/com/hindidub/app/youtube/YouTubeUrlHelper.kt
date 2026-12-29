package com.hindidub.app.youtube

/**
 * Pure Kotlin validator & normalizer for YouTube video URLs.
 */
object YouTubeUrlHelper {

    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")

    fun extractVideoId(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null

        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }

        val schemeSplit = withScheme.split("://", limit = 2)
        if (schemeSplit.size != 2) return null
        val rest = schemeSplit[1]
        val slashIdx = rest.indexOf('/')
        val queryIdx = rest.indexOf('?')
        val hostEnd = when {
            slashIdx >= 0 && queryIdx >= 0 -> minOf(slashIdx, queryIdx)
            slashIdx >= 0 -> slashIdx
            queryIdx >= 0 -> queryIdx
            else -> rest.length
        }
        val host = rest.substring(0, hostEnd).lowercase().removePrefix("www.").removePrefix("m.")
        val pathAndQuery = rest.substring(hostEnd)

        val candidate = when (host) {
            "youtu.be" -> {
                pathAndQuery.removePrefix("/")
                    .substringBefore('?')
                    .substringBefore('/')
                    .substringBefore('#')
            }
            "youtube.com", "music.youtube.com", "youtube-nocookie.com" -> {
                val path = pathAndQuery.substringBefore('?').substringBefore('#')
                val query = pathAndQuery.substringAfter('?', "").substringBefore('#')
                when {
                    path.startsWith("/watch") -> {
                        query.split('&')
                            .mapNotNull { param ->
                                val kv = param.split('=', limit = 2)
                                if (kv.size == 2 && kv[0] == "v") kv[1] else null
                            }
                            .firstOrNull()
                    }
                    path.startsWith("/shorts/") -> path.removePrefix("/shorts/").substringBefore('/')
                    path.startsWith("/embed/") -> path.removePrefix("/embed/").substringBefore('/')
                    path.startsWith("/live/") -> path.removePrefix("/live/").substringBefore('/')
                    else -> null
                }
            }
            else -> null
        }

        return candidate?.takeIf { VIDEO_ID_REGEX.matches(it) }
    }

    fun normalizeWatchUrl(rawUrl: String): String? {
        val id = extractVideoId(rawUrl) ?: return null
        return "https://www.youtube.com/watch?v=$id"
    }

    fun isValidYouTubeUrl(rawUrl: String): Boolean = extractVideoId(rawUrl) != null
}
