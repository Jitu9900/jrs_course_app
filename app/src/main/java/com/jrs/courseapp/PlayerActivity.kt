package com.jrs.courseapp

import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Button
import android.widget.PopupMenu
import android.view.Gravity
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

class PlayerActivity : AppCompatActivity() {
    private var player: ExoPlayer? = null

    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val url = intent.getStringExtra("url") ?: return
        val token = intent.getStringExtra("token").orEmpty()
        val finalUrl = if (!url.contains("?") && token.isNotBlank()) "$url?edge-cache-token=$token" else url
        val view = PlayerView(this).apply {
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
            setControllerAutoShow(true)
            setShowSubtitleButton(true)
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            useController = true
        }
        val playerRoot = FrameLayout(this).apply {
            setBackgroundColor(0xFF080B12.toInt())
            addView(view, FrameLayout.LayoutParams(-1, -1))
        }
        val speedButton = Button(this).apply {
            text = "1.0×"
            textSize = 13f
            isAllCaps = false
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0xCC202938.toInt())
            setOnClickListener { anchor ->
                val menu = PopupMenu(this@PlayerActivity, anchor)
                listOf(1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.25f, 2.5f, 2.75f, 3.0f).forEach { rate ->
                    menu.menu.add("${rate}×").setOnMenuItemClickListener {
                        player?.setPlaybackSpeed(rate)
                        text = "${rate}×"
                        true
                    }
                }
                menu.show()
            }
        }
        val speedParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply {
            topMargin = (48 * resources.displayMetrics.density).toInt()
            marginEnd = (12 * resources.displayMetrics.density).toInt()
        }
        playerRoot.addView(speedButton, speedParams)
        setContentView(playerRoot)
        val factory = DefaultHttpDataSource.Factory()
            .setUserAgent(AppConfig.USER_AGENT)
            .setDefaultRequestProperties(AppConfig.STREAM_HEADERS)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20000)
            .setReadTimeoutMs(30000)
        val media = when {
            finalUrl.startsWith("file://") ->
                ProgressiveMediaSource.Factory(FileDataSource.Factory()).createMediaSource(MediaItem.fromUri(Uri.parse(finalUrl)))
            finalUrl.substringBefore('?').endsWith(".m3u8", true) ->
                HlsMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(Uri.parse(finalUrl)))
            finalUrl.substringBefore('?').endsWith(".mpd", true) ->
                DashMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(Uri.parse(finalUrl)))
            else -> ProgressiveMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(Uri.parse(finalUrl)))
        }
        player = ExoPlayer.Builder(this).build().also {
            view.player = it
            it.setMediaSource(media)
            it.prepare()
            it.playWhenReady = true
        }
    }

    override fun onStop() {
        super.onStop()
        player?.release()
        player = null
    }
}
