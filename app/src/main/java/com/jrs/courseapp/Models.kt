package com.jrs.courseapp

import java.util.Locale
import java.util.regex.Pattern

object AppConfig {
    const val REPO_API_URL = "https://api.github.com/repos/Jitu9900/courses-txt/contents"
    const val USER_AGENT = "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36"
    const val REFERER = "https://player.akamai.net.in/"
    val STREAM_HEADERS = mapOf(
        "Referer" to REFERER,
        "User-Agent" to USER_AGENT,
        "Accept" to "*/*",
        "Accept-Encoding" to "identity"
    )
    private val tokenPattern = Pattern.compile("edge-cache-token=([^&\\s]+)", Pattern.CASE_INSENSITIVE)
    fun extractToken(url: String): String? = tokenPattern.matcher(url).let { if (it.find()) it.group(1) else null }
    fun baseDirOf(url: String): String = url.substringBefore("?").substringBeforeLast("/", "")
    fun safeName(s: String): String = s.replace(Regex("[\\\\/:*?\"<>|]+"), "_").replace(Regex("\\s+"), " ").trim(' ', '.', '_').ifBlank { "download" }.take(100)
    fun normalize(s: String): String = s.lowercase(Locale.ROOT)
        .replace(Regex("\\[(pdf|video)\\]", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\.(pdf|mp4|m3u8|mpd)$"), "")
        .replace(Regex("\\b(pdf|video)\\b"), "")
        .replace(Regex("[^a-z0-9]+"), " ").trim()
}

data class CourseRepoFile(val name: String, val downloadUrl: String)
data class MediaItem(
    val course: String,
    val subject: String,
    val unit: String,
    val lectureNo: Int,
    val title: String,
    val url: String,
    val isPdf: Boolean,
    val folderPath: List<String> = emptyList()
) {
    val fileName: String get() = "${AppConfig.safeName("${course}_$title")}.${if (isPdf) "pdf" else if (url.substringBefore('?').endsWith(".mpd", true) || url.substringBefore('?').endsWith(".m3u8", true)) "m3u8" else "mp4"}"
}
data class LectureGroup(
    val key: String,
    val title: String,
    val video: MediaItem?,
    val pdf: MediaItem?,
    val unit: String,
    val subject: String,
    val lectureNo: Int
)

class TokenPool {
    private val pool = mutableMapOf<String, String>()
    fun addFromUrl(url: String) { AppConfig.extractToken(url)?.let { pool[AppConfig.baseDirOf(url)] = it; if (!pool.containsKey("*")) pool["*"] = it } }
    fun tokenFor(url: String): String? = AppConfig.extractToken(url) ?: pool[AppConfig.baseDirOf(url)] ?: pool["*"]
}
