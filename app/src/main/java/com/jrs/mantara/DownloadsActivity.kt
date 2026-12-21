package com.jrs.mantara

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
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
            setBackgroundColor(0xFFF5F7FB.toInt())
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xFF283593.toInt())
            setPadding(20, 28, 20, 24)
        }

        val btnBack = Button(this).apply {
            text = "Back"
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0x00000000)
            setOnClickListener { finish() }
        }

        val tvTitle = TextView(this).apply {
            text = "Offline Downloads"
            textSize = 18f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(12, 6, 12, 6)
        }
        bar.addView(btnBack)
        bar.addView(tvTitle)
        root.addView(bar)

        val dir = File(filesDir, "downloads")
        val files = dir.listFiles()?.filter { !it.name.endsWith(".part") }?.sortedBy { it.name.lowercase() }.orEmpty()

        if (files.isEmpty()) {
            val empty = TextView(this).apply {
                text = "No offline files saved yet."
                setPadding(24, 48, 24, 24)
                setTextColor(0xFF475569.toInt())
            }
            root.addView(empty)
        } else {
            val labels = files.map { f ->
                val sizeMb = String.format("%.1f MB", f.length() / (1024.0 * 1024.0))
                val tag = if (f.extension.equals("pdf", true)) "PDF" else "VIDEO"
                "[$tag] ${f.name} ($sizeMb)"
            }
            val listView = ListView(this).apply {
                adapter = ArrayAdapter(this@DownloadsActivity, android.R.layout.simple_list_item_1, labels)
                setOnItemClickListener { _, _, pos, _ ->
                    val file = files[pos]
                    if (file.extension.equals("pdf", true)) {
                        startActivity(Intent(this@DownloadsActivity, PdfActivity::class.java).apply {
                            putExtra("title", file.name)
                            putExtra("localPath", file.absolutePath)
                        })
                    } else {
                        startActivity(Intent(this@DownloadsActivity, PlayerActivity::class.java).apply {
                            putExtra("title", file.name)
                            putExtra("localPath", file.absolutePath)
                        })
                    }
                }
            }
            root.addView(listView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }

        setContentView(root)
    }
}
