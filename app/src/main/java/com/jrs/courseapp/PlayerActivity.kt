package com.jrs.courseapp

import android.net.Uri
import android.os.Bundle
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.PlayerView

class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView

    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        playerView = PlayerView(this).apply {
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(0xFF000000.toInt())
            addView(playerView)
        }
        setContentView(root)

        val url = intent.getStringExtra("url") ?: return
        val fallbackToken = intent.getStringExtra("token").orEmpty()
        val finalUrl = if (!url.contains("edge-cache-token=") && fallbackToken.isNotEmpty()) {
            val base = url.substringBefore("?")
            "$base?edge-cache-token=$fallbackToken"
        } else url

        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(AppConfig.USER_AGENT)
            .setDefaultRequestProperties(AppConfig.STREAM_HEADERS)
            .setAllowCrossProtocolRedirects(true)

        val mediaSource = HlsMediaSource.Factory(httpFactory)
            .createMediaSource(MediaItem.fromUri(Uri.parse(finalUrl)))

        player = ExoPlayer.Builder(this).build().also { exo ->
            playerView.player = exo
            exo.setMediaSource(mediaSource)
            exo.prepare()
            exo.playWhenReady = true
        }
    }

    override fun onStop() {
        super.onStop()
        player?.release()
        player = null
    }
}
