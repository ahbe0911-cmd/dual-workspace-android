# دو محیط کاری | Dual Workspace

نسخهٔ آزمایشی ۰٫۲ برای گوشی‌های اندروید (Android 8 به بالا؛ مناسب برای آزمایش روی Galaxy A54).

- محیط کافی‌نت و محیط کتابخانه با فهرست مستقل میان‌بر برنامه‌های نصب‌شده. یک برنامه می‌تواند در هر دو باشد و همان حساب و اشتراک اصلی را باز کند.
- گالری عکس و ویدیو و فایل‌های مجزا در حافظه خصوصی برنامه؛ انتخاب فایل با رابط رسمی اندروید، پیش‌نمایش عکس، باز کردن، اشتراک‌گذاری، کپی به محیط دیگر، خروجی و حذف نسخه داخلی.
- از منوی اشتراک‌گذاری سایر برنامه‌ها می‌توان فایل را به یکی از دو محیط فرستاد.
- برنامه به حساب‌های کاربری، رمزها یا اعلان‌های برنامه‌های دیگر دسترسی ندارد؛ روت، دسترسی به تمام فایل‌ها یا اینترنت نمی‌خواهد.
- برنامه‌های دیگر دوباره نصب نمی‌شوند. حساب فعال و داده‌های خود آن برنامه بین دو میان‌بر مشترک است؛ این پروژه ماشین مجازی یا Work Profile نیست.
- ورود فایل به گالری داخلی یک کپی ایجاد می‌کند؛ نسخه اصلی گوشی باقی می‌ماند. فایل‌های دانلودی خودکار جابه‌جا نمی‌شوند.
- نسخه اولیه قفل جداگانه یا رمزگذاری افزوده به تفکیک پوشه‌ها ندارد؛ جداسازی فایل‌ها داخلی برنامه است، نه پروفایل سیستمی. حذف برنامه، پاک کردن داده‌های برنامه، یا حذف فایل داخل برنامه می‌تواند فایل‌های داخلی را از بین ببرد. پیش از آن خروجی بگیرید.

## تغییرات نسخهٔ ۰٫۲
- فونت وزیرمتن (Vazirmatn 33.003؛ نسخهٔ تکامل‌یافتهٔ وزیر) با وزن عادی و بولد داخل برنامه. مجوز SIL OFL 1.1 در assets/licenses قرار دارد.
- فهرست برنامه‌ها و اطلاعات فایل‌ها در پس‌زمینه و با حافظهٔ نهان بارگذاری می‌شوند؛ آیکون‌ها فقط در صورت نیاز خوانده می‌شوند. بازگشت از برنامه دیگر باعث بازسازی دوبارهٔ صفحه نیست.
- اصلاح فاصلهٔ اضافی زیر عنوان برنامه‌ها و نمایش تدریجی فهرست‌های طولانی؛ پیش‌نمایش عکس نیز در پس‌زمینه خوانده می‌شود.

## ساخت APK با GitHub Actions
1. در مخزن وارد **Actions → Build Android APK** شوید.
2. در صورت نیاز **Run workflow** را روی شاخه main بزنید.
3. پس از موفق شدن build، نتیجه را باز و artifact با نام **DualWorkspace-APK** را دریافت کنید.
4. فایل ZIP دانلودشده را استخراج کنید. فایل app-debug.apk برای نصب آزمایشی است.
5. APK آزمایشی را فقط از همین مخزن خودتان بگیرید. برای نصب روی گوشی، مجوز نصب را صرفاً به برنامه بازکنندهٔ همان APK و در صورت نیاز بدهید و بعد خاموش کنید.

**مهم:** کلید امضای APK آزمایشی ممکن است در اجراهای مختلف GitHub Actions فرق کند؛ اگر به‌روزرسانی نصب نشد، برنامه فعلی را حذف نکنید. نخست فایل‌ها را خروجی بگیرید. برای انتشار و به‌روزرسانی پایدار باید کلید امضای دائمی امن تنظیم شود.

## ساخت در Android Studio
JDK 17، Android SDK 35، Gradle 8.9 و Android Gradle Plugin 8.7.3. پروژه را در Android Studio باز کنید و پس از Sync، گزینه Build APK را بزنید. یا با نصب Gradle 8.9، در ریشه پروژه اجرا کنید:

```sh
gradle :app:assembleDebug
```

مسیر: `app/build/outputs/apk/debug/app-debug.apk`.

## آزمون روی گوشی
- انتخاب ChatGPT در هر دو محیط: هر بار همان اپ قبلی باز شود و اشتراک فعلی برقرار بماند.
- افزودن یک تصویر به کافی‌نت و یک PDF به کتابخانه؛ هرکدام فقط در محیط خودش در برنامه دیده شود. نسخه اصلی باقی بماند.
- از گالری سیستم گزینه Share و سپس «دو محیط کاری» را انتخاب کنید.
- از منوی ⋮ یک فایل را به محیط دیگر کپی یا خروجی بگیرید.
- حذف برنامه‌های انتخابی فقط میان‌بر را حذف کند، نه برنامه نصب‌شده را.
- خروج و ورود مجدد: انتخاب برنامه‌ها و فایل‌ها باقی بمانند.


## Version 0.4
- Direct share targets for Cafe and Library.
- Multi-select gallery and files: share, copy, move and delete.
- Installed messenger shortcuts: Eitaa, Bale, Telegram and Instagram.
- Scaled video thumbnails, cache eviction and restored gallery filter.
- Existing private vault format retained; no new permissions or dependencies.
- Workspaces remain app-local, not Android managed profiles.


## 0.5-alpha1
Experimental Android managed-profile provisioning with explicit user consent. Existing vaults remain unchanged. Profile setup and media isolation require device testing; no automatic migration or cross-profile access is implemented.

## 0.5-alpha2
Explicit publication of selected private images/videos to current-profile MediaStore on API 29+. Private originals are retained. Published copies are visible to authorized apps in that profile and are not automatically removed with vault entries. API 26–28 use SAF export. No new storage permissions.

## 0.5-alpha3
Current-profile messenger panel and profile/workspace matching guards for app launch, app selection, outgoing sharing and MediaStore publication. Cafe maps to personal profile; Library maps to managed profile. Legacy vault browsing remains available in both logical workspaces. No automatic app installation, migration or OS-wide cross-profile restrictions are implemented.

## 0.6
Logical albums and folders per workspace and media/file tab. Create, rename, remove without deleting payloads, filter and assign selected items. Folder metadata is stored in private preferences; existing vault format is unchanged. Copies and cross-workspace moves start unfiled.

## 0.7-alpha1
Optional application UI lock using Android strong biometrics or device credentials (API 30+), device credential fallback on API 26–29, and FLAG_SECURE. This is not vault encryption. Existing files remain unchanged. External published copies and previously granted URI access are not protected by this UI lock.
