package ir.ava

import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import android.provider.Settings

/** پیدا کردن برنامه‌ای که کاربر اسمش را گفته است. */
object Apps {
    private val categories = mapOf(
        "گالری" to Intent.CATEGORY_APP_GALLERY, "عکس" to Intent.CATEGORY_APP_GALLERY,
        "مرورگر" to Intent.CATEGORY_APP_BROWSER, "مخاطبین" to Intent.CATEGORY_APP_CONTACTS,
        "مخاطبان" to Intent.CATEGORY_APP_CONTACTS, "پیامک" to Intent.CATEGORY_APP_MESSAGING,
        "تقویم" to Intent.CATEGORY_APP_CALENDAR, "نقشه" to Intent.CATEGORY_APP_MAPS,
        "ماشین حساب" to Intent.CATEGORY_APP_CALCULATOR
    )
    private val english = mapOf(
        "تلگرام" to "telegram", "واتساپ" to "whatsapp", "واتس اپ" to "whatsapp",
        "اینستاگرام" to "instagram", "یوتیوب" to "youtube", "کروم" to "chrome",
        "گوگل" to "google", "روبیکا" to "rubika", "ایتا" to "eitaa", "بله" to "bale",
        "ساعت" to "clock", "فایل" to "files"
    )

    /** همهٔ برنامه‌های موسیقی گوشی به صورت (نام، بسته). */
    fun musicApps(context: Context): List<Pair<String, String>> {
        val manager = context.packageManager
        fun packs(category: String) = manager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(category), 0)
        val players = packs(Intent.CATEGORY_APP_MUSIC).map { it.activityInfo.packageName }.toSet() +
            manager.queryIntentServices(Intent("android.media.browse.MediaBrowserService"), 0)
                .map { it.serviceInfo.packageName }
        val hints = listOf("music", "موسیقی", "آهنگ", "موزیک", "spotify")
        return packs(Intent.CATEGORY_LAUNCHER).mapNotNull { app ->
            val pack = app.activityInfo.packageName
            val label = app.loadLabel(manager).toString()
            val clean = AvaBrain.normalize(label).lowercase()
            val match = pack in players || hints.any { it in clean || it in pack.lowercase() }
            if (match && pack != context.packageName) label to pack else null
        }.distinctBy { it.second }.sortedBy { it.first }.take(8) // «نه» یعنی لغو، پس شمارهٔ نُه نداریم
    }

    fun find(context: Context, name: String): Intent? {
        if (name.isBlank()) return null
        val direct = when {
            name == "دوربین" -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            name == "تنظیمات" -> Intent(Settings.ACTION_SETTINGS)
            name == "تلفن" -> Intent(Intent.ACTION_DIAL)
            else -> categories[name]?.let {
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, it)
            }
        }
        if (direct != null) return direct
        val manager = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = manager.queryIntentActivities(launcher, 0).map {
            AvaBrain.normalize(it.loadLabel(manager).toString()).lowercase() to
                it.activityInfo.packageName
        }
        val wanted = listOfNotNull(name, english[name])
        val match = apps.firstOrNull { it.first in wanted }
            ?: apps.firstOrNull { app -> wanted.any { it in app.first } }
        return match?.let { manager.getLaunchIntentForPackage(it.second) }
    }
}
