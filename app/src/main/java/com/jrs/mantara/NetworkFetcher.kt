package com.jrs.mantara

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

object NetworkFetcher {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun fetchText(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", AppConfig.USER_AGENT)
            .build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
            return res.body?.string().orEmpty()
        }
    }

    fun fetchMediaBytes(url: String): Pair<ByteArray, String> {
        val candidateUrls = linkedSetOf<String>()
        candidateUrls.add(url)

        val baseNoQuery = url.substringBefore("?")
        if (baseNoQuery != url) candidateUrls.add(baseNoQuery)

        val tokens = buildList {
            TokenPool.tokenFor(url)?.let { add(it) }
            addAll(TokenPool.allTokens())
        }.distinct()

        for (tok in tokens) {
            val sep = if (baseNoQuery.contains("?")) "&" else "?"
            candidateUrls.add("$baseNoQuery${sep}edge-cache-token=$tok")
        }

        val headerSets = listOf(
            AppConfig.STREAM_HEADERS,
            mapOf("User-Agent" to AppConfig.USER_AGENT, "Referer" to AppConfig.REFERER),
            mapOf(
                "User-Agent" to "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36",
                "Accept" to "application/pdf,*/*;q=0.8"
            ),
            mapOf("User-Agent" to AppConfig.USER_AGENT),
            emptyMap()
        )

        var lastCode = -1
        var lastUrl = url

        for (targetUrl in candidateUrls) {
            for (headers in headerSets) {
                val rb = Request.Builder().url(targetUrl)
                headers.forEach { (k, v) -> rb.header(k, v) }
                client.newCall(rb.build()).execute().use { res ->
                    lastCode = res.code
                    lastUrl = targetUrl
                    if (res.isSuccessful) {
                        val bytes = res.body?.bytes()
                        if (bytes != null && bytes.isNotEmpty()) {
                            return bytes to targetUrl
                        }
                    }
                }
            }
        }
        throw IOException("HTTP $lastCode for ${lastUrl.substringBefore("?")}")
    }
}
