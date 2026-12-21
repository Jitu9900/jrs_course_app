package com.jrs.mantara

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

object HlsDownloader {
    suspend fun downloadVideoOrPdf(
        cacheDir: File,
        downloadsDir: File,
        item: MediaItem,
        onProgress: (Int, String) -> Unit
    ): File = withContext(Dispatchers.IO) {
        downloadsDir.mkdirs()
        val finalFile = File(downloadsDir, item.offlineFileName)

        if (item.isPdf) {
            withContext(Dispatchers.Main) { onProgress(25, "Fetching PDF...") }
            val (bytes, _) = NetworkFetcher.fetchMediaBytes(item.url)
            val tmp = File(downloadsDir, "${item.offlineFileName}.part")
            FileOutputStream(tmp).use { it.write(bytes) }
            if (finalFile.exists()) finalFile.delete()
            tmp.renameTo(finalFile)
            withContext(Dispatchers.Main) { onProgress(100, "Saved") }
            return@withContext finalFile
        }

        // HLS (.m3u8) segment download into playable TS/MP4 container
        val (playlistBytes, resolvedPlaylistUrl) = NetworkFetcher.fetchMediaBytes(item.url)
        val playlistText = String(playlistBytes)
        val baseDir = AppConfig.baseDirOf(resolvedPlaylistUrl)
        val token = TokenPool.tokenFor(resolvedPlaylistUrl) ?: TokenPool.tokenFor(item.url)

        val segments = playlistText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { line ->
                when {
                    line.startsWith("http://") || line.startsWith("https://") -> line
                    else -> {
                        val clean = line.substringBefore("?").trimStart('/')
                        if (!token.isNullOrEmpty() && !line.contains("edge-cache-token=")) {
                            "$baseDir/$clean?edge-cache-token=$token"
                        } else {
                            "$baseDir/$line"
                        }
                    }
                }
            }

        if (segments.isEmpty()) {
            throw IOException("Playlist has no media segments")
        }

        val workDir = File(cacheDir, "hls_${System.currentTimeMillis()}").apply { mkdirs() }
        val mergedTmp = File(workDir, "merged.ts")

        try {
            FileOutputStream(mergedTmp).use { out ->
                segments.forEachIndexed { idx, segUrl ->
                    var downloaded = false
                    var lastErr: Exception? = null
                    for (attempt in 1..3) {
                        try {
                            val rb = Request.Builder().url(segUrl)
                            AppConfig.STREAM_HEADERS.forEach { (k, v) -> rb.header(k, v) }
                            NetworkFetcher.client.newCall(rb.build()).execute().use { res ->
                                if (!res.isSuccessful) throw IOException("Segment HTTP ${res.code}")
                                val body = res.body?.bytes() ?: throw IOException("Empty segment")
                                out.write(body)
                                downloaded = true
                            }
                            break
                        } catch (e: Exception) {
                            lastErr = e
                            Thread.sleep(400L * attempt)
                        }
                    }
                    if (!downloaded) {
                        throw lastErr ?: IOException("Failed segment $idx")
                    }
                    val pct = (((idx + 1).toFloat() / segments.size) * 100).toInt().coerceIn(1, 100)
                    withContext(Dispatchers.Main) {
                        onProgress(pct, "${idx + 1}/${segments.size}")
                    }
                }
            }

            if (finalFile.exists()) finalFile.delete()
            mergedTmp.copyTo(finalFile, overwrite = true)
            return@withContext finalFile
        } finally {
            workDir.deleteRecursively()
        }
    }
}
