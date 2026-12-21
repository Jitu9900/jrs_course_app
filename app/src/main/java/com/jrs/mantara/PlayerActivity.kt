package com.jrs.mantara

import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import com.jrs.mantara.databinding.ActivityPlayerBinding
import java.io.File

class PlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlayerBinding
    private var player: ExoPlayer? = null

    private val speeds = listOf(1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
    private var speedIndex = 0
    private var resizeIndex = 0
    private val resizeModes = listOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT to "Fit",
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Zoom",
        AspectRatioFrameLayout.RESIZE_MODE_FILL to "Fill"
    )
    private var isLandscape = false

    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val title = intent.getStringExtra("title") ?: "Lecture"
        binding.tvPlayerTitle.text = title

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSpeed.setOnClickListener {
            speedIndex = (speedIndex + 1) % speeds.size
            val s = speeds[speedIndex]
            player?.setPlaybackSpeed(s)
            binding.btnSpeed.text = "${s}x"
        }
        binding.btnResizeMode.setOnClickListener {
            resizeIndex = (resizeIndex + 1) % resizeModes.size
            val (mode, label) = resizeModes[resizeIndex]
            binding.playerView.resizeMode = mode
            binding.btnResizeMode.text = label
        }
        binding.btnRotate.setOnClickListener {
            isLandscape = !isLandscape
            requestedOrientation = if (isLandscape) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
        }
        binding.btnRetryStream.setOnClickListener { startPlayback() }

        startPlayback()
    }

    @OptIn(UnstableApi::class)
    private fun startPlayback() {
        binding.errorBox.visibility = View.GONE
        player?.release()

        val localPath = intent.getStringExtra("localPath")
        val url = intent.getStringExtra("url").orEmpty()

        val exo = ExoPlayer.Builder(this).build()
        binding.playerView.player = exo
        player = exo

        exo.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                binding.errorBox.visibility = View.VISIBLE
                binding.tvPlayerError.text = "Playback error: ${error.errorCodeName}"
            }
        })

        if (!localPath.isNullOrEmpty() && File(localPath).exists()) {
            exo.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(localPath))))
        } else {
            val token = TokenPool.tokenFor(url)
            val base = url.substringBefore("?")
            val finalUrl = if (!url.contains("edge-cache-token=") && !token.isNullOrEmpty()) {
                val sep = if (base.contains("?")) "&" else "?"
                "$base${sep}edge-cache-token=$token"
            } else {
                url
            }

            val httpFactory = DefaultHttpDataSource.Factory()
                .setUserAgent(AppConfig.USER_AGENT)
                .setDefaultRequestProperties(AppConfig.STREAM_HEADERS)
                .setAllowCrossProtocolRedirects(true)

            val mediaSource = HlsMediaSource.Factory(httpFactory)
                .createMediaSource(MediaItem.fromUri(Uri.parse(finalUrl)))
            exo.setMediaSource(mediaSource)
        }

        exo.setPlaybackSpeed(speeds[speedIndex])
        exo.prepare()
        exo.playWhenReady = true
    }

    override fun onStop() {
        super.onStop()
        player?.release()
        player = null
    }
}
