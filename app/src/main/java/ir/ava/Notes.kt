package ir.ava

import android.content.Context
import java.io.File

/** time صفر یعنی یادداشت قدیمی که تاریخش ذخیره نشده است. */
data class Note(val time: Long, val text: String)

/** یادداشت‌ها در حافظهٔ خصوصی برنامه، هر خط «زمان<tab>متن». */
class Notes(context: Context) {
    private val file = File(context.filesDir, "notes.txt")

    fun add(text: String) = file.appendText(
        "${System.currentTimeMillis()}\t${text.replace('\n', ' ').replace('\t', ' ')}\n")

    fun list(): List<Note> =
        if (!file.exists()) emptyList()
        else file.readLines().filter { it.isNotBlank() }.map {
            val tab = it.indexOf('\t')
            if (tab < 0) Note(0, it)
            else Note(it.substring(0, tab).toLongOrNull() ?: 0, it.substring(tab + 1))
        }

    fun all(): List<String> = list().map { it.text }

    /** number از ۱ شروع می‌شود. */
    fun delete(number: Int) {
        val rest = list().filterIndexed { i, _ -> i != number - 1 }
        file.writeText(rest.joinToString("") { "${it.time}\t${it.text}\n" })
    }

    fun clear() {
        file.delete()
    }
}
