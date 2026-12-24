package ir.ava

import android.icu.util.Calendar
import android.icu.util.ULocale

sealed class Command {
    object Time : Command()
    object Date : Command()
    object Hello : Command()
    object Bye : Command()
    object Help : Command()
    object Battery : Command()
    object Record : Command()
    object PlayLast : Command()
    object PlayMusic : Command()
    object NextMusic : Command()
    object Stop : Command()
    object Unknown : Command()
    data class Torch(val on: Boolean) : Command()
    data class Volume(val up: Boolean) : Command()
    data class Call(val name: String) : Command()
    data class Sms(val name: String) : Command()
}

/** تشخیص فرمان از روی متن. برای فرمان تازه، یک شاخه به when اضافه کن. */
object AvaBrain {
    private val filler = setOf(
        "به", "با", "زنگ", "بزن", "تماس", "بگیر", "پیامک", "پیام", "اس", "ام",
        "بده", "بفرست", "بنویس", "کن", "لطفا", "برای", "یک", "یه"
    )

    fun normalize(text: String): String =
        text.replace('ي', 'ی').replace('ك', 'ک').replace('\u200c', ' ').trim()

    fun parse(command: String): Command {
        val words = normalize(command).split(" ").filter { it.isNotBlank() }
        fun has(vararg keys: String) = keys.any { it in words }
        fun name() = words.filter { it !in filler }.joinToString(" ")
        val music = has("موسیقی", "آهنگ", "موزیک", "اهنگ")
        return when {
            has("پیامک", "پیام") || (has("اس") && has("ام")) -> Command.Sms(name())
            has("زنگ", "تماس") -> Command.Call(name())
            has("چراغ") -> Command.Torch(!has("خاموش"))
            has("بعدی") -> Command.NextMusic
            has("توقف", "تمام", "قطع", "ساکت", "بسه") -> Command.Stop
            music -> if (has("خاموش")) Command.Stop else Command.PlayMusic
            has("ضبط") -> if (has("پخش")) Command.PlayLast else Command.Record
            has("پخش") -> Command.PlayLast
            has("ساعت") -> Command.Time
            has("تاریخ", "چندم", "چندمه", "امروز") -> Command.Date
            has("باتری", "شارژ") -> Command.Battery
            has("صدا", "صدات") && has("بلند", "زیاد") -> Command.Volume(true)
            has("صدا", "صدات") && has("کم", "آرام", "یواش") -> Command.Volume(false)
            has("سلام") -> Command.Hello
            has("خداحافظ") -> Command.Bye
            has("کمک", "راهنما") -> Command.Help
            else -> Command.Unknown
        }
    }

    fun time(): String {
        val now = Calendar.getInstance()
        val hour = now.get(Calendar.HOUR_OF_DAY)
        val minute = now.get(Calendar.MINUTE)
        return if (minute == 0) "ساعت $hour است." else "ساعت $hour و $minute دقیقه است."
    }

    fun date(): String {
        val now = Calendar.getInstance(ULocale("fa_IR@calendar=persian"))
        val days = listOf("یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه", "شنبه")
        val months = listOf("فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
            "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند")
        return "امروز ${days[now.get(Calendar.DAY_OF_WEEK) - 1]}، " +
            "${now.get(Calendar.DAY_OF_MONTH)} ${months[now.get(Calendar.MONTH)]} " +
            "${now.get(Calendar.YEAR)} است."
    }
}
