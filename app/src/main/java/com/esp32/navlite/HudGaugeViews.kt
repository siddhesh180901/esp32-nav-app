package com.esp32.navlite

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * True G2 Continuous-Curvature Squircle Container (Superellipse n = 3.4).
 * Style variants controlled via android:tag ->
 * "hero_red" | "tile_dark" | "card_dark" | "btn_red" | "btn_dark" | "input_dark" | "pill_dark"
 */
class G2CardLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private fun dp(v: Float) = v * resources.displayMetrics.density

    private val fillPath = Path()
    private val strokePath = Path()
    private val fillRect = RectF()
    private val strokeRect = RectF()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    init {
        setWillNotDraw(false)
    }

    private fun styleKey(): String = tag?.toString()?.trim().orEmpty()

    private fun cornerRadiusDp(): Float = when (styleKey()) {
        "hero_red" -> 22f
        "card_dark" -> 18f
        "btn_red" -> 18f
        "tile_dark" -> 16f
        "input_dark" -> 14f
        "pill_dark" -> 14f
        "btn_dark" -> 13f
        else -> 16f
    }

    private fun buildG2SquirclePath(path: Path, rect: RectF, cornerDp: Float) {
        path.reset()
        val w = rect.width()
        val h = rect.height()
        if (w <= 0f || h <= 0f) return

        val c = min(dp(cornerDp) * 1.24f, min(w, h) * 0.49f)
        val steps = 16
        val power = 2.0 / 3.4 // n = 3.4 -> G2 curvature continuous at straight-edge joins

        val l = rect.left
        val t = rect.top
        val r = rect.right
        val b = rect.bottom

        path.moveTo(l + c, t)
        path.lineTo(r - c, t)

        // Top-Right G2 corner
        for (i in 1..steps) {
            val theta = (Math.PI / 2.0) * i / steps
            val x = (r - c) + c * sin(theta).pow(power).toFloat()
            val y = (t + c) - c * cos(theta).pow(power).toFloat()
            path.lineTo(x, y)
        }

        path.lineTo(r, b - c)

        // Bottom-Right G2 corner
        for (i in 1..steps) {
            val theta = (Math.PI / 2.0) * i / steps
            val x = (r - c) + c * cos(theta).pow(power).toFloat()
            val y = (b - c) + c * sin(theta).pow(power).toFloat()
            path.lineTo(x, y)
        }

        path.lineTo(l + c, b)

        // Bottom-Left G2 corner
        for (i in 1..steps) {
            val theta = (Math.PI / 2.0) * i / steps
            val x = (l + c) - c * sin(theta).pow(power).toFloat()
            val y = (b - c) + c * cos(theta).pow(power).toFloat()
            path.lineTo(x, y)
        }

        path.lineTo(l, t + c)

        // Top-Left G2 corner
        for (i in 1..steps) {
            val theta = (Math.PI / 2.0) * i / steps
            val x = (l + c) - c * cos(theta).pow(power).toFloat()
            val y = (t + c) - c * sin(theta).pow(power).toFloat()
            path.lineTo(x, y)
        }

        path.close()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        val wf = w.toFloat()
        val hf = h.toFloat()
        val key = styleKey()
        val strokeW = when (key) {
            "hero_red" -> dp(1.2f)
            "tile_dark" -> dp(1.1f)
            "btn_red" -> dp(1.0f)
            else -> dp(1.0f)
        }

        fillRect.set(0f, 0f, wf, hf)
        strokeRect.set(strokeW / 2f, strokeW / 2f, wf - strokeW / 2f, hf - strokeW / 2f)

        val rad = cornerRadiusDp()
        buildG2SquirclePath(fillPath, fillRect, rad)
        buildG2SquirclePath(strokePath, strokeRect, rad)

        strokePaint.strokeWidth = strokeW

        when (key) {
            "hero_red" -> {
                fillPaint.shader = LinearGradient(
                    0f, 0f, wf, hf,
                    intArrayOf(
                        Color.parseColor("#6B0B11"),
                        Color.parseColor("#B51720"),
                        Color.parseColor("#8A1017"),
                        Color.parseColor("#4C060A")
                    ),
                    floatArrayOf(0f, 0.36f, 0.72f, 1f),
                    Shader.TileMode.CLAMP
                )
                strokePaint.color = Color.parseColor("#55EF4444")
            }
            "tile_dark" -> {
                fillPaint.shader = LinearGradient(
                    0f, 0f, 0f, hf,
                    Color.parseColor("#1C1E24"),
                    Color.parseColor("#13151A"),
                    Shader.TileMode.CLAMP
                )
                strokePaint.color = Color.parseColor("#631B22")
            }
            "btn_red" -> {
                fillPaint.shader = LinearGradient(
                    0f, 0f, wf, 0f,
                    intArrayOf(
                        Color.parseColor("#8E1118"),
                        Color.parseColor("#C21C25"),
                        Color.parseColor("#8E1118")
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
                strokePaint.color = Color.parseColor("#66F87171")
            }
            "btn_dark" -> {
                fillPaint.shader = null
                fillPaint.color = Color.parseColor("#1D2027")
                strokePaint.color = Color.parseColor("#323743")
            }
            "input_dark" -> {
                fillPaint.shader = null
                fillPaint.color = Color.parseColor("#121419")
                strokePaint.color = Color.parseColor("#303542")
            }
            "pill_dark" -> {
                fillPaint.shader = null
                fillPaint.color = Color.parseColor("#16181E")
                strokePaint.color = Color.parseColor("#2E3340")
            }
            else -> { // card_dark
                fillPaint.shader = LinearGradient(
                    0f, 0f, 0f, hf,
                    Color.parseColor("#1B1D23"),
                    Color.parseColor("#121419"),
                    Shader.TileMode.CLAMP
                )
                strokePaint.color = Color.parseColor("#2B303C")
            }
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        canvas.drawPath(fillPath, fillPaint)
        val save = canvas.save()
        canvas.clipPath(fillPath)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(save)
        canvas.drawPath(strokePath, strokePaint)
    }
}

/**
 * Compact Live Heading Tape (compatible with MainActivity.kt compassTapeView.setHeading).
 */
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
        color = Color.parseColor("#3A3F4B")
        strokeWidth = dp(1.2f)
        style = Paint.Style.STROKE
    }

    private val majorTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        strokeWidth = dp(1.8f)
        strokeCap = Paint.Cap.ROUND
    }

    private val minorTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        strokeWidth = dp(1.2f)
        strokeCap = Paint.Cap.ROUND
    }

    private val cardinalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8FAFC")
        textSize = sp(12f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val degreePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textSize = sp(10f)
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
        if (abs(diff) < 0.5f) return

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
        val lineY = h * 0.64f
        val visibleSpanDeg = 120f
        val pxPerDeg = (w - padX * 2f) / visibleSpanDeg

        canvas.drawLine(padX, lineY, w - padX, lineY, linePaint)

        val startStep = ((currentDeg - 65f) / 15f).toInt()
        val endStep = ((currentDeg + 65f) / 15f).toInt()

        for (step in startStep..endStep) {
            val degVal = step * 15f
            val x = cx + (degVal - currentDeg) * pxPerDeg
            if (x < padX + dp(6f) || x > w - padX - dp(6f)) continue

            val norm = ((step * 15) % 360 + 360) % 360
            val cLabel = cardinalLabel(norm)

            if (cLabel != null) {
                canvas.drawLine(x, lineY - dp(4f), x, lineY + dp(4f), majorTickPaint)
                canvas.drawText(cLabel, x, lineY - dp(8f), cardinalPaint)
            } else {
                canvas.drawLine(x, lineY - dp(2.5f), x, lineY + dp(2.5f), minorTickPaint)
                if (norm % 30 == 0) {
                    canvas.drawText("${norm}°", x, lineY - dp(8f), degreePaint)
                }
            }
        }

        val tipY = lineY + dp(4f)
        val baseY = lineY + dp(11f)
        val halfBase = dp(4.5f)
        pointerPath.reset()
        pointerPath.moveTo(cx, tipY)
        pointerPath.lineTo(cx - halfBase, baseY)
        pointerPath.lineTo(cx + halfBase, baseY)
        pointerPath.close()
        canvas.drawPath(pointerPath, pointerPaint)
    }
}

