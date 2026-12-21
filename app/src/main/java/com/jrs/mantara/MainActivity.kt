package com.jrs.mantara

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.tabs.TabLayout
import com.jrs.mantara.databinding.ActivityMainBinding
import com.jrs.mantara.databinding.ItemCourseCardBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var allCourses: List<CourseRepoFile> = emptyList()
    private var currentModeMyCourses = true
    private var searchQuery = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        binding.rvCourses.layoutManager = LinearLayoutManager(this)

        binding.cardMyCourses.setOnClickListener {
            binding.tabCourseMode.getTabAt(0)?.select()
        }
        binding.cardAllCourses.setOnClickListener {
            binding.tabCourseMode.getTabAt(1)?.select()
        }
        binding.cardDownloads.setOnClickListener {
            startActivity(Intent(this, DownloadsActivity::class.java))
        }

        binding.tabCourseMode.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                currentModeMyCourses = (tab?.position ?: 0) == 0
                renderCourseList()
            }
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })

        binding.etSearchCourses.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim()?.lowercase().orEmpty()
                renderCourseList()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        binding.swipeRefresh.setOnRefreshListener { fetchCourses() }

        binding.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> {
                    binding.tabCourseMode.getTabAt(1)?.select()
                    true
                }
                R.id.nav_my_courses -> {
                    binding.tabCourseMode.getTabAt(0)?.select()
                    true
                }
                R.id.nav_downloads -> {
                    startActivity(Intent(this, DownloadsActivity::class.java))
                    true
                }
                else -> false
            }
        }

        fetchCourses()
    }

    override fun onResume() {
        super.onResume()
        updateCounters()
        renderCourseList()
    }

    private fun fetchCourses() {
        binding.progressBar.visibility = View.VISIBLE
        binding.tvStatus.text = "Loading course batches..."
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val rawJson = NetworkFetcher.fetchText(AppConfig.REPO_API_URL)
                val arr = JSONArray(rawJson)
                val list = mutableListOf<CourseRepoFile>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val name = obj.optString("name")
                    if (name.lowercase().endsWith(".txt")) {
                        list.add(
                            CourseRepoFile(
                                fileName = name,
                                displayTitle = AppConfig.cleanCourseTitle(name),
                                downloadUrl = obj.getString("download_url")
                            )
                        )
                    }
                }
                list.sortBy { it.displayTitle.lowercase() }

                withContext(Dispatchers.Main) {
                    allCourses = list
                    CoursePrefs.ensureDefaultEnrollment(this@MainActivity, list)
                    binding.progressBar.visibility = View.GONE
                    binding.swipeRefresh.isRefreshing = false
                    updateCounters()
                    renderCourseList()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    binding.progressBar.visibility = View.GONE
                    binding.swipeRefresh.isRefreshing = false
                    binding.tvStatus.text = "Failed to load courses: ${e.message}"
                }
            }
        }
    }

    private fun updateCounters() {
        val enrolled = CoursePrefs.getMyCourseNames(this)
        val dlCount = File(filesDir, "downloads").listFiles()?.size ?: 0
        binding.tvMyCount.text = "${enrolled.size} batches"
        binding.tvAvailCount.text = "${allCourses.size} batches"
        binding.tvDownloadCount.text = "$dlCount files"
        binding.tvSummary.text = "${allCourses.size} courses • ${enrolled.size} enrolled • $dlCount offline"
    }

    private fun renderCourseList() {
        val enrolled = CoursePrefs.getMyCourseNames(this)
        val filtered = allCourses.filter { course ->
            val modeMatch = if (currentModeMyCourses) enrolled.contains(course.fileName) else true
            val queryMatch = searchQuery.isEmpty() || course.displayTitle.lowercase().contains(searchQuery)
            modeMatch && queryMatch
        }

        binding.tvStatus.text = if (filtered.isEmpty()) {
            if (currentModeMyCourses) "No courses in My Courses. Switch to All Courses to add."
            else "No matching courses found."
        } else {
            "${filtered.size} course(s)"
        }

        binding.rvCourses.adapter = CourseAdapter(
            items = filtered,
            enrolledSet = enrolled,
            onOpen = { course ->
                startActivity(Intent(this, CourseDetailActivity::class.java).apply {
                    putExtra("courseName", course.displayTitle)
                    putExtra("rawUrl", course.downloadUrl)
                })
            },
            onToggleEnroll = { course ->
                val nowAdded = CoursePrefs.toggleEnroll(this, course.fileName)
                Toast.makeText(
                    this,
                    if (nowAdded) "Added to My Courses" else "Removed from My Courses",
                    Toast.LENGTH_SHORT
                ).show()
                updateCounters()
                renderCourseList()
            }
        )
    }

    private class CourseAdapter(
        private val items: List<CourseRepoFile>,
        private val enrolledSet: Set<String>,
        private val onOpen: (CourseRepoFile) -> Unit,
        private val onToggleEnroll: (CourseRepoFile) -> Unit
    ) : RecyclerView.Adapter<CourseAdapter.VH>() {

        class VH(val binding: ItemCourseCardBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemCourseCardBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(b)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val course = items[position]
            val isAdded = enrolledSet.contains(course.fileName)
            holder.binding.tvCourseTitle.text = course.displayTitle
            holder.binding.tvCourseMeta.text = if (isAdded) "Enrolled • Ready" else "Available Batch"
            val btnToggle: MaterialButton = holder.binding.btnEnrollToggle
            btnToggle.text = if (isAdded) "Remove" else "Add to My Courses"
            btnToggle.setOnClickListener { onToggleEnroll(course) }
            holder.binding.btnOpenCourse.setOnClickListener { onOpen(course) }
            holder.binding.root.setOnClickListener { onOpen(course) }
        }

        override fun getItemCount(): Int = items.size
    }
}
