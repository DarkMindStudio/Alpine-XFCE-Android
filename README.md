# 🐧 لینوکس در اندروید (Linux on Android)

<div dir="rtl">

**یک محیط لینوکس واقعی، بدون روت، داخل گوشی اندروید.**

این برنامه دو توزیع واقعی لینوکس را دانلود، بررسی و اجرا می‌کند:

| توزیع | محیط | حجم دانلود | مناسب برای |
|---|---|---|---|
| **Alpine XFCE** | دسکتاپ کامل XFCE با VNC | ۳۱۲٫۷ مگابایت | کار با پنجره‌ها، فایل‌ها، مرورگر و برنامه‌های گرافیکی |
| **Debian 12 (Bookworm)** | دسکتاپ سبک IceWM با VNC (نصب یک‌بارهٔ بسته‌های کوچک در اولین شروع) | ۴۲٫۹ مگابایت + بسته‌های دسکتاپ | ابزارهای متنی، `apt`، مدیریت فایل و توسعه |

هیچ RootFS‌ای داخل APK قرار ندارد؛ فایل توزیع در اولین نصب از منبع رسمی GitHub دانلود
می‌شود و **حجم و SHA-256** آن پیش از استخراج بررسی می‌گردد. استخراج مرحله‌ای و اتمیک است،
بنابراین نصب نیمه‌کاره هرگز به‌عنوان «نصب‌شده» پذیرفته نمی‌شود.

## امکانات

- رابط کاربری کاملاً فارسی و راست‌به‌چپ با Material 3 و تم تاریک
- آموزش گام‌به‌گام در اولین اجرا
- **سه حالت ماوس** دقیقاً مطابق نیاز محصول:
  1. تاچ‌پد مجازی (حرکت نسبی نشانگر)
  2. لمس مستقیم (هر لمس یک کلیک در همان نقطه)
  3. ماوس فیزیکی USB/بلوتوث
- نوار کنترل شناور و جابه‌جاشونده با دکمه‌های کلیک چپ/راست، اسکرول، صفحه‌کلید، تمام‌صفحه و توقف
- صفحه‌کلید فارسی با کلیدهای ویژه (Ctrl، Alt، Tab، Esc، جهت‌ها و F1–F12)
- **حالت سبک** برای گوشی‌های ضعیف: رزولوشن دسکتاپ حداکثر ۱۶۰۰ پیکسل در ضلع بزرگ
  و خاموش‌کردن کامپوزیتور XFCE
- تشخیص قطع اتصال VNC و امکان اتصال دوباره
- چرخش خودکار دسکتاپ: با تغییر جهت صفحه، جلسه با ابعاد جدید بازراه‌اندازی می‌شود تا تمام صفحه را پر کند
- دسکتاپ سبک IceWM روی Debian 12؛ نصب خودکار در اولین شروع
- مدیریت فضای ذخیره‌سازی، حذف امن توزیع و پاک‌سازی دانلودهای ناقص

## پیش‌نیازها

- معماری **arm64-v8a** (نسخه ۳۲ بیتی فعلاً ارائه نمی‌شود؛ مسیر ساخت آن در
  [`docs/BUILD_VARIANTS_FA.md`](docs/BUILD_VARIANTS_FA.md) توضیح داده شده است)
- اندروید ۸٫۰ (API 26) یا بالاتر
- برای Alpine XFCE: حداقل ۲ گیگابایت فضای آزاد و حدود ۱٫۵ گیگابایت RAM
- برای Debian 12: حداقل ۲ گیگابایت فضای آزاد (شامل بسته‌های دسکتاپ)
- اتصال اینترنت در اولین نصب (برای دانلود RootFS) و در اولین شروع Debian
  (برای نصب یک‌بارهٔ بسته‌های دسکتاپ)

> برنامه با `targetSdk 28` ساخته می‌شود. این تصمیم آگاهانه برای سازگاری PRoot با
> اجرای فایل‌های باینری و دسترسی قدیمی به حافظه است و در کد مستند شده است.

## نصب

1. فایل APK نسخه انتشار را از صفحه **Releases** همین مخزن دانلود کنید.
2. نصب از منابع نامشخص را برای همین فایل مجاز کنید.
3. برنامه را باز کنید، آموزش اولیه را بخوانید و در صفحه «توزیع‌ها» یکی را انتخاب کنید.
4. روی «دانلود و نصب» بزنید. پس از پایان نصب، «شروع دسکتاپ» فعال می‌شود. اولین شروع Debian بسته‌های دسکتاپ را نصب می‌کند و چند دقیقه طول می‌کشد.

### ارتقا از نسخهٔ قدیمی

نسخه‌های آزمایشی قبلی (`1.0.0`) با کلید Debug امضا شده بودند. نسخهٔ تولیدی با کلید
انتشار جدید امضا می‌شود؛ بنابراین اگر نسخهٔ قدیمی را دارید، **یک بار** آن را حذف و
نسخهٔ جدید را نصب کنید. بستهٔ برنامه (`org.nanomuse.alpine`) و مسیر داده‌ها تغییر نکرده است.

## امنیت

- VNC و ترمینال فقط به `127.0.0.1` متصل می‌شوند و از خارج گوشی قابل دسترسی نیستند.
- پورت‌ها در هر اجرا به‌صورت تصادفی انتخاب می‌شوند.
- سرور VNC بدون رمز اجرا می‌شود (`-SecurityTypes None -localhost`). این انتخاب برای
  سادگی و کارایی روی گوشی است؛ هر اپلیکیشن دیگری روی همان گوشی که به loopback دسترسی
  داشته باشد می‌تواند در صورت حدس‌زدن پورت به جلسه وصل شود. برای محیط‌های حساس،
  توزیع را بعد از استفاده متوقف کنید.
