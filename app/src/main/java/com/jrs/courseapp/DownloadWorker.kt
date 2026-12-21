package com.jrs.courseapp

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.Data
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.net.URL

class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val client = OkHttpClient.Builder().followRedirects(true).followSslRedirects(true).build()
    private fun auth(url: String, token: String): String {
        val parsed = url.toHttpUrlOrNull() ?: return url
        return if (token.isBlank() || parsed.queryParameter("edge-cache-token") != null) url
        else parsed.newBuilder().addQueryParameter("edge-cache-token", token).build().toString()
    }
    private fun req(url: String) = Request.Builder().url(url).apply {
        AppConfig.STREAM_HEADERS.forEach { (k,v) -> header(k,v) }
    }.build()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val url=inputData.getString("url").orEmpty()
        val token=inputData.getString("token").orEmpty()
        val title=inputData.getString("title").orEmpty()
        val requested=inputData.getString("fileName") ?: "download.bin"
        val pdf=inputData.getBoolean("isPdf", requested.endsWith(".pdf",true))
        val hls=url.substringBefore('?').endsWith(".m3u8",true)
        val dash=url.substringBefore('?').endsWith(".mpd",true)
        val name=when { hls -> requested.substringBeforeLast('.')+".ts"; dash -> requested.substringBeforeLast('.')+".mp4"; else -> requested }
        val dir=File(applicationContext.filesDir,"downloads/JRS").apply { mkdirs() }
        val temp=File(dir,"$name.$id.part")
        val dest=File(dir,name)
        try {
            require(url.isNotBlank()) { "Download URL missing" }
            when {
                hls -> downloadHls(url,token,temp)
                dash -> downloadDash(url,token,temp)
                else -> downloadFile(url,token,temp)
            }
            currentCoroutineContext().ensureActive()
            require(temp.exists() && temp.length()>0) { "Downloaded file is empty" }
            val staged=File(dir,"$name.$id.new")
            if (!temp.renameTo(staged)) temp.copyTo(staged,true)
            require(staged.exists() && staged.length()>0) { "Could not finalize download" }
            val backup=File(dir,"$name.backup")
            if (dest.exists()) { backup.delete(); if (!dest.renameTo(backup)) dest.copyTo(backup,true) }
            if (!staged.renameTo(dest)) staged.copyTo(dest,true)
            require(dest.exists() && dest.length()>0) { "Saved file verification failed" }
            backup.delete()
            setProgress(Data.Builder().putInt("percent",100).putString("status","Saved").build())
            Result.success(Data.Builder().putString("savedName",name).putString("title",title).putBoolean("isPdf",pdf).build())
        } catch (e:kotlinx.coroutines.CancellationException) {
            temp.delete()
            throw e
        } catch (e:Exception) {
            temp.delete()
            Result.failure(Data.Builder().putString("error",e.message ?: "Download failed").build())
        }
    }

    private suspend fun downloadFile(url:String, token:String, output:File) {
        client.newCall(req(auth(url,token))).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            val body=response.body ?: error("Empty response")
            val total=body.contentLength()
            var got=0L
            body.byteStream().use { input -> output.outputStream().buffered().use { out ->
                val b=ByteArray(65536)
                while(true) {
                    currentCoroutineContext().ensureActive()
                    val n=input.read(b); if(n<0) break
                    out.write(b,0,n); got+=n
                    val pct=if(total>0) (got*99/total).toInt().coerceIn(0,99) else 0
                    setProgress(Data.Builder().putInt("percent",pct).putLong("received",got).putLong("total",total).build())
                }
            } }
            require(got>0) { "Empty download" }
        }
    }

    private suspend fun getText(url:String,token:String):String {
        client.newCall(req(auth(url,token))).execute().use { r ->
            if(!r.isSuccessful) error("HTTP ${r.code}")
            return r.body?.string() ?: error("Empty response")
        }
    }

    private suspend fun downloadHls(manifest:String,token:String,output:File) {
        var playlistUrl=auth(manifest,token)
        var playlist=getText(playlistUrl,token)
        if(playlist.lineSequence().any { it.trim().startsWith("#EXT-X-STREAM-INF") }) {
            val lines=playlist.lineSequence().toList()
            val variants=lines.mapIndexedNotNull { i,line ->
                if(line.trim().startsWith("#EXT-X-STREAM-INF")) {
                    val bw=Regex("BANDWIDTH=(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    val next=lines.drop(i+1).firstOrNull { it.isNotBlank() && !it.trim().startsWith("#") }
                    if(next!=null) bw to next.trim() else null
                } else null
            }
            val best=variants.maxByOrNull { it.first } ?: error("No HLS variant")
            playlistUrl=URL(URL(playlistUrl),best.second).toString()
            playlist=getText(playlistUrl,token)
        }
        val segments=playlist.lineSequence().map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("#") }
            .map { URL(URL(playlistUrl),it).toString() }.toList()
        require(segments.isNotEmpty()) { "No HLS segments" }
        output.outputStream().buffered().use { out ->
            segments.forEachIndexed { i,segment ->
                currentCoroutineContext().ensureActive()
                client.newCall(req(auth(segment,token))).execute().use { r ->
                    if(!r.isSuccessful) error("Segment HTTP ${r.code}")
                    (r.body ?: error("Empty segment")).byteStream().use { it.copyTo(out,65536) }
                }
                out.flush()
                setProgress(Data.Builder().putInt("percent",((i+1)*99/segments.size)).putString("status","Video segments").build())
            }
        }
    }

    private suspend fun downloadDash(url:String,token:String,output:File) = withContext(Dispatchers.IO) {
        val headers=AppConfig.STREAM_HEADERS.entries.joinToString("") { (k,v) -> "$k: $v\\r\\n" }
        val s=FFmpegKit.executeWithArguments(arrayOf("-y","-headers",headers,"-i",auth(url,token),"-map","0:v:0?","-map","0:a:0?","-c","copy","-movflags","+faststart","-f","mp4",output.absolutePath))
        if(!ReturnCode.isSuccess(s.returnCode) || !output.exists() || output.length()==0L) error("DASH failed: ${s.failStackTrace ?: s.returnCode}")
    }
}