package ir.ava

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.icu.text.SimpleDateFormat
import android.icu.util.ULocale
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Date

/** دفترچهٔ یادداشت‌ها و کارت‌ها، با همان پوستهٔ صفحهٔ اصلی. */
class NotesActivity : Activity() {
    private var cardsTab = false
    private val dp get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cardsTab = intent.getBooleanExtra(EXTRA_CARDS, false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        cardsTab = intent.getBooleanExtra(EXTRA_CARDS, false)
    }

    override fun onResume() {
        super.onResume()
        build()
        AvaService.notesChanged = { runOnUiThread { build() } }
    }

    override fun onPause() {
        AvaService.notesChanged = null
        super.onPause()
    }

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = 18 * dp
    }

    private fun build() {
        // از صفحهٔ کارت‌ها عکس گرفته نمی‌شود
        if (cardsTab) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)

        val theme = MainActivity.theme(this)
        val pad = (16 * dp).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(pad, pad * 3, pad, pad)
        }
        fun add(view: View, parent: LinearLayout = root) {
            val params = LinearLayout.LayoutParams(-1, -2)
            params.topMargin = pad / 2
            parent.addView(view, params)
        }
        fun label(value: String, size: Float) = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(theme.text)
        }
        fun button(value: String, color: Int, textColor: Int, click: () -> Unit) = Button(this).apply {
            text = value
            isAllCaps = false
            background = rounded(color)
            setTextColor(textColor)
            setOnClickListener { click() }
        }
        fun field(value: String, type: Int) = EditText(this).apply {
            hint = value
            inputType = type
            setTextColor(theme.text)
            setHintTextColor(theme.text and 0x00FFFFFF or 0x88000000.toInt())
            background = rounded(theme.card)
            setPadding(pad, pad, pad, pad)
        }

        val tabs = LinearLayout(this)
        listOf("یادداشت‌ها" to false, "کارت‌ها" to true).forEach { (title, cards) ->
            val active = cards == cardsTab
            val tab = button(title, if (active) theme.accent else theme.card,
                if (active) Color.WHITE else theme.text) {
                cardsTab = cards
                build()
            }
            tabs.addView(tab, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(4, 0, 4, 0) })
        }
        add(tabs)

        /** هر مورد در یک کادر: شماره، متن و دکمه‌ها. */
        fun item(number: Int, title: String, small: String, actions: List<Pair<String, () -> Unit>>) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(theme.card)
                setPadding(pad, pad / 2, pad, pad / 2)
            }
            val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            val badge = TextView(this).apply {
                text = "$number"
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = rounded(theme.accent)
            }
            val size = (32 * dp).toInt()
            head.addView(badge, LinearLayout.LayoutParams(size, size))
            head.addView(label(title, 17f).apply { setPadding(pad, 0, pad, 0) },
                LinearLayout.LayoutParams(0, -2, 1f))
            box.addView(head)
            if (small.isNotEmpty()) add(label(small, 13f).apply { alpha = 0.7f }, box)
            val row = LinearLayout(this)
            actions.forEach { (name, click) ->
                row.addView(button(name, theme.background, theme.text, click),
                    LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(4, pad / 2, 4, 0) })
            }
            box.addView(row)
            add(box)
        }

        fun confirm(question: String, work: () -> Unit) {
            AlertDialog.Builder(this).setMessage(question)
                .setPositiveButton("پاک کن") { _, _ ->
                    work()
                    build()
                }
                .setNegativeButton("نه", null).show()
        }

        fun copy(value: String) {
            getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("آوا", value))
            Toast.makeText(this, "کپی شد", Toast.LENGTH_SHORT).show()
        }

        fun say(text: String) {
            startForegroundService(Intent(this, AvaService::class.java)
                .setAction(AvaService.ACTION_COMMAND).putExtra(AvaService.EXTRA_TEXT, text))
        }

        if (!cardsTab) {
            val notes = Notes(this)
            val input = field("یادداشت تازه", InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE)
            add(input)
            add(button("ذخیرهٔ یادداشت", theme.accent, Color.WHITE) {
                if (input.text.isNotBlank()) {
                    notes.add(input.text.toString())
                    build()
                }
            })
            val format = SimpleDateFormat("d MMMM y، HH:mm", ULocale("fa_IR@calendar=persian"))
            val all = notes.list()
            if (all.isEmpty()) add(label("هنوز یادداشتی ندارید.", 16f))
            all.forEachIndexed { i, note ->
                val date = if (note.time > 0) format.format(Date(note.time)) else ""
                item(i + 1, note.text, date, listOf(
                    "بخوان" to { say("یادداشت ${i + 1} را بخوان") },
                    "کپی" to { copy(note.text) },
                    "پاک" to { confirm("یادداشت ${i + 1} پاک شود؟") { notes.delete(i + 1) } }))
            }
        } else {
            val cards = Cards(this)
            add(label("فقط شماره کارت؛ رمز، CVV2 و تاریخ انقضا را ذخیره نکنید.", 13f))
            val name = field("نام (مثلاً کارت خودم)", InputType.TYPE_CLASS_TEXT)
            val number = field("شماره کارت ۱۶ رقمی", InputType.TYPE_CLASS_PHONE)
            add(name)
            add(number)
            add(button("ذخیرهٔ کارت", theme.accent, Color.WHITE) {
                val digits = Cards.clean(number.text.toString())
                when {
                    digits == null -> number.error = "باید ۱۶ رقم باشد"
                    !Cards.valid(digits) -> number.error = "شماره درست نیست؛ دوباره نگاه کنید"
                    else -> {
                        cards.add(name.text.toString().ifBlank { "کارت" }, digits)
                        build()
                    }
                }
            })
            cards.list().forEachIndexed { i, card ->
                // شماره چپ‌به‌راست نشان داده شود
                val shown = "\u2066" + card.number.chunked(4).joinToString("  ") + "\u2069"
                item(i + 1, card.name, shown, listOf(
                    "بخوان" to { say("شماره کارت ${i + 1} را بخوان") },
                    "کپی" to { copy(card.number) },
                    "پاک" to { confirm("کارت ${i + 1} پاک شود؟") { cards.delete(i + 1) } }))
            }
        }

        window.statusBarColor = theme.background
        window.navigationBarColor = theme.background
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            if (Color.luminance(theme.background) > 0.5f) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0
        setContentView(ScrollView(this).apply {
            setBackgroundColor(theme.background)
            isFillViewport = true
            addView(root)
        })
    }

    companion object {
        const val EXTRA_CARDS = "cards"
    }
}
