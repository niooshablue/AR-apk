package com.arbook.viewer

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object Http {

    private fun open(url: String): HttpURLConnection {
        if (!url.startsWith("https://", ignoreCase = true)) {
            throw IOException("آدرس باید با https شروع شود: $url")
        }
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "ARBook/${AppConfig.APP_VERSION} (Android)")
        return c
    }

    private fun errorFor(code: Int, body: String?): String {
        if (!body.isNullOrBlank()) {
            try {
                val msg = org.json.JSONObject(body).optString("error", "")
                if (msg.isNotEmpty()) return msg
            } catch (_: Exception) {
            }
        }
        return when (code) {
            404 -> "کد الگو پیدا نشد."
            403 -> "دسترسی به این الگو مجاز نیست."
            in 500..599 -> "خطای سرور ($code). بعداً دوباره امتحان کنید."
            else -> "خطا در ارتباط با سرور ($code)."
        }
    }

    fun getString(url: String): String {
        val c = open(url)
        try {
            val code = c.responseCode
            if (code != 200) {
                val body = try { c.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } } catch (_: Exception) { null }
                throw IOException(errorFor(code, body))
            }
            return c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    fun downloadTo(url: String, dest: File, maxBytes: Long = 100L * 1024 * 1024) {
        val c = open(url)
        val tmp = File(dest.parentFile, dest.name + ".part")
        try {
            val code = c.responseCode
            if (code != 200) throw IOException(errorFor(code, null))
            c.inputStream.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) throw IOException("حجم فایل بیش از حد مجاز است.")
                        out.write(buf, 0, n)
                    }
                }
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) throw IOException("ذخیرهٔ فایل ممکن نشد.")
        } catch (e: Exception) {
            tmp.delete()
            throw e
        } finally {
            c.disconnect()
        }
    }
}
