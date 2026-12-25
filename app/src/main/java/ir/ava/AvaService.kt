package ir.ava

import android.app.Notification
import android.app.NotificationChannel
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Calendar
import java.util.concurrent.ConcurrentLinkedQueue

/** صفحهٔ برنامه، وقتی روی صفحه دیده می‌شود. */
interface AvaScreen {
    fun status(message: String)
    fun heard(text: String)
    fun level(value: Float, listening: Boolean)
    fun open(intent: Intent)
    fun voiceChanged()
    fun choicesChanged()
}

class AvaService : Service() {
    companion object {
        /** صفحهٔ یادداشت‌ها با تغییر صوتی دوباره ساخته می‌شود. */
        @Volatile var notesChanged: (() -> Unit)? = null
        const val ACTION_START = "ir.ava.START"
        const val ACTION_LISTEN = "ir.ava.LISTEN"
        const val ACTION_SAY = "ir.ava.SAY"
        const val ACTION_COMMAND = "ir.ava.COMMAND"
        const val EXTRA_TEXT = "text"
        private const val CHANNEL = "ava"
        private const val RATE = 16000
        private const val WINDOW = 12000L
        private val NAMES = setOf("آوا", "اوا", "آوای")
        // تشخیص گفتار گاهی «آوا» را این‌طور می‌شنود؛ فقط اولِ جمله پذیرفته می‌شوند
        private val ALIKE = setOf("آبا", "آقا", "اقا", "ابا")

        @Volatile
        var screen: AvaScreen? = null

        @Volatile
        var instance: AvaService? = null
    }

    /** گفتگوی دو مرحله‌ای: تأیید تماس یا گرفتن متن پیامک. */
    private sealed class Waiting {
        data class ConfirmCall(val contact: Contact) : Waiting()
        data class SmsText(val contact: Contact) : Waiting()
        data class ReminderTime(val message: String) : Waiting()
        object NoteText : Waiting()
        object ConfirmClear : Waiting()
        data class ConfirmDelete(val number: Int) : Waiting()
        data class CardTo(val card: Card) : Waiting()
        data class MusicApp(val apps: List<Pair<String, String>>, val play: Boolean) : Waiting()
        data class PlaylistChoice(val lists: List<Pair<String, String>>) : Waiting()
    }

    @Volatile private var running = false
    @Volatile private var listenUntil = 0L
    @Volatile private var listenRequested = false
    private val typed = ConcurrentLinkedQueue<String>()
    private var worker: Thread? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private lateinit var speaker: Speaker
    private lateinit var device: Device
    private lateinit var notes: Notes
    private val cards by lazy { Cards(applicationContext) }

    // فقط رشتهٔ شنیدن از این‌ها استفاده می‌کند
    private var wav: WavWriter? = null
    /** گزینه‌های شماره‌دار که روی صفحه دکمه می‌شوند. */
    @Volatile var options: List<String> = emptyList()
        private set
    @Volatile private var choiceUntil = 0L
    @Volatile private var waiting: Waiting? = null
        set(value) {
            field = value
            val next = when (value) {
                is Waiting.MusicApp -> value.apps.map { it.first }
                is Waiting.PlaylistChoice -> value.lists.map { it.first }
                else -> emptyList()
            }
            if (next.isNotEmpty()) choiceUntil = SystemClock.elapsedRealtime() + 60_000
            if (next != options) {
                options = next
                screen?.choicesChanged()
            }
        }

    private val handler = Handler(Looper.getMainLooper())
    private val library by lazy { MusicLibrary(applicationContext) }
    // برنامه‌هایی که آوا باز کرده، برای «برگرد»
    private val history = mutableListOf<Intent>()

