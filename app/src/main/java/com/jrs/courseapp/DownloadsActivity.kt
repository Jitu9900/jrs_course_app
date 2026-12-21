package com.jrs.courseapp

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File
import java.net.URL

class DownloadsActivity : AppCompatActivity() {
    private val client = OkHttpClient.Builder().followRedirects(true).followSslRedirects(true).build()
    private lateinit var body: LinearLayout
    private lateinit var progress: ProgressBar
    private lateinit var status: TextView
    private lateinit var percent: TextView
    private var downloadJob: Job? = null
    @Volatile private var activeCall: okhttp3.Call? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = Ui.page(this)
        root.addView(Ui.header(this, "Offline Downloads", "Saved lessons and download progress", ::finish))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18, 18, 18, 24) }
        root.addView(Ui.scroll(this, body), LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        if (intent.hasExtra("downloadUrl")) beginDownload() else renderFiles()
    }

    private fun authenticated(url: String, token: String): String {
        if (token.isBlank()) return url
        val parsed = url.toHttpUrlOrNull() ?: return url
        return if (parsed.queryParameter("edge-cache-token") != null) url
        else parsed.newBuilder().addQueryParameter("edge-cache-token", token).build().toString()
    }

    private fun request(url: String) = Request.Builder().url(url).apply {
        AppConfig.STREAM_HEADERS.forEach { (k, v) -> header(k, v) }
    }.build()

    // One app-private directory is used by both the downloader and library.
    private fun downloadsDir(): File = File(filesDir, "downloads/JRS").apply { mkdirs() }

    private suspend fun fetchBytes(url: String, token: String): ByteArray = withContext(Dispatchers.IO) {
        val target = authenticated(url, token)
        client.newCall(request(target)).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code} while fetching stream data")
            response.body?.bytes() ?: error("Empty server response")
        }
    }

    private fun beginDownload() {
        val url = intent.getStringExtra("downloadUrl").orEmpty()
        val title = intent.getStringExtra("downloadTitle") ?: "Download"
        val requestedName = intent.getStringExtra("downloadFileName") ?: "download.bin"
        val token = intent.getStringExtra("downloadToken").orEmpty()
        val isPdf = intent.getBooleanExtra("downloadIsPdf", requestedName.endsWith(".pdf", true))
        val isHls = url.substringBefore('?').endsWith(".m3u8", true)
        val isDash = url.substringBefore('?').endsWith(".mpd", true)
        val name = when { isHls -> requestedName.substringBeforeLast('.') + ".ts"; isDash -> requestedName.substringBeforeLast('.') + ".mp4"; else -> requestedName }
        body.removeAllViews()
        body.addView(Ui.label(this, title, 18f, Ui.ink, true))
        body.addView(Ui.space(this, 12))
        status = Ui.label(this, "Connecting…", 13f, Ui.muted)
        body.addView(status)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true; max = 100 }
        body.addView(progress, LinearLayout.LayoutParams(-1, 12))
        percent = Ui.label(this, "Starting", 12f, Ui.muted)
        body.addView(percent)
        val dir = downloadsDir()
        val file = File(dir, name)
        val temp = File(dir, "$name.part")
        body.addView(Ui.space(this, 8))
        body.addView(Ui.action(this, "Cancel download", 0xFFEF4444.toInt()) {
            activeCall?.cancel()
            downloadJob?.cancel()
            temp.delete()
            status.text = "Download cancelled"
            percent.text = "Cancelled"
            progress.visibility = View.GONE
        })

        downloadJob = lifecycleScope.launch(Dispatchers.IO) {
            try {
                require(url.isNotBlank()) { "Download URL is missing" }
                if (isDash) {
                    downloadDash(url, token, temp)
                } else if (isHls) {
                    // Save MPEG-TS segments directly; avoid native FFmpeg remux after download.
                    downloadHls(url, token, temp)
                } else {
                    downloadFile(url, token, temp)
                }
                require(temp.exists() && temp.length() > 0L) { "Downloaded file is empty" }
                val committed = File(dir, "$name.new")
                if (committed.exists()) committed.delete()
                if (!temp.renameTo(committed)) {
                    temp.copyTo(committed, overwrite = true)
                    temp.delete()
                }
                require(committed.exists() && committed.length() > 0L) { "Could not finalize downloaded file" }
                if (file.exists() && !file.delete()) error("Could not replace the previous saved file")
                if (!committed.renameTo(file)) {
                    committed.copyTo(file, overwrite = true)
                    committed.delete()
                }
                require(file.exists() && file.length() > 0L) { "Saved file could not be verified" }
                withContext(Dispatchers.Main) {
                    progress.isIndeterminate = false
                    progress.progress = 100
                    percent.text = "100% • Saved"
                    status.text = "Saved: \${file.name} (\${file.length() / 1024} KB)"
                    body.addView(Ui.space(this@DownloadsActivity, 12))
                    body.addView(Ui.action(this@DownloadsActivity, "View saved downloads", Ui.blue) { renderFiles() })
                }
            } catch (e: Exception) {
                temp.delete()
                withContext(Dispatchers.Main) {
                    progress.visibility = View.GONE
                    status.text = "Download failed: ${e.message ?: "Please retry."}"
                    percent.text = "Failed"
                    body.addView(Ui.space(this@DownloadsActivity, 12))
                    body.addView(Ui.action(this@DownloadsActivity, "Retry", Ui.blue) { beginDownload() })
                }
            }
        }
    }

    private suspend fun downloadFile(url: String, token: String, output: File) = withContext(Dispatchers.IO) {
        val target = authenticated(url, token)
        client.newCall(request(target)).execute().use { response ->
            if (!response.isSuccessful) error("Server returned HTTP ${response.code}")
            val stream = response.body ?: error("Server returned an empty file")
            val total = stream.contentLength()
            var received = 0L
            stream.byteStream().use { input ->
                output.outputStream().buffered().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        received += n
                        if (total > 0) publishProgress(received, total)
                        else publishProgress(received, -1)
                    }
                }
            }
            if (received == 0L) error("Downloaded file is empty")
        }
    }

    private suspend fun downloadHls(manifestUrl: String, token: String, output: File) {
        var playlistUrl = authenticated(manifestUrl, token)
        var playlist = fetchBytes(playlistUrl, token).toString(Charsets.UTF_8)
        // Resolve a master playlist to its highest-bandwidth variant.
        if (playlist.lineSequence().any { it.trim().startsWith("#EXT-X-STREAM-INF") }) {
            val lines = playlist.lineSequence().toList()
            val variants = lines.mapIndexedNotNull { i, line ->
                if (line.trim().startsWith("#EXT-X-STREAM-INF")) {
                    val bandwidth = Regex("BANDWIDTH=(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    val next = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.trim().startsWith("#") }
                    if (next != null) bandwidth to next.trim() else null
                } else null
            }
            val variant = variants.maxByOrNull { it.first } ?: error("No playable HLS variant found")
            playlistUrl = URL(URL(playlistUrl), variant.second).toString()
            playlist = fetchBytes(playlistUrl, token).toString(Charsets.UTF_8)
        }
        val segments = playlist.lineSequence().map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { URL(URL(playlistUrl), it).toString() }.toList()
        require(segments.isNotEmpty()) { "HLS playlist contains no media segments" }
        output.outputStream().buffered().use { out ->
            segments.forEachIndexed { index, segment ->
                val target = authenticated(segment, token)
                client.newCall(request(target)).execute().use { response ->
                    if (!response.isSuccessful) error("HTTP ${response.code} while downloading video segment ${index + 1}")
                    val stream = response.body ?: error("Empty video segment ${index + 1}")
                    stream.byteStream().use { input -> input.copyTo(out, 64 * 1024) }
                }
                out.flush()
                publishProgress(index + 1L, segments.size.toLong(), "Downloading video segments")
            }
        }
    }

    private suspend fun downloadDash(manifestUrl: String, token: String, output: File) = withContext(Dispatchers.IO) {
        val target = authenticated(manifestUrl, token)
        withContext(Dispatchers.Main) {
            status.text = "Downloading adaptive stream (DASH)…"
            percent.text = "Fetching video and audio segments"
            progress.isIndeterminate = true
        }
        val headers = AppConfig.STREAM_HEADERS.entries.joinToString("") { (key, value) -> "$key: $value\r\n" }
        val session = FFmpegKit.executeWithArguments(arrayOf(
            "-y", "-headers", headers, "-i", target,
            "-map", "0:v:0?", "-map", "0:a:0?", "-c", "copy",
            "-movflags", "+faststart", "-f", "mp4", output.absolutePath
        ))
        if (!ReturnCode.isSuccess(session.returnCode) || !output.exists() || output.length() == 0L) {
            output.delete()
            val detail = session.failStackTrace ?: session.returnCode?.toString() ?: "unknown error"
            error("DASH download failed: $detail")
        }
    }

    private suspend fun remuxHlsToMp4(input: File, output: File) = withContext(Dispatchers.IO) {
        val session = FFmpegKit.executeWithArguments(arrayOf(
            "-y", "-i", input.absolutePath, "-c", "copy", "-bsf:a", "aac_adtstoasc",
            "-movflags", "+faststart", output.absolutePath
        ))
        if (!ReturnCode.isSuccess(session.returnCode) || !output.exists() || output.length() == 0L) {
            output.delete()
            error("FFmpeg MP4 conversion failed: ${session.failStackTrace ?: session.returnCode}")
        }
    }

    private suspend fun publishProgress(done: Long, total: Long, label: String = "Downloading") {
        withContext(Dispatchers.Main) {
            progress.isIndeterminate = false
            val value = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 99) else 0
            progress.progress = value
            percent.text = if (total > 0) "$value%" else "${done / 1024} KB"
            status.text = if (total > 0) "$label • ${done / 1024} / ${total / 1024} KB" else "$label • ${done / 1024} KB"
        }
    }

    private fun renderFiles() {
        body.removeAllViews()
        val dir = downloadsDir()
        val files = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".new") }?.sortedByDescending { it.lastModified() }.orEmpty()
        if (files.isEmpty()) {
            body.addView(Ui.label(this, "No downloads yet.", 14f, Ui.muted))
            return
        }
        files.forEach { file ->
            val card = Ui.card(this, 16).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
            val isPdf = file.extension.equals("pdf", true)
            val displayTitle = file.nameWithoutExtension.replace('_', ' ')
            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            labels.addView(Ui.label(this, (if (isPdf) "▤  " else "▶  ") + displayTitle, 15f, Ui.ink, true))
            labels.addView(Ui.label(this, "${file.length() / 1024} KB", 12f, Ui.muted))
            labels.setOnClickListener {
                if (isPdf) startActivity(Intent(this, PdfActivity::class.java).putExtra("localPath", file.absolutePath).putExtra("title", displayTitle))
                else startActivity(Intent(this, PlayerActivity::class.java).putExtra("url", "file://" + file.absolutePath).putExtra("title", displayTitle))
            }
            card.addView(labels)
            card.addView(Ui.action(this, "🗑", 0xFFEF4444.toInt()) {
                if (file.delete()) renderFiles() else Toast.makeText(this, "Could not delete file", Toast.LENGTH_SHORT).show()
            })
            body.addView(card)
            body.addView(Ui.space(this, 10))
        }
    }
}
