package com.esp32.navlite

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.max
import kotlin.math.roundToInt

class MonthlySpendBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity

    private var bars: List<MonthlySpendBar> = emptyList()
    private val rect = RectF()

    private val fuelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DC2626")
        style = Paint.Style.FILL
    }

    private val svcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.FILL
    }

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#242936")
        strokeWidth = dp(1f)
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textSize = sp(10f)
        textAlign = Paint.Align.CENTER
    }

    private val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        textSize = sp(9.5f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textSize = sp(11.5f)
        textAlign = Paint.Align.CENTER
    }

    fun setBars(data: List<MonthlySpendBar>) {
        bars = data
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val maxTotal = bars.maxOfOrNull { it.fuelRs + it.serviceRs } ?: 0f
        if (bars.isEmpty() || maxTotal <= 0f) {
            canvas.drawText("Add petrol or expenses to view monthly spend", w / 2f, h / 2f, emptyPaint)
            return
        }

        val padL = dp(8f)
        val padR = dp(8f)
        val padT = dp(18f)
        val padB = dp(20f)
        val baseY = h - padB
        val chartH = max(1f, baseY - padT)

        canvas.drawLine(padL, baseY, w - padR, baseY, gridPaint)
        canvas.drawLine(padL, padT + chartH * 0.5f, w - padR, padT + chartH * 0.5f, gridPaint)

        val slotW = (w - padL - padR) / bars.size
        val barW = (slotW * 0.48f).coerceAtMost(dp(26f))
        val corner = dp(3f)

        bars.forEachIndexed { idx, b ->
            val cx = padL + slotW * idx + slotW / 2f
            val total = b.fuelRs + b.serviceRs
            val fuelH = (b.fuelRs / maxTotal) * chartH
            val svcH = (b.serviceRs / maxTotal) * chartH

            if (fuelH > 0f) {
                rect.set(cx - barW / 2f, baseY - fuelH, cx + barW / 2f, baseY)
                canvas.drawRoundRect(rect, corner, corner, fuelPaint)
            }
            if (svcH > 0f) {
                val top = baseY - fuelH - svcH
                val bottom = baseY - fuelH - dp(1f)
                rect.set(cx - barW / 2f, top, cx + barW / 2f, max(top + dp(2f), bottom))
                canvas.drawRoundRect(rect, corner, corner, svcPaint)
            }

            if (total > 0f) {
                val label = if (total >= 1000f) String.format("₹%.1fk", total / 1000f) else "₹${total.roundToInt()}"
                val topY = baseY - fuelH - svcH - dp(4f)
                canvas.drawText(label, cx, max(dp(11f), topY), valPaint)
            }
            canvas.drawText(b.monthLabel, cx, h - dp(4f), labelPaint)
        }
    }
}

class ExpenseBreakdownBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private fun dp(v: Float) = v * resources.displayMetrics.density

    private var fuelPct = 0f
    private var svcPct = 0f
    private var otherPct = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#232732")
    }
    private val fuelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DC2626")
    }
    private val svcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
    }
    private val otherPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FBBF24")
    }
    private val rect = RectF()

    fun setPercentages(fuel: Float, service: Float, other: Float) {
        fuelPct = fuel.coerceIn(0f, 100f)
        svcPct = service.coerceIn(0f, 100f)
        otherPct = other.coerceIn(0f, 100f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val r = h / 2f
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, bgPaint)

        val total = fuelPct + svcPct + otherPct
        if (total <= 0f) return

        val fW = w * (fuelPct / total)
        val sW = w * (svcPct / total)

        if (fW > 0f) {
            rect.set(0f, 0f, fW, h)
            canvas.drawRoundRect(rect, r, r, fuelPaint)
        }
        if (sW > 0f) {
            rect.set(fW, 0f, fW + sW, h)
            canvas.drawRect(rect, svcPaint)
        }
        if (otherPct > 0f) {
            rect.set(fW + sW, 0f, w, h)
            canvas.drawRoundRect(rect, r, r, otherPaint)
        }
    }
}
