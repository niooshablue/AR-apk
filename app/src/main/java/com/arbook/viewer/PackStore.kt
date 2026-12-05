package com.arbook.viewer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder

data class PackItem(
    val id: String,
    val title: String,
    val type: String,          // "video" یا "model"
    val imagePath: String,     // مسیر تصویر مرجع روی گوشی
    val contentUrl: String,    // آدرس اینترنتی محتوا (ویدیو یا OBJ)
    val widthCm: Float         // عرض واقعی چاپ (۰ = نامشخص)
)

data class Pack(val code: String, val title: String, val items: List<PackItem>, val version: Long = 0)

/**
 * ذخیره‌سازی الگوها روی گوشی:  filesDir/packs/<CODE>/pack.json + تصاویر مرجع.
 * فقط تصاویر مرجع ذخیره می‌شوند؛ محتوا (ویدیو/مدل) هنگام شناسایی از اینترنت بازیابی می‌شود.
 */
object PackStore {

    private fun root(ctx: Context) = File(ctx.filesDir, "packs").apply { mkdirs() }

    private fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9_\\-]"), "_")

    fun list(ctx: Context): List<Pack> {
        val result = ArrayList<Pack>()
        root(ctx).listFiles()?.forEach { dir ->
            if (!dir.isDirectory || dir.name.startsWith(".")) return@forEach
            val meta = File(dir, "pack.json")
            if (!meta.exists()) return@forEach
            try {
                val j = JSONObject(meta.readText())
                val arr = j.getJSONArray("items")
                val items = ArrayList<PackItem>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val img = File(dir, o.getString("file"))
                    if (!img.exists()) continue
                    items.add(
                        PackItem(
                            o.getString("id"), o.optString("title", o.getString("id")),
                            o.getString("type"), img.absolutePath,
                            o.getString("content"), o.optDouble("widthCm", 0.0).toFloat()
                        )
                    )
                }
                result.add(Pack(j.getString("code"), j.optString("title", j.getString("code")), items, j.optLong("version", 0)))
            } catch (_: Exception) {
                // فایل خراب نادیده گرفته می‌شود
            }
        }
        return result.sortedBy { it.title }
    }

    fun delete(ctx: Context, code: String) {
        File(root(ctx), safe(code)).deleteRecursively()
    }

    /** مسدودکننده؛ باید در یک ترد پس‌زمینه صدا زده شود. */
    /** progress(انجام‌شده، کل، پیام) — کل = ۰ یعنی نامشخص */
    fun download(ctx: Context, rawCode: String, progress: (Int, Int, String) -> Unit): Pack {
        val code = rawCode.trim().uppercase()
        if (!Regex("[A-Z0-9_\\-]{2,40}").matches(code)) {
            throw IOException("کد نامعتبر است. فقط حروف انگلیسی، عدد و - مجاز است.")
        }

        progress(0, 0, "در حال دریافت لیست الگوها از سایت...")
        val body = Http.getString(AppConfig.PACK_API_URL + URLEncoder.encode(code, "UTF-8"))
        val json = try { JSONObject(body) } catch (e: Exception) { throw IOException("پاسخ سرور نامعتبر است.") }
        if (json.has("error")) throw IOException(json.optString("error"))

        val title = json.optString("title", code)
        val arr = json.optJSONArray("items") ?: throw IOException("این کد هیچ الگویی ندارد.")
        if (arr.length() == 0) throw IOException("این کد هیچ الگویی ندارد.")

        val tmp = File(root(ctx), ".tmp_" + safe(code))
        tmp.deleteRecursively()
        tmp.mkdirs()

        try {
            val out = JSONArray()
            val ids = HashSet<String>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                var id = safe(o.optString("id", "item$i"))
                if (!ids.add(id)) id = "${id}_$i"
                val type = o.optString("type", "").lowercase()
                if (type != "video" && type != "model") throw IOException("نوع الگوی «$id» نامعتبر است (video یا model).")
                val imageUrl = o.getString("image")
                val content = o.getString("content")
                if (!content.startsWith("https://", true)) throw IOException("آدرس محتوای «$id» باید https باشد.")

                progress(i, arr.length(), "دریافت تصویر الگو ${i + 1} از ${arr.length()}...")
                val file = "$id.img"
                Http.downloadTo(imageUrl, File(tmp, file), 30L * 1024 * 1024)

                out.put(
                    JSONObject()
                        .put("id", id)
                        .put("title", o.optString("title", id))
                        .put("type", type)
                        .put("file", file)
                        .put("content", content)
                        .put("widthCm", o.optDouble("widthCm", 0.0))
                )
            }
            File(tmp, "pack.json").writeText(
                JSONObject().put("code", code).put("title", title).put("version", json.optLong("version", 0)).put("items", out).toString()
            )

            val finalDir = File(root(ctx), safe(code))
            finalDir.deleteRecursively()
            if (!tmp.renameTo(finalDir)) throw IOException("ذخیرهٔ الگو روی گوشی ممکن نشد.")
        } catch (e: Exception) {
            tmp.deleteRecursively()
            throw e
        }

        return list(ctx).first { it.code == code }
    }
}
