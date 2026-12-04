package com.arbook.viewer

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.opengl.GLES20
import android.opengl.Matrix
import android.util.Log
import android.view.Surface

/** پخش یک ویدیو از assets روی یک SurfaceTexture (بافت خارجی OpenGL). */
class VideoOverlay(private val context: Context, private val assetPath: String) {

    private var texId = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var surface: Surface? = null
    private var player: MediaPlayer? = null

    @Volatile private var frameAvailable = false
    private var prepared = false
    private var wantPlay = false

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
            context.assets.openFd(assetPath).use { afd ->
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            mp.setSurface(sf)
            mp.isLooping = true
            mp.setOnPreparedListener { p ->
                synchronized(this@VideoOverlay) {
                    prepared = true
                    if (wantPlay) p.start()
                }
            }
            mp.setOnErrorListener { _, what, extra ->
                Log.e(TAG, "MediaPlayer error $what/$extra for $assetPath")
                true
            }
            mp.prepareAsync()
            player = mp
        } catch (e: Exception) {
            Log.e(TAG, "Cannot open video $assetPath: ${e.message}")
        }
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
