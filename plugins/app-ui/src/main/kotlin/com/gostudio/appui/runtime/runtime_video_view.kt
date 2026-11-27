package com.gostudio.appui.runtime

import android.content.Context
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.util.Log
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

class runtime_video_view(context: Context) : FrameLayout(context) {
    private val texture_view = TextureView(context)
    private var player: MediaPlayer? = null
    private var pending_uri: Uri? = null
    private var surface_ready = false
    private var want_playing = false

    private val control_panel = LinearLayout(context)
    private val play_button = ImageButton(context)
    private val seek_bar = SeekBar(context)
    private val time_text = TextView(context)
    private var controls_allowed = true
    private var scrubbing = false

    var on_event: ((event: String, number: Double) -> Unit)? = null

    private val hide_controls_cb = Runnable { hide_controls() }
    private val tick_cb = Runnable { tick() }

    init {
        setBackgroundColor(0xFF000000.toInt())
        addView(texture_view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        texture_view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                surface_ready = true
                pending_uri?.let { open(it) }
            }

            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                apply_fit_center()
            }

            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture) = true

            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
        }
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> apply_fit_center() }

        texture_view.setOnClickListener {
            toggle_controls()
            performClick()
        }

        build_control_panel()
    }

    private fun build_control_panel() {
        control_panel.orientation = LinearLayout.HORIZONTAL
        control_panel.setBackgroundColor(0x88000000.toInt())
        val pad_h = dp(10)
        val pad_v = dp(6)
        control_panel.setPadding(pad_h, pad_v, pad_h, pad_v)

        play_button.apply {
            setImageResource(android.R.drawable.ic_media_play)
            background = null
            setPadding(0, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                gravity = Gravity.CENTER_VERTICAL
            }
            setOnClickListener {
                if (is_playing()) pause() else start()
            }
        }
        seek_bar.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                gravity = Gravity.CENTER_VERTICAL
                leftMargin = dp(6)
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, from_user: Boolean) {}
                override fun onStartTrackingTouch(bar: SeekBar?) {
                    scrubbing = true
                    removeCallbacks(hide_controls_cb)
                }

                override fun onStopTrackingTouch(bar: SeekBar?) {
                    scrubbing = false
                    seek_to(bar?.progress ?: 0)
                    schedule_auto_hide()
                }
            })
        }
        time_text.apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            text = "00:00/00:00"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.CENTER_VERTICAL
                leftMargin = dp(8)
            }
        }
        control_panel.addView(play_button)
        control_panel.addView(seek_bar)
        control_panel.addView(time_text)
        control_panel.visibility = View.GONE
        addView(
            control_panel,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        )
    }

    fun set_video_uri(uri: Uri) {
        stop_playback()
        pending_uri = uri
        if (surface_ready) open(uri)
    }

    fun start() {
        want_playing = true
        try {
            player?.takeIf { it.isPlaying.not() }?.start()
        } catch (e: IllegalStateException) {
            Log.d(TAG, "start before prepared: ${e.message}")
        }
        update_play_icon()
        schedule_auto_hide()
    }

    fun pause() {
        want_playing = false
        try {
            player?.takeIf { it.isPlaying }?.pause()
        } catch (e: IllegalStateException) {
            Log.d(TAG, "pause before prepared: ${e.message}")
        }
        update_play_icon()
        removeCallbacks(hide_controls_cb)
    }

    fun stop_playback() {
        want_playing = false
        player?.let {
            try {
                it.stop()
            } catch (_: IllegalStateException) {
            }
            try {
                it.release()
            } catch (_: Exception) {
            }
        }
        player = null
        removeCallbacks(tick_cb)
        removeCallbacks(hide_controls_cb)
        seek_bar.max = 1
        seek_bar.progress = 0
        time_text.text = "00:00/00:00"
        update_play_icon()
        hide_controls()
    }

    fun seek_to(ms: Int) {
        try {
            player?.seekTo(ms.coerceAtLeast(0))
            tick()
        } catch (e: Exception) {
            Log.d(TAG, "seek before prepared: ${e.message}")
        }
    }

    fun current_position(): Int = try { player?.currentPosition ?: 0 } catch (_: Exception) { 0 }

    fun duration(): Int = try { player?.duration ?: 0 } catch (_: Exception) { 0 }

    fun is_playing(): Boolean = try { player?.isPlaying == true } catch (_: Exception) { false }

    fun set_controls_enabled(enabled: Boolean) {
        controls_allowed = enabled
        if (!enabled) hide_controls()
    }

    fun show_controls() {
        if (!controls_allowed) return
        control_panel.visibility = View.VISIBLE
        schedule_auto_hide()
    }

    fun hide_controls() {
        control_panel.visibility = View.GONE
        removeCallbacks(hide_controls_cb)
    }

    override fun onDetachedFromWindow() {
        stop_playback()
        super.onDetachedFromWindow()
    }

    private fun toggle_controls() {
        if (!controls_allowed) return
        if (control_panel.visibility == View.VISIBLE) hide_controls() else show_controls()
    }

    private fun schedule_auto_hide() {
        removeCallbacks(hide_controls_cb)
        if (is_playing()) postDelayed(hide_controls_cb, HIDE_DELAY_MS)
    }

    private fun update_play_icon() {
        play_button.setImageResource(
            if (is_playing()) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )
    }

    private fun tick() {
        removeCallbacks(tick_cb)
        val mp = player ?: return
        val position = current_position()
        val total = duration()
        if (!scrubbing) {
            seek_bar.max = total.coerceAtLeast(1)
            seek_bar.progress = position.coerceIn(0, seek_bar.max)
            time_text.text = "${format_ms(position)}/${format_ms(total)}"
        }
        if (is_playing()) on_event?.invoke("video_progress", position.toDouble())
        postDelayed(tick_cb, TICK_MS)
    }

    private fun open(uri: Uri) {
        stop_playback()
        val mp = MediaPlayer()
        try {
            mp.setDataSource(context, uri)
            mp.setSurface(Surface(texture_view.surfaceTexture))
            mp.setOnPreparedListener { m ->
                player = m
                apply_fit_center()
                seek_bar.max = m.duration.coerceAtLeast(1)
                update_play_icon()
                on_event?.invoke("video_prepared", m.duration.toDouble())
                post(tick_cb)
                if (want_playing) {
                    m.start()
                    update_play_icon()
                }
                show_controls()
            }
            mp.setOnCompletionListener {
                want_playing = false
                update_play_icon()
                removeCallbacks(hide_controls_cb)
                control_panel.visibility = View.VISIBLE
                on_event?.invoke("video_end", 0.0)
            }
            mp.setOnErrorListener { _, what, extra ->
                Log.w(TAG, "MediaPlayer error what=$what extra=$extra uri=$uri")
                on_event?.invoke("video_error", 0.0)
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            Log.w(TAG, "open failed: ${e.message} uri=$uri")
            try {
                mp.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun apply_fit_center() {
        val mp = player ?: return
        val video_w = mp.videoWidth
        val video_h = mp.videoHeight
        if (video_w <= 0 || video_h <= 0 || width <= 0 || height <= 0) return
        val view_aspect = width.toFloat() / height
        val video_aspect = video_w.toFloat() / video_h
        val matrix = Matrix()
        if (view_aspect > video_aspect) {
            matrix.postScale(1f, view_aspect / video_aspect, width / 2f, height / 2f)
        } else {
            matrix.postScale(video_aspect / view_aspect, 1f, width / 2f, height / 2f)
        }
        texture_view.setTransform(matrix)
    }

    private fun format_ms(ms: Int): String {
        val total_seconds = ms / 1000
        val hours = total_seconds / 3600
        val minutes = (total_seconds % 3600) / 60
        val seconds = total_seconds % 60
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
        else "%02d:%02d".format(minutes, seconds)
    }

    private fun dp(value: Int): Int =
        (context.resources.displayMetrics.density * value + 0.5f).toInt()

    private companion object {
        const val TAG = "runtime_video_view"
        const val HIDE_DELAY_MS = 3000L
        const val TICK_MS = 500L
    }
}
