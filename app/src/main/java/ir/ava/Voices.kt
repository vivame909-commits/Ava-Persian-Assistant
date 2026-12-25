package ir.ava

import android.content.Context
import android.content.pm.PackageManager
import java.io.File

/** یک صدا: folder نام پوشه در حافظهٔ برنامه، path جای آن در بستهٔ نصبی، model نام فایل مدل. */
class Voice(val id: String, val title: String, val pack: String,
            val folder: String, val path: String, val model: String)

object Voices {
    private fun extra(id: String, title: String) =
        Voice(id, title, "ir.ava.voice.$id", "voice-$id", "voice", "model.onnx")

    val all = listOf(
        // پوشه همان «tts» قبلی است تا کسی که هانیه را دارد دوباره نصبش نکند
        Voice("haaniye", "هانیه", "ir.ava.voice.haaniye", "tts", "voice", "model.onnx"),
        extra("amir", "امیر"),
        extra("reza", "رضا"),
        extra("ganji", "گنجی"),
        extra("gyro", "گایرو")
    )

    /** صدایی که قبلاً کپی شده یا بسته‌اش (با امضای خود آوا) نصب است. */
    fun available(context: Context) = all.filter {
        File(context.filesDir, "${it.folder}.done").exists() ||
            context.packageManager.checkSignatures(context.packageName, it.pack) ==
            PackageManager.SIGNATURE_MATCH
    }

    fun selected(context: Context): Voice {
        val id = context.getSharedPreferences("ava", Context.MODE_PRIVATE).getString("voice", null)
        val list = available(context)
        return list.firstOrNull { it.id == id } ?: list.firstOrNull() ?: all.first()
    }

    fun select(context: Context, voice: Voice) {
        context.getSharedPreferences("ava", Context.MODE_PRIVATE)
            .edit().putString("voice", voice.id).apply()
    }
}
