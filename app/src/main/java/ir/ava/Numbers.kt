package ir.ava

/** عددهای فارسی (حروف یا رقم) را می‌خواند. */
object Numbers {
    private val words = mapOf(
        "صفر" to 0, "یک" to 1, "یه" to 1, "دو" to 2, "سه" to 3, "چهار" to 4, "چار" to 4,
        "پنج" to 5, "شش" to 6, "شیش" to 6, "هفت" to 7, "هشت" to 8, "نه" to 9, "ده" to 10,
        "یازده" to 11, "دوازده" to 12, "سیزده" to 13, "چهارده" to 14, "پانزده" to 15,
        "پونزده" to 15, "شانزده" to 16, "شونزده" to 16, "هفده" to 17, "هیفده" to 17,
        "هجده" to 18, "هیجده" to 18, "نوزده" to 19, "بیست" to 20, "سی" to 30,
        "چهل" to 40, "پنجاه" to 50, "شصت" to 60, "هفتاد" to 70, "هشتاد" to 80,
        "نود" to 90, "صد" to 100, "ربع" to 15, "نیم" to 30
    )

    private fun value(word: String): Int? =
        words[word] ?: word.map { c ->
            when (c) {
                in '۰'..'۹' -> '0' + (c - '۰')
                in '٠'..'٩' -> '0' + (c - '٠')
                else -> c
            }
        }.joinToString("").toIntOrNull()

    /** عددی که از خانهٔ start شروع می‌شود: (مقدار، خانهٔ بعد از عدد) */
    fun read(list: List<String>, start: Int): Pair<Int, Int>? {
        var total = value(list.getOrNull(start) ?: return null) ?: return null
        var next = start + 1
        // «بیست و پنج»
        while (list.getOrNull(next) == "و") {
            val more = list.getOrNull(next + 1)?.let { value(it) } ?: break
            if (total < 20 || more >= 10) break
            total += more
            next += 2
        }
        return total to next
    }
}
