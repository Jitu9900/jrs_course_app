package com.jrs.mantara

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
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

    private enum class Level { CATEGORIES, SUBCATEGORIES, UNITS, SYLLABUS }

    private lateinit var binding: ActivityCourseDetailBinding
    private var courseName = ""
    private var rawUrl = ""

    private var level = Level.CATEGORIES
    private var selectedCategory: String? = null
    private var selectedSubCategory: String? = null
    private var selectedUnit: String? = null
    private var searchQuery = ""

    // Category -> SubCategory -> Unit -> Ordered MediaItems (Video followed by its paired PDF)
    private var tree: Map<String, Map<String, Map<String, List<com.jrs.mantara.MediaItem>>>> = emptyMap()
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

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when (level) {
                    Level.SYLLABUS -> {
                        level = Level.UNITS
                        selectedUnit = null
                        renderLevel()
                    }
                    Level.UNITS -> {
                        level = Level.SUBCATEGORIES
                        selectedSubCategory = null
                        renderLevel()
                    }
                    Level.SUBCATEGORIES -> {
                        level = Level.CATEGORIES
                        selectedCategory = null
                        renderLevel()
                    }
                    Level.CATEGORIES -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })

        loadCourseTree()
    }

    override fun onBackPressed() {
        when (level) {
            Level.SYLLABUS -> {
                level = Level.UNITS
                selectedUnit = null
                renderLevel()
            }
            Level.UNITS -> {
                level = Level.SUBCATEGORIES
                selectedSubCategory = null
                renderLevel()
            }
            Level.SUBCATEGORIES -> {
                level = Level.CATEGORIES
                selectedCategory = null
                renderLevel()
            }
            Level.CATEGORIES -> super.onBackPressed()
        }
    }

    private fun onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when (level) {
                    Level.SYLLABUS -> {
                        level = Level.UNITS
                        selectedUnit = null
                        renderLevel()
                    }
                    Level.UNITS -> {
                        level = Level.SUBCATEGORIES
                        selectedSubCategory = null
                        renderLevel()
                    }
                    Level.SUBCATEGORIES -> {
                        level = Level.CATEGORIES
                        selectedCategory = null
                        renderLevel()
                    }
                    Level.CATEGORIES -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })

        loadCourseTree() {
        binding.progressBar.visibility = View.VISIBLE
        binding.tvStatus.text = "Parsing categories, units, lectures, and notes..."
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val content = NetworkFetcher.fetchText(rawUrl)
                val unitRe = Pattern.compile("(?:Unit|U)\s*0*(\d+)", Pattern.CASE_INSENSITIVE)
                val lecRe = Pattern.compile("(?:Lecture|Lec|L)\s*0*(\d+)", Pattern.CASE_INSENSITIVE)
                val seenUrls = mutableSetOf<String>()

                data class RawEntry(
                    val category: String,
                    val subCategory: String,
                    val unit: String,
                    val lectureNo: Int,
                    val rawTitle: String,
                    val displayTitle: String,
                    val url: String,
                    val isPdf: Boolean,
                    val lecKey: String
                )

                val entries = mutableListOf<RawEntry>()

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

                    val parts = rawTitle.split(Regex("\s*\|\|\s*|\s+II\s+"))
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }

                    val category = parts.firstOrNull() ?: "General"
                    val subCategory = if (parts.size >= 2) parts[1] else "Core Modules"

                    val um = unitRe.matcher(rawTitle)
                    val unit = if (um.find()) "Unit ${um.group(1)!!.padStart(2, '0')}" else "Unit 00"

                    val lm = lecRe.matcher(rawTitle)
                    val lecNo = if (lm.find()) lm.group(1)!!.toIntOrNull() ?: 999 else 999

                    entries.add(
                        RawEntry(
                            category = category,
                            subCategory = subCategory,
                            unit = unit,
                            lectureNo = lecNo,
                            rawTitle = rawTitle,
                            displayTitle = AppConfig.cleanDisplayTitle(rawTitle),
                            url = url,
                            isPdf = isPdf,
                            lecKey = AppConfig.normalizeLectureKey(rawTitle)
                        )
                    )
                }

                // Group by Category -> SubCategory -> Unit, then pair each Lecture video with its PDF
                val grouped = linkedMapOf<String, LinkedHashMap<String, LinkedHashMap<String, MutableList<RawEntry>>>>()
                for (e in entries) {
                    grouped.getOrPut(e.category) { linkedMapOf() }
                        .getOrPut(e.subCategory) { linkedMapOf() }
                        .getOrPut(e.unit) { mutableListOf() }
                        .add(e)
                }

                val builtTree = linkedMapOf<String, LinkedHashMap<String, LinkedHashMap<String, List<MediaItem>>>>()
                for ((cat, subMap) in grouped) {
                    val outSub = linkedMapOf<String, LinkedHashMap<String, List<MediaItem>>>()
                    for ((sub, unitMap) in subMap) {
                        val outUnit = linkedMapOf<String, List<MediaItem>>()
                        val sortedUnits = unitMap.keys.sorted()
                        for (u in sortedUnits) {
                            val list = unitMap[u].orEmpty()
                            val videos = list.filter { !it.isPdf }.sortedWith(compareBy({ it.lectureNo }, { it.displayTitle }))
                            val pdfs = list.filter { it.isPdf }.sortedWith(compareBy({ it.lectureNo }, { it.displayTitle })).toMutableList()

                            val ordered = mutableListOf<MediaItem>()
                            val usedPdfUrls = mutableSetOf<String>()

                            for (v in videos) {
                                val matchedPdf = pdfs.firstOrNull { !usedPdfUrls.contains(it.url) && it.lecKey == v.lecKey }
                                if (matchedPdf != null) usedPdfUrls.add(matchedPdf.url)

                                ordered.add(
                                    MediaItem(
                                        course = courseName,
                                        category = cat,
                                        subCategory = sub,
                                        unit = u,
                                        lectureNo = v.lectureNo,
                                        rawTitle = v.rawTitle,
                                        displayTitle = v.displayTitle,
                                        url = v.url,
                                        isPdf = false,
                                        pairedPdfUrl = matchedPdf?.url,
                                        pairedPdfTitle = matchedPdf?.displayTitle
                                    )
                                )

                                if (matchedPdf != null) {
                                    ordered.add(
                                        MediaItem(
                                            course = courseName,
                                            category = cat,
                                            subCategory = sub,
                                            unit = u,
                                            lectureNo = matchedPdf.lectureNo,
                                            rawTitle = matchedPdf.rawTitle,
                                            displayTitle = matchedPdf.displayTitle,
                                            url = matchedPdf.url,
                                            isPdf = true
                                        )
                                    )
                                }
                            }

                            for (p in pdfs) {
                                if (!usedPdfUrls.contains(p.url)) {
                                    ordered.add(
                                        MediaItem(
                                            course = courseName,
                                            category = cat,
                                            subCategory = sub,
                                            unit = u,
                                            lectureNo = p.lectureNo,
                                            rawTitle = p.rawTitle,
                                            displayTitle = p.displayTitle,
                                            url = p.url,
                                            isPdf = true
                                        )
                                    )
                                }
                            }
                            outUnit[u] = ordered
                        }
                        outSub[sub] = outUnit
                    }
                    builtTree[cat] = outSub
                }

                withContext(Dispatchers.Main) {
                    tree = builtTree
                    binding.progressBar.visibility = View.GONE
                    level = Level.CATEGORIES
                    renderLevel()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    binding.progressBar.visibility = View.GONE
                    binding.tvStatus.text = "Error: ${e.message}"
                }
            }
        }
    }

    private fun renderLevel() {
        when (level) {
            Level.CATEGORIES -> {
                binding.tvBreadcrumb.text = "$courseName / Categories"
                val cats = tree.keys.filter { searchQuery.isEmpty() || it.lowercase().contains(searchQuery) }
                binding.tvStatus.text = "${cats.size} categories"
                binding.rvTree.adapter = FolderAdapter(
                    rows = cats.map { cat ->
                        val count = tree[cat]?.values?.sumOf { uMap -> uMap.values.sumOf { it.size } } ?: 0
                        FolderRow(cat, "$count items", true)
                    },
                    onClick = { row ->
                        selectedCategory = row.title
                        level = Level.SUBCATEGORIES
                        searchQuery = ""
                        binding.etSearchItems.setText("")
                        renderLevel()
                    }
                )
            }
            Level.SUBCATEGORIES -> {
                val cat = selectedCategory ?: return
                binding.tvBreadcrumb.text = "$courseName / $cat / Sub-Categories"
                val subMap = tree[cat].orEmpty()
                val subs = subMap.keys.filter { searchQuery.isEmpty() || it.lowercase().contains(searchQuery) }
                binding.tvStatus.text = "${subs.size} sub-categories"
                binding.rvTree.adapter = FolderAdapter(
                    rows = subs.map { sub ->
                        val count = subMap[sub]?.values?.sumOf { it.size } ?: 0
                        FolderRow(sub, "$count items", true)
                    },
                    onClick = { row ->
                        selectedSubCategory = row.title
                        level = Level.UNITS
                        searchQuery = ""
                        binding.etSearchItems.setText("")
                        renderLevel()
                    }
                )
            }
            Level.UNITS -> {
                val cat = selectedCategory ?: return
                val sub = selectedSubCategory ?: return
                binding.tvBreadcrumb.text = "$courseName / $cat / $sub / Units"
                val unitMap = tree[cat]?.get(sub).orEmpty()
                val units = unitMap.keys.filter { searchQuery.isEmpty() || it.lowercase().contains(searchQuery) }
                binding.tvStatus.text = "${units.size} units"
                binding.rvTree.adapter = FolderAdapter(
                    rows = units.map { u ->
                        val count = unitMap[u]?.size ?: 0
                        FolderRow(u, "$count items", false)
                    },
                    onClick = { row ->
                        selectedUnit = row.title
                        level = Level.SYLLABUS
                        searchQuery = ""
                        binding.etSearchItems.setText("")
                        renderLevel()
                    }
                )
            }
            Level.SYLLABUS -> {
                val cat = selectedCategory ?: return
                val sub = selectedSubCategory ?: return
                val u = selectedUnit ?: return
                binding.tvBreadcrumb.text = "$courseName / $cat / $sub / $u"
                val items = tree[cat]?.get(sub)?.get(u).orEmpty()
                    .filter { searchQuery.isEmpty() || it.displayTitle.lowercase().contains(searchQuery) }
                binding.tvStatus.text = "${items.size} items (lectures paired with notes)"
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

    private fun startDownload(item: com.jrs.mantara.MediaItem) {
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

    private data class FolderRow(val title: String, val subtitle: String, val isCategory: Boolean)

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
                if (row.isCategory) android.R.drawable.ic_menu_agenda else android.R.drawable.ic_menu_my_calendar
            )
            holder.binding.root.setOnClickListener { onClick(row) }
        }

        override fun getItemCount(): Int = rows.size
    }

    private class MediaAdapter(
        private val items: List<com.jrs.mantara.MediaItem>,
        private val downloadsDir: File,
        private val activeProgress: Map<String, Pair<Int, String>>,
        private val onOpen: (com.jrs.mantara.MediaItem) -> Unit,
        private val onDownload: (com.jrs.mantara.MediaItem) -> Unit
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
            if (item.isPdf) {
                holder.binding.badgeType.setBackgroundResource(R.color.soft_rose)
                holder.binding.ivMediaType.setImageResource(android.R.drawable.ic_menu_edit)
                holder.binding.ivMediaType.setColorFilter(ContextCompat.getColor(holder.itemView.context, R.color.pdf_red))
            } else {
                holder.binding.badgeType.setBackgroundResource(R.color.soft_teal)
                holder.binding.ivMediaType.setImageResource(android.R.drawable.ic_media_play)
                holder.binding.ivMediaType.setColorFilter(ContextCompat.getColor(holder.itemView.context, R.color.video_teal))
            }

            if (prog != null) {
                holder.binding.pbDownload.visibility = View.VISIBLE
                holder.binding.pbDownload.progress = prog.first
                holder.binding.tvMediaSub.text = "Downloading ${prog.second}"
                holder.binding.btnDownloadAction.setImageResource(android.R.drawable.ic_menu_upload)
            } else if (isSaved) {
                holder.binding.pbDownload.visibility = View.GONE
                holder.binding.tvMediaSub.text = if (item.isPdf) "PDF • Offline Ready" else "Video • Offline Ready"
                holder.binding.btnDownloadAction.setImageResource(android.R.drawable.ic_menu_save)
            } else {
                holder.binding.pbDownload.visibility = View.GONE
                holder.binding.tvMediaSub.text = if (item.isPdf) "PDF Notes" else "Lecture Video"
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
