package com.esp32.navlite

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class ChartPoint(
    val timestampMs: Long,
    val value: Float,
    val tag: String = "",
    val isAlert: Boolean = false
)

class HealthChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity

    private var points: List<ChartPoint> = emptyList()
    private var unit: String = ""
    private var decimals: Int = 1
    private var minY: Float = 0f
    private var maxY: Float = 100f
    private var lowLimit: Float? = null
    private var highLimit: Float? = null
    private var selectedIndex: Int = -1

    private val timeFmt = SimpleDateFormat("HH:mm", Locale.US)

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#242936")
        strokeWidth = dp(1f)
        style = Paint.Style.STROKE
    }

    private val limitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CCEF4444")
        strokeWidth = dp(1.2f)
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(dp(5f), dp(4f)), 0f)
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        strokeWidth = dp(2.2f)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val alertDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4444")
        style = Paint.Style.FILL
    }

    private val axisTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textSize = sp(10f)
    }

    private val limitTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F87171")
        textSize = sp(9f)
        textAlign = Paint.Align.RIGHT
    }

    private val emptyTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textSize = sp(12f)
        textAlign = Paint.Align.CENTER
    }

    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#88FFFFFF")
        strokeWidth = dp(1f)
    }

    private val tooltipBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E61E2430")
        style = Paint.Style.FILL
    }

    private val tooltipTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = sp(10.5f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val linePath = Path()
    private val fillPath = Path()
    private var cachedXs: FloatArray = FloatArray(0)
    private var cachedYs: FloatArray = FloatArray(0)

    fun setChartData(
        data: List<ChartPoint>,
        unitLabel: String,
        lineColor: Int,
        yMinDefault: Float,
        yMaxDefault: Float,
        lowLimitVal: Float? = null,
        highLimitVal: Float? = null,
        decimalPlaces: Int = 1
    ) {
        points = data.takeLast(60)
        unit = unitLabel
        decimals = decimalPlaces
        lowLimit = lowLimitVal
        highLimit = highLimitVal
        linePaint.color = lineColor
        dotPaint.color = lineColor
        selectedIndex = -1

        var lo = yMinDefault
        var hi = yMaxDefault
        for (p in points) {
            if (p.value < lo) lo = p.value - 0.5f
            if (p.value > hi) hi = p.value + 0.5f
        }
        lowLimitVal?.let { if (it < lo) lo = it - 0.5f }
        highLimitVal?.let { if (it > hi) hi = it + 0.5f }

        minY = lo
        maxY = max(lo + 1f, hi)
        invalidate()
    }

    private fun fmtVal(v: Float): String {
        return if (decimals == 0) {
            "${v.toInt()}$unit"
        } else {
            String.format(Locale.US, "%.${decimals}f%s", v, unit)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (points.isEmpty() || cachedXs.isEmpty()) return super.onTouchEvent(event)
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                var bestIdx = 0
                var bestDist = Float.MAX_VALUE
                for (i in cachedXs.indices) {
                    val d = abs(event.x - cachedXs[i])
                    if (d < bestDist) {
                        bestDist = d
                        bestIdx = i
                    }
                }
                if (selectedIndex != bestIdx) {
                    selectedIndex = bestIdx
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val padL = dp(38f)
        val padR = dp(10f)
        val padT = dp(20f)
        val padB = dp(22f)
        val chartW = max(1f, w - padL - padR)
        val chartH = max(1f, h - padT - padB)

        if (points.isEmpty()) {
            canvas.drawText("No readings yet (Connect ESP32 or long-press +LOG)", w / 2f, h / 2f, emptyTextPaint)
            return
        }

        fun yFor(v: Float): Float {
            val ratio = ((v - minY) / (maxY - minY)).coerceIn(0f, 1f)
            return padT + chartH * (1f - ratio)
        }

        // 3 Horizontal Gridlines + Y Labels
        axisTextPaint.textAlign = Paint.Align.RIGHT
        for (i in 0..2) {
            val frac = i / 2f
            val valAt = minY + (maxY - minY) * (1f - frac)
            val y = padT + chartH * frac
            canvas.drawLine(padL, y, w - padR, y, gridPaint)
            canvas.drawText(fmtVal(valAt), padL - dp(5f), y + dp(3.5f), axisTextPaint)
        }

        // Dotted Warning Limit Lines
        lowLimit?.let { lim ->
            val y = yFor(lim)
            canvas.drawLine(padL, y, w - padR, y, limitPaint)
            canvas.drawText("MIN ${fmtVal(lim)}", w - padR - dp(2f), y - dp(3f), limitTextPaint)
        }
        highLimit?.let { lim ->
            val y = yFor(lim)
            canvas.drawLine(padL, y, w - padR, y, limitPaint)
            canvas.drawText("MAX ${fmtVal(lim)}", w - padR - dp(2f), y - dp(3f), limitTextPaint)
        }

        // Compute coordinates
        val n = points.size
        cachedXs = FloatArray(n)
        cachedYs = FloatArray(n)
        linePath.reset()
        fillPath.reset()

        for (i in 0 until n) {
            val x = if (n == 1) padL + chartW / 2f else padL + (i.toFloat() / (n - 1)) * chartW
            val y = yFor(points[i].value)
            cachedXs[i] = x
            cachedYs[i] = y
            if (i == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, padT + chartH)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }

        if (n >= 2) {
            fillPath.lineTo(cachedXs[n - 1], padT + chartH)
            fillPath.close()

            val baseColor = linePaint.color
            val topAlpha = Color.argb(65, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
            fillPaint.shader = LinearGradient(0f, padT, 0f, padT + chartH, topAlpha, Color.TRANSPARENT, Shader.TileMode.CLAMP)
            canvas.drawPath(fillPath, fillPaint)
            canvas.drawPath(linePath, linePaint)
        }

        // Points
        val dotR = if (n > 30) dp(2.2f) else dp(3.2f)
        for (i in 0 until n) {
            val p = points[i]
            val paint = if (p.isAlert) alertDotPaint else dotPaint
            canvas.drawCircle(cachedXs[i], cachedYs[i], if (i == selectedIndex) dotR + dp(2f) else dotR, paint)
        }

        // X-Axis Time Labels (Start, Mid, End)
        axisTextPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(timeFmt.format(Date(points.first().timestampMs)), padL, h - dp(4f), axisTextPaint)
        if (n >= 3) {
            axisTextPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(timeFmt.format(Date(points[n / 2].timestampMs)), padL + chartW / 2f, h - dp(4f), axisTextPaint)
        }
        if (n >= 2) {
            axisTextPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(timeFmt.format(Date(points.last().timestampMs)), w - padR, h - dp(4f), axisTextPaint)
        }

        // Touch Tooltip
        if (selectedIndex in 0 until n) {
            val sx = cachedXs[selectedIndex]
            val sy = cachedYs[selectedIndex]
            val sp = points[selectedIndex]
            canvas.drawLine(sx, padT, sx, padT + chartH, cursorPaint)

            val label = "${timeFmt.format(Date(sp.timestampMs))} • ${fmtVal(sp.value)}" +
                if (sp.tag.isNotEmpty()) " [${sp.tag}]" else ""
            val tw = tooltipTextPaint.measureText(label) + dp(14f)
            val tx = sx.coerceIn(padL + tw / 2f, w - padR - tw / 2f)
            canvas.drawRoundRect(tx - tw / 2f, dp(1f), tx + tw / 2f, dp(17f), dp(6f), dp(6f), tooltipBgPaint)
            canvas.drawText(label, tx, dp(13f), tooltipTextPaint)
            canvas.drawCircle(sx, sy, dp(5f), cursorPaint)
        }
    }
}
