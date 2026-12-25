package ir.ava

import android.content.ContentUris
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.view.KeyEvent
import android.net.Uri
import android.os.BatteryManager
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.MediaStore

data class Contact(val name: String, val number: String)

/** کار با بخش‌های گوشی: مخاطبان، موسیقی، چراغ قوه، باتری و صدا. */
class Device(private val context: Context) {
    private var player: MediaPlayer? = null
    private var songs: List<Uri> = emptyList()
    private var index = 0

    /** آیا خود آوا (نه برنامهٔ دیگر) آهنگ پخش می‌کند؟ */
    val musicPlaying: Boolean get() = player != null

    val otherMusicPlaying: Boolean
        get() = context.getSystemService(AudioManager::class.java).isMusicActive

    /** مثل دکمهٔ هدفون: برنامهٔ موسیقی گوشی را کنترل می‌کند. */
    fun mediaKey(code: Int) {
        val audio = context.getSystemService(AudioManager::class.java)
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    @Synchronized
    fun pauseOwn() {
        player?.pause()
    }

    @Synchronized
    fun resumeOwn() {
        player?.start()
    }

    @Synchronized
    fun seekOwn(seconds: Int) {
        player?.let { it.seekTo((it.currentPosition + seconds * 1000).coerceIn(0, it.duration)) }
    }

    @Synchronized
    fun previousSong() {
        if (songs.isEmpty()) return
        index = (index + songs.size - 1) % songs.size
        start()
    }

    fun findContact(spoken: String): Contact? {
        val wanted = AvaBrain.normalize(spoken)
        if (wanted.isEmpty()) return null
        var partial: Contact? = null
        context.contentResolver.query(
            Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(0) ?: continue
                val number = cursor.getString(1) ?: continue
                val clean = AvaBrain.normalize(name)
                if (clean == wanted) return Contact(name, number)
                if (partial == null && wanted.split(" ").all { it in clean.split(" ") }) {
                    partial = Contact(name, number)
                }
            }
        }
        return partial
    }

    /** آهنگ‌های داخل گوشی را به ترتیب تصادفی پخش می‌کند. */
    fun playMusic(): Boolean {
        val found = mutableListOf<Uri>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        context.contentResolver.query(
            collection, arrayOf(MediaStore.Audio.Media._ID),
            "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                found.add(ContentUris.withAppendedId(collection, cursor.getLong(0)))
            }
        }
        if (found.isEmpty()) return false
        songs = found.shuffled()
        index = 0
        start()
        return true
    }

    @Synchronized
    fun nextSong() {
        if (songs.isEmpty()) return
        index = (index + 1) % songs.size
        start()
    }

    @Synchronized
    private fun start() {
        player?.release()
        player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
            )
            setDataSource(context, songs[index])
            setOnCompletionListener { nextSong() }
            prepare()
            start()
        }
    }

    @Synchronized
    fun stopMusic() {
        player?.release()
        player = null
    }

    /** هنگام گوش دادن یا حرف زدن، موسیقی آرام می‌شود. */
    @Synchronized
    fun duck(quiet: Boolean) {
        val level = if (quiet) 0.08f else 1f
        player?.setVolume(level, level)
    }

    fun torch(on: Boolean): Boolean {
        val manager = context.getSystemService(CameraManager::class.java)
        val id = manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it)
                .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return false
        manager.setTorchMode(id, on)
        return true
    }

    fun battery(): Int = context.getSystemService(BatteryManager::class.java)
        .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

    fun volume(up: Boolean) {
        val audio = context.getSystemService(AudioManager::class.java)
        val direction = if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        repeat(2) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        }
    }
}
