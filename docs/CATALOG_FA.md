# فهرست توزیع‌ها و قالب Catalog

<div dir="rtl">

فهرست توزیع‌ها در `app/src/main/assets/catalog/distros.json` نگهداری می‌شود.
برنامه هیچ توزیعی را از خارج این فهرست اجرا نمی‌کند.

## قواعد سخت

- فقط شناسه‌های موجود در `DistroCatalog.ALLOWED_ENABLED_IDS` پذیرفته می‌شوند.
  مقدار فعلی: `{"alpine-xfce", "debian-12"}`.
- هیچ URL، حجم، هش یا نسخه‌ای نباید حدس زده یا ساختگی باشد. هر مقدار باید از
  منبع رسمی همان توزیع گرفته و **واقعاً دانلود و هش‌سنجی** شود.
- `downloadBytes` باید بایت‌به‌بایت با پاسخ HTTP مطابقت داشته باشد.
- `sha256` باید ۶۴ کاراکتر هگز معتبر باشد و با فایل دانلودشده تطابق کند.
- تغییر Catalog بدون به‌روزرسانی تست `DistroCatalogTest` پذیرفته نمی‌شود.

## ساختار یک ورودی

```json
{
  "id": "debian-12",
  "name": "Debian 12",
  "description": "توضیح فارسی",
  "version": "12",
  "architectures": ["arm64-v8a"],
  "rootfs": {
    "url": "https://...",
    "sha256": "64-hex",
    "downloadBytes": 42912980,
    "installedBytes": null,
    "format": "tar.xz",
    "supportsRange": true,
    "stripComponents": 1
  },
  "desktop": {
    "kind": "console",
    "vnc": false,
    "resolution": ""
  },
  "launch": {
    "workDir": "/root",
    "startCommand": "/bin/bash",
    "env": {},
    "binds": ["/dev", "/proc", "/sys"],
    "geometry": "device",
    "dpi": "device"
  },
  "minResources": {
    "storageBytes": 900000000,
    "memoryBytes": 536870912
  },
  "enabled": true
}
```

### فیلدهای مهم

| فیلد | توضیح |
|---|---|
| `format` | `tar.gz` یا `tar.xz`. تشخیص نهایی از امضای فایل انجام می‌شود. |
| `stripComponents` | تعداد اجزای مسیر که باید از ابتدای هر ورودی حذف شود. Alpine مقدار ندارد (۰)، Debian مقدار ۱ دارد. |
| `supportsRange` | پشتیبانی سرور از ادامهٔ دانلود. |
| `desktop.kind` | `xfce`، `icewm` یا `lxde` برای دسکتاپ VNC، یا `console` برای ترمینال وب. مقدار غیر از `console` یعنی مسیر VNC. |
| `launch.startCommand` | فرمانی که داخل RootFS اجرا می‌شود. برای Alpine اسکریپت دسکتاپ و برای Debian اسکریپت نصب/اجرای IceWM است. |
| `minResources` | پیش‌نیازهای نمایشی؛ منبع حقیقت برای بررسی فضاست. |

## توزیع‌های فعلی

### Alpine XFCE

- شناسه: `alpine-xfce`
- منبع: `https://github.com/DarkMindStudio/Alpine-XFCE-Android/releases/download/v1.0.0/alpine-xfce-arm64-rootfs.tar.gz`
- حجم: `312772759` بایت
- SHA-256: `ff49148fe65ec9545c81b0fd38f6fa1baf84691535bc0e368465f3007bdc5507`
- قالب: `tar.gz`

### Debian 12 (Bookworm)

- شناسه: `debian-12`
- منبع: `https://github.com/termux/proot-distro/releases/download/v4.17.3/debian-bookworm-aarch64-pd-v4.17.3.tar.xz`
- حجم: `42912980` بایت
- SHA-256: `3a841a794ae5999b33e33b329582ed0379d4f54ca62c6ce5a8eb9cff5ef8900b`
- قالب: `tar.xz`
- `stripComponents`: `1` (مسیرهای آرشیو با `debian-bookworm-aarch64/` شروع می‌شوند)
- دسکتاپ: `icewm`. RootFS پایه فاقد محیط گرافیکی است؛ در اولین شروع، اسکریپت
  همراه برنامه دسکتاپ سبک IceWM، TigerVNC و noVNC را از مخزن رسمی Debian داخل
  RootFS نصب می‌کند (حدود ۳۰۰ تا ۵۰۰ مگابایت فضای اضافه).

## افزودن توزیع جدید

1. آرشیو رسمی معماری هدف (پیش‌فرض arm64) را دانلود کنید.
2. حجم دقیق و SHA-256 را محاسبه کنید:

   ```bash
   stat -c %s rootfs.tar.xz
   sha256sum rootfs.tar.xz
   ```

3. بررسی کنید آرشیو چه پیشوندی دارد و آیا `stripComponents` لازم است:

   ```bash
   tar -tf rootfs.tar.xz | head
   ```

4. ورودی را به `distros.json` اضافه کنید و شناسه را به
   `ALLOWED_ENABLED_IDS` در `DistroCatalog.kt` بیفزایید.
5. تست‌ها را اجرا کنید:

   ```bash
   ./gradlew :app:testDebugUnitTest
   ```

6. روی یک گوشی واقعی، نصب کامل و اجرای جلسه را آزمایش کنید. فقط پس از موفقیت
   واقعی، توزیع را در مستندات «پشتیبانی‌شده» بنامید.

## نسخه‌بندی و به‌روزرسانی

`rootfs.version` نسخهٔ منطقی توزیع است، نه نسخهٔ برنامه. برای به‌روزرسانی RootFS
بدون تغییر شناسه، فایل جدید را در Releases قرار دهید و `url`، `sha256` و
`downloadBytes` را همگی با هم به‌روز کنید. نصب مجدد، نسخهٔ قدیمی را به‌صورت اتمیک
جایگزین می‌کند و داده‌های کاربر در `rootfs` قبلی تا لحظهٔ موفقیت دست‌نخورده می‌ماند.

</div>
