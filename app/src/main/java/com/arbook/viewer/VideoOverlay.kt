package com.arbook.viewer

import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.opengl.Matrix
import android.util.Log
import android.view.Surface

/** پخش ویدیو از اینترنت (stream) روی یک SurfaceTexture. */
class VideoOverlay(private val url: String) {

    private var texId = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var surface: Surface? = null
    private var player: MediaPlayer? = null

    @Volatile private var frameAvailable = false
    private var prepared = false
    private var wantPlay = false
    private var muted = false

    @Volatile var error = false
        private set

    var hasFrame = false
        private set

    val texMatrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    val textureId get() = texId

    /** باید روی ترد OpenGL صدا زده شود. */
    fun init() {
        texId = GlUtil.createExternalTexture()
        val st = SurfaceTexture(texId)
        st.setOnFrameAvailableListener { frameAvailable = true }
        surfaceTexture = st
        val sf = Surface(st)
        surface = sf
        try {
            val mp = MediaPlayer()
            mp.setDataSource(url)
            mp.setSurface(sf)
            mp.isLooping = true
            mp.setOnPreparedListener { p ->
                synchronized(this@VideoOverlay) {
                    prepared = true
                    applyVolume(p)
                    if (wantPlay) p.start()
                }
            }
            mp.setOnErrorListener { _, what, extra ->
                Log.e(TAG, "MediaPlayer error $what/$extra for $url")
                error = true
                true
            }
            mp.prepareAsync()
            player = mp
        } catch (e: Exception) {
            Log.e(TAG, "Cannot open video $url: ${e.message}")
            error = true
        }
    }

    private fun applyVolume(p: MediaPlayer) {
        val v = if (muted) 0f else 1f
        try { p.setVolume(v, v) } catch (_: Exception) {}
    }

    @Synchronized
    fun setMuted(m: Boolean) {
        muted = m
        player?.let { applyVolume(it) }
    }

    @Synchronized
    fun setPlaying(play: Boolean) {
        wantPlay = play
        val mp = player ?: return
        if (!prepared) return
        try {
            if (play && !mp.isPlaying) mp.start()
            else if (!play && mp.isPlaying) mp.pause()
        } catch (e: IllegalStateException) {
            Log.w(TAG, "player state: ${e.message}")
        }
    }

    /** باید روی ترد OpenGL و قبل از رسم صدا زده شود. */
    fun updateTexture() {
        val st = surfaceTexture ?: return
        if (frameAvailable) {
            frameAvailable = false
            try {
                st.updateTexImage()
                st.getTransformMatrix(texMatrix)
                hasFrame = true
            } catch (e: Exception) {
                Log.w(TAG, "updateTexImage: ${e.message}")
            }
        }
    }

    fun release() {
        try { player?.release() } catch (_: Exception) {}
        try { surface?.release() } catch (_: Exception) {}
        try { surfaceTexture?.release() } catch (_: Exception) {}
        player = null
    }

    private companion object {
        const val TAG = "VideoOverlay"
    }
}
