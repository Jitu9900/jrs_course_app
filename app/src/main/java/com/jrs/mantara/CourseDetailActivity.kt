package com.jrs.mantara

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.jrs.mantara.databinding.ActivityCourseDetailBinding
import com.jrs.mantara.databinding.ItemFolderRowBinding
import com.jrs.mantara.databinding.ItemMediaRowBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.regex.Pattern

class CourseDetailActivity : AppCompatActivity() {

    private enum class Level { SUBJECTS, UNITS, ITEMS }

    private lateinit var binding: ActivityCourseDetailBinding
    private var courseName = ""
    private var rawUrl = ""

    private var level = Level.SUBJECTS
    private var selectedSubject: String? = null
    private var selectedUnit: String? = null
    private var searchQuery = ""

    private var tree: Map<String, Map<String, List<MediaItem>>> = emptyMap()
    private val activeProgress = mutableMapOf<String, Pair<Int, String>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCourseDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        courseName = intent.getStringExtra("courseName") ?: "Course"
        rawUrl = intent.getStringExtra("rawUrl") ?: ""

        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = courseName
        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        binding.rvTree.layoutManager = LinearLayoutManager(this)

        binding.etSearchItems.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim()?.lowercase().orEmpty()
                renderLevel()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        loadCourseTree()
    }

    override fun onBackPressed() {
        when (level) {
            Level.ITEMS -> {
                level = Level.UNITS
                selectedUnit = null
                renderLevel()
            }
            Level.UNITS -> {
                level = Level.SUBJECTS
                selectedSubject = null
                renderLevel()
            }
            Level.SUBJECTS -> super.onBackPressed()
        }
    }

    private fun loadCourseTree() {
        binding.progressBar.visibility = android.view.View.VISIBLE
        binding.tvStatus.text = "Parsing subjects, units, lectures, and notes..."
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val content = NetworkFetcher.fetchText(rawUrl)
                val unitRe = Pattern.compile("(?:Unit|U)\s*0*(\d+)", Pattern.CASE_INSENSITIVE)
                val lecRe = Pattern.compile("(?:Lecture|Lec|L)\s*0*(\d+)", Pattern.CASE_INSENSITIVE)
                val seenUrls = mutableSetOf<String>()
                val mapTree = linkedMapOf<String, MutableMap<String, MutableList<MediaItem>>>()

                for (line in content.lines()) {
                    val idx = line.indexOf("http")
                    if (idx == -1) continue
                    val rawTitle = line.substring(0, idx).trim(' ', ':', '-', '[', ']')
                    val url = line.substring(idx).trim()
                    if (!seenUrls.add(url)) continue

                    val cleanPath = url.substringBefore("?").lowercase()
                    val isPdf = cleanPath.endsWith(".pdf")
                    val isVideo = cleanPath.endsWith(".m3u8")
                    if (!isPdf && !isVideo) continue

                    if (isVideo) TokenPool.addFromUrl(url)

                    val subject = rawTitle
                        .split(Regex("\s*\|\|\s*|\s+II\s+"))
                        .firstOrNull()
                        ?.trim()
                        .orEmpty()
                        .ifEmpty { "General" }

                    val um = unitRe.matcher(rawTitle)
                    val unit = if (um.find()) "Unit ${um.group(1)!!.padStart(2, '0')}" else "General"

                    val lm = lecRe.matcher(rawTitle)
                    val lecNo = if (lm.find()) lm.group(1)!!.toIntOrNull() ?: 999 else 999

                    val item = MediaItem(
                        course = courseName,
                        subject = subject,
                        unit = unit,
                        lectureNo = lecNo,
                        rawTitle = rawTitle,
                        displayTitle = AppConfig.cleanDisplayTitle(rawTitle),
                        url = url,
                        isPdf = isPdf
                    )
                    mapTree.getOrPut(subject) { linkedMapOf() }
                        .getOrPut(unit) { mutableListOf() }
                        .add(item)
                }

                mapTree.values.forEach { subMap ->
                    subMap.values.forEach { list ->
                        list.sortWith(compareBy({ it.lectureNo }, { if (it.isPdf) 1 else 0 }, { it.displayTitle }))
                    }
                }

                withContext(Dispatchers.Main) {
                    tree = mapTree
                    binding.progressBar.visibility = android.view.View.GONE
                    level = Level.SUBJECTS
                    renderLevel()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    binding.progressBar.visibility = android.view.View.GONE
                    binding.tvStatus.text = "Error: ${e.message}"
                }
            }
        }
    }

    private fun renderLevel() {
        when (level) {
            Level.SUBJECTS -> {
                binding.tvBreadcrumb.text = "$courseName / Subjects"
                val subjects = tree.keys.filter { searchQuery.isEmpty() || it.lowercase().contains(searchQuery) }
                binding.tvStatus.text = "${subjects.size} subject folders"
                binding.rvTree.adapter = FolderAdapter(
                    rows = subjects.map { sub ->
                        val count = tree[sub]?.values?.sumOf { it.size } ?: 0
                        FolderRow(sub, "$count items", true)
                    },
                    onClick = { row ->
                        selectedSubject = row.title
                        level = Level.UNITS
                        searchQuery = ""
                        binding.etSearchItems.setText("")
                        renderLevel()
                    }
                )
            }
            Level.UNITS -> {
                val sub = selectedSubject ?: return
                binding.tvBreadcrumb.text = "$courseName / $sub / Units"
                val unitsMap = tree[sub].orEmpty()
                val units = unitsMap.keys.filter { searchQuery.isEmpty() || it.lowercase().contains(searchQuery) }
                binding.tvStatus.text = "${units.size} unit folders"
                binding.rvTree.adapter = FolderAdapter(
                    rows = units.map { u ->
                        val count = unitsMap[u]?.size ?: 0
                        FolderRow(u, "$count items", false)
                    },
                    onClick = { row ->
                        selectedUnit = row.title
                        level = Level.ITEMS
                        searchQuery = ""
                        binding.etSearchItems.setText("")
                        renderLevel()
                    }
                )
            }
            Level.ITEMS -> {
                val sub = selectedSubject ?: return
                val u = selectedUnit ?: return
                binding.tvBreadcrumb.text = "$courseName / $sub / $u"
                val items = tree[sub]?.get(u).orEmpty()
                    .filter { searchQuery.isEmpty() || it.displayTitle.lowercase().contains(searchQuery) }
                binding.tvStatus.text = "${items.size} lectures & notes"
                binding.rvTree.adapter = MediaAdapter(
                    items = items,
                    downloadsDir = File(filesDir, "downloads"),
                    activeProgress = activeProgress,
                    onOpen = { item ->
                        if (item.isPdf) {
                            startActivity(Intent(this, PdfActivity::class.java).apply {
                                putExtra("title", item.displayTitle)
                                putExtra("url", item.url)
                            })
                        } else {
                            startActivity(Intent(this, PlayerActivity::class.java).apply {
                                putExtra("title", item.displayTitle)
                                putExtra("url", item.url)
                            })
                        }
                    },
                    onDownload = { item -> startDownload(item) }
                )
            }
        }
    }

    private fun startDownload(item: MediaItem) {
        if (activeProgress.containsKey(item.url)) return
        activeProgress[item.url] = 1 to "Starting"
        renderLevel()

        lifecycleScope.launch {
            try {
                val saved = HlsDownloader.downloadVideoOrPdf(
                    cacheDir = cacheDir,
                    downloadsDir = File(filesDir, "downloads"),
                    item = item
                ) { pct, label ->
                    activeProgress[item.url] = pct to label
                    renderLevel()
                }
                activeProgress.remove(item.url)
                renderLevel()
                Toast.makeText(this@CourseDetailActivity, "Saved: ${saved.name}", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                activeProgress.remove(item.url)
                renderLevel()
                Toast.makeText(this@CourseDetailActivity, "Download failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private data class FolderRow(val title: String, val subtitle: String, val isSubject: Boolean)

    private class FolderAdapter(
        private val rows: List<FolderRow>,
        private val onClick: (FolderRow) -> Unit
    ) : RecyclerView.Adapter<FolderAdapter.VH>() {

        class VH(val binding: ItemFolderRowBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemFolderRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(b)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val row = rows[position]
            holder.binding.tvFolderName.text = row.title
            holder.binding.tvFolderCount.text = row.subtitle
            holder.binding.ivFolderIcon.setImageResource(
                if (row.isSubject) android.R.drawable.ic_menu_agenda else android.R.drawable.ic_menu_my_calendar
            )
            holder.binding.root.setOnClickListener { onClick(row) }
        }

        override fun getItemCount(): Int = rows.size
    }

    private class MediaAdapter(
        private val items: List<MediaItem>,
        private val downloadsDir: File,
        private val activeProgress: Map<String, Pair<Int, String>>,
        private val onOpen: (MediaItem) -> Unit,
        private val onDownload: (MediaItem) -> Unit
    ) : RecyclerView.Adapter<MediaAdapter.VH>() {

        class VH(val binding: ItemMediaRowBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemMediaRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(b)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            val localFile = File(downloadsDir, item.offlineFileName)
            val isSaved = localFile.exists() && localFile.length() > 0
            val prog = activeProgress[item.url]

            holder.binding.tvMediaTitle.text = item.displayTitle
            holder.binding.ivMediaType.setImageResource(
                if (item.isPdf) android.R.drawable.ic_menu_edit else android.R.drawable.ic_media_play
            )

            if (prog != null) {
                holder.binding.pbDownload.visibility = android.view.View.VISIBLE
                holder.binding.pbDownload.progress = prog.first
                holder.binding.tvMediaSub.text = "Downloading ${prog.second}"
                holder.binding.btnDownloadAction.setImageResource(android.R.drawable.ic_menu_upload)
            } else if (isSaved) {
                holder.binding.pbDownload.visibility = android.view.View.GONE
                holder.binding.tvMediaSub.text = if (item.isPdf) "PDF • Offline Ready" else "Video • Offline Ready"
                holder.binding.btnDownloadAction.setImageResource(android.R.drawable.ic_menu_save)
            } else {
                holder.binding.pbDownload.visibility = android.view.View.GONE
                holder.binding.tvMediaSub.text = if (item.isPdf) "PDF Document" else "HLS Video Stream"
                holder.binding.btnDownloadAction.setImageResource(android.R.drawable.ic_menu_upload)
            }

            holder.binding.btnDownloadAction.setOnClickListener { onDownload(item) }
            holder.binding.root.setOnClickListener {
                if (isSaved && !item.isPdf) {
                    holder.itemView.context.startActivity(
                        Intent(holder.itemView.context, PlayerActivity::class.java).apply {
                            putExtra("title", item.displayTitle)
                            putExtra("localPath", localFile.absolutePath)
                        }
                    )
                } else if (isSaved && item.isPdf) {
                    holder.itemView.context.startActivity(
                        Intent(holder.itemView.context, PdfActivity::class.java).apply {
                            putExtra("title", item.displayTitle)
                            putExtra("localPath", localFile.absolutePath)
                        }
                    )
                } else {
                    onOpen(item)
                }
            }
        }

        override fun getItemCount(): Int = items.size
    }
}
