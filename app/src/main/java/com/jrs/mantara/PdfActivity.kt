package com.jrs.mantara

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class PdfActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFF4F6F9.toInt())
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xFF1E88E5.toInt())
            setPadding(20, 28, 20, 24)
        }

        val btnBack = Button(this).apply {
            text = "Back"
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0x00000000)
            setOnClickListener { finish() }
        }

        val titleText = intent.getStringExtra("title") ?: "Document"
        val tvTitle = TextView(this).apply {
            text = titleText
            textSize = 16f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(12, 6, 12, 6)
            maxLines = 1
        }
        bar.addView(btnBack)
        bar.addView(tvTitle)

        val progress = ProgressBar(this).apply {
            isIndeterminate = true
            setPadding(0, 32, 0, 16)
        }

        val scroll = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 24)
        }
        scroll.addView(container)

        root.addView(bar)
        root.addView(progress)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        val localPath = intent.getStringExtra("localPath")
        val url = intent.getStringExtra("url")

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val pdfFile = if (!localPath.isNullOrEmpty() && File(localPath).exists()) {
                    File(localPath)
                } else {
                    val (bytes, _) = NetworkFetcher.fetchMediaBytes(url.orEmpty())
                    val tmp = File(cacheDir, "temp_document.pdf")
                    FileOutputStream(tmp).use { it.write(bytes) }
                    tmp
                }

                val fd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(fd)
                val pages = mutableListOf<Bitmap>()
                for (i in 0 until renderer.pageCount) {
                    val page = renderer.openPage(i)
                    val scale = 2
                    val bmp = Bitmap.createBitmap(page.width * scale, page.height * scale, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(0xFFFFFFFF.toInt())
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pages.add(bmp)
                    page.close()
                }
                renderer.close()
                fd.close()

                withContext(Dispatchers.Main) {
                    progress.visibility = View.GONE
                    pages.forEachIndexed { idx, bmp ->
                        val label = TextView(this@PdfActivity).apply {
                            text = "Page ${idx + 1} of ${pages.size}"
                            setTextColor(0xFF4B5563.toInt())
                            textSize = 12f
                            setPadding(4, 12, 4, 4)
                        }
                        val iv = ImageView(this@PdfActivity).apply {
                            setImageBitmap(bmp)
                            adjustViewBounds = true
                            setBackgroundColor(0xFFFFFFFF.toInt())
                        }
                        container.addView(label)
                        container.addView(iv)
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    progress.visibility = View.GONE
                    val tv = TextView(this@PdfActivity).apply {
                        text = "Unable to load PDF: ${e.message}"
                        setTextColor(0xFFDC2626.toInt())
                        setPadding(12, 12, 12, 16)
                    }
                    container.addView(tv)
                    if (!url.isNullOrEmpty()) {
                        val btnBrowser = Button(this@PdfActivity).apply {
                            text = "Open in External Viewer"
                            setOnClickListener {
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                        }
                        container.addView(btnBrowser)
                    }
                }
            }
        }
    }
}
