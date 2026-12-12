package org.nanomuse.alpine.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import org.nanomuse.alpine.R

class HelpActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_help)
        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }

        val list = findViewById<RecyclerView>(R.id.list)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = TopicAdapter(topics())
    }

    private data class Topic(val title: String, val body: String)

    private fun topics(): List<Topic> = listOf(
        Topic(
            "دانلود و نصب Alpine XFCE",
            "وارد صفحه «توزیع‌ها» شوید و Alpine XFCE را باز کنید. دکمه «دانلود و نصب» ابتدا فایل RootFS را " +
                "دانلود می‌کند (حجم دقیق در همان صفحه نمایش داده می‌شود)، سپس SHA256 آن را با مقدار رسمی مقایسه " +
                "می‌کند و در پایان فایل‌ها را استخراج می‌کند. اگر فضای کافی نباشد، قبل از شروع هشدار داده می‌شود."
        ),
        Topic(
            "شروع دسکتاپ",
            "پس از نصب، دکمه «شروع دسکتاپ» فعال می‌شود. برنامه ابتدا PRoot و سپس Xvnc و XFCE را اجرا می‌کند. " +
                "وضعیت «در حال راه‌اندازی» تا زمانی که سرور نمایش پاسخ ندهد ادامه دارد و دسکتاپ فقط پس از " +
                "بررسی واقعی، «در حال اجرا» علامت می‌خورد."
        ),
        Topic(
            "Debian 12 و دسکتاپ سبک LXDE",
            "Debian 12 دسکتاپ سبک LXDE دارد. در اولین شروع، بسته‌های دسکتاپ به‌صورت یک‌باره از مخزن رسمی " +
                "Debian نصب می‌شوند و بسته به سرعت اینترنت چند دقیقه طول می‌کشد؛ برنامه را در این مدت نبندید. " +
                "شروع‌های بعدی سریع‌اند. ترمینال هم داخل دسکتاپ در دسترس است."
        ),
        Topic(
            "حالت سبک",
            "اگر گوشی شما قدیمی یا کم‌حافظه است، در تنظیمات «حالت سبک» را روشن بگذارید. این حالت رزولوشن " +
                "دسکتاپ را به اندازه‌ای کم می‌کند که روی صفحه گوشی تفاوت محسوسی نداشته باشد و کامپوزیتور " +
                "XFCE را خاموش می‌کند. تغییر بعد از توقف و شروع دوباره اعمال می‌شود."
        ),
        Topic(
            "توقف امن",
            "از نوار کنترل شناور یا صفحه خانه، «توقف دسکتاپ» را انتخاب کنید. برنامه ابتدا پردازش‌های فرزند PRoot " +
                "را خاتمه می‌دهد و سپس وضعیت را ذخیره می‌کند. بستن برنامه یا خاموش کردن صفحه، لینوکس را متوقف نمی‌کند."
        ),
        Topic(
            "نوار کنترل شناور",
            "نوار کنترل را با دستگیره بالای آن جابه‌جا کنید. با دکمه جمع‌کردن، به یک دکمه کوچک تبدیل می‌شود. " +
                "همه دکمه‌ها واقعی هستند: کلیک چپ، کلیک راست، اسکرول، تغییر حالت ماوس، صفحه‌کلید، تمام‌صفحه و توقف."
        ),
        Topic(
            "تاچ‌پد مجازی",
            "انگشت را روی ناحیه دسکتاپ بکشید تا نشانگر حرکت کند. یک ضربه کوتاه کلیک چپ است. " +
                "برای اسکرول، دو انگشت را به‌صورت عمودی حرکت دهید. حساسیت در تنظیمات قابل تغییر است."
        ),
        Topic(
            "لمس مستقیم",
            "هر لمس روی دسکتاپ به همان مختصات ارسال می‌شود. اگر تصویر دسکتاپ با نسبت صفحه هم‌اندازه نباشد، " +
                "برنامه مختصات را با ناحیه واقعی تصویر هم‌تراز می‌کند تا کلیک در نقطه درست انجام شود."
        ),
        Topic(
            "ماوس فیزیکی",
            "ماوس USB (با مبدل OTG) یا ماوس بلوتوث را وصل کنید و حالت «ماوس فیزیکی» را انتخاب کنید. " +
                "حرکت، کلیک چپ و راست و چرخ اسکرول مستقیماً به دسکتاپ منتقل می‌شوند."
        ),
        Topic(
            "صفحه‌کلید",
            "صفحه‌کلید را از نوار کنترل باز کنید. در کادر ورودی تایپ کنید تا متن به دسکتاپ ارسال شود. " +
                "کلیدهای Ctrl، Alt و Shift حالت نگه‌داشته دارند و با بستن صفحه‌کلید به‌صورت خودکار آزاد می‌شوند " +
                "تا کلید modifier گیر نکند."
        ),
        Topic(
            "کلیدهای ویژه",
            "Tab، Esc، Enter، Backspace، Delete، کلیدهای جهت‌دار و کلیدهای F1 تا F12 در ردیف کلیدهای ویژه قرار دارند. " +
                "ترکیب Ctrl با حروف نیز پشتیبانی می‌شود."
        ),
        Topic(
            "تمام‌صفحه و چرخش",
            "دکمه تمام‌صفحه نوارهای سیستم را پنهان می‌کند. با چرخش گوشی، تصویر دسکتاپ مقیاس می‌شود؛ " +
                "اندازه واقعی دسکتاپ در شروع جلسه تعیین می‌شود."
        ),
        Topic(
            "وضعیت اتصال",
            "چراغ سبز یعنی اتصال زنده است. اگر اتصال قطع شود، تلاش دوباره به‌صورت خودکار انجام می‌شود. " +
                "اگر دسکتاپ اصلاً بالا نیاید، پیام خطای فارسی و جزئیات فنی در بخش «درباره و عیب‌یابی» دیده می‌شود."
        ),
        Topic(
            "خطاهای رایج",
            "۱) فضای کافی نیست: فایل‌های موقت را از صفحه ذخیره‌سازی پاک کنید. " +
                "۲) دانلود ناموفق: اتصال اینترنت را بررسی کنید؛ دانلود از همان نقطه ادامه می‌یابد. " +
                "۳) خطای SHA256: فایل خراب است و به‌صورت خودکار حذف می‌شود. " +
                "۴) دسکتاپ بالا نمی‌آید: گزارش تشخیصی را از صفحه درباره کپی و بررسی کنید."
        )
    )

    private class TopicAdapter(private val topics: List<Topic>) : RecyclerView.Adapter<TopicAdapter.Holder>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_help, parent, false)
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.title.text = topics[position].title
            holder.body.text = topics[position].body
        }

        override fun getItemCount(): Int = topics.size

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val title: TextView = view.findViewById(R.id.tvTitle)
            val body: TextView = view.findViewById(R.id.tvBody)
        }
    }
}
