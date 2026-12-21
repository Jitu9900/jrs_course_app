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
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(22, 22, 22, 22)
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF1688E8.toInt(), 0xFF1765D1.toInt())).apply { cornerRadii = floatArrayOf(0f,0f,24f,24f,0f,0f,24f,24f) }
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        brand.addView(Ui.label(this, "JRS  •  MANTARA", 12f, 0xFFDDEEFF.toInt(), true))
        brand.addView(Ui.label(this, "My Learning", 25f, 0xFFFFFFFF.toInt(), true))
        top.addView(brand)
        top.addView(Ui.label(this, "☰", 30f, 0xFFFFFFFF.toInt(), true).apply {
            setPadding(16, 0, 0, 0)
            setOnClickListener { startActivity(Intent(this@MainActivity, DownloadsActivity::class.java)) }
        })
        root.addView(top)

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18, 18, 18, 28) }
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 22, 22, 22)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF172B58.toInt(), 0xFF315CC1.toInt(), 0xFF683CB2.toInt())).apply { cornerRadius = 28f }
            elevation = 5f
        }
        hero.addView(Ui.label(this, "YOUR DIGITAL CLASSROOM", 11f, 0xFFBFD4FF.toInt(), true))
        hero.addView(Ui.space(this, 10))
        hero.addView(Ui.label(this, "Learn more.\nBuild your future.", 27f, 0xFFFFFFFF.toInt(), true))
        hero.addView(Ui.space(this, 8))
        hero.addView(Ui.label(this, "Lectures, notes and PDFs — organised in one place.", 13f, 0xFFE4EAFF.toInt()))
        hero.addView(Ui.space(this, 18))
        hero.addView(Ui.action(this, "Explore all courses  →", 0xFF20B981.toInt()) { scrollToCourses() })
        body.addView(hero)
        body.addView(Ui.space(this, 24))
        body.addView(Ui.label(this, "Quick Access", 22f, Ui.ink, true))
        body.addView(Ui.space(this, 12))

        val grid1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val grid2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val tileParams = LinearLayout.LayoutParams(0, 112, 1f)
        grid1.addView(tile("All Courses", "Browse library", "📚", 0xFFE0F2FE.toInt()) { scrollToCourses() }, tileParams)
        grid1.addView(Space(this).apply { minimumWidth = 10 })
        grid1.addView(tile("Downloads", "Offline files", "⬇️", 0xFFFFE8E8.toInt()) { startActivity(Intent(this, DownloadsActivity::class.java)) }, tileParams)
        grid2.addView(tile("Refresh", "Sync latest TXT", "⟳", 0xFFE3F6E9.toInt()) { fetchCourses() }, tileParams)
        grid2.addView(Space(this).apply { minimumWidth = 10 })
        grid2.addView(tile("Study Tips", "Stay consistent", "🎯", 0xFFFFF2D8.toInt()) {
            android.widget.Toast.makeText(this, "Small daily progress makes a big difference!", Toast.LENGTH_SHORT).show()
        }, tileParams)
        body.addView(grid1)
        body.addView(Ui.space(this, 10))
        body.addView(grid2)
        body.addView(Ui.space(this, 26))

        val heading = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        heading.addView(Ui.label(this, "Latest Courses", 22f, Ui.ink, true), LinearLayout.LayoutParams(0, -2, 1f))
        heading.addView(Ui.label(this, "SEE ALL  ›", 11f, Ui.blue, true).apply { setOnClickListener { scrollToCourses() } })
        body.addView(heading)
        body.addView(Ui.space(this, 8))
        status = Ui.label(this, "Connecting to course library…", 13f, Ui.muted)
        body.addView(status)
        progress = ProgressBar(this).apply { isIndeterminate = true }
        body.addView(progress)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(list)
        body.addView(Ui.space(this, 12))
        body.addView(Ui.action(this, "Refresh course list", Ui.blue) { fetchCourses() })
        root.addView(Ui.scroll(this, body), LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun scrollToCourses() {
        // The course list is rendered directly below Quick Access; the user can scroll naturally.
        Toast.makeText(this, "Your courses are listed below.", Toast.LENGTH_SHORT).show()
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