- هیچ کلید، رمز یا توکنی در مخزن یا APK قرار ندارد. امضای انتشار فقط از طریق
  متغیرهای محیطی/Secrets انجام می‌شود.

## ساخت از منبع

خلاصه:

```bash
bash scripts/fetch-proot.sh          # proot + loader + libtalloc + libandroid-shmem + ttyd
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease       # نیازمند متغیرهای امضا
```

جزئیات کامل، متغیرهای محیطی امضا و ساخت نسخهٔ Debug در
[`docs/BUILDING_FA.md`](docs/BUILDING_FA.md) آمده است.

## مستندات

- [معماری](docs/ARCHITECTURE_FA.md)
- [فهرست توزیع‌ها و قالب Catalog](docs/CATALOG_FA.md)
- [ساخت و امضا](docs/BUILDING_FA.md)
- [ساخت نسخه‌های غیر ARM64](docs/BUILD_VARIANTS_FA.md)
- [مشارکت](docs/CONTRIBUTING_FA.md)
- [انتشار و ساخت Release](docs/RELEASING_FA.md)

## مجوز

این مخزن فایل مجوز رسمی ندارد و در نتیجه هیچ مجوزی ادعا نمی‌شود. پیش از استفادهٔ
تجاری یا بازتوزیع، با نگه‌دارندهٔ پروژه هماهنگ کنید. اجزای شخص ثالث (Alpine، Debian،
proot، ttyd، noVNC و کتابخانه‌ها) مجوزهای خودشان را دارند.

---

**Dark Mind Studio**

</div>

---

# 🐧 Linux on Android

**A real Linux userspace on an unrooted Android phone.**

The app downloads, verifies and runs two real distributions:

| Distribution | Environment | Download | Best for |
|---|---|---|---|
| **Alpine XFCE** | Full XFCE desktop over VNC | 312.7 MB | Windows, files, browser, GUI apps |
| **Debian 12 (Bookworm)** | Lightweight IceWM desktop over VNC | 42.9 MB + desktop packages | `apt`, CLI tools, file management, development |

No RootFS is bundled in the APK. On first install the archive is downloaded from its
official GitHub source and its **size and SHA-256** are verified before extraction.
Extraction is staged and atomic, so an interrupted install is never reported as
installed.

## Features

- Persian-first, fully RTL Material 3 dark UI
- Guided onboarding on first launch
- Exactly three mouse modes: virtual touchpad, direct touch, physical mouse
- Movable floating control bar (left/right click, scroll, keyboard, fullscreen, stop)
- Persian keyboard with Ctrl, Alt, Tab, Esc, arrows and F1–F12
- **Light mode** for low-end phones: desktop long side capped at 1600 px and the
  XFCE compositor disabled
- VNC disconnect detection and reconnect
- Automatic rotation: the desktop is restarted with the new framebuffer size so it
  fills the screen in landscape
- Lightweight IceWM desktop on Debian 12, provisioned on first start
- Storage management, safe uninstall and partial-download cleanup

## Requirements

- `arm64-v8a` official release. Source builds can target other ABIs with
  `-PlmAbi=...`; see the variants document.
- Android 8.0 (API 26) or newer
- Alpine XFCE: ~2 GB free storage, ~1.5 GB RAM
- Debian 12: ~2 GB free storage (including desktop packages)
- Internet access for the first install

The app targets SDK 28 deliberately for PRoot compatibility (legacy exec/storage
behaviour). This is documented in the build configuration.

## Install

1. Download the APK from this repository's **Releases** page.
2. Allow installation from unknown sources for that file.
3. Open the app, read the onboarding, and choose a distribution.
4. Tap **Download and install**. When it finishes, **Start desktop** becomes
   available. The first Debian start installs its desktop packages and can take a
   few minutes.

### Upgrading from the old build

Earlier `1.0.0` test builds were debug-signed. The production release uses a new
release key, so uninstall the old build once before installing the new APK. The
application ID (`org.nanomuse.alpine`) and data paths are unchanged.

## Security

- VNC and the terminal bind to `127.0.0.1` only and are unreachable from other devices.
- Ports are randomised per session.
- The VNC server runs with `-SecurityTypes None -localhost`. This keeps setup simple
  and fast on phones; any other app on the same device that can reach loopback could
  connect if it guessed the port. Stop the distribution when it is not in use on
  shared or high-risk devices.
- No keys, passwords or tokens are committed to the repository. Release signing is
  supplied only through environment variables or CI secrets.

## Build

```bash
bash scripts/fetch-proot.sh
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease   # requires signing environment variables
```

See [`docs/BUILDING_FA.md`](docs/BUILDING_FA.md) for the full toolchain, signing
variables and debug-build instructions.

## Documentation

- [Architecture](docs/ARCHITECTURE_FA.md)
- [Catalog format](docs/CATALOG_FA.md)
- [Building and signing](docs/BUILDING_FA.md)
- [Architecture variants and the 32-bit path](docs/BUILD_VARIANTS_FA.md)
- [Contributing](docs/CONTRIBUTING_FA.md)
- [Releasing](docs/RELEASING_FA.md)

## License

This repository contains no official license file, so no license is claimed. Contact
the maintainer before commercial use or redistribution. Third-party components
(Alpine, Debian, proot, ttyd, noVNC and their libraries) keep their own licenses.

---

**Dark Mind Studio**
