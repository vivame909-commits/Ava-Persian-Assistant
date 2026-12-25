package ir.ava

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.OvershootInterpolator
import kotlin.math.abs
import kotlin.math.sin

/** نشان گوشهٔ صفحه: نام صدای انتخاب‌شده با میله‌های متحرک؛ هنگام حرف زدن تندتر و بلندتر. */
class VoiceBadge(context: Context, private val title: String, accent: Int) : View(context) {
    private val dp = resources.displayMetrics.density
    private val box = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent
        style = Paint.Style.STROKE
        strokeWidth = 2 * dp
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 15 * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.RIGHT
        isFakeBoldText = true
    }
    private var phase = 0f
    private var last = 0L

    init {
        contentDescription = "صدای انتخاب‌شده: $title. برای عوض کردن لمس کنید"
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension((text.measureText(title) + 66 * dp).toInt(), (44 * dp).toInt())
    }

    /** پرش کوتاه وقتی صدا عوض می‌شود. */
    fun pop() {
        scaleX = 0.4f
        scaleY = 0.4f
        animate().scaleX(1f).scaleY(1f).setDuration(500)
            .setInterpolator(OvershootInterpolator(3f)).start()
    }

    override fun onDraw(canvas: Canvas) {
        val speaking = AvaService.instance?.speaking == true
        val now = System.currentTimeMillis()
        if (last != 0L) phase += (now - last) / (if (speaking) 90f else 450f)
        last = now

        val edge = 4 * dp
        box.set(edge, edge, width - edge, height - edge)
        // حلقهٔ موج‌دار دور نشان هنگام حرف زدن
        if (speaking) {
            val wave = (phase / 6f) % 1f
            val grow = wave * edge
            glow.alpha = ((1f - wave) * 200).toInt()
            canvas.drawRoundRect(
                box.left - grow, box.top - grow, box.right + grow, box.bottom + grow,
                height / 2f, height / 2f, glow)
        }
        canvas.drawRoundRect(box, height / 2f, height / 2f, fill)

        val middle = height / 2f
        for (i in 0..3) {
            val size = (if (speaking) 18 else 10) * dp * (0.3f + 0.7f * abs(sin(phase + i * 1.3f)))
            val x = edge + (12 + i * 6) * dp
            canvas.drawRoundRect(x, middle - size / 2, x + 3 * dp, middle + size / 2, 2 * dp, 2 * dp, bar)
        }
        canvas.drawText(title, box.right - 14 * dp, middle - (text.ascent() + text.descent()) / 2, text)

        // اگر کاربر انیمیشن‌ها را خاموش کرده باشد، ثابت می‌ماند
        if (ValueAnimator.areAnimatorsEnabled()) postInvalidateDelayed(40)
    }
}
