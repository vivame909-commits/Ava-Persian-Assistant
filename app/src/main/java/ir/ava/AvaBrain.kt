package ir.ava

import android.icu.text.SimpleDateFormat
import android.icu.util.ULocale
import java.util.Date

enum class Action { NONE, START_RECORDING, STOP_RECORDING, PLAY_LAST }

data class Reply(val speech: String, val action: Action = Action.NONE)

/** فرمان‌ها و جواب‌های آوا. برای افزودن فرمان تازه، یک شاخه به when اضافه کن. */
object AvaBrain {
    fun normalize(text: String): String =
        text.replace('ي', 'ی').replace('ك', 'ک').replace('\u200c', ' ').trim()

    fun reply(command: String): Reply {
        val text = normalize(command)
        val words = text.split(" ")
        return when {
            "توقف" in words || "تمام" in words ->
                Reply("ضبط تمام شد.", Action.STOP_RECORDING)
            "پخش" in words -> Reply("آخرین ضبط را پخش می‌کنم.", Action.PLAY_LAST)
            "ضبط" in words -> Reply("ضبط را شروع می‌کنم.", Action.START_RECORDING)
            "ساعت" in words -> Reply("ساعت ${format("H")} و ${format("m")} دقیقه است.")
            "تاریخ" in words || "امروز" in words ->
                Reply("امروز ${format("EEEE d MMMM y")} است.")
            "سلام" in words -> Reply("سلام. من آوا هستم. چه کمکی از من برمی‌آید؟")
            "خداحافظ" in words -> Reply("خداحافظ. روز خوبی داشته باشید.")
            else -> Reply("متوجه نشدم. دوباره بگویید.")
        }
    }

    private fun format(pattern: String): String =
        SimpleDateFormat(pattern, ULocale("fa_IR@calendar=persian;numbers=latn")).format(Date())
}
