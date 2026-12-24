package ir.ava

import android.content.Context
import java.io.File

/** یادداشت‌ها در حافظهٔ خصوصی برنامه، هر خط یک یادداشت. */
class Notes(context: Context) {
    private val file = File(context.filesDir, "notes.txt")

    fun add(text: String) = file.appendText(text.replace('\n', ' ') + "\n")

    fun all(): List<String> =
        if (file.exists()) file.readLines().filter { it.isNotBlank() } else emptyList()

    fun clear() {
        file.delete()
    }
}
