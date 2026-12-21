package com.jrs.mantara

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.jrs.mantara.databinding.ActivityPdfBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class PdfActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPdfBinding
    private var loadedBytes: ByteArray? = null
    private var docTitle: String = "Document"
    private var docUrl: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPdfBinding.inflate(layoutInflater)
        setContentView(binding.root)

        docTitle = intent.getStringExtra("title") ?: "Document"
        docUrl = intent.getStringExtra("url").orEmpty()
        val localPath = intent.getStringExtra("localPath").orEmpty()

        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = docTitle
        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.rvPdfPages.layoutManager = LinearLayoutManager(this)

        binding.btnRetryPdf.setOnClickListener { loadDocument(localPath, docUrl) }
        binding.btnExternalViewer.setOnClickListener {
            if (docUrl.isNotEmpty()) {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(docUrl)))
            }
        }
        binding.btnSaveOffline.setOnClickListener { saveOffline() }

        loadDocument(localPath, docUrl)
    }

    private fun saveOffline() {
        val bytes = loadedBytes ?: return
        lifecycleScope.launch(Dispatchers.IO) {
            val dir = File(filesDir, "downloads").apply { mkdirs() }
            val out = File(dir, AppConfig.safeFileName(docTitle, "pdf"))
            FileOutputStream(out).use { it.write(bytes) }
            withContext(Dispatchers.Main) {
                Toast.makeText(this@PdfActivity, "Saved offline: ${out.name}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun loadDocument(localPath: String, url: String) {
        binding.progressBar.visibility = View.VISIBLE
        binding.errorContainer.visibility = View.GONE
        binding.rvPdfPages.visibility = View.GONE

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val pdfFile = if (localPath.isNotEmpty() && File(localPath).exists()) {
                    val f = File(localPath)
                    loadedBytes = f.readBytes()
                    f
                } else {
                    val (bytes, _) = NetworkFetcher.fetchMediaBytes(url)
                    loadedBytes = bytes
                    val tmp = File(cacheDir, "temp_document.pdf")
                    FileOutputStream(tmp).use { it.write(bytes) }
                    tmp
                }

                val fd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(fd)
                val pageCount = renderer.pageCount
                val pages = mutableListOf<Bitmap>()
                for (i in 0 until pageCount) {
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
                    binding.progressBar.visibility = View.GONE
                    binding.tvPdfMeta.text = "$pageCount page(s)"
                    binding.rvPdfPages.visibility = View.VISIBLE
                    binding.rvPdfPages.adapter = PdfPageAdapter(pages)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    binding.progressBar.visibility = View.GONE
                    binding.errorContainer.visibility = View.VISIBLE
                    binding.tvPdfError.text = "Unable to load document: ${e.message}"
                }
            }
        }
    }

    private class PdfPageAdapter(private val pages: List<Bitmap>) : RecyclerView.Adapter<PdfPageAdapter.VH>() {
        class VH(
            val container: android.widget.LinearLayout,
            val tvPage: TextView,
            val ivPage: ImageView
        ) : RecyclerView.ViewHolder(container)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val ctx = parent.context
            val tv = TextView(ctx).apply {
                setPadding(4, 6, 4, 6)
                setTextColor(0xFF475569.toInt())
                textSize = 12f
            }
            val iv = ImageView(ctx).apply {
                adjustViewBounds = true
                setBackgroundColor(0xFFFFFFFF.toInt())
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val ll = android.widget.LinearLayout(ctx).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding(0, 0, 0, 18)
                addView(tv)
                addView(iv)
            }
            return VH(ll, tv, iv)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            holder.tvPage.text = "Page ${position + 1} of ${pages.size}"
            holder.ivPage.setImageBitmap(pages[position])
        }

        override fun getItemCount(): Int = pages.size
    }
}
