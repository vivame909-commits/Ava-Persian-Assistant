package ir.ava

import android.content.Context
import java.io.File

/** پوشهٔ مدل را یک بار از داخل APK به حافظهٔ برنامه کپی می‌کند. */
object Assets {
    @Synchronized
    fun install(context: Context, name: String): File {
        val target = File(context.filesDir, name)
        val done = File(context.filesDir, "$name.done")
        if (done.exists()) return target
        target.deleteRecursively()
        copy(context, name, target)
        done.createNewFile()
        return target
    }

    private fun copy(context: Context, path: String, target: File) {
        val children = context.assets.list(path).orEmpty()
        if (children.isEmpty()) {
            context.assets.open(path).use { input ->
                target.outputStream().use { input.copyTo(it) }
            }
        } else {
            target.mkdirs()
            children.forEach { copy(context, "$path/$it", File(target, it)) }
        }
    }
}
