package com.arbook.viewer

import android.content.Context
import android.util.Log
import java.io.InputStream
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.sqrt

/**
 * مش سه‌بعدی. هر رأس: position(3) + normal(3) + color(3) = 9 عدد اعشاری.
 * مدل نرمال‌سازی شده است: مرکز در x/z، کف روی y=0 و بزرگ‌ترین بُعد = 1.
 */
class Mesh(vertices: FloatArray) {
    val vertexCount = vertices.size / STRIDE_FLOATS
    val buffer: FloatBuffer = GlUtil.directFloatBuffer(vertices)

    companion object {
        const val STRIDE_FLOATS = 9
    }
}

private class FloatList {
    var data = FloatArray(1024)
    var size = 0
    fun add(v: Float) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = v
    }
    fun toArray(): FloatArray = data.copyOf(size)
}

object MeshFactory {

    private const val TAG = "MeshFactory"

    private val palette = arrayOf(
        floatArrayOf(0.95f, 0.35f, 0.30f),
        floatArrayOf(0.25f, 0.65f, 0.95f),
        floatArrayOf(0.35f, 0.80f, 0.45f),
        floatArrayOf(0.98f, 0.75f, 0.20f),
        floatArrayOf(0.70f, 0.45f, 0.90f)
    )

    /** مدل را از assets/models/<name>.obj می‌خواند؛ اگر نبود، یک مکعب رنگی می‌سازد. */
    fun load(context: Context, name: String): Mesh {
        val color = palette[Math.floorMod(name.hashCode(), palette.size)]
        return try {
            context.assets.open("models/$name.obj").use { parseObj(it, color) }
        } catch (e: Exception) {
            Log.w(TAG, "OBJ '$name' not loaded (${e.message}); using procedural cube")
            procedural()
        }
    }

    private fun parseObj(input: InputStream, color: FloatArray): Mesh {
        val pos = ArrayList<FloatArray>()
        val nor = ArrayList<FloatArray>()
        val out = FloatList()
        val ws = Regex("\\s+")

        fun resolve(i: Int, size: Int) = if (i < 0) size + i else i - 1

        input.bufferedReader().useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line[0] == '#') continue
                val p = line.split(ws)
                when (p[0]) {
                    "v" -> pos.add(floatArrayOf(p[1].toFloat(), p[2].toFloat(), p[3].toFloat()))
                    "vn" -> nor.add(floatArrayOf(p[1].toFloat(), p[2].toFloat(), p[3].toFloat()))
                    "f" -> {
                        val vi = IntArray(p.size - 1)
                        val ni = IntArray(p.size - 1)
                        for (k in 1 until p.size) {
                            val seg = p[k].split('/')
                            vi[k - 1] = resolve(seg[0].toInt(), pos.size)
                            ni[k - 1] = if (seg.size >= 3 && seg[2].isNotEmpty())
                                resolve(seg[2].toInt(), nor.size) else -1
                        }
                        for (k in 1 until vi.size - 1) {
                            val idx = intArrayOf(0, k, k + 1)
                            val a = pos[vi[idx[0]]]
                            val b = pos[vi[idx[1]]]
                            val c = pos[vi[idx[2]]]
                            val flat = faceNormal(a, b, c)
                            for (j in idx) {
                                val v = pos[vi[j]]
                                val n = if (ni[j] >= 0 && ni[j] < nor.size) nor[ni[j]] else flat
                                out.add(v[0]); out.add(v[1]); out.add(v[2])
                                out.add(n[0]); out.add(n[1]); out.add(n[2])
                                out.add(color[0]); out.add(color[1]); out.add(color[2])
                            }
                        }
                    }
                }
            }
        }
        require(out.size > 0) { "OBJ has no faces" }
        val arr = out.toArray()
        normalize(arr)
        return Mesh(arr)
    }

    private fun faceNormal(a: FloatArray, b: FloatArray, c: FloatArray): FloatArray {
        val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]
        val vx = c[0] - a[0]; val vy = c[1] - a[1]; val vz = c[2] - a[2]
        val nx = uy * vz - uz * vy
        val ny = uz * vx - ux * vz
        val nz = ux * vy - uy * vx
        val len = sqrt(nx * nx + ny * ny + nz * nz).let { if (it == 0f) 1f else it }
        return floatArrayOf(nx / len, ny / len, nz / len)
    }

    /** مرکز x/z، کف روی y=0، بزرگ‌ترین بُعد = 1 */
    private fun normalize(v: FloatArray) {
        val s = Mesh.STRIDE_FLOATS
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        var i = 0
        while (i < v.size) {
            minX = minOf(minX, v[i]); maxX = maxOf(maxX, v[i])
            minY = minOf(minY, v[i + 1]); maxY = maxOf(maxY, v[i + 1])
            minZ = minOf(minZ, v[i + 2]); maxZ = maxOf(maxZ, v[i + 2])
            i += s
        }
        val size = max(maxX - minX, max(maxY - minY, maxZ - minZ)).let { if (it == 0f) 1f else it }
        val cx = (minX + maxX) / 2f
        val cz = (minZ + maxZ) / 2f
        i = 0
        while (i < v.size) {
            v[i] = (v[i] - cx) / size
            v[i + 1] = (v[i + 1] - minY) / size
            v[i + 2] = (v[i + 2] - cz) / size
            i += s
        }
    }

    /** مکعب رنگی پیش‌فرض (وقتی فایل OBJ پیدا نشود) */
    private fun procedural(): Mesh {
        val out = FloatList()
        fun quad(p: Array<FloatArray>, n: FloatArray, c: FloatArray) {
            for (i in intArrayOf(0, 1, 2, 0, 2, 3)) {
                out.add(p[i][0]); out.add(p[i][1]); out.add(p[i][2])
                out.add(n[0]); out.add(n[1]); out.add(n[2])
                out.add(c[0]); out.add(c[1]); out.add(c[2])
            }
        }
        val h = 0.5f
        fun v(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)
        quad(arrayOf(v(-h, 1f, -h), v(-h, 1f, h), v(h, 1f, h), v(h, 1f, -h)), v(0f, 1f, 0f), palette[0])
        quad(arrayOf(v(-h, 0f, -h), v(h, 0f, -h), v(h, 0f, h), v(-h, 0f, h)), v(0f, -1f, 0f), palette[1])
        quad(arrayOf(v(h, 0f, -h), v(h, 1f, -h), v(h, 1f, h), v(h, 0f, h)), v(1f, 0f, 0f), palette[2])
        quad(arrayOf(v(-h, 0f, -h), v(-h, 0f, h), v(-h, 1f, h), v(-h, 1f, -h)), v(-1f, 0f, 0f), palette[3])
        quad(arrayOf(v(-h, 0f, h), v(h, 0f, h), v(h, 1f, h), v(-h, 1f, h)), v(0f, 0f, 1f), palette[4])
        quad(arrayOf(v(-h, 0f, -h), v(-h, 1f, -h), v(h, 1f, -h), v(h, 0f, -h)), v(0f, 0f, -1f), palette[1])
        return Mesh(out.toArray())
    }
}
