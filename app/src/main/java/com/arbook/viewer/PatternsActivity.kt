package com.arbook.viewer

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.text.NumberFormat
import java.util.Locale

class PatternsActivity : AppCompatActivity() {

    private lateinit var codeInput: EditText
    private lateinit var downloadBtn: Button
    private lateinit var statusText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var packList: LinearLayout
    private lateinit var emptyText: TextView
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_patterns)
        codeInput = findViewById(R.id.codeInput)
        downloadBtn = findViewById(R.id.downloadBtn)
        statusText = findViewById(R.id.statusText)
        progress = findViewById(R.id.progress)
        packList = findViewById(R.id.packList)
        emptyText = findViewById(R.id.emptyText)

        findViewById<ImageButton>(R.id.backBtn).setOnClickListener { finish() }
        downloadBtn.setOnClickListener { startDownload(codeInput.text.toString()) }
        codeInput.setOnEditorActionListener { _, _, _ -> startDownload(codeInput.text.toString()); true }
        refreshList()
    }

    private fun showStatus(msg: String, error: Boolean = false) {
        statusText.visibility = View.VISIBLE
        statusText.setTextColor(if (error) 0xFFFF8A80.toInt() else 0xFFFFC857.toInt())
        statusText.text = msg
    }

    private fun startDownload(rawCode: String) {
        if (busy) return
        val code = rawCode.trim()
        if (code.isEmpty()) {
            showStatus("لطفاً کد الگو را وارد کنید.", true)
            return
        }
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(codeInput.windowToken, 0)

        busy = true
        downloadBtn.isEnabled = false
        progress.visibility = View.VISIBLE
        progress.isIndeterminate = true
        showStatus("در حال اتصال به سایت...")

        Thread {
            try {
                val pack = PackStore.download(applicationContext, code) { done, total, msg ->
                    runOnUiThread {
                        if (isFinishing) return@runOnUiThread
                        if (total > 0) {
                            progress.isIndeterminate = false
                            progress.max = total
                            progress.progress = done
                        }
                        showStatus(msg)
                    }
                }
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    finishBusy()
                    codeInput.setText("")
                    showStatus("✔ «${pack.title}» با ${pack.items.size} مورد ذخیره شد.")
                    refreshList()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    finishBusy()
                    showStatus(
                        if (e is java.net.UnknownHostException || e is java.net.SocketTimeoutException || e is java.net.ConnectException)
                            "اتصال به اینترنت یا سایت برقرار نشد."
                        else "خطا: ${e.message ?: ""}", true
                    )
                }
            }
        }.start()
    }

    private fun finishBusy() {
        busy = false
        downloadBtn.isEnabled = true
        progress.visibility = View.GONE
    }

    private fun refreshList() {
        packList.removeAllViews()
        val packs = PackStore.list(this)
        emptyText.visibility = if (packs.isEmpty()) View.VISIBLE else View.GONE
        val nf = NumberFormat.getInstance(Locale("fa"))
        for (pack in packs) {
            val row = LayoutInflater.from(this).inflate(R.layout.item_pack, packList, false)
            row.findViewById<TextView>(R.id.packTitle).text = pack.title
            row.findViewById<TextView>(R.id.packSub).text =
                "کد: ${pack.code}   •   ${nf.format(pack.items.size)} مورد"

            // لمس ردیف: نمایش محتوای الگو
            row.setOnClickListener {
                val lines = pack.items.joinToString("\n") { (if (it.type == "video") "🎬  " else "🧊  ") + it.title }
                AlertDialog.Builder(this)
                    .setTitle(pack.title)
                    .setMessage(lines)
                    .setPositiveButton("باشه", null)
                    .show()
            }
            row.findViewById<ImageButton>(R.id.refreshBtn).setOnClickListener {
                showStatus("در حال بروزرسانی «${pack.title}»...")
                startDownload(pack.code)
            }
            row.findViewById<ImageButton>(R.id.deleteBtn).setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle("حذف الگو")
                    .setMessage("«${pack.title}» از گوشی حذف شود؟")
                    .setPositiveButton("حذف") { _, _ ->
                        PackStore.delete(this, pack.code)
                        refreshList()
                    }
                    .setNegativeButton("انصراف", null)
                    .show()
            }
            packList.addView(row)
        }
    }
}
