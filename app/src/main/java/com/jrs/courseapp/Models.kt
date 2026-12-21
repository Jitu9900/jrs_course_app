package com.jrs.courseapp

import java.util.regex.Pattern

object AppConfig {
    const val REPO_API_URL = "https://api.github.com/repos/Jitu9900/courses-txt/contents"
    const val USER_AGENT = "Dalvik/2.1.0 (Linux; U; Android 16; RMX5110 Build/BP2A.250605.015)"
    const val REFERER = "https://player.akamai.net.in/"

    val STREAM_HEADERS = mapOf(
        "Referer" to REFERER,
        "User-Agent" to USER_AGENT,
        "Accept-Encoding" to "identity"
    )

    private val TOK_RE = Pattern.compile("edge-cache-token=([^&\\s]+)")

    fun extractToken(url: String): String? {
        val m = TOK_RE.matcher(url)
        return if (m.find()) m.group(1) else null
    }

    fun baseDirOf(url: String): String {
        val noQuery = url.substringBefore("?")
        val idx = noQuery.lastIndexOf("/")
        return if (idx > 0) noQuery.substring(0, idx) else noQuery
    }

    fun safeName(s: String): String {
        val cleaned = s.replace(Regex("[\\\\/:*?\"<>|]+"), "_")
            .replace(Regex("\\s+"), " ")
            .trim(' ', '.', '_')
        return if (cleaned.isEmpty()) "untitled" else cleaned.take(100)
    }
}

data class CourseRepoFile(
    val name: String,
    val downloadUrl: String
)

data class MediaItem(
    val course: String,
    val subject: String,
    val unit: String,
    val lectureNo: Int,
    val title: String,
    val url: String,
    val isPdf: Boolean
) {
    val fileName: String
        get() = "${AppConfig.safeName("${course}_$title")}.${if (isPdf) "pdf" else "mp4"}"
}

class TokenPool {
    private val pool = mutableMapOf<String, String>()

    fun addFromUrl(url: String) {
        val tok = AppConfig.extractToken(url) ?: return
        pool[AppConfig.baseDirOf(url)] = tok
        if (!pool.containsKey("*")) {
            pool["*"] = tok
        }
    }

    fun tokenFor(url: String): String? {
        return AppConfig.extractToken(url) ?: pool[AppConfig.baseDirOf(url)] ?: pool["*"]
    }
}
