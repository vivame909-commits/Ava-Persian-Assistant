package ir.ava

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.AssetManager
import java.io.File

/** پوشهٔ مدل را یک بار از بستهٔ «داده‌های آوا» به حافظهٔ برنامه کپی می‌کند. */
object Assets {
    private const val DATA = "ir.ava.data"

    @Synchronized
    fun install(context: Context, name: String): File {
        val target = File(context.filesDir, name)
        val done = File(context.filesDir, "$name.done")
        if (done.exists()) return target
        val source = dataAssets(context)
        target.deleteRecursively()
        copy(source, name, target)
        done.createNewFile()
        return target
    }

    private fun dataAssets(context: Context): AssetManager {
        // فقط بسته‌ای پذیرفته می‌شود که با همان امضای آوا ساخته شده باشد
        val same = context.packageManager.checkSignatures(context.packageName, DATA)
        check(same == PackageManager.SIGNATURE_MATCH) { "اول برنامهٔ «داده‌های آوا» را نصب کنید" }
        return context.createPackageContext(DATA, 0).assets
    }

    private fun copy(source: AssetManager, path: String, target: File) {
        val children = source.list(path).orEmpty()
        if (children.isEmpty()) {
            source.open(path).use { input ->
                target.outputStream().use { input.copyTo(it) }
            }
        } else {
            target.mkdirs()
            children.forEach { copy(source, "$path/$it", File(target, it)) }
        }
    }
}
