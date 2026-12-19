# MetCode

[English](#english) · [فارسی](#فارسی)

---

## English

**SYNOP & METAR Encoder**

[![Latest Release](https://img.shields.io/github/v/release/Saeid008/MetCode?display_name=tag)](https://github.com/Saeid008/MetCode/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/Saeid008/MetCode/total)](https://github.com/Saeid008/MetCode/releases)

MetCode is an Android application designed to help meteorological observers prepare SYNOP (FM-12) and METAR (FM-15) reports. It brings report encoding, station information, and supporting meteorological calculations together in one interface. The application is available in English and Persian.

### Download

**[Download the latest MetCode APK](https://github.com/Saeid008/MetCode/releases/latest/download/MetCode.apk)**

See [all releases](https://github.com/Saeid008/MetCode/releases) for version history and release notes.

MetCode is distributed as an APK through GitHub. Depending on your Android version and device settings, you may need to allow installation for the browser or file manager used to open the downloaded APK. Keep Google Play Protect enabled and follow any security prompts shown during installation.

### Features

- **SYNOP encoding (FM-12):** Build supported report groups from observer-entered values and code selections, including temperature, pressure, wind, clouds, visibility, present and past weather, precipitation, snow, soil conditions, sunshine, and wind extremes.
- **METAR encoding (FM-15):** Prepare report elements for wind, visibility, clouds, weather, temperature, dew point, and QNH. Wind speeds entered in metres per second are converted to knots for METAR output.
- **Meteorological calculations:** Barometer corrections; QFE, QFF, and QNH; 850 hPa pressure-level height; dew point; relative humidity; wet-bulb temperature; and pressure tendency.
- **Station database:** 419 station records with station names, WMO and ICAO identifiers, elevations, and coordinates.
- **Observation history:** Store station-specific temperature and QFE observations by UTC hour to help complete subsequent reports.
- **Bilingual interface:** English and Persian, with right-to-left layout support for Persian.
- **Configurable appearance:** Adjustable text sizes and optional custom fonts loaded from local asset files.

> MetCode is an observer's aid. Always check generated reports against the applicable WMO publications and national procedures before operational transmission.

### Build from source

#### Requirements

- Android Studio
- JDK 17 or newer
- Android SDK Platform 34
- Internet access to download Gradle and Android dependencies

#### Build a debug APK

Clone the repository:

```bash
git clone https://github.com/Saeid008/MetCode.git
cd MetCode
```

On Windows:

```powershell
.\\gradlew.bat assembleDebug
```

On macOS or Linux:

```bash
bash gradlew assembleDebug
```

The debug APK is generated at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Release builds require the maintainer's local signing configuration. The signing keystore and its passwords are intentionally not stored in this repository.

**Never commit signing keys, passwords, or local signing properties.**

### In-app updates

MetCode checks this repository's latest public GitHub Release for an available APK. When a newer version is found, the application downloads the APK, validates it, and opens the Android package installer for the user to approve.

The updater supports these APK asset names:

- **MetCode.apk:** Preferred filename for current and future releases.
- **app-release.apk:** Supported as a fallback for compatibility with older releases.

When both files are attached to a release, the updater prefers `MetCode.apk`.

The repository used by the updater is configured in:

```text
app/src/main/assets/app_config.txt
```

Current setting:

```properties
update_repo = Saeid008/MetCode
```

#### Publishing an update

To publish a version that can be detected by the in-app updater:

1. Create a new GitHub Release that is neither a draft nor a prerelease, and assign it a new tag such as `v0.1.1`.
2. Attach the signed APK using the filename `MetCode.apk`.
3. Increase Android's `versionCode` for every update. The updater does not treat an equal or lower `versionCode` as a newer version.
4. Keep the application ID (`com.metcode`) unchanged.
5. Sign every release with the same signing key used for previously installed versions.

The public GitHub Releases API does not require a GitHub access token.

### Project structure

```text
MetCode/
├── app/
│   └── src/
│       └── main/
│           ├── java/com/metcode/  Kotlin application code
│           ├── assets/            Language, station, update, and style files
│           └── res/               Android layouts and resources
├── gradle/                        Gradle Wrapper files
└── README.md                      Project documentation
```

### Feedback

Report bugs, suggest improvements, or request features through [GitHub Issues](https://github.com/Saeid008/MetCode/issues).

### License

Copyright © 2026. All rights reserved.

This repository is public for source-code inspection, but the project is **not** released under an open-source license. No permission is granted to use, modify, or redistribute the source code or bundled assets without prior written permission from the copyright holder.

---

## فارسی

**رمزگذار گزارش‌های سینوپ و متار**

هواکُد یک برنامه اندرویدی برای کمک به دیده‌بانان هواشناسی در تهیه گزارش‌های سینوپ (FM-12) و متار (FM-15) است. این برنامه کدگذاری گزارش‌ها، اطلاعات ایستگاه و محاسبات هواشناسی موردنیاز را در یک محیط یکپارچه گرد هم آورده است. رابط برنامه به دو زبان فارسی و انگلیسی ارائه می‌شود.

### دریافت برنامه

**[دریافت آخرین نسخه هواکُد (APK)](https://github.com/Saeid008/MetCode/releases/latest/download/MetCode.apk)**

برای مشاهده نسخه‌های پیشین و توضیحات انتشارها، به [فهرست همه نسخه‌ها](https://github.com/Saeid008/MetCode/releases) مراجعه کنید.

هواکُد از طریق گیت‌هاب و در قالب فایل نصب اندروید (APK) منتشر می‌شود. بسته به نسخه اندروید و تنظیمات دستگاه، ممکن است لازم باشد اجازه نصب برنامه را برای مرورگر یا مدیر فایل مورد استفاده فعال کنید. قابلیت محافظت گوگل (Google Play Protect) را فعال نگه دارید و پیام‌های امنیتی هنگام نصب را بررسی کنید.

### امکانات

- **کدگذاری سینوپ (FM-12):** ساخت گروه‌های پشتیبانی‌شده گزارش با استفاده از مقادیر و کدهای انتخاب‌شده توسط دیده‌بان؛ شامل دما، فشار، باد، ابر، دید افقی، هوای حاضر و گذشته، بارش، برف، وضعیت خاک، آفتاب و بیشینه‌های باد.
- **کدگذاری متار (FM-15):** آماده‌سازی اجزای گزارش شامل باد، دید افقی، ابر، پدیده‌های جوی، دما، نقطه شبنم و فشار ارتفاع‌سنجی. سرعت باد واردشده برحسب متر بر ثانیه، برای گزارش متار به گره تبدیل می‌شود.
- **محاسبات هواشناسی:** تصحیح فشارسنج؛ محاسبه فشارهای QFE، QFF و QNH؛ ارتفاع تراز فشاری ۸۵۰ هکتوپاسکال؛ نقطه شبنم؛ رطوبت نسبی؛ دمای تر و تغییرات فشار.
- **پایگاه اطلاعات ایستگاه‌ها:** شامل ۴۱۹ ایستگاه به همراه نام، شناسه‌های WMO و ICAO، ارتفاع و مختصات جغرافیایی.
- **سابقه دیدبانی:** نگهداری مقادیر دما و فشار QFE هر ایستگاه بر اساس ساعت جهانی (UTC) برای کمک به تکمیل گزارش‌های بعدی.
- **رابط دوزبانه:** پشتیبانی از زبان فارسی و انگلیسی، همراه با چیدمان راست‌به‌چپ در زبان فارسی.
- **تنظیم ظاهر برنامه:** امکان تغییر اندازه نوشته‌ها و استفاده از قلم‌های دلخواه که از فایل‌های محلی بارگذاری می‌شوند.

> هواکُد ابزاری کمکی برای دیده‌بان است. پیش از ارسال عملیاتی، گزارش‌های تولیدشده را با مقررات مربوط سازمان جهانی هواشناسی و دستورالعمل‌های ملی تطبیق دهید.

### ساخت برنامه از کد منبع

#### پیش‌نیازها

- محیط توسعه اندروید (Android Studio)
- کیت توسعه جاوا (JDK) نسخه ۱۷ یا جدیدتر
- بستر توسعه اندروید (Android SDK) نسخه ۳۴
- دسترسی به اینترنت برای دریافت ابزار ساخت و وابستگی‌های اندروید

#### ساخت نسخه آزمایشی

ابتدا مخزن را دریافت کنید:

```bash
git clone https://github.com/Saeid008/MetCode.git
cd MetCode
```

در ویندوز:

```powershell
.\\gradlew.bat assembleDebug
```

در مک یا لینوکس:

```bash
bash gradlew assembleDebug
```

فایل نصب نسخه آزمایشی در مسیر زیر ساخته می‌شود:

```text
app/build/outputs/apk/debug/app-debug.apk
```

ساخت نسخه انتشار به تنظیمات امضای محلی نگهدارنده پروژه نیاز دارد. کلید امضای برنامه و گذرواژه‌های آن عمداً در این مخزن نگهداری نمی‌شوند.

**هرگز کلیدهای امضا، گذرواژه‌ها یا فایل‌های تنظیمات محرمانه محلی را در مخزن بارگذاری نکنید.**

### به‌روزرسانی از داخل برنامه

هواکُد تازه‌ترین انتشار عمومی این مخزن را در گیت‌هاب بررسی می‌کند تا نسخه جدیدی از فایل نصب را پیدا کند. پس از شناسایی نسخه جدید، برنامه فایل نصب را دریافت و اعتبارسنجی می‌کند و سپس پنجره نصب اندروید را برای تأیید کاربر باز می‌کند.

سامانه به‌روزرسانی از نام‌های زیر برای فایل نصب پشتیبانی می‌کند:

- **MetCode.apk:** نام اصلی و ترجیحی فایل نصب در انتشارهای جدید.
- **app-release.apk:** نام جایگزین برای سازگاری با انتشارهای قدیمی‌تر.

اگر هر دو فایل به یک انتشار پیوست شده باشند، برنامه فایل `MetCode.apk` را انتخاب می‌کند.

نشانی مخزن مورد استفاده سامانه به‌روزرسانی در فایل زیر تنظیم می‌شود:

```text
app/src/main/assets/app_config.txt
```

مقدار فعلی:

```properties
update_repo = Saeid008/MetCode
```

#### انتشار نسخه جدید

برای انتشار نسخه‌ای که از طریق سامانه به‌روزرسانی داخل برنامه شناسایی شود:

۱. یک انتشار جدید در گیت‌هاب ایجاد کنید که پیش‌نویس یا پیش‌انتشار نباشد و برچسب جدیدی مانند `v0.1.1` داشته باشد.
۲. فایل نصب امضاشده را با نام `MetCode.apk` به انتشار پیوست کنید.
۳. در هر به‌روزرسانی، مقدار `versionCode` اندروید را افزایش دهید. سامانه، مقدار برابر یا کمتر را نسخه جدید تشخیص نمی‌دهد.
۴. شناسه برنامه (`com.metcode`) را تغییر ندهید.
۵. همه نسخه‌ها را با همان کلید امضایی امضا کنید که برای نسخه‌های نصب‌شده قبلی استفاده شده است.

برای استفاده از رابط عمومی انتشارهای گیت‌هاب، نیازی به کلید دسترسی گیت‌هاب نیست.

### ساختار پروژه

```text
MetCode/
├── app/
│   └── src/
│       └── main/
│           ├── java/com/metcode/  کد برنامه به زبان کاتلین
│           ├── assets/            فایل‌های زبان، ایستگاه‌ها، به‌روزرسانی و ظاهر
│           └── res/               چیدمان‌ها و منابع اندروید
├── gradle/                        فایل‌های ابزار ساخت گرادل
└── README.md                      مستندات پروژه
```

### بازخورد و گزارش خطا

برای گزارش خطا، پیشنهاد بهبود یا درخواست قابلیت جدید، از [بخش مسائل گیت‌هاب](https://github.com/Saeid008/MetCode/issues) استفاده کنید.

### مجوز استفاده

حق نشر © ۲۰۲۶. تمامی حقوق محفوظ است.

این مخزن برای مشاهده و بررسی کد منبع به‌صورت عمومی در دسترس است؛ با این حال، پروژه **تحت مجوز متن‌باز منتشر نشده است**. استفاده، تغییر یا بازتوزیع کد منبع و منابع همراه برنامه، بدون دریافت اجازه کتبی قبلی از دارنده حقوق مجاز نیست.
