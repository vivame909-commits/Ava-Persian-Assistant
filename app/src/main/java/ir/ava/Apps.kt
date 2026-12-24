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

    /** برنامهٔ موسیقی گوشی، حتی اگر خودش را «پخش‌کنندهٔ موسیقی» معرفی نکرده باشد. */
    fun music(context: Context): Intent? {
        val manager = context.packageManager
        fun query(category: String) = manager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(category), 0)
        val hints = listOf("music", "موسیقی", "آهنگ", "موزیک", "spotify")
        val found = query(Intent.CATEGORY_APP_MUSIC).firstOrNull()
            ?: query(Intent.CATEGORY_LAUNCHER).firstOrNull { app ->
                val label = AvaBrain.normalize(app.loadLabel(manager).toString()).lowercase()
                val id = app.activityInfo.packageName.lowercase()
                hints.any { it in label || it in id }
            }
        return found?.let { manager.getLaunchIntentForPackage(it.activityInfo.packageName) }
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
