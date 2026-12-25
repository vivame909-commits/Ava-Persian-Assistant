package ir.ava

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.Switch
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

internal class Theme(val name: String, val background: Int, val card: Int, val text: Int, val accent: Int)

class MainActivity : Activity(), AvaScreen {
    private val themes get() = THEMES

    companion object {
        private val THEMES = listOf(
        Theme("شب", 0xFF0F172A.toInt(), 0xFF1E293B.toInt(), 0xFFF1F5F9.toInt(), 0xFF3B82F6.toInt()),
        Theme("روشن", 0xFFF8FAFC.toInt(), 0xFFFFFFFF.toInt(), 0xFF0F172A.toInt(), 0xFF2563EB.toInt()),
        Theme("بنفش", 0xFF1E1033.toInt(), 0xFF2E1A4D.toInt(), 0xFFF5F3FF.toInt(), 0xFFA855F7.toInt()),
        Theme("جنگل", 0xFF052E2B.toInt(), 0xFF0B4A43.toInt(), 0xFFECFDF5.toInt(), 0xFF10B981.toInt()),
        Theme("گل‌بهی", 0xFFFFF1F2.toInt(), 0xFFFFFFFF.toInt(), 0xFF4C0519.toInt(), 0xFFF43F5E.toInt())
        )

        /** پوستهٔ انتخاب‌شده، برای صفحه‌های دیگر هم. */
        internal fun theme(context: Context): Theme {
            val saved = context.getSharedPreferences("ava", MODE_PRIVATE).getInt("theme", 0)
            return THEMES[saved.coerceIn(THEMES.indices)]
        }
    }
    private lateinit var theme: Theme
    private lateinit var status: TextView
    private lateinit var heard: TextView
    private lateinit var mic: MicView
    private var badge: VoiceBadge? = null
    private var userStopped = false
    private lateinit var choices: LinearLayout

