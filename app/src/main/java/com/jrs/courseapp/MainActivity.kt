package com.jrs.courseapp

import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
    private val courses = mutableListOf<CourseRepoFile>()
    private val client = OkHttpClient.Builder().build()
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var homeScroll: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        fetchCourses()
    }

    private fun tile(title: String, subtitle: String, emoji: String, color: Int, click: () -> Unit): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16, 16, 12, 16)
            background = Ui.rounded(color, 20f)
            isClickable = true
            isFocusable = true
            elevation = 2f
            setOnClickListener { click() }
        }
        card.addView(Ui.label(this, emoji, 25f, Ui.ink, true))
        card.addView(Ui.space(this, 8))
        card.addView(Ui.label(this, title, 15f, Ui.ink, true))
        card.addView(Ui.label(this, subtitle, 11f, Ui.muted))
        return card
    }

    private fun buildUi() {
        val root = Ui.page(this)
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 24, 22, 24)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF102B63.toInt(), 0xFF2563EB.toInt(), 0xFF7C3AED.toInt())).apply { cornerRadii = floatArrayOf(0f,0f,34f,34f,0f,0f,34f,34f) }
            elevation = 12f
        }
        top.addView(Ui.label(this, "JRS  /  LEARNING", 11f, 0xFFBFD6FF.toInt(), true))
        top.addView(Ui.space(this, 8))
        top.addView(Ui.label(this, "My Courses", 30f, 0xFFFFFFFF.toInt(), true))
        top.addView(Ui.space(this, 6))
        top.addView(Ui.label(this, "Your course library", 13f, 0xFFE0E9FF.toInt()))
        root.addView(top)

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18, 22, 18, 28) }
        val heading = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        heading.addView(Ui.label(this, "Available Courses", 21f, Ui.ink, true), LinearLayout.LayoutParams(0, -2, 1f))
        heading.addView(Ui.label(this, "↻", 27f, Ui.blue, true).apply { setOnClickListener { fetchCourses() } })
        body.addView(heading)
        body.addView(Ui.space(this, 14))
        status = Ui.label(this, "Loading courses…", 13f, Ui.muted)
        body.addView(status)
        progress = ProgressBar(this).apply { isIndeterminate = true }
        body.addView(progress)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(list)
        root.addView(Ui.scroll(this, body), LinearLayout.LayoutParams(-1, 0, 1f))
        val bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(12, 8, 12, 8); background = Ui.rounded(0xFFFFFFFF.toInt(), 18f); elevation = 12f }
        bottom.addView(Ui.action(this, "⌂  Home", Ui.blue) { fetchCourses() }, LinearLayout.LayoutParams(0, -2, 1f))
        bottom.addView(Ui.action(this, "↓  Offline Downloads", 0xFF6956C8.toInt()) { startActivity(Intent(this@MainActivity, DownloadsActivity::class.java)) }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(bottom)
        setContentView(root)
    }

    private fun scrollToCourses() {
        homeScroll.post { homeScroll.smoothScrollTo(0, list.top) }
    }

    private fun fetchCourses() {
        progress.visibility = View.VISIBLE
        status.text = "Loading your course library…"
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(AppConfig.REPO_API_URL)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", AppConfig.USER_AGENT).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("Course service returned HTTP ${response.code}")
                    val array = JSONArray(response.body?.string().orEmpty())
                    val found = mutableListOf<CourseRepoFile>()
                    for (i in 0 until array.length()) {
                        val item = array.getJSONObject(i)
                        val name = item.optString("name")
                        val url = item.optString("download_url")
                        if (name.endsWith(".txt", true) && url.startsWith("https://")) found.add(CourseRepoFile(name, url))
                    }
                    withContext(Dispatchers.Main) {
                        courses.clear(); courses.addAll(found.sortedBy { it.name.lowercase() })
                        renderCourses()
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    status.text = "Unable to load courses. ${e.message ?: "Please try again."}"
                    progress.visibility = View.GONE
                }
            }
        }
    }

    private fun renderCourses() {
        progress.visibility = View.GONE
        list.removeAllViews()
        status.text = "${courses.size} courses available"
        if (courses.isEmpty()) {
            list.addView(Ui.label(this, "No courses are available right now.", 14f, Ui.muted))
            return
        }
        courses.forEachIndexed { index, course ->
            val card = Ui.card(this, 18)
            card.orientation = LinearLayout.HORIZONTAL
            card.gravity = Gravity.CENTER_VERTICAL
            val icon = TextView(this).apply {
                text = "📘"; textSize = 27f; gravity = Gravity.CENTER
                background = Ui.rounded(0xFFEAF1FF.toInt(), 16f)
                layoutParams = LinearLayout.LayoutParams(58, 58)
            }
            card.addView(icon)
            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(14, 0, 8, 0)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            labels.addView(Ui.label(this, course.name.removeSuffix(".txt").replace('_', ' '), 16f, Ui.ink, true))
            labels.addView(Ui.label(this, "Subjects  •  Units  •  Lessons", 12f, Ui.muted))
            card.addView(labels)
            card.addView(Ui.label(this, "›", 30f, Ui.blue, true))
            card.setOnClickListener {
                startActivity(Intent(this, CourseDetailActivity::class.java)
                    .putExtra("courseName", course.name.removeSuffix(".txt"))
                    .putExtra("rawUrl", course.downloadUrl))
            }
            list.addView(card)
            if (index < courses.lastIndex) list.addView(Ui.space(this, 12))
        }
    }
}
