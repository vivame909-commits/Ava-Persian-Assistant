package ir.ava

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(48, 96, 48, 48)
        }
        fun label(value: String, size: Float) = TextView(this).apply {
            text = value
            textSize = size
            gravity = Gravity.CENTER
            setPadding(0, 16, 0, 16)
            root.addView(this)
        }
        fun button(value: String, click: () -> Unit) = Button(this).apply {
            text = value
            setOnClickListener { click() }
            root.addView(this)
        }

        label("آوا", 36f)
        status = label("برای شروع دکمهٔ روشن کردن را بزنید.", 16f)
        button("روشن کردن آوا") { send(AvaService.ACTION_START) }
        button("🎤 صحبت کن") { send(AvaService.ACTION_LISTEN) }
        button("خاموش کردن") {
            stopService(Intent(this, AvaService::class.java))
            status.text = "آوا خاموش شد."
        }
        val input = EditText(this).apply {
            hint = "متنی بنویسید تا آوا بخواند"
            root.addView(this)
        }
        button("بخوان") { send(AvaService.ACTION_SAY, input.text.toString()) }
        label("فرمان‌ها: سلام، ساعت، تاریخ، ضبط کن، توقف، پخش، خداحافظ\n" +
            "مثال: «آوا، ساعت چنده»", 15f)

        setContentView(ScrollView(this).apply { addView(root) })
        askPermissions()
    }

    override fun onStart() {
        super.onStart()
        AvaService.onStatus = { message -> runOnUiThread { status.text = message } }
    }

    override fun onStop() {
        AvaService.onStatus = null
        super.onStop()
    }

    private fun send(action: String, text: String? = null) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status.text = "اول اجازهٔ میکروفن را بدهید."
            askPermissions()
            return
        }
        startForegroundService(
            Intent(this, AvaService::class.java)
                .setAction(action)
                .putExtra(AvaService.EXTRA_TEXT, text)
        )
    }

    private fun askPermissions() {
        val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(wanted.toTypedArray(), 1)
    }
}
