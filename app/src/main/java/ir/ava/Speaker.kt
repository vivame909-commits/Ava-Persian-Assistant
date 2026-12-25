package ir.ava

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.io.File
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** گفتار کاملاً آفلاین با صدای انتخاب‌شده (پیش‌فرض: هانیه). همهٔ کارها روی یک رشتهٔ جدا انجام می‌شود. */
class Speaker(private val context: Context) {
    private val executor = Executors.newSingleThreadExecutor()
    private val pending = AtomicInteger(0)
    private var tts: OfflineTts? = null
    private var loaded = ""

    val busy: Boolean get() = pending.get() > 0

    /** مدل صدا از همان ابتدا بار می‌شود تا اولین جواب دیر نشود. */
    fun preload() = enqueue { engine() }

    fun say(text: String) = enqueue {
        val engine = engine()
        // بعد از هر جمله مکث کوتاهی می‌گذاریم
        for (sentence in text.split(Regex("(?<=[.!?؟،؛])\\s+")).filter { it.isNotBlank() }) {
            val audio = engine.generate(sentence)
            play(louder(audio.samples), audio.sampleRate)
            Thread.sleep(if (sentence.last() in "،؛") 250L else 400L)
        }
    }

    // صدا را تا بیشترین حد بلند می‌کند؛ tanh جلوی خش‌دار شدن را می‌گیرد
    private fun louder(samples: FloatArray): FloatArray {
        val peak = samples.maxOfOrNull { kotlin.math.abs(it) } ?: return samples
        if (peak < 0.001f) return samples
        val drive = 2.2f
        val top = kotlin.math.tanh(drive)
        return FloatArray(samples.size) { kotlin.math.tanh(samples[it] / peak * drive) / top * 0.98f }
    }

    fun play(samples: FloatArray, sampleRate: Int) {
        if (samples.isEmpty()) return
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 4)
            .build()
        track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
        track.play()
        Thread.sleep(samples.size * 1000L / sampleRate + 100)
        track.release()
    }

    fun enqueue(work: () -> Unit) {
        if (executor.isShutdown) return
        pending.incrementAndGet()
        executor.execute {
            try {
                work()
            } catch (e: Exception) {
                Log.e("Ava", "speech failed", e)
            } finally {
                pending.decrementAndGet()
            }
        }
    }

    // اگر کاربر صدا را عوض کرده باشد، مدل تازه بار می‌شود
    private fun engine(): OfflineTts {
        val voice = Voices.selected(context)
        tts?.let {
            if (loaded == voice.id) return it
            it.release()
            tts = null
        }
        return load(voice).also {
            tts = it
            loaded = voice.id
        }
    }

    private fun load(voice: Voice): OfflineTts {
        val dir = Assets.install(context, voice.folder, voice.pack, voice.path).absolutePath
        val vits = OfflineTtsVitsModelConfig(
            // هانیه‌ای که قبلاً کپی شده، نام فایل اصلی خودش را دارد
            model = File(dir, voice.model).takeIf { it.exists() }?.path ?: "$dir/fa-haaniye_low.onnx",
            tokens = "$dir/tokens.txt",
            dataDir = "$dir/espeak-ng-data"
        )
        val model = OfflineTtsModelConfig(vits = vits, numThreads = 4)
        return OfflineTts(config = OfflineTtsConfig(model = model))
    }

    fun shutdown() {
        enqueue {
            tts?.release()
            tts = null
        }
        executor.shutdown()
    }
}
