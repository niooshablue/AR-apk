package com.arbook.viewer

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class InfoActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_info)
        findViewById<ImageButton>(R.id.backBtn).setOnClickListener { finish() }

        val page = intent.getStringExtra(EXTRA_PAGE) ?: PAGE_HELP
        val title = findViewById<TextView>(R.id.pageTitle)
        val content = findViewById<TextView>(R.id.content)
        val siteBtn = findViewById<Button>(R.id.siteBtn)

        if (page == PAGE_ABOUT) {
            title.text = "درباره ما"
            content.text = ABOUT
            siteBtn.visibility = View.VISIBLE
            siteBtn.setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppConfig.SITE_URL)))
            }
        } else {
            title.text = "راهنما"
            content.text = HELP
        }
    }

    companion object {
        const val EXTRA_PAGE = "page"
        const val PAGE_HELP = "help"
        const val PAGE_ABOUT = "about"

        private val HELP = """
۱) بارگیری الگو
از منوی اصلی «الگوهای من» را باز کنید، کد الگو را وارد کنید (مثلاً کد کتاب ریاضی کلاس سوم، فصل یک) و «بارگیری الگو» را بزنید. می‌توانید چند کد را یکی‌یکی وارد کنید؛ همه روی گوشی می‌مانند.

۲) اسکن کتاب
«شروع اسکن کتاب» را بزنید و مجوز دوربین را بدهید. دوربین را از فاصلهٔ ۲۰ تا ۵۰ سانتی‌متر روی صفحه یا جلد کتاب بگیرید و چند ثانیه ثابت نگه دارید. گوشی را می‌توانید عمودی یا افقی بگیرید.

۳) هنگام نمایش
• ویدیو: با لمس صفحه متوقف یا دوباره پخش می‌شود. دکمهٔ بلندگو بالای صفحه صدا را قطع/وصل می‌کند.
• مدل سه‌بعدی: با کشیدن انگشت می‌چرخد و با دو انگشت بزرگ/کوچک می‌شود.
• دکمهٔ دوربینِ گرد، تصویر صحنه را در گالری (پوشهٔ Pictures/ARBook) ذخیره می‌کند.

۴) مدیریت الگوها
در «الگوهای من»: روی هر الگو بزنید تا محتوایش را ببینید؛ با آیکون فلش چرخان آن را بروزرسانی و با سطل زباله حذف کنید.

نکته‌ها
• برای دیدن نتیجه به اینترنت نیاز است.
• نور کافی داشته باشید و از انعکاس نور روی صفحه جلوگیری کنید.
• اگر چیزی شناسایی نشد، کمی دورتر یا نزدیک‌تر شوید و گوشی را آهسته حرکت دهید.
• گوشی باید از ARCore پشتیبانی کند و اندروید ۱۲ یا بالاتر داشته باشد.
""".trimIndent()

        private val ABOUT = """
AR Book — کتاب واقعیت افزوده
نسخه ${AppConfig.APP_VERSION}

با این برنامه صفحات و جلد کتاب‌ها زنده می‌شوند: ویدیوهای آموزشی و مدل‌های سه‌بعدی روی خود کتاب نمایش داده می‌شوند.

طراحی و برنامه‌نویسی:
علیرضا روحانی

وب‌سایت سازنده:
AlirezaRouhani.ir
""".trimIndent()
    }
}
