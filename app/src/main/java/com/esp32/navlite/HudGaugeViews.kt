package com.esp32.navlite

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class CompassTapeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity

    private var currentDeg = 45f
    private var animator: ValueAnimator? = null

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#475569")
        strokeWidth = dp(1.5f)
        style = Paint.Style.STROKE
    }

    private val majorTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        strokeWidth = dp(2f)
        strokeCap = Paint.Cap.ROUND
    }

    private val minorTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        strokeWidth = dp(1.4f)
        strokeCap = Paint.Cap.ROUND
    }

    private val cardinalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8FAFC")
        textSize = sp(14f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val degreePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textSize = sp(11f)
        textAlign = Paint.Align.CENTER
    }

    private val pointerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DC2626")
        style = Paint.Style.FILL
    }

    private val pointerPath = Path()

    fun setHeading(cardinal: String) {
        val target = when (cardinal.trim().uppercase()) {
            "N" -> 0f
            "NE" -> 45f
            "E" -> 90f
            "SE" -> 135f
            "S" -> 180f
            "SW" -> 225f
            "W" -> 270f
            "NW" -> 315f
            else -> return
        }
        animateToDegree(target)
    }

    private fun animateToDegree(targetDeg: Float) {
        var diff = (targetDeg - currentDeg) % 360f
        if (diff > 180f) diff -= 360f
        if (diff < -180f) diff += 360f
        if (kotlin.math.abs(diff) < 0.5f) return

        val start = currentDeg
        val end = start + diff
        animator?.cancel()
        animator = ValueAnimator.ofFloat(start, end).apply {
            duration = 350L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                currentDeg = (((it.animatedValue as Float) % 360f) + 360f) % 360f
                invalidate()
            }
            start()
        }
    }

    private fun cardinalLabel(deg: Int): String? = when (deg) {
        0 -> "N"
        45 -> "NE"
        90 -> "E"
        135 -> "SE"
        180 -> "S"
        225 -> "SW"
        270 -> "W"
        315 -> "NW"
        else -> null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val padX = dp(10f)
        val cx = w / 2f
        val lineY = h * 0.62f
        val visibleSpanDeg = 120f
        val pxPerDeg = (w - padX * 2f) / visibleSpanDeg

        // Horizontal compass baseline
        canvas.drawLine(padX, lineY, w - padX, lineY, linePaint)

        // Ticks & labels every 15 degrees
        val startStep = ((currentDeg - 65f) / 15f).toInt()
        val endStep = ((currentDeg + 65f) / 15f).toInt()

        for (step in startStep..endStep) {
            val degVal = step * 15f
            val x = cx + (degVal - currentDeg) * pxPerDeg
            if (x < padX + dp(6f) || x > w - padX - dp(6f)) continue

            val norm = ((step * 15) % 360 + 360) % 360
            val cLabel = cardinalLabel(norm)

            if (cLabel != null) {
                canvas.drawLine(x, lineY - dp(5f), x, lineY + dp(5f), majorTickPaint)
                canvas.drawText(cLabel, x, lineY - dp(11f), cardinalPaint)
            } else {
                canvas.drawLine(x, lineY - dp(3f), x, lineY + dp(3f), minorTickPaint)
                if (norm % 30 == 0) {
                    canvas.drawText("${norm}°", x, lineY - dp(11f), degreePaint)
                }
            }
        }

        // Fixed center upward triangle pointer below the line
        val tipY = lineY + dp(6f)
        val baseY = lineY + dp(15f)
        val halfBase = dp(5.5f)
        pointerPath.reset()
        pointerPath.moveTo(cx, tipY)
        pointerPath.lineTo(cx - halfBase, baseY)
        pointerPath.lineTo(cx + halfBase, baseY)
        pointerPath.close()
        canvas.drawPath(pointerPath, pointerPaint)
    }
}

class SpeedArcView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity

    private var displaySpeed = 0f
    private var maxScale = 160f
    private var animator: ValueAnimator? = null
    private val arcRect = RectF()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#252B3B")
        strokeWidth = dp(9f)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DC2626")
        strokeWidth = dp(9f)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8FAFC")
        strokeWidth = dp(3f)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val speedNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        textSize = sp(44f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val speedUnitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textSize = sp(17f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    fun setSpeed(kmh: Int) {
        val target = kmh.coerceAtLeast(0).toFloat()
        if (kotlin.math.abs(target - displaySpeed) < 0.2f) return
        animator?.cancel()
        animator = ValueAnimator.ofFloat(displaySpeed, target).apply {
            duration = 320L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                displaySpeed = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val pad = dp(18f)
        val cx = w / 2f
        val r = min((w - pad * 2f) / 2f, h - pad * 1.4f).coerceAtLeast(dp(40f))
        val cy = h - pad * 0.65f

        arcRect.set(cx - r, cy - r, cx + r, cy + r)

        // Semi-circular background arch
        canvas.drawArc(arcRect, 180f, 180f, false, trackPaint)

        // Active crimson progress sweep
        val frac = (displaySpeed / maxScale).coerceIn(0f, 1f)
        val sweep = frac * 180f
        if (sweep > 0.5f) {
            canvas.drawArc(arcRect, 180f, sweep, false, activePaint)
        }

        // Crisp white tick mark on the arch at current speed
        val angleRad = Math.toRadians((180f + sweep).toDouble())
        val cosA = cos(angleRad).toFloat()
        val sinA = sin(angleRad).toFloat()
        val innerR = r - dp(8.5f)
        val outerR = r + dp(8.5f)
        canvas.drawLine(
            cx + innerR * cosA,
            cy + innerR * sinA,
            cx + outerR * cosA,
            cy + outerR * sinA,
            tickPaint
        )

        // Centered "48 km/h" inside the arch
        val numStr = displaySpeed.roundToInt().toString()
        val unitStr = " km/h"
        val numW = speedNumPaint.measureText(numStr)
        val unitW = speedUnitPaint.measureText(unitStr)
        val startX = cx - (numW + unitW) / 2f
        val textY = cy - r * 0.20f

        canvas.drawText(numStr, startX, textY, speedNumPaint)
        canvas.drawText(unitStr, startX + numW, textY, speedUnitPaint)
    }
}
