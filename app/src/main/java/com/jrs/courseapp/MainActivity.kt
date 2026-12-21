package com.jrs.courseapp

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

class MainActivity : AppCompatActivity() {

    private lateinit var listView: ListView
    private lateinit var progress: ProgressBar
    private lateinit var statusText: TextView
    private val courses = mutableListOf<CourseRepoFile>()
    private val client = OkHttpClient()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0F1419.toInt())
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(32, 36, 32, 24)
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF1A222B.toInt())
        }

        val title = TextView(this).apply {
            text = "JRS Courses"
            textSize = 20f
            setTextColor(0xFFFFFFFF.toInt())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val btnDownloads = Button(this).apply {
            text = "Downloads"
            setOnClickListener {
                startActivity(Intent(this@MainActivity, DownloadsActivity::class.java))
            }
        }

        val btnRefresh = Button(this).apply {
            text = "Refresh"
            setOnClickListener { fetchCourses() }
        }

        header.addView(title)
        header.addView(btnDownloads)
        header.addView(btnRefresh)

        progress = ProgressBar(this).apply {
            isIndeterminate = true
            visibility = View.GONE
        }

        statusText = TextView(this).apply {
            setPadding(32, 16, 32, 16)
            setTextColor(0xFF80CBC4.toInt())
            textSize = 13f
        }

        listView = ListView(this).apply {
            dividerHeight = 2
            setOnItemClickListener { _, _, pos, _ ->
                val c = courses[pos]
                val i = Intent(this@MainActivity, CourseDetailActivity::class.java).apply {
                    putExtra("courseName", c.name.removeSuffix(".txt"))
                    putExtra("rawUrl", c.downloadUrl)
                }
                startActivity(i)
            }
        }

        root.addView(header)
        root.addView(progress)
        root.addView(statusText)
        root.addView(listView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        fetchCourses()
    }

    private fun fetchCourses() {
        progress.visibility = View.VISIBLE
        statusText.text = "Fetching courses from GitHub..."
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val req = Request.Builder().url(AppConfig.REPO_API_URL).build()
                val res = client.newCall(req).execute()
                if (!res.isSuccessful) throw Exception("HTTP ${res.code}")
                val body = res.body?.string() ?: "[]"
                val arr = JSONArray(body)
                val temp = mutableListOf<CourseRepoFile>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val name = obj.getString("name")
                    if (name.lowercase().endsWith(".txt")) {
                        temp.add(CourseRepoFile(name, obj.getString("download_url")))
                    }
                }
                withContext(Dispatchers.Main) {
                    courses.clear()
                    courses.addAll(temp)
                    val adapter = ArrayAdapter(
                        this@MainActivity,
                        android.R.layout.simple_list_item_1,
                        courses.map { "📁  " + it.name.removeSuffix(".txt") }
                    )
                    listView.adapter = adapter
                    progress.visibility = View.GONE
                    statusText.text = "${courses.size} course(s) found"
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    progress.visibility = View.GONE
                    statusText.text = "Error: ${e.message}"
                }
            }
        }
    }
}