/**
 * Option 03 Dual-Ring Circular Analog-Digital Speedometer Dial
 * (Compatible with existing MainActivity.kt speedArcView.setSpeed).
 */
class SpeedArcView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity

    private var displaySpeed = 0f
    private val maxScale = 160f
    private val redlineStart = 110f
    private var animator: ValueAnimator? = null

    private val arcRect = RectF()
    private val innerArcRect = RectF()

    private val outerShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#66000000")
        style = Paint.Style.FILL
    }

    private val outerBezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(5f)
    }

    private val dialFacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0E1014")
        style = Paint.Style.FILL
    }

    private val innerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(6.5f)
    }

    private val innerCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#14171D")
        style = Paint.Style.FILL
    }

    private val redZoneArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#C81E27")
        style = Paint.Style.STROKE
        strokeWidth = dp(2.2f)
        strokeCap = Paint.Cap.ROUND
    }

    private val majorTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        strokeWidth = dp(2.0f)
        strokeCap = Paint.Cap.ROUND
    }

    private val redMajorTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DC2626")
        strokeWidth = dp(2.2f)
        strokeCap = Paint.Cap.ROUND
    }

    private val minorTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6B7280")
        strokeWidth = dp(1.1f)
        strokeCap = Paint.Cap.ROUND
    }

    private val scaleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        textSize = sp(11f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val redScaleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DC2626")
        textSize = sp(11f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        strokeWidth = dp(3.0f)
        strokeCap = Paint.Cap.ROUND
    }

    private val topMarkerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DC2626")
        strokeWidth = dp(2.4f)
        strokeCap = Paint.Cap.ROUND
    }

    private val speedNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        textSize = sp(44f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val speedUnitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A1A8B3")
        textSize = sp(13f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }

    fun setSpeed(kmh: Int) {
        val target = kmh.coerceAtLeast(0).toFloat()
        if (abs(target - displaySpeed) < 0.2f) return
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

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        val cx = w / 2f
        val cy = h / 2f
        val r = (min(w, h) / 2f) - dp(8f)

        outerBezelPaint.shader = LinearGradient(
            cx - r, cy - r, cx + r, cy + r,
            intArrayOf(
                Color.parseColor("#C2C8D1"),
                Color.parseColor("#474D57"),
                Color.parseColor("#9DA4B0"),
                Color.parseColor("#262A32")
            ),
            floatArrayOf(0f, 0.35f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )

        val innerR = r * 0.56f
        innerRingPaint.shader = LinearGradient(
            cx, cy - innerR, cx, cy + innerR,
            intArrayOf(
                Color.parseColor("#9BA2AE"),
                Color.parseColor("#353A44"),
                Color.parseColor("#69707D")
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w / 2f
        val cy = h / 2f
        val outerR = (min(w, h) / 2f) - dp(8f)
        if (outerR <= dp(30f)) return

        // Soft drop shadow behind bezel
        canvas.drawCircle(cx, cy + dp(3f), outerR + dp(2f), outerShadowPaint)

        // Pitch-black circular dial face & brushed metallic outer bezel
        canvas.drawCircle(cx, cy, outerR, dialFacePaint)
        canvas.drawCircle(cx, cy, outerR, outerBezelPaint)

        // Subtle redline outer accent arc (110 -> 160 km/h)
        val startAngle = 135f
        val sweepTotal = 270f
        val tickOuterR = outerR - dp(6.5f)
        arcRect.set(cx - tickOuterR, cy - tickOuterR, cx + tickOuterR, cy + tickOuterR)
        val redStartAngle = startAngle + (redlineStart / maxScale) * sweepTotal
        val redSweep = ((maxScale - redlineStart) / maxScale) * sweepTotal
        canvas.drawArc(arcRect, redStartAngle, redSweep, false, redZoneArcPaint)

        // Scale ticks & numbers (0 to 160 km/h)
        val totalMinorSteps = 32 // every 5 km/h
        for (i in 0..totalMinorSteps) {
            val speedVal = i * 5f
            val angleDeg = startAngle + (speedVal / maxScale) * sweepTotal
            val rad = Math.toRadians(angleDeg.toDouble())
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()

            val isMajor = (i % 4 == 0) // every 20 km/h
            val isRed = speedVal >= redlineStart

            val innerTickR = if (isMajor) tickOuterR - dp(8.5f) else tickOuterR - dp(4.5f)
            val paint = when {
                isMajor && isRed -> redMajorTickPaint
                isMajor -> majorTickPaint
                else -> minorTickPaint
            }

            canvas.drawLine(
                cx + innerTickR * cosA,
                cy + innerTickR * sinA,
                cx + tickOuterR * cosA,
                cy + tickOuterR * sinA,
                paint
            )

            if (isMajor) {
                val labelR = tickOuterR - dp(19.5f)
                val tPaint = if (isRed) redScaleTextPaint else scaleTextPaint
                val lx = cx + labelR * cosA
                val ly = cy + labelR * sinA - (tPaint.descent() + tPaint.ascent()) / 2f
                canvas.drawText(speedVal.toInt().toString(), lx, ly, tPaint)
            }
        }

        // Inner raised metallic ring & dark digital readout core
        val innerR = outerR * 0.56f
        canvas.drawCircle(cx, cy, innerR, innerCorePaint)
        canvas.drawCircle(cx, cy, innerR, innerRingPaint)

        // Subtle red top center marker on inner ring (like superbike cluster)
        canvas.drawLine(cx, cy - innerR - dp(3.5f), cx, cy - innerR + dp(3.5f), topMarkerPaint)

        // Subtle redline curve on inner ring right side
        val innerRedR = innerR + dp(4f)
        innerArcRect.set(cx - innerRedR, cy - innerRedR, cx + innerRedR, cy + innerRedR)
        canvas.drawArc(innerArcRect, -40f, 80f, false, redZoneArcPaint)

        // Animated Crisp White Speed Needle
        val clamped = displaySpeed.coerceIn(0f, maxScale)
        val needleAngle = startAngle + (clamped / maxScale) * sweepTotal
        val needleRad = Math.toRadians(needleAngle.toDouble())
        val nCos = cos(needleRad).toFloat()
        val nSin = sin(needleRad).toFloat()
        val needleStartR = innerR - dp(2f)
        val needleEndR = tickOuterR - dp(1.5f)

        canvas.drawLine(
            cx + needleStartR * nCos,
            cy + needleStartR * nSin,
            cx + needleEndR * nCos,
            cy + needleEndR * nSin,
            needlePaint
        )

        // Centered Digital Speed Readout + km/h
        val numStr = displaySpeed.roundToInt().toString()
        val numY = cy + dp(4f)
        canvas.drawText(numStr, cx, numY, speedNumPaint)
        canvas.drawText("km/h", cx, numY + dp(20f), speedUnitPaint)
    }
}
