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
    private val courses = mutableListOf<CourseRepoFile>()
    private val client = OkHttpClient.Builder().build()
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); buildUi(); fetchCourses() }
    private fun buildUi() {
        val root = Ui.page(this)
        root.addView(Ui.header(this, "JRS Learning", "Your courses, lectures and study material"))
        val scrollBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18,18,18,24) }
        val hero = Ui.card(this, 20).apply { background = Ui.rounded(0xFF233B68.toInt(), 24f) }
        hero.addView(Ui.label(this, "LEARN AT YOUR PACE", 12f, 0xFFBFD3FF.toInt(), true))
        hero.addView(Ui.label(this, "Your classroom,\nwherever you are.", 25f, 0xFFFFFFFF.toInt(), true))
        hero.addView(Ui.label(this, "Browse subjects, watch lessons and keep study files available offline.", 13f, 0xFFE1E9FA.toInt()))
        scrollBody.addView(hero); scrollBody.addView(Ui.space(this,18))
        val quick = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        quick.addView(Ui.label(this,"My Courses",21f,Ui.ink,true), LinearLayout.LayoutParams(0,-2,1f))
        quick.addView(Ui.action(this,"Downloads",Ui.green) { startActivity(Intent(this, DownloadsActivity::class.java)) })
        scrollBody.addView(quick)
        status = Ui.label(this,"Connecting to course library…",13f,Ui.muted); scrollBody.addView(status)
        progress = ProgressBar(this).apply { isIndeterminate = true }
        scrollBody.addView(progress)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scrollBody.addView(list)
        val refresh = Ui.action(this,"Refresh course list",Ui.blue) { fetchCourses() }
        scrollBody.addView(Ui.space(this,12)); scrollBody.addView(refresh)
        root.addView(Ui.scroll(this,scrollBody), LinearLayout.LayoutParams(-1,0,1f)); setContentView(root)
    }
    private fun fetchCourses() {
        progress.visibility = View.VISIBLE; status.text = "Loading your course library…"
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(AppConfig.REPO_API_URL).header("Accept","application/vnd.github+json").header("User-Agent",AppConfig.USER_AGENT).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("Course service returned HTTP ${response.code}")
                    val arr = JSONArray(response.body?.string().orEmpty())
                    val found = mutableListOf<CourseRepoFile>()
                    for (i in 0 until arr.length()) { val o=arr.getJSONObject(i); val n=o.optString("name"); val u=o.optString("download_url"); if(n.endsWith(".txt",true)&&u.startsWith("https://")) found.add(CourseRepoFile(n,u)) }
                    withContext(Dispatchers.Main) { courses.clear(); courses.addAll(found.sortedBy { it.name.lowercase() }); renderCourses() }
                }
            } catch (e: Exception) { withContext(Dispatchers.Main) { status.text = "Unable to load courses. ${e.message ?: "Please try again."}"; progress.visibility=View.GONE } }
        }
    }
    private fun renderCourses() {
        progress.visibility=View.GONE; list.removeAllViews(); status.text="${courses.size} courses available"
        if(courses.isEmpty()) { list.addView(Ui.label(this,"No courses are available right now.",14f,Ui.muted)); return }
        courses.forEachIndexed { index, course ->
            val card=Ui.card(this,18); card.orientation=LinearLayout.HORIZONTAL; card.gravity=Gravity.CENTER_VERTICAL
            val icon=TextView(this).apply { text="▣"; textSize=26f; setTextColor(Ui.blue); gravity=Gravity.CENTER; background=Ui.rounded(0xFFEAF1FF.toInt(),16f); layoutParams=LinearLayout.LayoutParams(54,54) }
            card.addView(icon); val text=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(14,0,8,0); layoutParams=LinearLayout.LayoutParams(0,-2,1f) }
            text.addView(Ui.label(this,course.name.removeSuffix(".txt").replace('_',' '),16f,Ui.ink,true)); text.addView(Ui.label(this,"Open course  •  View subjects and lessons",12f,Ui.muted)); card.addView(text)
            card.addView(Ui.label(this,"›",30f,Ui.blue,true)); card.setOnClickListener { startActivity(Intent(this,CourseDetailActivity::class.java).putExtra("courseName",course.name.removeSuffix(".txt")).putExtra("rawUrl",course.downloadUrl)) }
            list.addView(card); if(index<courses.lastIndex) list.addView(Ui.space(this,12))
        }
    }
}
