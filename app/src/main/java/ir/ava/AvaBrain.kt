package ir.ava

import android.icu.util.Calendar
import android.icu.util.ULocale

sealed class Command {
    object Time : Command()
    /** offset: ۱ فردا، ۱- دیروز */
    data class Date(val offset: Int) : Command()
    object Hello : Command()
    object Bye : Command()
    object Help : Command()
    object Battery : Command()
    object Record : Command()
    object PlayLast : Command()
    object PlayMusic : Command()
    object NextMusic : Command()
    object PreviousMusic : Command()
    object PauseMusic : Command()
    object ResumeMusic : Command()
    object OpenMusic : Command()
    object Stop : Command()
    object Unknown : Command()
    /** ثانیه؛ منفی یعنی عقب */
    data class Seek(val seconds: Int) : Command()
    data class Back(val toAva: Boolean) : Command()
    object ChooseMusicApp : Command()
    /** name خالی یعنی فهرست پلی‌لیست‌ها */
    data class Playlist(val name: String) : Command()
    /** name خالی یعنی صدای بعدی */
    data class ChangeVoice(val name: String?) : Command()
    data class Torch(val on: Boolean) : Command()
    data class Volume(val up: Boolean) : Command()
    data class Call(val name: String) : Command()
    data class Sms(val name: String) : Command()
    data class OpenApp(val name: String) : Command()
    data class AddNote(val text: String) : Command()
    object ReadNotes : Command()
    object ClearNotes : Command()
    object NoteHelp : Command()
    /** number: ۱- آخری */
    data class DeleteNote(val number: Int) : Command()
    data class ReadNote(val number: Int) : Command()
    data class OpenNotes(val cards: Boolean) : Command()
    /** number: ۰ یعنی گفته نشده */
    data class ReadCard(val number: Int) : Command()
    data class SendCard(val number: Int, val name: String) : Command()
    /** minutes: «ده دقیقه دیگه» ، hour و minute: «ساعت هشت و نیم» */
    data class Reminder(val minutes: Int?, val hour: Int?, val minute: Int, val message: String) : Command()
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
        val voice = listOf("هانیه", "امیر", "رضا", "گنجی", "گایرو").firstOrNull { it in words }
        val change = has("عوض", "تغییر") && has("صدا", "صدای", "صدات", "صداتو", "صدارو")
        if (change || (voice != null && has("صدای") && words.size <= 4)) return Command.ChangeVoice(voice)
        // یادداشت و یادآور اول بررسی می‌شوند، چون متنشان هر کلمه‌ای می‌تواند داشته باشد
        if (words.any { it.startsWith("یادداشت") }) return note(words)
        if (has("یادم", "یادآوری", "یادآور", "خبرم", "بیدارم")) return reminder(words)
        if (has("کارت", "کارتم", "کارتها", "کارتهای", "کارتهام") &&
            has("شماره", "بفرست", "پیامک", "لیست", "فهرست", "باز", "بخوان", "بخون")) return card(words)
        if (has("برگرد", "برگردی") || (has("بر") && has("گرد"))) {
            if (!has("عقب", "جلو", "ثانیه", "دقیقه")) {
                return Command.Back(has("خودت", "خانه", "اول", "اصلی"))
            }
        }
        if (has("جلو", "عقب") &&
            (music || has("ببر", "برو", "بزن", "بکش", "برگرد", "ثانیه", "دقیقه"))) {
            return seek(words)
        }
        // «پلی لیست» را تشخیص گفتار درست نمی‌شنود (پلیس، کلیه نیست)؛ «فهرست پخش» را خوب می‌شنود
        if (has("پلیلیست") || (has("پلی", "پلای") && has("لیست")) ||
            (has("فهرست") && has("پخش", "آهنگ")) ||
            (has("پلیس") && has("با", "ها", "پخش")) || (has("کلیه") && has("نیست"))) {
            val skip = setOf("پلی", "پلای", "لیست", "پلیلیست", "فهرست", "آهنگ", "پلیس", "با", "کلیه", "نیست", "ها", "های", "هام", "هامو", "رو", "را",
                "پخش", "کن", "بگو", "بیار", "بخوان", "بخون", "نشان", "نشون", "بده", "من", "لطفا",
                "بذار", "بزار", "باز", "کدام", "کدوم", "از", "برنامه", "موسیقی")
            return Command.Playlist(words.filter { it !in skip }.joinToString(" "))
        }
        if (music && has("برنامه", "برنامه ها", "برنامههای") &&
            has("لیست", "فهرست", "انتخاب", "عوض", "تغییر")) return Command.ChooseMusicApp
        if (has("برو") && !has("بعدی", "قبلی")) {
            val skip = setOf("برو", "به", "تو", "توی", "داخل", "صفحه", "برنامه", "رو", "را", "لطفا")
            val target = words.filter { it !in skip }.joinToString(" ")
            if (target == "خودت" || target == "خانه") return Command.Back(true)
            if (target.isNotEmpty()) return Command.OpenApp(target)
        }
        if (has("باز") && !music) {
            val skip = setOf("باز", "کن", "رو", "را", "برنامه", "لطفا")
            return Command.OpenApp(words.filter { it !in skip }.joinToString(" "))
        }
        return when {
            has("پیامک", "پیام") || (has("اس") && has("ام")) -> Command.Sms(name())
            has("زنگ", "تماس") -> Command.Call(name())
            has("چراغ") -> Command.Torch(!has("خاموش"))
            has("بعدی") -> Command.NextMusic
            has("قبلی") -> Command.PreviousMusic
            has("مکث") || (has("نگه") && has("دار", "دارش")) -> Command.PauseMusic
            has("ادامه") -> Command.ResumeMusic
            music && has("باز") -> Command.OpenMusic
            has("توقف", "تمام", "قطع", "ساکت", "بسه") -> Command.Stop
            music -> if (has("خاموش")) Command.Stop else Command.PlayMusic
            has("ضبط") -> if (has("پخش")) Command.PlayLast else Command.Record
            has("پخش") -> Command.PlayLast
            has("ساعت") -> Command.Time
            has("تاریخ", "چندم", "چندمه", "امروز") ||
                (has("فردا", "پسفردا", "دیروز", "پریروز") && has("چند", "چنده", "چه", "روزی", "شنبه")) ->
                Command.Date(when {
                    has("پسفردا") || (has("پس") && has("فردا")) -> 2
                    has("فردا") -> 1
                    has("پریروز") -> -2
                    has("دیروز") -> -1
                    else -> 0
                })
            has("باتری", "شارژ") -> Command.Battery
            has("صدا", "صدات") && has("بلند", "زیاد") -> Command.Volume(true)
            has("صدا", "صدات") && has("کم", "آرام", "یواش") -> Command.Volume(false)
            has("سلام") -> Command.Hello
            has("خداحافظ") -> Command.Bye
            has("کمک", "راهنما") -> Command.Help
            else -> Command.Unknown
        }
    }

    private fun seek(words: List<String>): Command {
        var amount = 10
        for (i in words.indices) {
            val n = Numbers.read(words, i) ?: continue
            amount = if (words.getOrNull(n.second) == "دقیقه") n.first * 60 else n.first
            break
        }
        return Command.Seek(if ("عقب" in words) -amount else amount)
    }

    /** «شماره دو»، «دو»، «دومی» → ۲ */
    fun choice(text: String): Int? {
        val words = normalize(text).split(" ").filter { it != "شماره" && it != "شمارهی" }
        val ordinals = listOf("اول", "دوم", "سوم", "چهارم", "پنجم", "ششم", "هفتم", "هشتم", "نهم")
        words.forEachIndexed { i, word ->
            val at = ordinals.indexOfFirst { word == it || word == it + "ی" || word == it + "ش" }
            if (at >= 0) return at + 1
            Numbers.read(words, i)?.let { return it.first }
        }
        return null
    }

    private val reading = setOf("بخوان", "بخون", "بگو")
    private val removing = setOf("پاک", "حذف")

    /** شمارهٔ گفته‌شده؛ ۱- یعنی آخری («آخر»، «قبلی»)، ۰ یعنی گفته نشده. */
    private fun index(words: List<String>): Int {
        if (words.any { it in setOf("آخر", "آخری", "آخرین", "قبلی") }) return -1
        val ordinals = listOf("اول", "دوم", "سوم", "چهارم", "پنجم", "ششم", "هفتم", "هشتم", "نهم", "دهم")
        for (i in words.indices) {
            val at = ordinals.indexOfFirst { words[i] == it || words[i] == it + "ی" }
            if (at >= 0) return at + 1
            if (words[i] != "یه") Numbers.read(words, i)?.let { return it.first }
        }
        return 0
    }

    private fun note(words: List<String>): Command {
        val at = words.indexOfFirst { it.startsWith("یادداشت") }
        val after = words.drop(at + 1)
        // «یادداشت کن ...» همیشه یعنی یادداشت تازه، هر چه در متنش باشد
        val writing = after.firstOrNull() in setOf("کن", "بردار", "بنویس")
        if (!writing) {
            val number = index(words)
            val many = words.any { it in setOf("همه", "تمام", "ها", "هارو", "هامو") } ||
                words[at] in setOf("یادداشتها", "یادداشتهارو", "یادداشتهام")
            if (words.any { it in removing }) {
                return if (number == 0 && many) Command.ClearNotes
                else Command.DeleteNote(if (number == 0) -1 else number)
            }
            if (words.any { it in reading }) {
                return if (number == 0) Command.ReadNotes else Command.ReadNote(number)
            }
            val show = setOf("ها", "هارو", "رو", "را", "باز", "کن", "نشان", "نشون", "بده", "بیار",
                "صفحه", "لیست", "فهرست", "هام", "هامو", "من")
            if (after.all { it in show } && (after.isNotEmpty() || at > 0 || words[at] != "یادداشت")) {
                return Command.OpenNotes(cards = false)
            }
        }
        // فقط با «یادداشت کن / بنویس / بردار» ضبط یادداشت شروع می‌شود
        if (!writing && words.getOrNull(at - 1) != "بنویس") return Command.NoteHelp
        var rest = after
        while (rest.firstOrNull() in setOf("کن", "بردار", "بنویس", "که")) rest = rest.drop(1)
        return Command.AddNote(rest.joinToString(" "))
    }

    private fun card(words: List<String>): Command {
        val number = index(words)
        if (words.any { it in setOf("پیامک", "پیام", "بفرست", "اس") }) {
            // نام مخاطب بعد از «به» یا «برای» می‌آید
            val at = words.indexOfLast { it == "به" || it == "برای" }
            val skip = setOf("شماره", "کارت", "رو", "را", "پیامک", "پیام", "کن", "بده", "بفرست",
                "اس", "ام", "و", "لطفا", "یک", "دو", "سه", "چهار", "پنج", "اول", "دوم", "سوم")
            val name = if (at < 0) emptyList() else words.drop(at + 1).filter { it !in skip }
            // عدد داخل نام مخاطب شمارهٔ کارت حساب نمی‌شود
            val which = if (at < 0) number else index(words.filter { it !in name })
            return Command.SendCard(which, name.joinToString(" "))
        }
        if (words.any { it in reading }) return Command.ReadCard(number)
        return Command.OpenNotes(cards = true)
    }

    private fun reminder(words: List<String>): Command {
        var minutes: Int? = null
        var hour: Int? = null
        var minute = 0
        val used = mutableSetOf<Int>()
        var i = 0
        while (i < words.size) {
            if (words[i] == "ساعت") {
                // «ساعت هشت و نیم»
                val h = Numbers.read(words, i + 1)
                if (h != null && h.first < 24) {
                    hour = h.first
                    var end = h.second
                    if (words.getOrNull(end) == "و") {
                        Numbers.read(words, end + 1)?.let { minute = it.first % 60; end = it.second }
                    }
                    if (words.getOrNull(end) == "دقیقه") end++
                    used.addAll(i until end)
                    i = end
                    continue
                }
            }
            // «یه ربع دیگه»
            if (words[i] == "ربع" && words.getOrNull(i + 1) != "ساعت") {
                minutes = (minutes ?: 0) + 15
                used.add(i)
                i++
                continue
            }
            val n = Numbers.read(words, i)
            if (n != null) {
                var unit = n.second
                val half = words.getOrNull(unit) == "و" && words.getOrNull(unit + 1) == "نیم"
                if (half) unit += 2
                val factor = when (words.getOrNull(unit)) {
                    "دقیقه" -> 1
                    "ساعت" -> 60
                    else -> 0
                }
                if (factor > 0) {
                    // «نیم ساعت» و «ربع ساعت» یعنی ۳۰ و ۱۵ دقیقه
                    val part = factor == 60 && (words[i] == "نیم" || words[i] == "ربع")
                    var amount = if (part) n.first else n.first * factor
                    if (half) amount += factor / 2
                    var end = unit + 1
                    // «یک ساعت و نیم»
                    if (words.getOrNull(end) == "و") {
                        val extra = words.getOrNull(end + 1)
                        if (factor == 60 && (extra == "نیم" || extra == "ربع")) {
                            amount += if (extra == "نیم") 30 else 15
                            end += 2
                        }
                    }
                    minutes = (minutes ?: 0) + amount
                    used.addAll(i until end)
                    i = end
                    continue
                }
            }
            i++
        }
        val filler = setOf("یادم", "بنداز", "بیانداز", "بینداز", "یادآوری", "یادآور", "خبرم",
            "بیدارم", "کن", "بده", "دیگه", "دیگر", "بعد", "که", "تا", "لطفا", "یک", "یه", "و")
        val message = words.filterIndexed { index, w -> index !in used && w !in filler }
            .joinToString(" ")
        return Command.Reminder(minutes, hour, minute, message)
    }

    fun time(): String {
        val now = Calendar.getInstance()
        val hour = now.get(Calendar.HOUR_OF_DAY)
        val minute = now.get(Calendar.MINUTE)
        return if (minute == 0) "ساعت $hour است." else "ساعت $hour و $minute دقیقه است."
    }

    /** مثلاً «جمعه چهارمِ دی‌ماهِ هزارُ چهارصدُ پنج» */
    fun date(offset: Int = 0): String {
        val now = Calendar.getInstance(ULocale("fa_IR@calendar=persian"))
        now.add(Calendar.DAY_OF_MONTH, offset)
        return dateText(now.get(Calendar.DAY_OF_WEEK) - 1, now.get(Calendar.DAY_OF_MONTH),
            now.get(Calendar.MONTH), now.get(Calendar.YEAR))
    }

    fun dateText(weekday: Int, day: Int, month: Int, year: Int): String {
        val days = listOf("یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه", "شنبه")
        val months = listOf("فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
            "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند")
        return "${days[weekday]} ${ordinal(day)} ${months[month]}‌ماهِ ${spell(year).replace(" و ", "ُ ")}"
    }

    fun spell(n: Int): String {
        val small = listOf("صفر", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه", "ده",
            "یازده", "دوازده", "سیزده", "چهارده", "پانزده", "شانزده", "هفده", "هجده", "نوزده")
        val tens = listOf("بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود")
        val hundreds = listOf("صد", "دویست", "سیصد", "چهارصد", "پانصد", "ششصد", "هفتصد", "هشتصد", "نهصد")
        fun join(head: String, rest: Int) = if (rest == 0) head else "$head و ${spell(rest)}"
        return when {
            n < 20 -> small[n]
            n < 100 -> join(tens[n / 10 - 2], n % 10)
            n < 1000 -> join(hundreds[n / 100 - 1], n % 100)
            else -> join(if (n / 1000 == 1) "هزار" else "${spell(n / 1000)} هزار", n % 1000)
        }
    }

    private fun ordinal(day: Int): String = when {
        day == 1 -> "اولِ"
        day == 3 -> "سومِ"
        day == 23 -> "بیست و سومِ"
        day == 30 -> "سی‌اُمِ"
        else -> "${spell(day)}مِ"
    }
}
