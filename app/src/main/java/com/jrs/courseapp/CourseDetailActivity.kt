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
import java.io.File
import java.io.FileOutputStream
import java.util.regex.Pattern

class CourseDetailActivity : AppCompatActivity() {

    private lateinit var listView: ListView
    private lateinit var progress: ProgressBar
    private lateinit var statusText: TextView

    private val items = mutableListOf<MediaItem>()
    private val tokenPool = TokenPool()
    private val client = OkHttpClient()
    private var courseName = ""
    private var rawUrl = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        courseName = intent.getStringExtra("courseName") ?: "Course"
        rawUrl = intent.getStringExtra("rawUrl") ?: ""

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0F1419.toInt())
        }

        val header = TextView(this).apply {
            text = courseName
            textSize = 17f
            setPadding(32, 36, 32, 24)
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0xFF1A222B.toInt())
        }

        progress = ProgressBar(this).apply {
            isIndeterminate = true
            visibility = View.GONE
        }

        statusText = TextView(this).apply {
            setPadding(32, 12, 32, 12)
            setTextColor(0xFF80CBC4.toInt())
            textSize = 12f
        }

        listView = ListView(this).apply {
            dividerHeight = 2
            setOnItemClickListener { _, _, pos, _ ->
                val item = items[pos]
                if (item.isPdf) {
                    val i = Intent(this@CourseDetailActivity, PdfActivity::class.java).apply {
                        putExtra("title", item.title)
                        putExtra("url", item.url)
                    }
                    startActivity(i)
                } else {
                    val i = Intent(this@CourseDetailActivity, PlayerActivity::class.java).apply {
                        putExtra("title", item.title)
                        putExtra("url", item.url)
                        putExtra("token", tokenPool.tokenFor(item.url) ?: "")
                    }
                    startActivity(i)
                }
            }
            setOnItemLongClickListener { _, _, pos, _ ->
                val item = items[pos]
                downloadItem(item)
                true
            }
        }

        root.addView(header)
        root.addView(progress)
        root.addView(statusText)
        root.addView(listView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        loadTxt()
    }

    private fun loadTxt() {
        progress.visibility = View.VISIBLE
        statusText.text = "Loading & sorting lectures..."
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val req = Request.Builder().url(rawUrl).build()
                val res = client.newCall(req).execute()
                if (!res.isSuccessful) throw Exception("HTTP ${res.code}")
                val text = res.body?.string() ?: ""

                val unitRe = Pattern.compile("(?:Unit|U)\\s*0*(\\d+)", Pattern.CASE_INSENSITIVE)
                val lecRe = Pattern.compile("(?:Lecture|Lec|L)\\s*0*(\\d+)", Pattern.CASE_INSENSITIVE)
                val seen = mutableSetOf<String>()
                val parsed = mutableListOf<MediaItem>()

                for (line in text.lines()) {
                    val idx = line.indexOf("http")
                    if (idx == -1) continue
                    val title = line.substring(0, idx).trim(' ', ':', '-', '[', ']')
                    val url = line.substring(idx).trim()
                    if (!seen.add(url)) continue

                    val p = url.substringBefore("?").lowercase()
                    val isPdf = p.endsWith(".pdf")
                    val isVideo = p.endsWith(".m3u8")
                    if (!isPdf && !isVideo) continue

                    if (isVideo) tokenPool.addFromUrl(url)

                    val subject = title.split(Regex("\\|\\||II")).firstOrNull()?.trim().orEmpty().ifEmpty { "General" }
                    val um = unitRe.matcher(title)
                    val unit = if (um.find()) "Unit ${um.group(1)!!.padStart(2, '0')}" else "Unit 01"
                    val lm = lecRe.matcher(title)
                    val lecNo = if (lm.find()) lm.group(1)!!.toIntOrNull() ?: 999 else 999

                    parsed.add(MediaItem(courseName, subject, unit, lecNo, title, url, isPdf))
                }

                parsed.sortWith(compareBy({ it.subject }, { it.unit }, { it.lectureNo }, { if (it.isPdf) 1 else 0 }))

                withContext(Dispatchers.Main) {
                    items.clear()
                    items.addAll(parsed)
                    val labels = items.map {
                        val icon = if (it.isPdf) "📄 [PDF]" else "▶️ [VID]"
                        "$icon ${it.subject} • ${it.unit}\n${it.title}\n(Long-press to download)"
                    }
                    listView.adapter = ArrayAdapter(
                        this@CourseDetailActivity,
                        android.R.layout.simple_list_item_1,
                        labels
                    )
                    progress.visibility = View.GONE
                    statusText.text = "${items.size} items ready • Tap to play/view • Long-press to download"
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    progress.visibility = View.GONE
                    statusText.text = "Error: ${e.message}"
                }
            }
        }
    }

    private fun downloadItem(item: MediaItem) {
        if (!item.isPdf) {
            Toast.makeText(this, "PDF download direct ready hai. Video streaming ExoPlayer me seamless hai!", Toast.LENGTH_LONG).show()
            return
        }
        statusText.text = "Downloading PDF: ${item.title}..."
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val rb = Request.Builder().url(item.url)
                AppConfig.STREAM_HEADERS.forEach { (k, v) -> rb.addHeader(k, v) }
                val res = client.newCall(rb.build()).execute()
                if (!res.isSuccessful) throw Exception("HTTP ${res.code}")
                val dir = File(filesDir, "downloads").apply { mkdirs() }
                val out = File(dir, item.fileName)
                res.body?.byteStream()?.use { input ->
                    FileOutputStream(out).use { output -> input.copyTo(output) }
                }
                withContext(Dispatchers.Main) {
                    statusText.text = "Saved: ${out.name}"
                    Toast.makeText(this@CourseDetailActivity, "PDF Downloaded!", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    statusText.text = "Download failed: ${e.message}"
                }
            }
        }
    }
}
