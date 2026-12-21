package com.jrs.courseapp

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

class PdfActivity:AppCompatActivity(){private val client=OkHttpClient.Builder().build();private lateinit var pages:LinearLayout;private lateinit var progress:ProgressBar;override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);val root=Ui.page(this);root.addView(Ui.header(this,intent.getStringExtra("title")?:"PDF Viewer","Document reader",::finish));progress=ProgressBar(this);pages=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(12,12,12,20)};val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL};body.addView(progress);body.addView(pages);root.addView(Ui.scroll(this,body),LinearLayout.LayoutParams(-1,0,1f));setContentView(root);load()}
private fun load(){val local=intent.getStringExtra("localPath");var url=intent.getStringExtra("url");val token=intent.getStringExtra("token").orEmpty();if(!url.isNullOrBlank()&&!url.contains("edge-cache-token=")&&token.isNotBlank())url = url + (if(url.contains("?"))"&" else "?")+"edge-cache-token=$token";lifecycleScope.launch(Dispatchers.IO){try{val file=if(!local.isNullOrBlank())File(local)else{require(!url.isNullOrBlank()){"Document link is missing"};val req=Request.Builder().url(url).apply{AppConfig.STREAM_HEADERS.forEach{(k,v)->header(k,v)}}.build();client.newCall(req).execute().use{res->if(!res.isSuccessful)error("The document server returned HTTP ${res.code}. The file may be restricted or its link may have expired.");val tmp=File(cacheDir,"pdf_${System.currentTimeMillis()}.pdf");res.body?.byteStream()?.use{input->tmp.outputStream().use{input.copyTo(it)}}?:error("Empty PDF response");tmp}};require(file.exists()&&file.length()>0){"The PDF file is empty"};val fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);val renderer=PdfRenderer(fd);val bitmaps=mutableListOf<Bitmap>();for(i in 0 until renderer.pageCount){val page=renderer.openPage(i);val width=page.width.coerceAtMost(1600);val height=(page.height.toFloat()*width/page.width).toInt().coerceAtLeast(1);val bmp=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);bmp.eraseColor(0xFFFFFFFF.toInt());page.render(bmp,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);bitmaps.add(bmp);page.close()};renderer.close();fd.close();withContext(Dispatchers.Main){progress.visibility=View.GONE;bitmaps.forEachIndexed{index,bmp->val card=Ui.card(this@PdfActivity,8);card.addView(Ui.label(this@PdfActivity,"Page ${index+1}",11f,Ui.muted));card.addView(ImageView(this@PdfActivity).apply{setImageBitmap(bmp);adjustViewBounds=true;scaleType=ImageView.ScaleType.FIT_CENTER});pages.addView(card);pages.addView(Ui.space(this@PdfActivity,10))}}}catch(e:Exception){withContext(Dispatchers.Main){progress.visibility=View.GONE;pages.addView(Ui.label(this@PdfActivity,"Unable to open this PDF\n${e.message?:"Please try again."}",15f,0xFFB42318.toInt()))}}}}
}
