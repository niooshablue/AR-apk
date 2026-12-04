package com.arbook.viewer

import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix

/** یک مستطیل هم‌اندازهٔ تصویر مرجع می‌سازد و فریم ویدیو را روی آن می‌چسباند. */
class VideoRenderer {

    private var program = 0
    private var aPos = 0
    private var aUv = 0
    private var uMvp = 0
    private var uTexMatrix = 0
    private var uTex = 0

    private val mvp = FloatArray(16)
    private val vertexBuffer = GlUtil.directFloatBuffer(20)

    fun init() {
        program = GlUtil.createProgram(VERTEX, FRAGMENT)
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aUv = GLES20.glGetAttribLocation(program, "aUv")
        uMvp = GLES20.glGetUniformLocation(program, "uMvp")
        uTexMatrix = GLES20.glGetUniformLocation(program, "uTexMatrix")
        uTex = GLES20.glGetUniformLocation(program, "sTex")
    }

    fun draw(video: VideoOverlay, vp: FloatArray, imageMatrix: FloatArray, extentX: Float, extentZ: Float) {
        // محورهای pose تصویر: X = راست، Z = پایین تصویر، Y = عمود بر صفحه
        val hx = extentX / 2f
        val hz = extentZ / 2f
        val y = 0.002f
        vertexBuffer.position(0)
        vertexBuffer.put(floatArrayOf(
            -hx, y, -hz, 0f, 1f,   // بالا-چپ
            -hx, y,  hz, 0f, 0f,   // پایین-چپ
             hx, y, -hz, 1f, 1f,   // بالا-راست
             hx, y,  hz, 1f, 0f    // پایین-راست
        ))

        Matrix.multiplyMM(mvp, 0, vp, 0, imageMatrix, 0)

        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(uTexMatrix, 1, false, video.texMatrix, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, video.textureId)
        GLES20.glUniform1i(uTex, 0)

        val stride = 5 * 4
        vertexBuffer.position(0)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, stride, vertexBuffer)
        vertexBuffer.position(3)
        GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, stride, vertexBuffer)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glEnableVertexAttribArray(aUv)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aUv)
        vertexBuffer.position(0)
    }

    private companion object {
        const val VERTEX = """
            uniform mat4 uMvp;
            uniform mat4 uTexMatrix;
            attribute vec3 aPos;
            attribute vec2 aUv;
            varying vec2 vUv;
            void main() {
                gl_Position = uMvp * vec4(aPos, 1.0);
                vUv = (uTexMatrix * vec4(aUv, 0.0, 1.0)).xy;
            }
        """
        const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES sTex;
            varying vec2 vUv;
            void main() {
                gl_FragColor = texture2D(sTex, vUv);
            }
        """
    }
}
