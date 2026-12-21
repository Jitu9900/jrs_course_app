package com.jrs.mantara

import java.util.regex.Pattern

object AppConfig {
    const val REPO_OWNER = "Jitu9900"
    const val REPO_NAME = "courses-txt"
    const val REPO_API_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/contents"

    const val USER_AGENT = "Dalvik/2.1.0 (Linux; U; Android 16; RMX5110 Build/BP2A.250605.015)"
    const val REFERER = "https://player.akamai.net.in/"

    val STREAM_HEADERS = mapOf(
        "Referer" to REFERER,
        "User-Agent" to USER_AGENT,
        "Accept-Encoding" to "identity"
    )

    private val TOK_RE = Pattern.compile("edge-cache-token=([^&\s]+)")

    fun extractToken(url: String): String? {
        val m = TOK_RE.matcher(url)
        return if (m.find()) m.group(1) else null
    }

    fun baseDirOf(url: String): String {
        val noQuery = url.substringBefore("?")
        val idx = noQuery.lastIndexOf("/")
        return if (idx > 0) noQuery.substring(0, idx) else noQuery
    }

    fun safeFileName(raw: String, ext: String): String {
        val cleaned = raw.replace(Regex("[\\/:*?"<>|]+"), "_")
            .replace(Regex("\s+"), " ")
            .trim(' ', '.', '_')
        val base = if (cleaned.isEmpty()) "file" else cleaned.take(96)
        return "$base.$ext"
    }

    fun cleanCourseTitle(rawFileName: String): String {
        return rawFileName
            .removeSuffix(".txt")
            .replace('_', ' ')
            .replace(Regex("\s+"), " ")
            .trim()
    }

    fun cleanDisplayTitle(rawTitle: String): String {
        return rawTitle
            .replace(Regex("\s*\|\|\s*"), " | ")
            .replace(Regex("\s+II\s+"), " | ")
            .replace(Regex("\s+"), " ")
            .trim()
    }

    fun normalizeLectureKey(rawTitle: String): String {
        val m = Pattern.compile("(?:Lecture|Lec|L)\s*0*(\d+)", Pattern.CASE_INSENSITIVE).matcher(rawTitle)
        return if (m.find()) "L${m.group(1)!!.toInt()}" else rawTitle.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
    }
}

data class CourseRepoFile(
    val fileName: String,
    val displayTitle: String,
    val downloadUrl: String
)

data class MediaItem(
    val course: String,
    val category: String,
    val subCategory: String,
    val unit: String,
    val lectureNo: Int,
    val rawTitle: String,
    val displayTitle: String,
    val url: String,
    val isPdf: Boolean,
    val pairedPdfUrl: String? = null,
    val pairedPdfTitle: String? = null
) {
    val offlineFileName: String
        get() = AppConfig.safeFileName("${course}_${rawTitle}", if (isPdf) "pdf" else "mp4")
}

object TokenPool {
    private val pool = linkedMapOf<String, String>()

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

    fun allTokens(): List<String> = pool.values.distinct()
}
