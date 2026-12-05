package com.arbook.viewer

import android.content.Context
import android.os.SystemClock
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** مدل OBJ را از اینترنت (در پس‌زمینه) دریافت و پارس می‌کند؛ نتیجه در حافظهٔ موقت ذخیره می‌شود. */
class ModelLoader(private val context: Context) {

    private val executor = Executors.newFixedThreadPool(2)
    private val ready = ConcurrentHashMap<String, Mesh>()
    private val inflight: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val failedAt = ConcurrentHashMap<String, Long>()

    /** اگر آماده نباشد null برمی‌گرداند و دریافت را شروع می‌کند. */
    fun get(url: String): Mesh? {
        ready[url]?.let { return it }
        if (isFailed(url)) return null
        if (inflight.add(url)) {
            executor.execute {
                try {
                    val file = cacheFile(url)
                    if (!file.exists() || file.length() == 0L) {
                        Http.downloadTo(url, file, 60L * 1024 * 1024)
                    }
                    val mesh = file.inputStream().use { MeshFactory.parse(it, url) }
                    ready[url] = mesh
                    failedAt.remove(url)
                } catch (e: Exception) {
                    failedAt[url] = SystemClock.uptimeMillis()
                } finally {
                    inflight.remove(url)
                }
            }
        }
        return null
    }

    fun isFailed(url: String): Boolean {
        val t = failedAt[url] ?: return false
        return SystemClock.uptimeMillis() - t < 15_000
    }

    fun shutdown() = executor.shutdownNow()

    private fun cacheFile(url: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        val name = digest.joinToString("") { "%02x".format(it) }
        val dir = File(context.cacheDir, "models").apply { mkdirs() }
        return File(dir, "$name.obj")
    }
}
