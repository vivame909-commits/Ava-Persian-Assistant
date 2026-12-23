package ir.ava

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AvaService : Service() {
    companion object {
        const val ACTION_START = "ir.ava.START"
        const val ACTION_LISTEN = "ir.ava.LISTEN"
        const val ACTION_SAY = "ir.ava.SAY"
        const val EXTRA_TEXT = "text"
        private const val CHANNEL = "ava"
        private const val RATE = 16000

        @Volatile
        var onStatus: ((String) -> Unit)? = null
    }

    @Volatile private var running = false
    @Volatile private var listenUntil = 0L
    private var worker: Thread? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private lateinit var speaker: Speaker

    // فقط رشتهٔ شنیدن از این متغیر استفاده می‌کند
    private var wav: WavWriter? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        speaker = Speaker(applicationContext)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "آوا", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = notification("آوا روشن است")
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(1, notification)
        }
        if (!running) {
            running = true
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ava:listen")
                .also { it.acquire(4 * 60 * 60 * 1000L) }
            worker = Thread({ listen() }, "ava-listen").also { it.start() }
        }
        when (intent?.action) {
            ACTION_LISTEN -> {
                listenUntil = SystemClock.elapsedRealtime() + 15000
                status("بگویید، گوش می‌دهم")
            }
            ACTION_SAY -> intent.getStringExtra(EXTRA_TEXT)?.let { speaker.say(it) }
        }
        return START_NOT_STICKY
    }

    private fun listen() {
        var model: Model? = null
        var recognizer: Recognizer? = null
        var mic: AudioRecord? = null
        try {
            status("در حال آماده‌سازی. بار اول کمی طول می‌کشد.")
            model = Model(Assets.install(applicationContext, "stt").absolutePath)
            recognizer = Recognizer(model, RATE.toFloat())
            val size = maxOf(AudioRecord.getMinBufferSize(
                RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT) * 2, RATE)
            mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
            check(mic.state == AudioRecord.STATE_INITIALIZED) { "میکروفن آماده نشد" }
            mic.startRecording()
            status("آماده‌ام. بگویید: آوا، ساعت چنده")
            val buffer = ByteArray(4096)
            var muted = false
            var blocks = 0
            var peak = 0
            var lastHeard = "هیچ"
            // آیا جمله‌ای که الان گفته می‌شود بعد از زدن «صحبت کن» شروع شده است؟
            var inWindow = false
            while (running) {
                val count = mic.read(buffer, 0, buffer.size)
                check(count >= 0) { "خطای میکروفن: $count" }
                // وقتی آوا حرف می‌زند، صدای خودش را نشنود و ضبط نکند
                if (speaker.busy) {
                    muted = true
                    continue
                }
                if (muted) {
                    recognizer.reset()
                    muted = false
                    if (listenUntil > 0) listenUntil = SystemClock.elapsedRealtime() + 15000
                }
                wav?.write(buffer, count)
                // بلندی صدای میکروفن، برای پیدا کردن مشکل
                for (i in 0 until count - 1 step 2) {
                    val sample = (buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xff)
                    peak = maxOf(peak, kotlin.math.abs(sample))
                }
                if (recognizer.acceptWaveForm(buffer, count)) {
                    val heard = JSONObject(recognizer.result).optString("text")
                    if (heard.isNotBlank()) {
                        lastHeard = heard
                        status("شنیدم: $heard")
                        handle(heard, inWindow)
                    }
                    inWindow = false
                } else {
                    val partial = JSONObject(recognizer.partialResult).optString("partial")
                    if (partial.isNotBlank() && SystemClock.elapsedRealtime() < listenUntil) {
                        inWindow = true
                    }
                    if (++blocks >= 8) {
                        val now = partial.ifBlank { lastHeard }
                        status("میکروفن: ${peak * 100 / 32768}٪ | شنیده: $now")
                        blocks = 0
                        peak = 0
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("Ava", "listening failed", e)
            status("خطا: ${e.message}")
        } finally {
            wav?.close()
            wav = null
            mic?.release()
            recognizer?.close()
            model?.close()
        }
    }

    private fun handle(heard: String, inWindow: Boolean) {
        val text = AvaBrain.normalize(heard)
        if (text.isEmpty()) return
        val words = text.split(" ")
        val names = setOf("آوا", "اوا", "آوای")
        val woke = words.any { it in names }
        val pushed = inWindow || SystemClock.elapsedRealtime() < listenUntil
        if (!woke && !pushed) return
        val command = words.filter { it !in names }.joinToString(" ")
        // هنگام ضبط، فقط فرمان توقف پذیرفته می‌شود
        if (wav != null && !("توقف" in words || "تمام" in words)) return
        if (command.isEmpty()) {
            listenUntil = SystemClock.elapsedRealtime() + 15000
            speaker.say("بله؟")
            return
        }
        listenUntil = 0
        val reply = AvaBrain.reply(command)
        when (reply.action) {
            Action.START_RECORDING -> {
                speaker.say(reply.speech)
                wav = WavWriter(File(recordings(), "${System.currentTimeMillis()}.wav"), RATE)
            }
            Action.STOP_RECORDING -> {
                val wasRecording = wav != null
                wav?.close()
                wav = null
                speaker.say(if (wasRecording) reply.speech else "چیزی ضبط نمی‌شد.")
            }
            Action.PLAY_LAST -> playLast(reply.speech)
            Action.NONE -> speaker.say(reply.speech)
        }
    }

    private fun recordings(): File =
        File(getExternalFilesDir(null) ?: filesDir, "recordings").apply { mkdirs() }

    private fun playLast(announce: String) {
        val last = recordings().listFiles()?.maxByOrNull { it.name }
        if (last == null || last.length() <= 44) {
            speaker.say("هنوز ضبطی ندارید.")
            return
        }
        speaker.say(announce)
        speaker.enqueue {
            val bytes = last.readBytes()
            val pcm = ByteBuffer.wrap(bytes, 44, bytes.size - 44)
                .order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            speaker.play(FloatArray(pcm.remaining()) { pcm.get(it) / 32768f }, RATE)
        }
    }

    private fun status(message: String) {
        if (!running) return
        onStatus?.invoke(message)
        getSystemService(NotificationManager::class.java).notify(1, notification(message))
    }

    private fun notification(message: String): Notification =
        Notification.Builder(this, CHANNEL)
            .setContentTitle("آوا")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()

    override fun onDestroy() {
        running = false
        worker?.join(1500)
        speaker.shutdown()
        wakeLock?.let { if (it.isHeld) it.release() }
        getSystemService(NotificationManager::class.java).cancel(1)
        super.onDestroy()
    }
}
