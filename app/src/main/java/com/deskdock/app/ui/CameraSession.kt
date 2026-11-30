package com.deskdock.app.ui

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

@OptIn(UnstableApi::class)
class CameraSession(context: Context, private val report: (String?) -> Unit) : FrameLayout(context) {
    private val handler = Handler(Looper.getMainLooper())
    private val video = PlayerView(context).apply { useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT; setShutterBackgroundColor(Color.BLACK) }
    private val status = TextView(context).apply { gravity = Gravity.CENTER; textSize = 18f; setTextColor(Color.WHITE) }
    private val close = TextView(context).apply {
        text = "Fechar ×"; textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        setPadding(24,12,24,12); setBackgroundColor(Color.argb(220,16,22,30)); setOnClickListener { stopSession() }
    }
    private var player: ExoPlayer? = null
    private var session = 0
    private var attempts = 0
    private var url = ""
    private var active = false
    private var tcp = false
    private val autoOff = Runnable { stopSession() }
    init {
        setBackgroundColor(Color.BLACK); visibility = GONE; elevation = 20f
        addView(video, LayoutParams(-1,-1))
        addView(status, LayoutParams(-1,-1))
        addView(close, LayoutParams(-2,-2,Gravity.TOP or Gravity.END).apply { topMargin = 12; marginEnd = 12 })
    }
    fun open(address: String, seconds: Int) {
        stopSession(); url = address; active = true; attempts = 0; tcp = false; visibility = VISIBLE
        handler.postDelayed(autoOff, seconds.coerceIn(10,300)*1000L)
        connect(false)
    }
    private fun connect(forceTcp: Boolean) {
        if (!active) return
        release(); tcp = forceTcp; val generation = ++session
        status.visibility = VISIBLE; status.text = if(forceTcp) "Conectando · TCP…" else "Conectando câmera…"
        try {
            val exo = ExoPlayer.Builder(context).build()
            player = exo; video.player = exo; exo.volume = 0f
            exo.addListener(object: Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (generation != session || !active) return
                    when(playbackState) {
                        Player.STATE_READY -> { status.visibility = GONE; attempts = 0; report(null) }
                        Player.STATE_BUFFERING -> { status.visibility = VISIBLE; status.text = "Carregando vídeo…" }
                        Player.STATE_ENDED -> retry(generation,"Fluxo interrompido")
                    }
                }
                override fun onPlayerError(error: PlaybackException) { retry(generation,error.errorCodeName) }
            })
            val factory = RtspMediaSource.Factory().setTimeoutMs(5_000L).setForceUseRtpTcp(forceTcp)
            exo.setMediaSource(factory.createMediaSource(MediaItem.fromUri(url)))
            exo.prepare(); exo.playWhenReady = true
        } catch (_: Exception) { retry(generation,"Não foi possível abrir RTSP") }
    }
    private fun retry(generation: Int, error: String) {
        if (!active || generation != session) return
        report(error); status.visibility = VISIBLE
        status.text = "Câmera indisponível · reconectando…"
        val next = ++session
        handler.postDelayed({ if(active && session == next) {
            attempts++
            connect(true)
        } }, if(tcp) (attempts.coerceAtMost(3)+1)*1000L else 300L)
    }
    fun stopSession() {
        active = false; session++; handler.removeCallbacksAndMessages(null)
        release(); url = ""; visibility = GONE
    }
    fun isOpen() = active
    private fun release() { video.player = null; player?.release(); player = null }
}
