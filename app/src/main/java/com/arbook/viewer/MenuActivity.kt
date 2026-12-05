package com.arbook.viewer

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

class MenuActivity : AppCompatActivity() {

    private lateinit var container: LinearLayout
    private lateinit var banner: View
    private lateinit var bannerText: TextView
    private var patternsSubtitle: TextView? = null
    private var heroSub: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_menu)
        container = findViewById(R.id.menuContainer)
        banner = findViewById(R.id.banner)
        bannerText = findViewById(R.id.bannerText)

        // دکمهٔ اصلی
        val hero = LayoutInflater.from(this).inflate(R.layout.item_hero, container, false)
        heroSub = hero.findViewById(R.id.heroSub)
        hero.setOnClickListener { openCamera() }
        container.addView(hero)

        patternsSubtitle = addEntry(R.drawable.ic_download, "الگوهای من", "") {
            startActivity(Intent(this, PatternsActivity::class.java))
        }
        addEntry(R.drawable.ic_help, "راهنما", "آموزش کار با برنامه") { openInfo(InfoActivity.PAGE_HELP) }
        addEntry(R.drawable.ic_info, "درباره ما", "دربارهٔ برنامه و سازنده") { openInfo(InfoActivity.PAGE_ABOUT) }

        findViewById<View>(R.id.footer).setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppConfig.SITE_URL)))
        }

        // انیمیشن ورود
        findViewById<View>(R.id.logo).apply {
            scaleX = 0.6f; scaleY = 0.6f; alpha = 0f
            animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(600).start()
        }
        for (i in 0 until container.childCount) {
            container.getChildAt(i).apply {
                alpha = 0f
                translationY = 70f
                animate().alpha(1f).translationY(0f).setStartDelay(250L + i * 110L).setDuration(450).start()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val n = PackStore.list(this).size
        val nf = NumberFormat.getInstance(Locale("fa"))
        patternsSubtitle?.text = if (n == 0) "هنوز الگویی ذخیره نشده — بارگیری الگو با کد"
        else "${nf.format(n)} الگو روی گوشی ذخیره شده است"
        heroSub?.text = if (n == 0) "ابتدا یک الگو بارگیری کنید" else "دوربین را روی کتاب بگیرید"
        checkServerMessages()
    }

    /** اطلاعیه و نسخهٔ جدید را از سایت می‌خواند (حداکثر هر ۵ دقیقه؛ بی‌صدا در صورت خطا). */
    private fun checkServerMessages() {
        val now = SystemClock.elapsedRealtime()
        if (lastCheck != 0L && now - lastCheck < 5 * 60_000L) {
            lastBanner?.let { showBanner(it.first, it.second) }
            return
        }
        lastCheck = now
        Thread {
            try {
                val j = JSONObject(Http.getString(AppConfig.APP_API_URL))
                val latest = j.optLong("latest_version_code", 0)
                val name = j.optString("latest_version_name", "")
                val url = j.optString("update_url", "")
                val note = j.optString("announcement", "")
                val current = packageManager.getPackageInfo(packageName, 0).longVersionCode
                val result: Pair<String, String?>? = when {
                    latest > current && url.isNotEmpty() ->
                        Pair("🔔 نسخهٔ جدید ${name} منتشر شده است. برای دانلود لمس کنید.", url)
                    note.isNotBlank() -> Pair("📢 $note", null)
                    else -> null
                }
                lastBanner = result
                runOnUiThread { if (!isFinishing) showBanner(result?.first, result?.second) }
            } catch (_: Exception) {
                lastCheck = 0L // دفعهٔ بعد دوباره تلاش شود
            }
        }.start()
    }

    private fun showBanner(text: String?, url: String?) {
        if (text == null) { banner.visibility = View.GONE; return }
        bannerText.text = text
        banner.visibility = View.VISIBLE
        banner.setOnClickListener(
            if (url != null) View.OnClickListener { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } else null
        )
    }

    private fun addEntry(icon: Int, title: String, subtitle: String, onClick: () -> Unit): TextView {
        val v = LayoutInflater.from(this).inflate(R.layout.item_menu, container, false)
        v.findViewById<ImageView>(R.id.icon).setImageResource(icon)
        v.findViewById<TextView>(R.id.title).text = title
        val sub = v.findViewById<TextView>(R.id.subtitle)
        sub.text = subtitle
        v.setOnClickListener { onClick() }
        container.addView(v)
        return sub
    }

    private fun openInfo(page: String) {
        startActivity(Intent(this, InfoActivity::class.java).putExtra(InfoActivity.EXTRA_PAGE, page))
    }

    private fun openCamera() {
        if (PackStore.list(this).isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("الگو موجود نیست")
                .setMessage("هنوز هیچ الگویی روی گوشی شما ذخیره نشده است.\nابتدا باید الگوها با وارد کردن کد الگو بارگیری شوند.")
                .setPositiveButton("بارگیری الگو") { _, _ ->
                    startActivity(Intent(this, PatternsActivity::class.java))
                }
                .setNegativeButton("بعداً", null)
                .show()
        } else {
            startActivity(Intent(this, ArActivity::class.java))
        }
    }

    private companion object {
        var lastCheck = 0L
        var lastBanner: Pair<String, String?>? = null
    }
}
