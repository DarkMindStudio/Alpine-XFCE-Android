# Alpine XFCE — APK wrapper (Android)

اپِ اندرویدی که روت‌فایل Alpine + XFCE را داخل خودش دارد، با **proot** اجرا می‌کند و
دسکتاپ را با **noVNC** داخل یک `WebView` تمام‌صفحه نشان می‌دهد. بدون Termux،
بدون root، بدون X server نیتیو.

```
┌──────────────────────────── APK ────────────────────────────┐
│ MainActivity  ──WebView──▶ http://127.0.0.1:6080/vnc.html    │
│                                  ▲                          │
│ DesktopService (foreground)      │ websockify              │
│   ├─ assets/rootfs.tar.gz ──▶ files/rootfs  (استخراج tar)   │
│   ├─ jniLibs/libproot.so ───▶ proot -0 -r files/rootfs      │
│   └─ داخل proot: usr/local/bin/start-desktop                │
│        ├─ Xvnc :1  (سرور X + VNC روی 127.0.0.1:5901)        │
│        └─ xfwm4 / xfce4-panel / xfdesktop / xfsettingsd     │
└─────────────────────────────────────────────────────────────┘
```

## چرا این معماری

* **بدون X server نیتیو**: به‌جای پورت کردن Xorg و درایور GPU، Xvnc *داخل* همان
  روت‌فایل اجرا می‌شود و تصویر از طریق WebSocket به `WebView` می‌رسد. تنها کد نیتیو
  مورد نیاز، باینری proot است که از مخزن Termux گرفته می‌شود.
* **noVNC** رابط لمسی آماده دارد: pinch-zoom، اسکرول دو انگشتی، پنل کیبورد با
  `Ctrl/Esc/Tab`، و راست‌کلیک با long-press.
* `targetSdk = 28` عمداً انتخاب شده: از اندروید ۱۰ به بعد اجرای فایل‌های داخل
  پوشهٔ اپ (`execve`) برای اپ‌های targetSdk ≥ ۲۹ ممنوع است. Termux هم به همین
  دلیل روی ۲۸ مانده.
* خود روت‌فایل «از پیش ساخته‌شده» است (`alpine-xfce-arm64-rootfs.tar.gz`)؛ اپ
  فقط آن را با یک استخراج‌کنندهٔ tar.gz در Kotlin باز می‌کند (اندروید `tar` ندارد).

## چه چیزی در Build لازم است

| مورد | از کجا |
|---|---|
| `proot`, `libtalloc`, `libandroid-shmem` | `scripts/fetch-proot.sh` خودکار از `packages.termux.dev` می‌گیرد |
| `rootfs.tar.gz` (~۳۰۰MB) | `ROOTFS_URL` یا `ROOTFS_FILE` |
| JDK 17 + Android SDK 34 | روی رانر GitHub آماده است |

> فایل ۳۰۰ مگابایتی را در گیت نمی‌شود کامیت کرد (سقف ۱۰۰MB). آن را در
> **Releases** همان ریپو آپلود کن و لینکش را در
> `Settings → Secrets and variables → Actions → Variables` با نام **`ROOTFS_URL`**
> بگذار.

## ساخت APK

۱. یک ریپوی خالی در GitHub بساز، محتوای همین پوشه (`apk/`) را در ریشه‌اش بریز و push کن:

```bash
git init && git add . && git commit -m "Alpine XFCE app"
git remote add origin https://github.com/<user>/<repo>.git
git push -u origin main
```

۲. روت‌فایل را در Releases آپلود کن و `ROOTFS_URL` را تنظیم کن.

۳. `Actions → build-apk → Run workflow` — حدود ۱۵ دقیقه.

۴. از پایین صفحهٔ همان اجرا، Artifact با نام `alpine-xfce-apk` را دانلود کن
   (`app-release.apk`, حدود ۳۰۰ مگابایت).

۵. روی گوشی نصب کن (نصب از منابع نامعلوم). بار اول اپ ~۸۴۰ مگابایت داخل حافظهٔ
   خودش استخراج می‌کند (۲–۳ دقیقه، در نوتیفیکیشن پیشرفت نشان داده می‌شود).
   کل فضای لازم: ~۱.۲ گیگابایت.

## عیب‌یابی

| نشانه | کار |
|---|---|
| پیام «باینری proot پیدا نشد» | `scripts/fetch-proot.sh` اجرا نشده؛ لوکال: `bash scripts/fetch-proot.sh` |
| «دسکتاپ بالا نیامد» + لاگ | `adb logcat` یا فایل `files/log/desktop.log` (از Device Explorer در Android Studio) |
| صفحهٔ سیاه در WebView | `chrome://inspect` روی کروم دسکتاپ (WebView debugging فعال است) |
| بعد از قفل شدن گوشی می‌میرد | battery optimization را برای اپ غیرفعال کن؛ سرویس foreground با `START_STICKY` بالا می‌ماند |

## محدودیت‌های همین نسخه

* فقط **arm64-v8a** (روت‌فایل و proot فقط aarch64 هستند).
* صدا سیم‌کشی نشده (تصویر + ورودی هست، صدا نه).
* بدون شتاب GPU؛ گرافیک نرم‌افزاری روی Snapdragon 680 برای XFCE کافی است،
  برای ویدیو/بازی نه.
* APK با کلید **debug** ساین می‌شود تا نصبش دردسر نداشته باشد؛ برای انتشار
  عمومی، `keytool` + `signingConfigs` خودت را اضافه کن (خودش ۵ خط است).