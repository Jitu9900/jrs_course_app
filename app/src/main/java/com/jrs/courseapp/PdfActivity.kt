package com.jrs.courseapp

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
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

class PdfActivity : AppCompatActivity() {

    private lateinit var container: LinearLayout
    private lateinit var progress: ProgressBar
    private val client = OkHttpClient()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this).apply { setBackgroundColor(0xFF1A1A1A.toInt()) }
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 16)
        }
        progress = ProgressBar(this).apply { isIndeterminate = true }
        container.addView(progress)
        scroll.addView(container)
        setContentView(scroll)

        val localPath = intent.getStringExtra("localPath")
        val url = intent.getStringExtra("url")

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val pdfFile = if (!localPath.isNullOrEmpty()) {
                    File(localPath)
                } else {
                    val rb = Request.Builder().url(url!!)
                    AppConfig.STREAM_HEADERS.forEach { (k, v) -> rb.addHeader(k, v) }
                    val res = client.newCall(rb.build()).execute()
                    if (!res.isSuccessful) throw Exception("PDF HTTP ${res.code}")
                    val tmp = File(cacheDir, "temp_view.pdf")
                    res.body?.byteStream()?.use { input ->
                        FileOutputStream(tmp).use { output -> input.copyTo(output) }
                    }
                    tmp
                }

                val fd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(fd)
                val bitmaps = mutableListOf<Bitmap>()
                for (i in 0 until renderer.pageCount) {
                    val page = renderer.openPage(i)
                    val bmp = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(0xFFFFFFFF.toInt())
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmaps.add(bmp)
                    page.close()
                }
                renderer.close()
                fd.close()

                withContext(Dispatchers.Main) {
                    progress.visibility = View.GONE
                    for (bmp in bitmaps) {
                        val iv = ImageView(this@PdfActivity).apply {
                            setImageBitmap(bmp)
                            adjustViewBounds = true
                            setPadding(0, 0, 0, 24)
                        }
                        container.addView(iv)
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    progress.visibility = View.GONE
                    val tv = TextView(this@PdfActivity).apply {
                        text = "PDF Error: ${e.message}"
                        setTextColor(0xFFFF5252.toInt())
                    }
                    container.addView(tv)
                }
            }
        }
    }
}
