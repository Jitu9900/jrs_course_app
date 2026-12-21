package com.jrs.courseapp

import android.net.Uri
import android.os.Bundle
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.PlayerView

class PlayerActivity:AppCompatActivity(){private var player:ExoPlayer?=null;@OptIn(UnstableApi::class) override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);val url=intent.getStringExtra("url")?:return;val token=intent.getStringExtra("token").orEmpty();val finalUrl=if(!url.contains("edge-cache-token=")&&token.isNotBlank())"${url.substringBefore('?')}?edge-cache-token=$token" else url;val view=PlayerView(this).apply{setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS);setControllerAutoShow(true);setShowSubtitleButton(true)};setContentView(FrameLayout(this).apply{setBackgroundColor(0xFF080B12.toInt());addView(view)});val factory=DefaultHttpDataSource.Factory().setUserAgent(AppConfig.USER_AGENT).setDefaultRequestProperties(AppConfig.STREAM_HEADERS).setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(20000).setReadTimeoutMs(30000);val media=if(finalUrl.substringBefore('?').endsWith(".m3u8",true))HlsMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(Uri.parse(finalUrl)))else null;player=ExoPlayer.Builder(this).build().also{view.player=it;if(media!=null)it.setMediaSource(media)else it.setMediaItem(MediaItem.fromUri(finalUrl));it.prepare();it.playWhenReady=true}}
override fun onStop(){super.onStop();player?.release();player=null}}
