package ir.ava

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.AssetManager
import java.io.File

/** پوشهٔ مدل را یک بار از بستهٔ نصبی داده یا صدا به حافظهٔ برنامه کپی می‌کند. */
object Assets {
    const val DATA = "ir.ava.data"

    @Synchronized
    fun install(context: Context, name: String, pack: String = DATA, path: String = name): File {
        val target = File(context.filesDir, name)
        val done = File(context.filesDir, "$name.done")
        if (done.exists()) return target
        val source = packAssets(context, pack)
        target.deleteRecursively()
        copy(source, path, target)
        done.createNewFile()
        return target
    }

    private fun packAssets(context: Context, pack: String): AssetManager {
        // فقط بسته‌ای پذیرفته می‌شود که با همان امضای آوا ساخته شده باشد
        val same = context.packageManager.checkSignatures(context.packageName, pack)
        check(same == PackageManager.SIGNATURE_MATCH) {
            if (pack == DATA) "اول برنامهٔ «داده‌های آوا» را نصب کنید" else "اول یک بستهٔ صدا نصب کنید"
        }
        return context.createPackageContext(pack, 0).assets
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
