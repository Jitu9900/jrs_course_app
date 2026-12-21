package com.jrs.courseapp

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

class PdfActivity : AppCompatActivity() {
    private val client = OkHttpClient.Builder().build()
    private lateinit var pages: LinearLayout
    private lateinit var progress: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF101318.toInt()) }
        progress = ProgressBar(this).apply { isIndeterminate = true }
        pages = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, 0) }
        val body = ScrollView(this).apply { isFillViewport = true; addView(pages) }
        root.addView(progress)
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        load()
    }

    private fun load() {
        val local = intent.getStringExtra("localPath")
        var url = intent.getStringExtra("url")
        val token = intent.getStringExtra("token").orEmpty()
        if (!url.isNullOrBlank() && !url.contains("edge-cache-token=") && token.isNotBlank())
            url += (if (url.contains("?")) "&" else "?") + "edge-cache-token=$token"

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val file = if (!local.isNullOrBlank()) File(local) else {
                    require(!url.isNullOrBlank()) { "Document link is missing" }
                    val request = Request.Builder().url(url!!).apply {
                        AppConfig.STREAM_HEADERS.forEach { (k, v) -> header(k, v) }
                    }.build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) error("PDF server returned HTTP ${response.code}. Link may have expired or access may be restricted.")
                        val tmp = File(cacheDir, "pdf_${System.currentTimeMillis()}.pdf")
                        response.body?.byteStream()?.use { input -> tmp.outputStream().use { input.copyTo(it) } } ?: error("Empty PDF response")
                        tmp
                    }
                }
                require(file.exists() && file.length() > 0) { "The PDF file is empty" }
                val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(fd)
                val widthPx = resources.displayMetrics.widthPixels.coerceAtLeast(600)
                val bitmaps = mutableListOf<Bitmap>()
                for (i in 0 until renderer.pageCount) {
                    val page = renderer.openPage(i)
                    val width = widthPx
                    val height = (page.height.toFloat() * width / page.width).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(0xFFFFFFFF.toInt())
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmaps.add(bitmap)
                    page.close()
                }
                renderer.close()
                fd.close()
                withContext(Dispatchers.Main) {
                    progress.visibility = View.GONE
                    bitmaps.forEach { bitmap ->
                        pages.addView(ImageView(this@PdfActivity).apply {
                            setImageBitmap(bitmap)
                            adjustViewBounds = true
                            scaleType = ImageView.ScaleType.FIT_XY
                            layoutParams = LinearLayout.LayoutParams(-1, -2)
                        })
                        pages.addView(View(this@PdfActivity).apply {
                            setBackgroundColor(0xFF252B35.toInt())
                            layoutParams = LinearLayout.LayoutParams(-1, 5)
                        })
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    progress.visibility = View.GONE
                    pages.addView(TextView(this@PdfActivity).apply {
                        text = "Unable to open this PDF\n\n${e.message ?: "Please try again."}\n\nSwipe from the screen edge to show system controls."
                        textSize = 16f
                        setTextColor(0xFFFFFFFF.toInt())
                        setPadding(24, 48, 24, 24)
                    })
                }
            }
        }
    }
}