    private val dp get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // پوستهٔ ذخیره‌شدهٔ نسخه‌های قبل منتقل می‌شود
        val settings = getSharedPreferences("ava", MODE_PRIVATE)
        if (!settings.contains("theme")) {
            settings.edit().putInt("theme", getPreferences(MODE_PRIVATE).getInt("theme", 0)).apply()
        }
        theme = theme(this)
        build()
        if (savedInstanceState == null) askPermissions()
    }

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = 18 * dp
    }

    private fun build() {
        val pad = (16 * dp).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(pad, pad * 2, pad, pad)
        }
        fun add(view: View, height: Int = -2) {
            val params = LinearLayout.LayoutParams(-1, height)
            params.setMargins(0, pad / 2, 0, 0)
            root.addView(view, params)
        }
        fun label(value: String, size: Float) = TextView(this).apply {
            text = value
            textSize = size
            gravity = Gravity.CENTER
            setTextColor(theme.text)
        }
        fun button(value: String, color: Int, textColor: Int, click: () -> Unit) = Button(this).apply {
            text = value
            isAllCaps = false
            background = rounded(color)
            setTextColor(textColor)
            setOnClickListener { click() }
        }

        val voice = Voices.available(this).let { list ->
            val selected = Voices.selected(this)
            list.firstOrNull { it.id == selected.id }
        }
        badge = voice?.let {
            VoiceBadge(this, it.title, theme.accent).apply {
                setOnClickListener { send(AvaService.ACTION_COMMAND, "صدا را عوض کن") }
            }
        }
        // بالای صفحه، سمت راست
        badge?.let { root.addView(it, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.RIGHT }) }

        add(label("آوا", 34f))
        status = label("برای شروع روی میکروفن بزنید", 16f)
        add(status)
        mic = MicView(this).apply {
            accent = theme.accent
            contentDescription = "صحبت کن"
            setOnClickListener { send(AvaService.ACTION_LISTEN) }
        }
        add(mic, (230 * dp).toInt())
        heard = label("", 20f).apply {
            background = rounded(theme.card)
            setPadding(pad, pad, pad, pad)
            text = "مثال: ساعت چنده"
        }
        add(heard)
        choices = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        add(choices)
        showChoices()

        val input = EditText(this).apply {
            hint = "فرمان یا متن بنویسید"
            setTextColor(theme.text)
            setHintTextColor(theme.text and 0x00FFFFFF or 0x88000000.toInt())
            background = rounded(theme.card)
            setPadding(pad, pad, pad, pad)
        }
        add(input)
        add(button("اجرای فرمان", theme.accent, Color.WHITE) {
            send(AvaService.ACTION_COMMAND, input.text.toString())
        })
        add(button("خواندن متن", theme.card, theme.text) {
            send(AvaService.ACTION_SAY, input.text.toString())
        })
        add(button("📒 یادداشت‌ها و کارت‌ها", theme.accent, Color.WHITE) {
            startActivity(Intent(this, NotesActivity::class.java))
        })
        add(button("فهرست پخش", theme.card, theme.text) {
            send(AvaService.ACTION_COMMAND, "فهرست پخش")
        })
        add(button("خاموش کردن آوا", theme.card, theme.text) {
            userStopped = true
            stopService(Intent(this, AvaService::class.java))
            status.text = "آوا خاموش شد"
            mic.update(0f, false)
        })

        add(label("صدا", 15f))
        val voices = LinearLayout(this)
        val current = Voices.selected(this).id
        Voices.available(this).forEach { voice ->
            val active = voice.id == current
            val choice = button(voice.title, if (active) theme.accent else theme.card,
                if (active) Color.WHITE else theme.text) {
                Voices.select(this, voice)
                send(AvaService.ACTION_SAY, "سلام. من با صدای ${voice.title} صحبت می‌کنم.")
                refresh()
            }
            val params = LinearLayout.LayoutParams(0, -2, 1f)
            params.setMargins(4, 0, 4, 0)
            voices.addView(choice, params)
        }
        add(voices)
        if (Voices.available(this).isEmpty()) {
            add(label("هیچ صدایی نصب نیست؛ یک بستهٔ صدا نصب کنید", 14f))
        }

        val settings = getSharedPreferences("ava", MODE_PRIVATE)
        add(Switch(this).apply {
            text = "اجرای فرمان بدون گفتن «آوا»"
            setTextColor(theme.text)
            isChecked = settings.getBoolean("handsfree", true)
            setOnCheckedChangeListener { _, on -> settings.edit().putBoolean("handsfree", on).apply() }
        })
        add(button("اجازهٔ باز کردن برنامه‌ها از پشت صحنه", theme.card, theme.text) {
            openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
        })
        add(button("روشن ماندن هنگام قفل (باتری)", theme.card, theme.text) {
            openSettings(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
        })

        add(label("پوسته", 15f))
        val row = LinearLayout(this)
        themes.forEachIndexed { index, item ->
            val choice = button(item.name, item.accent, Color.WHITE) {
                getSharedPreferences("ava", MODE_PRIVATE).edit().putInt("theme", index).apply()
                theme = item
                build()
            }
            val params = LinearLayout.LayoutParams(0, -2, 1f)
            params.setMargins(4, 0, 4, 0)
            row.addView(choice, params)
        }
        add(row)
        add(label("فرمان‌ها: ساعت، تاریخ، موسیقی پخش کن، برنامه موسیقی باز کن، آهنگ بعدی، آهنگ قبلی، مکث، ادامه، قطع، زنگ بزن به ...، " +
            "پیامک به ...، برو به تلگرام، برگرد، سی ثانیه برو جلو، فهرست پخش، لیست برنامه‌های موسیقی، ده دقیقه دیگه یادم بنداز، ساعت هشت یادم بنداز، یادداشت کن، یادداشت‌ها را بخوان، یادداشت ۱ را پاک کن، یادداشت آخر را پاک کن، کارت‌ها را باز کن، شماره کارت ۱ را بخوان، شماره کارت ۱ را پیامک کن به ...، دوربین را باز کن، ضبط کن، پخش، چراغ روشن، باتری، صدا بلند", 14f))

        window.statusBarColor = theme.background
        window.navigationBarColor = theme.background
        val light = Color.luminance(theme.background) > 0.5f
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (light) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0
        setContentView(ScrollView(this).apply {
            setBackgroundColor(theme.background)
            isFillViewport = true
            addView(root)
        })
    }

    override fun onRestart() {
        super.onRestart()
        build() // صدای تازه‌نصب‌شده دیده شود
    }

    // با باز شدن برنامه، گوش دادن خودش شروع می‌شود و لازم نیست میکروفن لمس شود
    override fun onResume() {
        super.onResume()
        autoStart()
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) {
        autoStart()
    }

    private fun autoStart() {
        if (!userStopped && checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED) {
            startForegroundService(
                Intent(this, AvaService::class.java).setAction(AvaService.ACTION_START))
        }
    }

    override fun onStart() {
        super.onStart()
        AvaService.screen = this
        showChoices()
    }

    override fun onStop() {
        AvaService.screen = null
        super.onStop()
    }

    override fun status(message: String) = runOnUiThread { status.text = message }

    override fun heard(text: String) = runOnUiThread { heard.text = text }

    override fun level(value: Float, listening: Boolean) = runOnUiThread { mic.update(value, listening) }

    override fun voiceChanged() = runOnUiThread { refresh() }

    override fun choicesChanged() = runOnUiThread { showChoices() }

    // هر گزینه یک دکمهٔ شماره‌دار است؛ هم می‌شود گفت و هم لمس کرد
    private fun showChoices() {
        choices.removeAllViews()
        AvaService.instance?.options?.forEachIndexed { i, name ->
            choices.addView(Button(this).apply {
                text = "${i + 1}.  $name"
                isAllCaps = false
                background = rounded(theme.accent)
                setTextColor(Color.WHITE)
                setOnClickListener { send(AvaService.ACTION_COMMAND, "شماره ${i + 1}") }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (6 * dp).toInt() })
        }
    }

    // صفحه از نو ساخته می‌شود ولی نوشته‌ها می‌مانند؛ نشان صدا هم می‌پرد
    private fun refresh() {
        val oldStatus = status.text
        val oldHeard = heard.text
        build()
        status.text = oldStatus
        heard.text = oldHeard
        badge?.pop()
    }

    override fun open(intent: Intent) = runOnUiThread {
        try {
            startActivity(intent)
        } catch (e: Exception) {
            status.text = "باز نشد: ${e.message}"
        }
    }

    private fun send(action: String, text: String? = null) {
        userStopped = false
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status.text = "اول اجازهٔ میکروفن را بدهید"
            askPermissions()
            return
        }
        startForegroundService(
            Intent(this, AvaService::class.java)
                .setAction(action)
                .putExtra(AvaService.EXTRA_TEXT, text)
        )
    }

    private fun openSettings(action: String) {
        try {
            startActivity(Intent(action, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            status.text = "این تنظیم در گوشی شما باز نشد"
        }
    }

    private fun askPermissions() {
        val wanted = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE
        )
        if (Build.VERSION.SDK_INT >= 33) {
            wanted.add(Manifest.permission.POST_NOTIFICATIONS)
            wanted.add(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            wanted.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        requestPermissions(wanted.toTypedArray(), 1)
    }
}
