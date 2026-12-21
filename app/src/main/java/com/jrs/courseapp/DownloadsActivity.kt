package com.jrs.courseapp

import android.content.Intent
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.io.File

class DownloadsActivity:AppCompatActivity(){override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);val root=Ui.page(this);root.addView(Ui.header(this,"Downloads","Your files available offline",::finish));val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(18,18,18,18)};val dir=File(getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS),"JRS");val files=dir.listFiles()?.filter{it.isFile}?.sortedByDescending{it.lastModified()}.orEmpty();if(files.isEmpty())body.addView(Ui.label(this,"No downloads yet. Save a lesson or PDF to find it here.",14f,Ui.muted)) else files.forEach{f->val card=Ui.card(this,16);card.addView(Ui.label(this,if(f.extension.equals("pdf",true))"▤  ${f.name}" else "▶  ${f.name}",15f,Ui.ink,true));card.addView(Ui.label(this,"${f.length()/1024} KB",12f,Ui.muted));card.setOnClickListener{if(f.extension.equals("pdf",true))startActivity(Intent(this,PdfActivity::class.java).putExtra("localPath",f.absolutePath).putExtra("title",f.name))else Toast.makeText(this,"Offline video playback is available for supported MP4 files.",Toast.LENGTH_LONG).show()};body.addView(card);body.addView(Ui.space(this,10))};root.addView(Ui.scroll(this,body),android.widget.LinearLayout.LayoutParams(-1,0,1f));setContentView(root)}}
