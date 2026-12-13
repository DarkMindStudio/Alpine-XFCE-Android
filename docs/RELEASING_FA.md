# انتشار نسخه

<div dir="rtl">

## قاعده‌های قطعی

- هرگز روی `main` به‌صورت مستقیم push نکنید؛ از branch و Pull Request استفاده کنید.
- هرگز Release، tag یا فایل موجود را حذف/بازنویسی نکنید.
- هرگز APK امضاشده با کلید Debug را به‌عنوان نسخهٔ تولیدی منتشر نکنید.
- نسخهٔ منتشرشده باید `arm64-v8a` باشد و از نظر نصب/اجرا روی دستگاه واقعی
  آزمایش شده باشد.

## ۱) آماده‌سازی نسخه

1. `versionCode` و `versionName` را در `app/build.gradle.kts` افزایش دهید.
2. در صورت تغییر Catalog، حجم و SHA-256 را دوباره بررسی کنید.
3. تست‌ها و build را اجرا کنید:

   ```bash
   ./gradlew :app:testDebugUnitTest
   ./gradlew :app:assembleRelease
   ```

4. امضا را بررسی کنید:

   ```bash
   $ANDROID_HOME/build-tools/34.0.0/apksigner verify --print-certs \
     app/build/outputs/apk/release/app-release.apk
   ```

## ۲) انتشار خودکار با GitHub Actions

Workflow در `.github/workflows/build-apk.yml` قرار دارد.

### Secrets لازم

| نام | مقدار |
|---|---|
| `LM_RELEASE_STORE_BASE64` | خروجی `base64 -w0 lm-release.jks` |
| `LM_RELEASE_STORE_PASSWORD` | رمز keystore |
| `LM_RELEASE_KEY_ALIAS` | مثلاً `lm-release` |
| `LM_RELEASE_KEY_PASSWORD` | رمز کلید |

اگر این Secrets تنظیم نشده باشند، CI فقط یک artifact Debug برای بررسی می‌سازد
و آن را صریحاً «غیرقابل انتشار» نام‌گذاری می‌کند. هیچ APK تولیدی با کلید Debug
منتشر نمی‌شود.

### ساخت artifact

- به تب **Actions** بروید، workflow «build-apk» را انتخاب و **Run workflow** کنید.
- پس از پایان، فایل APK را از بخش Artifacts دانلود کنید.
- اگر امضا فعال باشد، نام فایل `app-release.apk` و artifact با پیشوند
  `linux-on-android-release` است.

## ۳) ساخت Release در GitHub

### روش دستی (بدون نیاز به توکن)

1. به صفحهٔ **Releases** مخزن بروید و **Draft a new release** را بزنید.
2. یک tag جدید بسازید، مثلاً `v1.1.0`. هرگز tag موجود را حذف یا جابه‌جا نکنید.
3. عنوان: `لینوکس در اندروید 1.1.0`
4. فایل `app-release.apk` را پیوست کنید.
5. متن Release را با الگوی زیر پر کنید.
6. **Publish release** را بزنید.

### روش خط فرمان

```bash
gh release create v1.1.0 \
  app/build/outputs/apk/release/app-release.apk \
  --title "لینوکس در اندروید 1.1.0" \
  --notes-file RELEASE_NOTES.md
```

اگر `gh` نصب نیست، از روش دستی استفاده کنید.

## ۴) الگوی متن Release

```markdown
## لینوکس در اندروید 1.1.0

### تازه‌ها
- رفع خطای نصب آرشیو (`mtab`) و نصب اتمیک قابل بازیابی
- رفع کرش هنگام باز کردن دسکتاپ
- Debian 12 با دسکتاپ سبک IceWM (نصب یک‌بارهٔ بسته‌ها در اولین شروع)
- رفع توقف ناقص جلسه و پاک‌سازی کامل فرایندهای مهمان
- سه حالت ماوس و اصلاح مسیر رویدادها
- تمام‌صفحهٔ واقعی در حالت افقی با بازراه‌اندازی جلسه
- حالت سبک برای گوشی‌های ضعیف (پیش‌فرض روشن)
- رابط فارسی و راست‌به‌چپ، نام جدید «لینوکس در اندروید»
- پارامتری‌شدن ABI برای ساخت نسخه‌های غیر ARM64

### نصب
- فایل APK را نصب کنید. نسخهٔ arm64-v8a است.
- اگر نسخهٔ آزمایشی 1.0.0 را دارید، به‌دلیل تغییر کلید امضا یک بار حذف و
  دوباره نصب کنید.

### بررسی صحت فایل
- SHA-256: `<hash واقعی فایل را اینجا بگذارید>`
- حجم: `<bytes>`

### محدودیت‌ها
- نسخهٔ منتشرشده فقط arm64-v8a است؛ ساخت بقیهٔ معماری‌ها در
  `docs/BUILD_VARIANTS_FA.md` توضیح داده شده است.
- VNC و کنسول فقط روی loopback
- اولین شروع Debian به اینترنت نیاز دارد و چند دقیقه طول می‌کشد.
```

هیچ هش یا حجمی را حدس نزنید؛ آن را از فایل واقعی بگیرید:

```bash
sha256sum app-release.apk
stat -c %s app-release.apk
```

## ۵) پس از انتشار

- APK را از خود Release دانلود و روی یک دستگاه واقعی نصب کنید.
- نصب هر دو توزیع، شروع/توقف دسکتاپ و ترمینال را بررسی کنید.
- صفحهٔ Release را با README و مستندات تطبیق دهید.
- اگر مشکلی پیدا شد، نسخهٔ جدید با `versionCode` بالاتر منتشر کنید؛ Release قبلی
  را حذف نکنید.

</div>
