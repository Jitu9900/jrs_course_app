package com.jrs.courseapp

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Observer
import androidx.work.*
import java.io.File

class DownloadsActivity : AppCompatActivity() {
    private lateinit var body: LinearLayout
    private val workManager by lazy { WorkManager.getInstance(this) }
    private val queueName = "jrs_mantra_download_queue"
    private val observer = Observer<List<WorkInfo>> { render(it ?: emptyList()) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root=Ui.page(this)
        root.addView(Ui.header(this,"Offline Downloads","Queue • Active downloads • Saved lessons",::finish))
        body=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(18,18,18,24) }
        root.addView(Ui.scroll(this,body),LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
        workManager.getWorkInfosForUniqueWorkLiveData(queueName).observe(this,observer)
        if(savedInstanceState==null && intent.hasExtra("downloadUrl")) enqueueFromIntent()
    }

    private fun enqueueFromIntent() {
        val title=intent.getStringExtra("downloadTitle") ?: "Download"
        val data=workDataOf(
            "url" to intent.getStringExtra("downloadUrl").orEmpty(),
            "token" to intent.getStringExtra("downloadToken").orEmpty(),
            "title" to title,
            "fileName" to (intent.getStringExtra("downloadFileName") ?: "download.bin"),
            "isPdf" to intent.getBooleanExtra("downloadIsPdf",false)
        )
        val request=OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(data)
            .addTag("jrs_download")
            .addTag("jrs_title:$title")
            .build()
        workManager.beginUniqueWork(queueName,ExistingWorkPolicy.APPEND_OR_REPLACE,request).enqueue()
        intent.removeExtra("downloadUrl")
    }

    private fun downloadsDir()=File(filesDir,"downloads/JRS").apply { mkdirs() }

    private fun render(infos:List<WorkInfo>) {
        body.removeAllViews()
        body.addView(Ui.label(this,"DOWNLOAD QUEUE",16f,Ui.ink,true))
        body.addView(Ui.space(this,10))
        if(infos.isEmpty()) body.addView(Ui.label(this,"No queued downloads.",13f,Ui.muted))
        infos.forEach { info ->
            val title=info.tags.firstOrNull { it.startsWith("jrs_title:") }?.removePrefix("jrs_title:")
                ?: info.outputData.getString("title") ?: "Download"
            val card=Ui.card(this,14).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
            val labels=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; layoutParams=LinearLayout.LayoutParams(0,-2,1f) }
            labels.addView(Ui.label(this,title,14f,Ui.ink,true))
            val pct=info.progress.getInt("percent",0)
            val state=when(info.state) {
                WorkInfo.State.ENQUEUED -> "Waiting in queue"
                WorkInfo.State.RUNNING -> if(info.progress.getString("status")=="Video segments") "Downloading video segments • $pct%" else "Downloading • $pct%"
                WorkInfo.State.SUCCEEDED -> "Saved offline"
                WorkInfo.State.FAILED -> "Failed • ${info.outputData.getString("error") ?: "Please retry"}"
                WorkInfo.State.CANCELLED -> "Cancelled"
                else -> info.state.name
            }
            labels.addView(Ui.label(this,state,12f,Ui.muted))
            card.addView(labels)
            if(info.state==WorkInfo.State.RUNNING || info.state==WorkInfo.State.ENQUEUED || info.state==WorkInfo.State.FAILED)
                card.addView(Ui.action(this,"✕",0xFFEF4444.toInt()) { workManager.cancelWorkById(info.id) })
            body.addView(card); body.addView(Ui.space(this,8))
        }
        body.addView(Ui.space(this,12))
        body.addView(Ui.label(this,"SAVED DOWNLOADS",16f,Ui.ink,true))
        body.addView(Ui.space(this,10))
        val files=downloadsDir().listFiles()?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".new") && !it.name.endsWith(".backup") && !it.name.contains(".saved") }?.sortedByDescending { it.lastModified() }.orEmpty()
        if(files.isEmpty()) body.addView(Ui.label(this,"No downloads yet.",13f,Ui.muted))
        files.forEach { file ->
            val pdf=file.extension.equals("pdf",true)
            val title=file.nameWithoutExtension.replace('_',' ')
            val card=Ui.card(this,14).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
            val labels=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; layoutParams=LinearLayout.LayoutParams(0,-2,1f); isClickable=true; setOnClickListener {
                if(pdf) startActivity(Intent(this@DownloadsActivity,PdfActivity::class.java).putExtra("localPath",file.absolutePath).putExtra("title",title))
                else startActivity(Intent(this@DownloadsActivity,PlayerActivity::class.java).putExtra("url","file://"+file.absolutePath).putExtra("title",title))
            } }
            labels.addView(Ui.label(this,(if(pdf) "▤  " else "▶  ")+title,14f,Ui.ink,true))
            labels.addView(Ui.label(this,"${file.length()/1024} KB",12f,Ui.muted))
            card.addView(labels)
            card.addView(Ui.action(this,"🗑",0xFFEF4444.toInt()) {
                if(!file.delete()) Toast.makeText(this,"Could not delete file",Toast.LENGTH_SHORT).show()
                else render(workManager.getWorkInfosForUniqueWorkLiveData(queueName).value ?: emptyList())
            })
            body.addView(card); body.addView(Ui.space(this,8))
        }
    }
}