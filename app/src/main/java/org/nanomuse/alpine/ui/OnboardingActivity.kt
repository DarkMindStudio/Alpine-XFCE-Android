package org.nanomuse.alpine.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.button.MaterialButton
import org.nanomuse.alpine.R
import org.nanomuse.alpine.distro.DistroManager
import kotlin.math.abs

class OnboardingActivity : BaseActivity() {

    private lateinit var pager: ViewPager2
    private lateinit var dots: LinearLayout
    private lateinit var btnNext: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_onboarding)

        pager = findViewById(R.id.pager)
        dots = findViewById(R.id.dots)
        btnNext = findViewById(R.id.btnNext)

        pager.adapter = PageAdapter(pages())
        buildDots()
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                updateDots(position)
                btnNext.text = if (position == (pager.adapter?.itemCount ?: 1) - 1) {
                    getString(R.string.onboarding_start)
                } else {
                    getString(R.string.onboarding_next)
                }
            }
        })

        btnNext.setOnClickListener {
            val count = pager.adapter?.itemCount ?: 0
            if (pager.currentItem < count - 1) {
                pager.currentItem = pager.currentItem + 1
            } else {
                finishOnboarding()
            }
        }
        findViewById<MaterialButton>(R.id.btnSkip).setOnClickListener { finishOnboarding() }
    }

    private fun finishOnboarding() {
        DistroManager.get(this).settings.onboardingFinished = true
        finish()
    }

    private fun buildDots() {
        dots.removeAllViews()
        val size = (8 * resources.displayMetrics.density).toInt()
        val gap = (6 * resources.displayMetrics.density).toInt()
        repeat(pager.adapter?.itemCount ?: 0) {
            val dot = View(this)
            val params = LinearLayout.LayoutParams(size, size)
            params.marginStart = gap
            params.marginEnd = gap
            dot.layoutParams = params
            dot.setBackgroundResource(R.drawable.bg_badge)
            dots.addView(dot)
        }
        updateDots(0)
    }

    private fun updateDots(position: Int) {
        for (index in 0 until dots.childCount) {
            val dot = dots.getChildAt(index)
            val alpha = if (index == position) 1f else 0.35f
            dot.alpha = alpha
            dot.scaleX = if (index == position) 1.35f else 1f
            dot.scaleY = if (index == position) 1.35f else 1f
        }
    }

    private data class Page(val title: String, val body: String)

    private fun pages(): List<Page> = listOf(
        Page(
            "به لینوکس در اندروید خوش آمدید",
            "این برنامه یک محیط دسکتاپ لینوکس واقعی را داخل گوشی اندروید اجرا می‌کند؛ بدون روت و بدون شبیه‌سازی. " +
                "در این نسخه Alpine XFCE (دسکتاپ کامل) و Debian 12 (دسکتاپ سبک LXDE) پشتیبانی می‌شوند."
        ),
        Page(
            "Debian و دسکتاپ سبک",
            "Debian 12 با دسکتاپ سبک LXDE ارائه می‌شود. در اولین شروع، بسته‌های دسکتاپ به‌صورت یک‌باره از " +
                "مخزن رسمی Debian نصب می‌شوند و ممکن است چند دقیقه طول بکشد. شروع‌های بعدی سریع هستند. " +
                "دسکتاپ فقط روی loopback گوشی منتشر می‌شود."
        ),
        Page(
            "دانلود و نصب",
            "در صفحه خانه روی «دانلود و نصب» بزنید. فایل RootFS از منبع رسمی GitHub دانلود می‌شود، " +
                "حجم و SHA256 آن بررسی می‌شود و سپس به‌صورت امن استخراج می‌گردد. " +
                "اگر دانلود قطع شود، ادامه آن از همان نقطه انجام می‌شود."
        ),
        Page(
            "شروع و توقف دسکتاپ",
            "پس از نصب، «شروع دسکتاپ» را بزنید. آماده شدن محیط ممکن است تا یک دقیقه طول بکشد. " +
                "برای خروج امن، از نوار کنترل شناور گزینه توقف را انتخاب کنید. " +
                "بستن برنامه به‌معنای توقف لینوکس نیست."
        ),
        Page(
            "نوار کنترل شناور",
            "نوار کنترل روی دسکتاپ قابل جابه‌جایی و جمع‌شدن است. از آن برای کلیک چپ و راست، اسکرول، " +
                "تغییر حالت ماوس، باز کردن صفحه‌کلید، تمام‌صفحه و توقف جلسه استفاده کنید."
        ),
        Page(
            "تاچ‌پد مجازی",
            "در این حالت، کشیدن انگشت روی صفحه نشانگر را به‌صورت نسبی حرکت می‌دهد؛ یک ضربه کلیک چپ است و " +
                "حرکت دو انگشتی به‌صورت عمودی اسکرول می‌کند. حساسیت را در تنظیمات تغییر دهید."
        ),
        Page(
            "لمس مستقیم",
            "در این حالت هر لمس دقیقاً روی همان نقطه از دسکتاپ کلیک می‌کند. " +
                "مختصات با اندازه و نسبت تصویر دسکتاپ هم‌تراز می‌شود و در حالت عمودی و افقی کار می‌کند."
        ),
        Page(
            "ماوس فیزیکی",
            "اگر ماوس USB یا بلوتوث وصل کنید، در حالت «ماوس فیزیکی» حرکت نشانگر، کلیک چپ و راست و اسکرول " +
                "به‌صورت مستقیم به دسکتاپ منتقل می‌شود."
        ),
        Page(
            "صفحه‌کلید و کلیدهای ویژه",
            "صفحه‌کلید از نوار کنترل باز می‌شود. متن فارسی و انگلیسی پشتیبانی می‌شود و کلیدهای Ctrl، Alt، " +
                "Shift، Tab، Esc، Enter، Backspace و کلیدهای جهت‌دار در دسترس‌اند."
        ),
        Page(
            "تمام‌صفحه و وضعیت اتصال",
            "با دکمه تمام‌صفحه، نوارهای سیستم پنهان می‌شوند. چراغ وضعیت در نوار کنترل، اتصال زنده دسکتاپ را " +
                "نشان می‌دهد. اگر اتصال قطع شد، برنامه به‌صورت خودکار تلاش دوباره می‌کند."
        )
    )

    private class PageAdapter(private val pages: List<Page>) : RecyclerView.Adapter<PageAdapter.Holder>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_onboarding, parent, false)
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val page = pages[position]
            holder.step.text = UiKit.faNumbers("${position + 1} از ${pages.size}")
            holder.title.text = page.title
            holder.body.text = page.body
        }

        override fun getItemCount(): Int = pages.size

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val step: TextView = view.findViewById(R.id.tvStep)
            val title: TextView = view.findViewById(R.id.tvTitle)
            val body: TextView = view.findViewById(R.id.tvBody)
        }
    }

    companion object {
        fun open(context: Context, replay: Boolean = false) {
            val intent = Intent(context, OnboardingActivity::class.java)
            intent.putExtra("replay", replay)
            if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
}
