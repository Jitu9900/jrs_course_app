package com.jrs.courseapp

import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.io.File

class DownloadsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0F1419.toInt())
        }
        val title = TextView(this).apply {
            text = "Offline Downloads"
            textSize = 18f
            setPadding(32, 36, 32, 24)
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0xFF1A222B.toInt())
        }
        val listView = ListView(this)
        val dir = File(filesDir, "downloads")
        val files = dir.listFiles()?.toList().orEmpty()

        if (files.isEmpty()) {
            val empty = TextView(this).apply {
                text = "Abhi koi offline file download nahi hai."
                setPadding(32, 48, 32, 32)
                setTextColor(0xFFB0BEC5.toInt())
            }
            root.addView(title)
            root.addView(empty)
        } else {
            listView.adapter = ArrayAdapter(
                this,
                android.R.layout.simple_list_item_1,
                files.map { "📄 ${it.name}" }
            )
            listView.setOnItemClickListener { _, _, pos, _ ->
                val f = files[pos]
                val i = Intent(this, PdfActivity::class.java).apply {
                    putExtra("localPath", f.absolutePath)
                }
                startActivity(i)
            }
            root.addView(title)
            root.addView(listView)
        }
        setContentView(root)
    }
}
