# ساخت و امضا

<div dir="rtl">

## پیش‌نیازها

| ابزار | نسخهٔ استفاده‌شده |
|---|---|
| JDK | 17 |
| Gradle | 8.7 (Wrapper داخل مخزن) |
| Android Gradle Plugin | 8.5.2 |
| Kotlin | 2.0.21 |
| compileSdk | 34 |
| minSdk | 26 |
| targetSdk | 28 (آگاهانه، برای PRoot) |

برای اجرای `scripts/fetch-proot.sh` به `bash`، `curl`، `gzip` و `dpkg-deb` نیاز است.
روی Ubuntu این‌ها با `sudo apt install curl gzip dpkg` نصب می‌شوند. در Windows از
Git Bash یا WSL استفاده کنید.

## ۱) دریافت باینری‌های همراه

```bash
bash scripts/fetch-proot.sh
```

این اسکریپت از مخزن Termux این فایل‌ها را می‌آورد:

```
app/src/main/jniLibs/arm64-v8a/libproot.so
app/src/main/jniLibs/arm64-v8a/libproot-loader.so
app/src/main/assets/toolchain/lib/libtalloc.so.2
app/src/main/assets/toolchain/lib/libandroid-shmem.so
app/src/main/assets/toolchain/bin/ttyd
```

هش `ttyd` برای aarch64 در اسکریپت ثابت و بررسی می‌شود. برای معماری‌های دیگر،
اسکریپت هش محاسبه‌شده را چاپ می‌کند و باید با `TTYD_SHA256` تأیید شود
(بخش «ساخت نسخه‌های غیر ARM64» را ببینید).

فایل‌های `jniLibs` و `assets/toolchain` عمداً در Git نگهداری نمی‌شوند (به
`.gitignore` مراجعه کنید) و باید در هر build دوباره دریافت شوند یا از cache
استفاده شود. فایل‌های `assets/catalog`، `assets/debian` و `assets/vnc` بخشی از
سورس‌اند و در مخزن نگهداری می‌شوند.

> RootFS داخل APK قرار نمی‌گیرد. توزیع‌ها هنگام نصب توسط خود برنامه دانلود می‌شوند.

## ۲) تست‌ها

```bash
./gradlew :app:testDebugUnitTest
```

تست‌ها شامل استخراج `tar.gz` و `tar.xz`، `stripComponents`، اعتبارسنجی پیوندها،
ماشین حالت توزیع، Catalog و محاسبهٔ اندازهٔ پوشه است.

## ۳) ساخت Debug

```bash
./gradlew :app:assembleDebug
```

خروجی: `app/build/outputs/apk/debug/app-debug.apk`

برای نصب هم‌زمان با نسخهٔ اصلی (بدون دست‌زدن به داده‌های کاربر):

```bash
./gradlew :app:assembleDebug -PlmTestApp
```

این کار `applicationIdSuffix = ".debug"` اضافه می‌کند و بستهٔ
`org.nanomuse.alpine.debug` ساخته می‌شود.

## ۴) ساخت Release و امضا

هیچ fallback به کلید Debug وجود ندارد. اگر متغیرهای زیر تنظیم نشوند، APK release
امضا نمی‌شود و برای انتشار قابل استفاده نیست:

```bash
export LM_RELEASE_STORE_FILE=/absolute/path/lm-release.jks
export LM_RELEASE_STORE_PASSWORD='...'
export LM_RELEASE_KEY_ALIAS='lm-release'
export LM_RELEASE_KEY_PASSWORD='...'
./gradlew :app:assembleRelease
```

خروجی: `app/build/outputs/apk/release/app-release.apk`

### ساخت کلید انتشار (یک‌بار)

```bash
keytool -genkeypair -v \
  -keystore lm-release.jks \
  -alias lm-release \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -storepass 'STRONG_PASSWORD' -keypass 'STRONG_PASSWORD'
```

کلید را در جای امن و خارج از مخزن نگه دارید. گم‌شدن کلید یعنی عدم امکان به‌روزرسانی
نسخه‌های نصب‌شده.

### بررسی امضا

```bash
$ANDROID_HOME/build-tools/34.0.0/apksigner verify --print-certs \
  app/build/outputs/apk/release/app-release.apk
```

مطمئن شوید گواهی با کلید انتشار یکسان است و APK با کلید Debug امضا نشده است.

## ۵) متغیرهای محیطی روی Windows

```powershell
$env:JAVA_HOME="D:\AndroidDev\JDK"
$env:ANDROID_HOME="D:\AndroidDev\SDK"
$env:ANDROID_SDK_ROOT="D:\AndroidDev\SDK"
$env:GRADLE_USER_HOME="D:\AndroidDev\Cache\Gradle"
$env:TEMP="D:\AndroidDev\Temp"
$env:TMP="D:\AndroidDev\Temp"
.\gradlew.bat :app:assembleDebug -PlmTestApp
```

`local.properties` باید مسیر SDK را داشته باشد:

```properties
sdk.dir=D\:\\AndroidDev\\SDK
```

این فایل در `.gitignore` است و نباید commit شود.

## عیب‌یابی

| نشانه | علت احتمالی | راه‌حل |
|---|---|---|
| `libproot.so` پیدا نشد | اجرا نشدن `fetch-proot.sh` | اسکریپت را اجرا کنید |
| خطای `dpkg-deb: command not found` | نبود ابزار روی سیستم | `sudo apt install dpkg` |
| APK بدون امضا | متغیرهای `LM_RELEASE_*` تنظیم نشده‌اند | بخش ۴ را دنبال کنید |
| نصب روی گوشی رد می‌شود | امضای متفاوت با نسخهٔ نصب‌شده | نسخهٔ قبلی را یک بار حذف کنید |
| شکست استخراج `mtab` | نسخهٔ قدیمی TarGz | نسخهٔ فعلی اعتبارسنجی واژگانی دارد؛ به‌روزرسانی کنید |

</div>
