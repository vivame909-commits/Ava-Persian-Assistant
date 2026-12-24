package ir.ava

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** دایرهٔ میکروفن که با صدای شما موج می‌زند. */
class MicView(context: Context) : View(context) {
    var accent = 0
        set(value) { field = value; invalidate() }
    private var level = 0f
    private var listening = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun update(value: Float, active: Boolean) {
        level = maxOf(value, level * 0.8f)
        listening = active
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val y = height / 2f
        val unit = minOf(width, height) / 2f
        paint.style = Paint.Style.FILL
        paint.color = accent
        // حلقه‌های موج
        paint.alpha = if (listening) 60 else 30
        canvas.drawCircle(x, y, unit * (0.62f + 0.36f * level), paint)
        paint.alpha = if (listening) 110 else 60
        canvas.drawCircle(x, y, unit * (0.58f + 0.2f * level), paint)
        paint.alpha = 255
        canvas.drawCircle(x, y, unit * 0.52f, paint)

        // شکل میکروفن
        paint.color = -1
        val w = unit * 0.11f
        canvas.drawRoundRect(RectF(x - w, y - unit * 0.27f, x + w, y + unit * 0.07f), w, w, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = unit * 0.04f
        paint.strokeCap = Paint.Cap.ROUND
        val r = unit * 0.2f
        canvas.drawArc(RectF(x - r, y - r - unit * 0.04f, x + r, y + r - unit * 0.04f),
            0f, 180f, false, paint)
        canvas.drawLine(x, y + unit * 0.16f, x, y + unit * 0.27f, paint)
        canvas.drawLine(x - w, y + unit * 0.27f, x + w, y + unit * 0.27f, paint)
    }
}
