package com.arbook.viewer

import android.opengl.GLES20
import android.opengl.Matrix

/** رسم مدل سه‌بعدی با نورپردازی ساده، روی صفحهٔ تصویر مرجع. */
class ModelRenderer {

    private var program = 0
    private var aPos = 0
    private var aNormal = 0
    private var aColor = 0
    private var uMvp = 0
    private var uModel = 0

    private val model = FloatArray(16)
    private val mvp = FloatArray(16)

    fun init() {
        program = GlUtil.createProgram(VERTEX, FRAGMENT)
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aNormal = GLES20.glGetAttribLocation(program, "aNormal")
        aColor = GLES20.glGetAttribLocation(program, "aColor")
        uMvp = GLES20.glGetUniformLocation(program, "uMvp")
        uModel = GLES20.glGetUniformLocation(program, "uModel")
    }

    /**
     * @param vp ماتریس projection*view
     * @param imageMatrix ماتریس pose مرکز تصویر (محور Y = عمود بر صفحه)
     * @param size اندازهٔ مدل بر حسب متر
     * @param angleDeg زاویهٔ چرخش حول محور عمودی
     */
    fun draw(mesh: Mesh, vp: FloatArray, imageMatrix: FloatArray, size: Float, angleDeg: Float) {
        System.arraycopy(imageMatrix, 0, model, 0, 16)
        Matrix.translateM(model, 0, 0f, 0.003f, 0f)
        Matrix.rotateM(model, 0, angleDeg, 0f, 1f, 0f)
        Matrix.scaleM(model, 0, size, size, size)
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0)

        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(uModel, 1, false, model, 0)

        val stride = Mesh.STRIDE_FLOATS * 4
        mesh.buffer.position(0)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, stride, mesh.buffer)
        mesh.buffer.position(3)
        GLES20.glVertexAttribPointer(aNormal, 3, GLES20.GL_FLOAT, false, stride, mesh.buffer)
        mesh.buffer.position(6)
        GLES20.glVertexAttribPointer(aColor, 3, GLES20.GL_FLOAT, false, stride, mesh.buffer)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glEnableVertexAttribArray(aNormal)
        GLES20.glEnableVertexAttribArray(aColor)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.vertexCount)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aNormal)
        GLES20.glDisableVertexAttribArray(aColor)
        mesh.buffer.position(0)
    }

    private companion object {
        const val VERTEX = """
            uniform mat4 uMvp;
            uniform mat4 uModel;
            attribute vec4 aPos;
            attribute vec3 aNormal;
            attribute vec3 aColor;
            varying vec3 vNormal;
            varying vec3 vColor;
            void main() {
                gl_Position = uMvp * aPos;
                vNormal = (uModel * vec4(aNormal, 0.0)).xyz;
                vColor = aColor;
            }
        """
        const val FRAGMENT = """
            precision mediump float;
            varying vec3 vNormal;
            varying vec3 vColor;
            void main() {
                vec3 L = normalize(vec3(0.3, 1.0, 0.5));
                float d = max(dot(normalize(vNormal), L), 0.0);
                gl_FragColor = vec4(vColor * (0.35 + 0.65 * d), 1.0);
            }
        """
    }
}