    val speaking: Boolean get() = speaker.busy

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        speaker = Speaker(applicationContext)
        device = Device(applicationContext)
        notes = Notes(applicationContext)
        instance = this
        speaker.preload()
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
                .also { it.acquire() }
            worker = Thread({ listen() }, "ava-listen").also { it.start() }
        }
        val text = intent?.getStringExtra(EXTRA_TEXT)
        when (intent?.action) {
            ACTION_LISTEN -> listenRequested = true
            ACTION_SAY -> if (!text.isNullOrBlank()) speaker.say(text)
            ACTION_COMMAND -> if (!text.isNullOrBlank()) typed.add(text)
        }
        return START_NOT_STICKY
    }

    private fun listen() {
        var model: Model? = null
        var recognizer: Recognizer? = null
        var mic: AudioRecord? = null
        try {
            status("در حال آماده‌سازی...")
            model = Model(Assets.install(applicationContext, "stt").absolutePath)
            recognizer = Recognizer(model, RATE.toFloat())
            val size = maxOf(AudioRecord.getMinBufferSize(
                RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT) * 2, RATE)
            mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
            check(mic.state == AudioRecord.STATE_INITIALIZED) { "میکروفن آماده نشد" }
            mic.startRecording()
            status("آماده‌ام")
            val buffer = ByteArray(4096)
            var muted = false
            var last = ""
            var stable = 0
            var inWindow = false
            while (running) {
                val count = mic.read(buffer, 0, buffer.size)
                check(count >= 0) { "خطای میکروفن: $count" }
                if (listenRequested) {
                    listenRequested = false
                    listenUntil = SystemClock.elapsedRealtime() + WINDOW
                    recognizer.reset()
                    device.duck(true)
                    status("بگویید، گوش می‌دهم")
                }
                typed.poll()?.let { safely { execute(it) } }
                // وقتی آوا حرف می‌زند، صدای خودش را نشنود
                if (speaker.busy) {
                    muted = true
                    screen?.level(0.6f, false)
                    continue
                }
                if (muted) {
                    muted = false
                    recognizer.reset()
                    if (waiting != null) listenUntil = SystemClock.elapsedRealtime() + WINDOW
                }
                val listening = SystemClock.elapsedRealtime() < listenUntil
                device.duck(listening)
                // برای انتخاب از لیست یک دقیقه فرصت هست، برای بقیه تا پایان مهلت گوش دادن
                if (!listening && !inWindow &&
                    (options.isEmpty() || SystemClock.elapsedRealtime() > choiceUntil)) waiting = null
                wav?.write(buffer, count)
                screen?.level(loudness(buffer, count), listening)

                if (recognizer.acceptWaveForm(buffer, count)) {
                    val text = JSONObject(recognizer.result).optString("text")
                    if (text.isNotBlank()) safely { hear(text, inWindow) }
                    inWindow = false
                    last = ""
                } else {
                    val partial = JSONObject(recognizer.partialResult).optString("partial")
                    if (partial.isBlank()) continue
                    if (listening) inWindow = true
                    screen?.heard(partial)
                    stable = if (partial == last) stable + 1 else 0
                    last = partial
                    // پاسخ سریع‌تر: فرمان کامل که عوض نمی‌شود، منتظر سکوت طولانی نمی‌ماند
                    if (stable >= 4 && waiting == null && isQuick(partial, inWindow)) {
                        recognizer.reset()
                        safely { hear(partial, inWindow) }
                        inWindow = false
                        last = ""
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

    private fun safely(work: () -> Unit) {
        try {
            work()
        } catch (e: SecurityException) {
            speaker.say("اجازهٔ این کار داده نشده است.")
        } catch (e: Exception) {
            Log.e("Ava", "command failed", e)
            speaker.say("این کار انجام نشد.")
        }
    }

    private fun loudness(buffer: ByteArray, count: Int): Float {
        var peak = 0
        for (i in 0 until count - 1 step 2) {
            val sample = (buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xff)
            peak = maxOf(peak, kotlin.math.abs(sample))
        }
        return (peak / 12000f).coerceAtMost(1f)
    }

    private fun isQuick(text: String, inWindow: Boolean): Boolean {
        val words = AvaBrain.normalize(text).split(" ")
        if (!inWindow && !named(words) && !alwaysListening()) return false
        val command = AvaBrain.parse(withoutName(words))
        // فرمان‌هایی که ممکن است ادامه داشته باشند، منتظر سکوت می‌مانند
        return command != Command.Unknown && command != Command.PlayLast &&
            command !is Command.Call && command !is Command.Sms &&
            command !is Command.Reminder && command !is Command.AddNote &&
            command !is Command.OpenApp && command !is Command.Seek &&
            command !is Command.Playlist && command !is Command.DeleteNote &&
            command !is Command.ReadNote && command !is Command.ReadCard &&
            command !is Command.SendCard && command !is Command.OpenNotes
    }

    private fun hear(heard: String, inWindow: Boolean) {
        screen?.heard(heard)
        val words = AvaBrain.normalize(heard).split(" ")
        val woke = named(words)
        val pushed = inWindow || SystemClock.elapsedRealtime() < listenUntil
        val command = withoutName(words)
        if (options.isNotEmpty()) {
            // هنگام انتخاب از لیست، «دو» یا «شماره دو» بدون اسم پذیرفته می‌شود
            if (words.size <= 5 && AvaBrain.choice(command) != null) {
                listenUntil = 0
                return execute(command)
            }
            if (AvaBrain.parse(command) == Command.Unknown) {
                screen?.status("شنیدم «$heard». شماره را بگویید یا روی آن بزنید")
                return
            }
            if (woke || pushed) waiting = null
        }
        if (!woke && !pushed) {
            // حالت «بدون اسم»: فقط فرمان‌های کوتاه و شناخته‌شده اجرا می‌شوند
            val parsed = AvaBrain.parse(command)
            val known = words.size <= 8 && parsed != Command.Unknown
            // وقتی موسیقی پخش می‌شود، بدون اسم فقط فرمان‌های کنترل پذیرفته می‌شوند
            val control = parsed is Command.Seek || parsed is Command.Back ||
                parsed == Command.NextMusic || parsed == Command.PreviousMusic ||
                parsed == Command.PauseMusic || parsed == Command.Stop
            val busy = (device.musicPlaying || device.otherMusicPlaying) && !control
            // دلیل اجرا نشدن روی صفحه نوشته می‌شود
            val reason = when {
                !alwaysListening() -> "کلید «بدون گفتن آوا» خاموش است"
                parsed == Command.Unknown -> "فرمان را نشناختم"
                words.size > 8 -> "جمله طولانی بود"
                busy -> "موسیقی یا ویدیو پخش می‌شود؛ اول بگویید «آوا»"
                else -> null
            }
            if (!known || busy || !alwaysListening()) {
                screen?.status("شنیدم «$heard»: $reason")
                return
            }
            waiting = null
        }
        if (command.isBlank()) {
            listenUntil = SystemClock.elapsedRealtime() + WINDOW
            speaker.say("بله؟")
            return
        }
        listenUntil = 0
        execute(command)
    }

    private fun named(words: List<String>) =
        words.any { it in NAMES } || words.firstOrNull() in ALIKE

    private fun withoutName(words: List<String>) = words
        .filterIndexed { i, w -> w !in NAMES && !(i == 0 && w in ALIKE) }
        .joinToString(" ")

    private fun alwaysListening() =
        getSharedPreferences("ava", MODE_PRIVATE).getBoolean("handsfree", true)

    private fun execute(text: String) {
        val next = AvaBrain.parse(AvaBrain.normalize(text))
        if (next == Command.Stop || next == Command.PauseMusic) handler.removeCallbacksAndMessages(null)
        screen?.heard(text)
        val words = AvaBrain.normalize(text).split(" ")
        // هنگام ضبط، فقط فرمان توقف پذیرفته می‌شود
        wav?.let {
            if (words.any { w -> w == "توقف" || w == "تمام" }) {
                it.close()
                wav = null
                speaker.say("ضبط تمام شد.")
            }
            return
        }
        waiting?.let {
            waiting = null
            answer(it, text, words)
            return
        }
        when (val command = AvaBrain.parse(text)) {
            Command.Time -> speaker.say(AvaBrain.time())
            is Command.ChangeVoice -> changeVoice(command.name)
            is Command.Date -> speaker.say(AvaBrain.date(command.offset))
            Command.Hello -> speaker.say("سلام. من آوا هستم. چه کمکی از من برمی‌آید؟")
            Command.Bye -> speaker.say("خداحافظ. روز خوبی داشته باشید.")
            Command.Help -> speaker.say(
                "می‌توانم ساعت و تاریخ بگویم، موسیقی پخش کنم، تماس بگیرم، " +
                    "پیامک بنویسم، صدا ضبط کنم و چراغ قوه را روشن کنم.")
            Command.Battery -> speaker.say("باتری ${device.battery()} درصد است.")
            is Command.Torch -> speaker.say(
                if (!device.torch(command.on)) "این گوشی چراغ قوه ندارد."
                else if (command.on) "چراغ روشن شد." else "چراغ خاموش شد.")
            is Command.Volume -> device.volume(command.up)
            Command.PlayMusic -> playMusic()
            Command.OpenMusic -> chooseMusicApp(play = false)
            Command.ChooseMusicApp -> chooseMusicApp(play = false)
            is Command.Playlist -> showPlaylists(command.name)
            is Command.Seek -> seek(command.seconds)
            is Command.Back -> goBack(command.toAva)
            Command.NextMusic ->
                if (device.musicPlaying) device.nextSong()
                else device.mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            Command.PreviousMusic ->
                if (device.musicPlaying) device.previousSong()
                else device.mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            Command.PauseMusic ->
                if (device.musicPlaying) device.pauseOwn()
                else device.mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
            Command.ResumeMusic ->
                if (device.musicPlaying) device.resumeOwn()
                else device.mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
            Command.Stop -> when {
                device.musicPlaying -> device.stopMusic()
                device.otherMusicPlaying -> device.mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
                else -> speaker.say("چشم.")
            }
            Command.Record -> {
                device.stopMusic()
                speaker.say("ضبط را شروع می‌کنم.")
                wav = WavWriter(File(recordings(), "${System.currentTimeMillis()}.wav"), RATE)
            }
            Command.PlayLast -> playLast()
            is Command.Call -> withContact(command.name) {
                waiting = Waiting.ConfirmCall(it)
                speaker.say("به ${it.name} زنگ بزنم؟ بگویید بله یا نه.")
            }
            is Command.Sms -> withContact(command.name) {
                waiting = Waiting.SmsText(it)
                speaker.say("متن پیامک برای ${it.name} را بگویید.")
            }
            is Command.OpenApp -> openApp(command.name)
            is Command.AddNote ->
                if (command.text.isBlank()) {
                    waiting = Waiting.NoteText
                    speaker.say("چه چیزی یادداشت کنم؟")
                } else {
                    saveNote(command.text)
                }
            Command.NoteHelp -> speaker.say("برای ذخیره بگویید: یادداشت کن.")
            Command.ReadNotes -> {
                val list = notes.all().takeLast(5)
                speaker.say(
                    if (list.isEmpty()) "هنوز یادداشتی ندارید."
                    else list.joinToString(". ", "یادداشت‌های شما: ", "."))
            }
            is Command.DeleteNote -> {
                val number = noteNumber(command.number) ?: return
                waiting = Waiting.ConfirmDelete(number)
                speaker.say("یادداشت ${AvaBrain.spell(number)}، ${notes.all()[number - 1]}. پاک شود؟")
            }
            is Command.ReadNote -> {
                val number = noteNumber(command.number) ?: return
                speaker.say("یادداشت ${AvaBrain.spell(number)}: ${notes.all()[number - 1]}.")
            }
            is Command.OpenNotes -> {
                val intent = Intent(this, NotesActivity::class.java)
                    .putExtra(NotesActivity.EXTRA_CARDS, command.cards)
                open(intent, if (command.cards) "کارت‌ها." else "یادداشت‌ها.")
            }
            is Command.ReadCard -> {
                val card = card(command.number) ?: return
                // شماره کارت روی گوشی قفل بلند خوانده نمی‌شود
                if (locked()) speaker.say("اول قفل گوشی را باز کنید.")
                else speaker.say("${card.name}. ${Cards.spoken(card.number)}")
            }
            is Command.SendCard -> {
                val card = card(command.number) ?: return
                if (locked()) speaker.say("اول قفل گوشی را باز کنید.")
                else if (command.name.isBlank()) {
                    speaker.say("به چه کسی پیامک کنم؟")
                    waiting = Waiting.CardTo(card)
                } else {
                    sendCard(card, command.name)
                }
            }
            Command.ClearNotes -> {
                waiting = Waiting.ConfirmClear
                speaker.say("همهٔ یادداشت‌ها پاک شود؟ بگویید بله یا نه.")
            }
            is Command.Reminder -> remind(command)
            Command.Unknown -> speaker.say("متوجه نشدم. دوباره بگویید.")
        }
    }

    private fun changeVoice(name: String?) {
        val list = Voices.available(this)
        val next = if (name != null) {
            list.firstOrNull { it.title == name }
        } else {
            list.getOrNull((list.indexOfFirst { it.id == Voices.selected(this).id } + 1) % maxOf(list.size, 1))
        }
        when {
            next == null -> speaker.say("این صدا نصب نیست.")
            name == null && list.size < 2 -> speaker.say("صدای دیگری نصب نیست.")
            else -> {
                Voices.select(this, next)
                screen?.voiceChanged()
                speaker.say("سلام. من با صدای ${next.title} صحبت می‌کنم.")
            }
        }
    }

    private fun playOwn() {
        if (!device.playMusic()) speaker.say("آهنگی در گوشی پیدا نکردم.")
    }

    private fun savedMusicApp(): Pair<String, String>? {
        val pack = getSharedPreferences("ava", MODE_PRIVATE).getString("music", null)
        return Apps.musicApps(this).firstOrNull { it.second == pack }
    }

    private fun playMusic() {
        handler.removeCallbacksAndMessages(null)
        if (locked()) return playOwn()
        val app = savedMusicApp()
        if (app != null) useMusicApp(app, play = true) else chooseMusicApp(play = true)
    }

    /** فهرست شماره‌دار روی صفحه و با صدا؛ کاربر می‌گوید «شماره دو». */
    private fun chooseMusicApp(play: Boolean) {
        val apps = Apps.musicApps(this)
        if (apps.isEmpty()) {
            if (play) playOwn() else speaker.say("برنامهٔ موسیقی پیدا نکردم.")
            return
        }
        waiting = Waiting.MusicApp(apps, play)
        ask("کدام برنامه؟")
    }

    // اسم‌ها خوانده نمی‌شوند؛ لیست روی صفحه می‌آید و آوا زود آمادهٔ شنیدن می‌شود
    private fun ask(question: String) {
        val shown = screen != null || launch(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        speaker.say(question +
            if (shown && !locked()) " شماره را بگویید." else " برنامهٔ آوا را باز کنید.")
    }

    private fun useMusicApp(app: Pair<String, String>, play: Boolean) {
        getSharedPreferences("ava", MODE_PRIVATE).edit().putString("music", app.second).apply()
        val intent = packageManager.getLaunchIntentForPackage(app.second)
        device.stopMusic()
        if (intent == null || locked() || !launch(intent)) {
            speaker.say("${app.first} را نتوانستم باز کنم. قفل و اجازهٔ نمایش را بررسی کنید.")
            return
        }
        history.add(intent)
        if (!play) {
            speaker.say("${app.first} باز شد.")
            return
        }
        // کمی صبر تا برنامه باز شود؛ اگر با دکمهٔ پخش شروع نکرد، مستقیم از خودش می‌خواهیم
        handler.postDelayed({ device.mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY) }, 2500)
        handler.postDelayed({
            if (!device.otherMusicPlaying) safely { library.play(app.second) }
        }, 5000)
    }

    private fun showPlaylists(name: String) {
        val app = savedMusicApp() ?: return chooseMusicApp(play = false)
        handler.post {
            library.playlists(app.second) { lists ->
                val wanted = lists?.firstOrNull { name.isNotEmpty() && name in AvaBrain.normalize(it.first) }
                when {
                    lists == null -> speaker.say("${app.first} اجازهٔ دیدن پلی‌لیست‌ها را به آوا نمی‌دهد.")
                    lists.isEmpty() -> speaker.say("پلی‌لیستی پیدا نکردم.")
                    wanted != null -> playList(wanted)
                    else -> {
                        val top = lists.take(8)
                        ask("کدام پلی‌لیست؟")
                        waiting = Waiting.PlaylistChoice(top)
                    }
                }
            }
        }
    }

    private fun playList(list: Pair<String, String>) {
        device.stopMusic()
        handler.post { library.playItem(list.second) }
        speaker.say("پلی‌لیست ${list.first}.")
    }

    private fun seek(seconds: Int) {
        if (device.musicPlaying) return device.seekOwn(seconds)
        handler.post {
            if (!library.seek(seconds)) {
                device.mediaKey(
                    if (seconds > 0) KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
                    else KeyEvent.KEYCODE_MEDIA_REWIND)
            }
        }
    }

    /** «برگرد»: برنامهٔ قبلی‌ای که آوا باز کرده، وگرنه صفحهٔ خود آوا. */
    private fun goBack(toAva: Boolean) {
        if (history.isNotEmpty()) history.removeAt(history.lastIndex)
        val previous = if (toAva) null else history.lastOrNull()
        if (previous == null) history.clear()
        val intent = previous ?: Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        if (!launch(intent)) {
            speaker.say("برای این کار، در برنامهٔ آوا اجازهٔ نمایش روی برنامه‌ها را روشن کنید.")
        }
    }

    private fun locked() = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /** از پشت صحنه فقط با مجوز «نمایش روی برنامه‌های دیگر» می‌شود صفحه باز کرد. */
    private fun launch(intent: Intent): Boolean {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val visible = screen
        return when {
            visible != null -> { visible.open(intent); true }
            Settings.canDrawOverlays(this) -> { startActivity(intent); true }
            else -> false
        }
    }

    /** ۱- یعنی آخرین یادداشت؛ اگر چنین شماره‌ای نباشد می‌گوید و null برمی‌گرداند. */
    private fun noteNumber(wanted: Int): Int? {
        val count = notes.all().size
        val number = if (wanted == -1) count else wanted
        if (number in 1..count) return number
        speaker.say(if (count == 0) "یادداشتی ندارید." else "چنین یادداشتی ندارید.")
        return null
    }

    private fun card(wanted: Int): Card? {
        val list = cards.list()
        val card = when {
            wanted == -1 -> list.lastOrNull()
            wanted == 0 -> list.singleOrNull()
            else -> list.getOrNull(wanted - 1)
        }
        if (card == null) {
            speaker.say(
                if (list.isEmpty()) "هنوز کارتی ذخیره نکرده‌اید."
                else "بگویید کارت شمارهٔ چند.")
        }
        return card
    }

    // پیامک فقط آماده می‌شود؛ دکمهٔ ارسال را خود کاربر می‌زند
    private fun sendCard(card: Card, name: String) = withContact(name) { contact ->
        open(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", contact.number, null))
            .putExtra("sms_body", "${card.name}\n${card.number}"),
            "پیامک برای ${contact.name} آماده است. بررسی کنید و ارسال را بزنید.")
    }

    private fun saveNote(text: String) {
        notes.add(text)
        notesChanged?.invoke()
        speaker.say("یادداشت شد.")
    }

    private fun openApp(name: String) {
        val intent = Apps.find(this, name)
        if (intent == null) {
            speaker.say("برنامه‌ای به نام $name پیدا نکردم.")
        } else {
            history.add(intent)
            open(intent, "باز می‌کنم.")
        }
    }

    private fun remind(command: Command.Reminder) {
        val message = command.message.ifBlank { "وقت یادآوری است" }
        val minutes = command.minutes
        val hour = command.hour
        val now = System.currentTimeMillis()
        when {
            minutes != null && minutes > 0 -> {
                Reminders.schedule(this, now + minutes * 60_000L, message)
                speaker.say("باشه. $minutes دقیقهٔ دیگر یادتان می‌اندازم.")
            }
            hour != null -> {
                val target = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, hour)
                    set(Calendar.MINUTE, command.minute)
                    set(Calendar.SECOND, 0)
                }
                // «ساعت هشت» یعنی اولین هشت پیش رو، صبح یا شب
                val step = if (hour in 1..12) 12 else 24
                while (target.timeInMillis <= now) target.add(Calendar.HOUR_OF_DAY, step)
                Reminders.schedule(this, target.timeInMillis, message)
                val h = target.get(Calendar.HOUR_OF_DAY)
                val extra = if (command.minute > 0) " و ${command.minute} دقیقه" else ""
                speaker.say("باشه. ساعت $h$extra یادتان می‌اندازم.")
            }
            else -> {
                waiting = Waiting.ReminderTime(command.message)
                speaker.say("چه وقت؟ مثلاً بگویید ده دقیقه دیگر.")
            }
        }
    }

    fun announce(text: String) = speaker.say(text)

    private fun withContact(name: String, work: (Contact) -> Unit) {
        if (name.isBlank()) {
            speaker.say("نام مخاطب را هم بگویید.")
            return
        }
        val contact = device.findContact(name)
        if (contact == null) {
            speaker.say("مخاطبی به نام $name پیدا نکردم.")
        } else {
            device.stopMusic()
            work(contact)
        }
    }

    private fun answer(state: Waiting, text: String, words: List<String>) {
        // در متن پیامک «نه» جزو متن است؛ فقط «لغو» به‌تنهایی لغو می‌کند
        val cancel = if (state is Waiting.SmsText || state == Waiting.NoteText) text.trim() == "لغو"
            else words.any { it == "لغو" || it == "نه" || it == "نخیر" }
        if (cancel) {
            speaker.say("لغو شد.")
            return
        }
        when (state) {
            is Waiting.MusicApp -> {
                val picked = AvaBrain.choice(text)?.let { state.apps.getOrNull(it - 1) }
                if (picked == null) speaker.say("شماره را متوجه نشدم.")
                else useMusicApp(picked, state.play)
            }
            is Waiting.PlaylistChoice -> {
                val picked = AvaBrain.choice(text)?.let { state.lists.getOrNull(it - 1) }
                    ?: state.lists.firstOrNull { AvaBrain.normalize(it.first) == text.trim() }
                if (picked == null) speaker.say("این پلی‌لیست را متوجه نشدم.")
                else playList(picked)
            }
            Waiting.NoteText -> saveNote(text)
            is Waiting.ConfirmDelete ->
                if (words.any { it == "بله" || it == "آره" || it == "اره" }) {
                    notes.delete(state.number)
                    notesChanged?.invoke()
                    speaker.say("پاک شد.")
                } else {
                    speaker.say("پاک نشد.")
                }
            is Waiting.CardTo -> sendCard(state.card, text.removePrefix("به ").trim())
            Waiting.ConfirmClear ->
                if (words.any { it == "بله" || it == "آره" || it == "اره" }) {
                    notes.clear()
                    notesChanged?.invoke()
                    speaker.say("پاک شد.")
                } else {
                    speaker.say("پاک نشد.")
                }
            is Waiting.ReminderTime -> {
                val reply = AvaBrain.parse("یادم بنداز $text")
                if (reply is Command.Reminder && (reply.minutes != null || reply.hour != null)) {
                    remind(reply.copy(message = state.message))
                } else {
                    speaker.say("زمان را متوجه نشدم. دوباره فرمان را بگویید.")
                }
            }
            is Waiting.ConfirmCall ->
                if (words.any { it == "بله" || it == "آره" || it == "اره" }) {
                    open(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", state.contact.number, null)),
                        "تماس می‌گیرم.")
                } else {
                    speaker.say("تماس گرفته نشد.")
                }
            // پیامک در برنامهٔ پیامک باز می‌شود و ارسال آن با خود کاربر است
            is Waiting.SmsText -> open(
                Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", state.contact.number, null))
                    .putExtra("sms_body", text),
                "پیامک آماده است. بررسی کنید و دکمهٔ ارسال را بزنید.")
        }
    }

    private fun open(intent: Intent, message: String) {
        if (!launch(intent)) {
            speaker.say("برای این کار، در برنامهٔ آوا اجازهٔ نمایش روی برنامه‌ها را روشن کنید.")
        } else {
            speaker.say(if (locked()) "قفل گوشی را باز کنید." else message)
        }
    }

    private fun recordings(): File =
        File(getExternalFilesDir(null) ?: filesDir, "recordings").apply { mkdirs() }

    private fun playLast() {
        val last = recordings().listFiles()?.maxByOrNull { it.name }
        if (last == null || last.length() <= 44) {
            speaker.say("هنوز ضبطی ندارید.")
            return
        }
        speaker.enqueue {
            val bytes = last.readBytes()
            val pcm = ByteBuffer.wrap(bytes, 44, bytes.size - 44)
                .order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            speaker.play(FloatArray(pcm.remaining()) { pcm.get(it) / 32768f }, RATE)
        }
    }

    private fun status(message: String) {
        if (!running) return
        screen?.status(message)
        getSystemService(NotificationManager::class.java).notify(1, notification(message))
    }

    private fun notification(message: String): Notification =
        Notification.Builder(this, CHANNEL)
            .setContentTitle("آوا")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            // دکمهٔ صحبت روی اعلان، حتی روی صفحهٔ قفل
            .addAction(
                Notification.Action.Builder(
                    null as android.graphics.drawable.Icon?, "🎤 صحبت کن",
                    PendingIntent.getService(
                        this, 1, Intent(this, AvaService::class.java).setAction(ACTION_LISTEN),
                        PendingIntent.FLAG_IMMUTABLE)
                ).build()
            )
            .build()

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        instance = null
        running = false
        worker?.join(1500)
        library.close()
        device.stopMusic()
        speaker.shutdown()
        wakeLock?.let { if (it.isHeld) it.release() }
        getSystemService(NotificationManager::class.java).cancel(1)
        super.onDestroy()
    }
}
