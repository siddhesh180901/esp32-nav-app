package com.esp32.navlite

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class BikeXrayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var isConnected = false
    private var liveVolt = 0f
    private var liveTempC = -1
    private var lowVoltLim = 11.8f
    private var hotTempLim = 65

    private var pulseFactor = 0.6f
    private var pulseAnim: ValueAnimator? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#66000000")
        style = Paint.Style.FILL
    }
    private val tyrePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0D0F14")
        style = Paint.Style.STROKE
        strokeWidth = 7.5f
    }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#475569")
        style = Paint.Style.STROKE
        strokeWidth = 2.0f
    }
    private val spokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155")
        strokeWidth = 1.4f
    }
    private val bodyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#181C24")
        style = Paint.Style.FILL
    }
    private val bodyStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        style = Paint.Style.STROKE
        strokeWidth = 1.6f
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val accentRedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DC2626")
        style = Paint.Style.STROKE
        strokeWidth = 2.0f
        strokeCap = Paint.Cap.ROUND
    }
    private val metalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        style = Paint.Style.STROKE
        strokeWidth = 2.8f
        strokeCap = Paint.Cap.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val zoneFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val zoneStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.7f
        strokeJoin = Paint.Join.ROUND
    }
    private val leaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D911141B")
        style = Paint.Style.FILL
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.2f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val hintTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textSize = 8.2f
        textAlign = Paint.Align.CENTER
    }

    private val pathTemp = Path()
    private val rectTemp = RectF()

    fun updateState(
        connected: Boolean,
        volt: Float,
        tempC: Int,
        lowVoltLimit: Float,
        hotTempLimit: Int
    ) {
        isConnected = connected
        liveVolt = volt
        liveTempC = tempC
        lowVoltLim = lowVoltLimit
        hotTempLim = hotTempLimit

        val needPulse = connected && (isEngineHot() || isBatteryWarn())
        if (needPulse) {
            startPulse()
        } else {
            stopPulse()
        }
        invalidate()
    }

    private fun isEngineHot(): Boolean = isConnected && liveTempC >= hotTempLim

    private fun isBatteryWarn(): Boolean =
        isConnected && liveVolt >= 1.0f && (liveVolt < lowVoltLim || liveVolt > 14.8f)

    private fun engineZoneColor(): Int {
        if (!isConnected || liveTempC < 0) return Color.parseColor("#475569")
        return when {
            liveTempC >= hotTempLim -> Color.parseColor("#EF4444") // Hot Red
            liveTempC >= hotTempLim - 6 -> Color.parseColor("#F97316") // Warm-High Orange
            liveTempC >= 45 -> Color.parseColor("#22D3EE") // Normal Warm Cyan
            else -> Color.parseColor("#3B82F6") // Cold Blue
        }
    }

    private fun batteryZoneColor(): Int {
        if (!isConnected || liveVolt < 1.0f) return Color.parseColor("#475569")
        return if (liveVolt < lowVoltLim || liveVolt > 14.8f) {
            Color.parseColor("#FACC15") // Warning Yellow
        } else {
            Color.parseColor("#22C55E") // Healthy Green
        }
    }

    private fun startPulse() {
        if (pulseAnim?.isRunning == true) return
        pulseAnim = ValueAnimator.ofFloat(0.35f, 1.0f).apply {
            duration = 750L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                pulseFactor = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopPulse() {
        pulseAnim?.cancel()
        pulseAnim = null
        pulseFactor = 0.65f
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopPulse()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Virtual 320 x 165 coordinate space scaled cleanly without distortion
        val vw = 320f
        val vh = 165f
        val scale = min(w / vw, h / vh)
        val dx = (w - vw * scale) / 2f
        val dy = (h - vh * scale) / 2f

        canvas.save()
        canvas.translate(dx, dy)
        canvas.scale(scale, scale)

        // Subtle cockpit floor glow
        rectTemp.set(42f, 134f, 278f, 149f)
        canvas.drawOval(rectTemp, shadowPaint)

        // 1. WHEELS (Rear & Front)
        drawWheel(canvas, 78f, 113f, 27f)
        drawWheel(canvas, 244f, 113f, 27f)

        // 2. SWINGARM & FRONT FORKS
        metalPaint.strokeWidth = 3.2f
        canvas.drawLine(78f, 113f, 142f, 108f, metalPaint) // Swingarm
        metalPaint.color = Color.parseColor("#CBD5E1")
        metalPaint.strokeWidth = 3.0f
        canvas.drawLine(244f, 113f, 214f, 46f, metalPaint) // Front fork
        metalPaint.color = Color.parseColor("#94A3B8")
        metalPaint.strokeWidth = 2.2f
        canvas.drawLine(212f, 49f, 200f, 52f, metalPaint) // Clip-on handlebar

        // 3. ANGULAR CBR250R EXHAUST MUFFLER
        pathTemp.reset()
        pathTemp.moveTo(148f, 122f)
        pathTemp.lineTo(126f, 121f)
        pathTemp.lineTo(74f, 101f)
        pathTemp.lineTo(70f, 94f)
        pathTemp.lineTo(80f, 90f)
        pathTemp.lineTo(130f, 113f)
        pathTemp.close()
        bodyFillPaint.color = Color.parseColor("#232834")
        canvas.drawPath(pathTemp, bodyFillPaint)
        canvas.drawPath(pathTemp, bodyStrokePaint)

        // 4. CBR250R CHASSIS, TAIL, TANK & FULL FAIRING SILHOUETTE
        pathTemp.reset()
        // Sharp tail -> split seats -> sculpted tank -> nose fairing -> belly pan
        pathTemp.moveTo(46f, 60f)
        pathTemp.lineTo(94f, 63f)   // Pillion seat
        pathTemp.lineTo(106f, 70f)  // Step down to rider seat
        pathTemp.lineTo(146f, 73f)  // Rider seat
        pathTemp.quadTo(166f, 44f, 198f, 49f) // CBR Fuel tank hump
        pathTemp.lineTo(214f, 52f)
        pathTemp.lineTo(234f, 34f)  // Windscreen top
        pathTemp.lineTo(251f, 48f)  // Nose cowl
        pathTemp.lineTo(266f, 62f)  // Sharp CBR headlight nose
        pathTemp.lineTo(246f, 76f)  // Side fairing intake
        pathTemp.lineTo(222f, 116f) // Lower fairing front
        pathTemp.lineTo(154f, 123f) // Belly pan
        pathTemp.lineTo(140f, 104f) // Frame pivot
        pathTemp.lineTo(116f, 92f)  // Subframe underside
        pathTemp.lineTo(54f, 68f)   // Tail underside
        pathTemp.close()

        bodyFillPaint.shader = LinearGradient(
            46f, 34f, 266f, 125f,
            Color.parseColor("#212632"),
            Color.parseColor("#11141B"),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(pathTemp, bodyFillPaint)
        bodyFillPaint.shader = null
        canvas.drawPath(pathTemp, bodyStrokePaint)

        // CBR Racing Red Fairing & Tail Accent Stripes
        canvas.drawLine(56f, 64f, 92f, 66f, accentRedPaint)
        canvas.drawLine(162f, 56f, 206f, 56f, accentRedPaint)
        canvas.drawLine(218f, 68f, 255f, 62f, accentRedPaint)

        // Headlight Slit
        bgPaint.color = if (isConnected) Color.parseColor("#F8FAFC") else Color.parseColor("#475569")
        pathTemp.reset()
        pathTemp.moveTo(251f, 53f)
        pathTemp.lineTo(263f, 61f)
        pathTemp.lineTo(254f, 64f)
        pathTemp.close()
        canvas.drawPath(pathTemp, bgPaint)

        // 5. X-RAY ZONE A: BATTERY (Under Rider Seat)
        val battColor = batteryZoneColor()
        val battAlpha = if (isBatteryWarn()) (110 + (120 * pulseFactor)).toInt() else if (isConnected) 115 else 35
        val bx = 127f
        val by = 82f
        glowPaint.shader = RadialGradient(
            bx, by, 26f,
            Color.argb(battAlpha, Color.red(battColor), Color.green(battColor), Color.blue(battColor)),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(bx, by, 26f, glowPaint)
        glowPaint.shader = null

        zoneFillPaint.color = Color.argb(95, Color.red(battColor), Color.green(battColor), Color.blue(battColor))
        zoneStrokePaint.color = battColor
        rectTemp.set(114f, 74f, 140f, 91f)
        canvas.drawRoundRect(rectTemp, 3f, 3f, zoneFillPaint)
        canvas.drawRoundRect(rectTemp, 3f, 3f, zoneStrokePaint)
        // Battery terminals
        canvas.drawRect(118f, 71f, 123f, 74f, zoneStrokePaint)
        canvas.drawRect(131f, 71f, 136f, 74f, zoneStrokePaint)
        // Lightning bolt / + sign inside battery
        zoneStrokePaint.strokeWidth = 1.4f
        canvas.drawLine(127f, 78f, 127f, 87f, zoneStrokePaint)
        canvas.drawLine(123f, 82.5f, 131f, 82.5f, zoneStrokePaint)

        // 6. X-RAY ZONE B: ENGINE BLOCK (Center-Lower Frame)
        val engColor = engineZoneColor()
        val engAlpha = if (isEngineHot()) (120 + (120 * pulseFactor)).toInt() else if (isConnected && liveTempC >= 0) 125 else 35
        val ex = 182f
        val ey = 97f
        glowPaint.shader = RadialGradient(
            ex, ey, 36f,
            Color.argb(engAlpha, Color.red(engColor), Color.green(engColor), Color.blue(engColor)),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(ex, ey, 36f, glowPaint)
        glowPaint.shader = null

        // Stylized CBR250R DOHC Single Cylinder + Crankcase
        zoneFillPaint.color = Color.argb(90, Color.red(engColor), Color.green(engColor), Color.blue(engColor))
        zoneStrokePaint.color = engColor
        zoneStrokePaint.strokeWidth = 1.7f
        pathTemp.reset()
        pathTemp.moveTo(168f, 77f)  // Cylinder head top-left
        pathTemp.lineTo(195f, 75f)  // Cylinder head top-right
        pathTemp.lineTo(203f, 96f)  // Cylinder front
        pathTemp.lineTo(198f, 114f) // Crankcase bottom-front
        pathTemp.lineTo(162f, 115f) // Crankcase bottom-rear
        pathTemp.lineTo(157f, 97f)  // Clutch side
        pathTemp.close()
        canvas.drawPath(pathTemp, zoneFillPaint)
        canvas.drawPath(pathTemp, zoneStrokePaint)
        // Clutch cover ring & cylinder fins
        canvas.drawCircle(174f, 104f, 8f, zoneStrokePaint)
        canvas.drawLine(171f, 83f, 194f, 82f, zoneStrokePaint)
        canvas.drawLine(170f, 89f, 197f, 88f, zoneStrokePaint)

        // 7. CALLOUT TAGS (Leader Lines + Pills)
        val battLabel = when {
            !isConnected || liveVolt < 1.0f -> "BATT --.-V"
            liveVolt > 14.8f -> String.format(Locale.US, "HI %.1fV!", liveVolt)
            liveVolt < lowVoltLim -> String.format(Locale.US, "LOW %.1fV!", liveVolt)
            else -> String.format(Locale.US, "BATT %.1fV", liveVolt)
        }
        drawCallout(canvas, 120f, 73f, 66f, 24f, battLabel, battColor)

        val engLabel = when {
            !isConnected || liveTempC < 0 -> "ENG --°C"
            liveTempC >= hotTempLim -> "HOT ${liveTempC}°C!"
            liveTempC < 45 -> "COLD ${liveTempC}°C"
            else -> "ENG ${liveTempC}°C"
        }
        drawCallout(canvas, 194f, 76f, 252f, 24f, engLabel, engColor)

        // Bottom subtle legend
        canvas.drawText(
            "ENG: Blue Cold → Red Hot   •   BATT: Green OK / Yellow Warn   (Tap for Graphs)",
            vw / 2f,
            159f,
            hintTextPaint
        )

        canvas.restore()
    }

    private fun drawWheel(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        canvas.drawCircle(cx, cy, r, tyrePaint)
        canvas.drawCircle(cx, cy, r - 6.5f, rimPaint)
        canvas.drawCircle(cx, cy, 4.5f, rimPaint)
        for (i in 0 until 5) {
            val ang = Math.toRadians(i * 72.0)
            val x2 = cx + (r - 7f) * cos(ang).toFloat()
            val y2 = cy + (r - 7f) * sin(ang).toFloat()
            canvas.drawLine(cx, cy, x2, y2, spokePaint)
        }
    }

    private fun drawCallout(
        canvas: Canvas,
        fromX: Float,
        fromY: Float,
        boxCx: Float,
        boxCy: Float,
        text: String,
        accentColor: Int
    ) {
        leaderPaint.color = accentColor
        canvas.drawLine(fromX, fromY, boxCx, boxCy + 9f, leaderPaint)
        canvas.drawCircle(fromX, fromY, 2.3f, zoneStrokePaint.apply { color = accentColor })

        val tw = badgeTextPaint.measureText(text) + 14f
        rectTemp.set(boxCx - tw / 2f, boxCy - 9f, boxCx + tw / 2f, boxCy + 9f)
        canvas.drawRoundRect(rectTemp, 6f, 6f, badgeBgPaint)
        leaderPaint.color = accentColor
        canvas.drawRoundRect(rectTemp, 6f, 6f, leaderPaint)

        badgeTextPaint.color = accentColor
        canvas.drawText(text, boxCx, boxCy + 3.2f, badgeTextPaint)
    }
}
