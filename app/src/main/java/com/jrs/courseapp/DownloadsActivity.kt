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

class DownloadsActivity : AppCompatActivity() {
    private val client = OkHttpClient.Builder().build()
    private lateinit var body: LinearLayout
    private lateinit var progress: ProgressBar
    private lateinit var status: TextView
    private lateinit var percent: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = Ui.page(this)
        root.addView(Ui.header(this, "Downloads", "Offline files and download progress", ::finish))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18, 18, 18, 24) }
        root.addView(Ui.scroll(this, body), LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        if (intent.hasExtra("downloadUrl")) beginDownload() else renderFiles()
    }

    private fun beginDownload() {
        val url = intent.getStringExtra("downloadUrl").orEmpty()
        val title = intent.getStringExtra("downloadTitle") ?: "Download"
        val name = intent.getStringExtra("downloadFileName") ?: "download.bin"
        val token = intent.getStringExtra("downloadToken").orEmpty()
        val isPdf = intent.getBooleanExtra("downloadIsPdf", name.endsWith(".pdf", true))
        val sourceUrl = if (!url.contains("?") && token.isNotBlank()) "$url?edge-cache-token=$token" else url
        body.removeAllViews()
        body.addView(Ui.label(this, title, 18f, Ui.ink, true))
        body.addView(Ui.space(this, 12))
        status = Ui.label(this, "Connecting…", 13f, Ui.muted)
        body.addView(status)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true; max = 100 }
        body.addView(progress, LinearLayout.LayoutParams(-1, 12))
        percent = Ui.label(this, "Starting", 12f, Ui.muted)
        body.addView(percent)
        val file = File(File(getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS), "JRS").apply { mkdirs() }, name)

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(sourceUrl).apply {
                    AppConfig.STREAM_HEADERS.forEach { (k, v) -> header(k, v) }
                }.build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("Server returned HTTP ${response.code}. Signed link may have expired or access was denied.")
                    val responseBody = response.body ?: error("Server returned an empty file")
                    val total = responseBody.contentLength()
                    var received = 0L
                    responseBody.byteStream().use { input ->
                        file.outputStream().buffered().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                received += count
                                withContext(Dispatchers.Main) {
                                    if (total > 0) {
                                        val value = ((received * 100) / total).toInt().coerceIn(0, 100)
                                        progress.isIndeterminate = false
                                        progress.progress = value
                                        percent.text = "$value%"
                                        status.text = "Downloading… ${received / 1024} / ${total / 1024} KB"
                                    } else {
                                        status.text = "Downloading… ${received / 1024} KB"
                                        percent.text = "Progress unavailable"
                                    }
                                }
                            }
                            output.flush()
                        }
                    }
                    if (received == 0L) error("Downloaded file is empty")
                }
                withContext(Dispatchers.Main) {
                    progress.isIndeterminate = false
                    progress.progress = 100
                    percent.text = "100%  •  Saved"
                    status.text = "Saved to Downloads/JRS"
                    body.addView(Ui.space(this@DownloadsActivity, 12))
                    body.addView(Ui.action(this@DownloadsActivity, "View downloads", Ui.blue) { renderFiles() })
                }
            } catch (e: Exception) {
                file.delete()
                withContext(Dispatchers.Main) {
                    progress.visibility = View.GONE
                    status.text = "Download failed: ${e.message ?: "Please retry."}"
                    percent.text = "0%"
                    body.addView(Ui.space(this@DownloadsActivity, 12))
                    body.addView(Ui.action(this@DownloadsActivity, "Retry", Ui.blue) { beginDownload() })
                }
            }
        }
    }

    private fun renderFiles() {
        body.removeAllViews()
        val dir = File(getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS), "JRS")
        val files = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()
        if (files.isEmpty()) {
            body.addView(Ui.label(this, "No downloads yet.", 14f, Ui.muted))
            return
        }
        files.forEach { file ->
            val card = Ui.card(this, 16)
            val isPdf = file.extension.equals("pdf", true)
            card.addView(Ui.label(this, (if (isPdf) "▤  " else "▶  ") + file.name, 15f, Ui.ink, true))
            card.addView(Ui.label(this, "${file.length() / 1024} KB", 12f, Ui.muted))
            card.setOnClickListener {
                if (isPdf) startActivity(Intent(this, PdfActivity::class.java).putExtra("localPath", file.absolutePath).putExtra("title", file.name))
                else startActivity(Intent(this, PlayerActivity::class.java).putExtra("url", "file://" + file.absolutePath).putExtra("title", file.name))
            }
            body.addView(card)
            body.addView(Ui.space(this, 10))
        }
    }
}
