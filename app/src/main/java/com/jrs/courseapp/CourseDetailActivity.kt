package com.jrs.courseapp

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.regex.Pattern

class CourseDetailActivity : AppCompatActivity() {
    private val client = OkHttpClient.Builder().build()
    private val tokenPool = TokenPool()
    private val items = mutableListOf<MediaItem>()
    private lateinit var content: LinearLayout
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private var courseName = ""
    private var rawUrl = ""
    private var currentPath = emptyList<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        courseName = intent.getStringExtra("courseName") ?: "Course"
        rawUrl = intent.getStringExtra("rawUrl").orEmpty()
        buildUi()
        loadTxt()
    }

    private fun buildUi() {
        val root = Ui.page(this)
        root.addView(Ui.header(this, courseName.replace('_', ' '), "Browse folders • Lessons • PDFs", ::finish))
        status = Ui.label(this, "Loading course content…", 13f, Ui.muted).apply { setPadding(20, 14, 20, 4) }
        progress = ProgressBar(this)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18, 8, 18, 24) }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(status); body.addView(progress); body.addView(content)
        root.addView(Ui.scroll(this, body), LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun loadTxt() {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val req = Request.Builder().url(rawUrl).header("User-Agent", AppConfig.USER_AGENT).build()
                client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) error("Course file returned HTTP ${res.code}")
                    val parsed = parseItems(res.body?.string().orEmpty())
                    withContext(Dispatchers.Main) {
                        items.clear(); items.addAll(parsed); progress.visibility = View.GONE
                        currentPath = emptyList(); renderFolder(currentPath)
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    progress.visibility = View.GONE
                    status.text = "Unable to load this course. ${e.message ?: "Please try again."}"
                }
            }
        }
    }

    private fun parseItems(text: String): List<MediaItem> {
        val parsed = mutableListOf<MediaItem>()
        val seen = mutableSetOf<String>()
        val unitRe = Regex("(?:unit|u)\\s*[-_:#]*0*(\\d+)", RegexOption.IGNORE_CASE)
        val lecRe = Regex("(?:lecture|lect|lec|lesson)\\s*[-_:#]*0*(\\d+)", RegexOption.IGNORE_CASE)
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            val urlMatch = Regex("https?://\\S+", RegexOption.IGNORE_CASE).find(line) ?: return@forEach
            val url = urlMatch.value.trimEnd(')', ']', '}', ',', ';')
            if (!seen.add(url)) return@forEach
            val cleanUrl = url.substringBefore('?').lowercase(Locale.ROOT)
            val pdf = cleanUrl.endsWith(".pdf")
            val video = cleanUrl.endsWith(".mp4") || cleanUrl.endsWith(".m3u8") || cleanUrl.endsWith(".mpd")
            if (!pdf && !video) return@forEach

            // TXT records use [Home → folder → subfolder] Lesson title : URL.
            val prefix = line.substring(0, urlMatch.range.first).trim().trimEnd(':').trim()
            val close = prefix.indexOf(']')
            val open = prefix.indexOf('[')
            val pathText = if (open >= 0 && close > open) prefix.substring(open + 1, close) else ""
            val titleText = if (close >= 0) prefix.substring(close + 1).trim().trimStart(':', '-', '|') else prefix
            val folders = pathText.split(Regex("\\s*(?:→|->|/)\\s*"))
                .map { it.trim() }.filter { it.isNotBlank() && !it.equals("Home", true) }
            val title = titleText
                .replace(Regex("\\s*\\[(?:PDF|VIDEO)]\\s*$", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s*[✓✔]\\s*done\\s*$", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s{2,}"), " ").trim()
                .ifBlank { url.substringAfterLast('/').substringBefore('?') }

            if (video) tokenPool.addFromUrl(url)
            val unit = unitRe.find(title)?.groupValues?.getOrNull(1)?.let { "Unit ${it.padStart(2, '0')}" }
                ?: folders.lastOrNull() ?: "General"
            val lectureNo = lecRe.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 999
            val subject = folders.firstOrNull() ?: "General"
            parsed.add(MediaItem(courseName, subject, unit, lectureNo, title, url, pdf, folders))
        }
        return parsed
    }

    private fun groupsAt(path: List<String>): List<LectureGroup> {
        val here = items.filter { it.folderPath == path }
        val grouped = linkedMapOf<String, MutableList<MediaItem>>()
        here.forEach { item ->
            val key = AppConfig.normalize(item.title)
            grouped.getOrPut(key) { mutableListOf() }.add(item)
        }
        return grouped.map { (key, values) ->
            val video = values.firstOrNull { !it.isPdf }
            val pdf = values.firstOrNull { it.isPdf }
            val base = video ?: pdf!!
            LectureGroup(key, video?.title ?: base.title, video, pdf, base.unit, base.subject, base.lectureNo)
        }.sortedWith(compareBy({ if (it.lectureNo == 999) Int.MAX_VALUE else it.lectureNo }, { it.title.lowercase() }))
    }

    private fun renderFolder(path: List<String>) {
        currentPath = path
        content.removeAllViews()
        if (path.isNotEmpty()) {
            content.addView(Ui.action(this, "‹  Back", Ui.blue) {
                renderFolder(path.dropLast(1))
            })
            content.addView(Ui.space(this, 10))
        }
        val childFolders = items.mapNotNull { item ->
            if (item.folderPath.size > path.size && item.folderPath.take(path.size) == path) item.folderPath[path.size] else null
        }.distinct().sortedBy { it.lowercase() }

        val lessons = groupsAt(path)
        status.text = (if (path.isEmpty()) "Course library" else path.joinToString("  ›  ")) +
            "   •   ${childFolders.size} folders   •   ${lessons.size} lessons"

        childFolders.forEach { folder ->
            val count = items.count { it.folderPath.size > path.size && it.folderPath.take(path.size + 1) == path + folder }
            val card = Ui.card(this, 18).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
            val icon = Ui.label(this, "📁", 25f, Ui.blue)
            card.addView(icon)
            val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(14, 0, 8, 0); layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
            labels.addView(Ui.label(this, folder, 16f, Ui.ink, true))
            labels.addView(Ui.label(this, "$count study files", 12f, Ui.muted))
            card.addView(labels)
            card.addView(Ui.label(this, "›", 28f, Ui.blue, true))
            card.setOnClickListener { renderFolder(path + folder) }
            content.addView(card); content.addView(Ui.space(this, 10))
        }

        lessons.forEach { lesson ->
            lesson.video?.let { video ->
                val videoCard = Ui.card(this, 16)
                videoCard.orientation = LinearLayout.HORIZONTAL
                videoCard.gravity = android.view.Gravity.CENTER_VERTICAL
                videoCard.addView(Ui.label(this, "▶", 22f, Ui.blue, true))
                videoCard.addView(Ui.label(this, lesson.title, 14f, Ui.ink, true).apply {
                    maxLines = 2
                    setPadding(12, 0, 8, 0)
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                })
                videoCard.addView(Ui.action(this, "Watch", Ui.blue) { openVideo(video) })
                videoCard.addView(Space(this).apply { minimumWidth = 6 })
                videoCard.addView(Ui.action(this, "↓", Ui.green) { downloadVideo(video) })
                content.addView(videoCard)
                content.addView(Ui.space(this, 8))
            }
            lesson.pdf?.let { pdf ->
                val pdfCard = Ui.card(this, 16)
                pdfCard.orientation = LinearLayout.HORIZONTAL
                pdfCard.gravity = android.view.Gravity.CENTER_VERTICAL
                pdfCard.addView(Ui.label(this, "▤", 22f, 0xFF8B5CF6.toInt(), true))
                pdfCard.addView(Ui.label(this, lesson.title + " (PDF)", 14f, Ui.ink, true).apply {
                    maxLines = 2
                    setPadding(12, 0, 8, 0)
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                })
                pdfCard.addView(Ui.action(this, "View", 0xFF8B5CF6.toInt()) { openPdf(pdf) })
                pdfCard.addView(Space(this).apply { minimumWidth = 6 })
                pdfCard.addView(Ui.action(this, "↓", Ui.green) { downloadPdf(pdf) })
                content.addView(pdfCard)
                content.addView(Ui.space(this, 8))
            }
        }
        if (childFolders.isEmpty() && lessons.isEmpty()) {
            content.addView(Ui.label(this, "This folder is empty.", 14f, Ui.muted))
        }
    }

    private fun openVideo(item: MediaItem) {
        startActivity(Intent(this, PlayerActivity::class.java).putExtra("title", item.title).putExtra("url", item.url).putExtra("token", tokenPool.tokenFor(item.url).orEmpty()))
    }
    private fun openPdf(item: MediaItem) {
        startActivity(Intent(this, PdfActivity::class.java).putExtra("title", item.title).putExtra("url", item.url).putExtra("token", tokenPool.tokenFor(item.url).orEmpty()))
    }
    private fun downloadPdf(item: MediaItem) = download(item)
    private fun downloadVideo(item: MediaItem) = download(item)

    private fun download(item: MediaItem) {
        val extension = item.url.substringBefore('?').substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (extension == "m3u8" || extension == "mpd") {
            Toast.makeText(this, "This lesson uses adaptive streaming. Offline saving needs the stream's segment access and is not supported by a manifest-only download.", Toast.LENGTH_LONG).show()
            return
        }
        // Keep the original signed URL intact. Never append a token to an already signed/query URL.
        val token = if (item.url.contains("?")) "" else tokenPool.tokenFor(item.url).orEmpty()
        startActivity(Intent(this, DownloadsActivity::class.java)
            .putExtra("downloadUrl", item.url)
            .putExtra("downloadToken", token)
            .putExtra("downloadTitle", item.title)
            .putExtra("downloadFileName", item.fileName)
            .putExtra("downloadIsPdf", item.isPdf))
    }

}
