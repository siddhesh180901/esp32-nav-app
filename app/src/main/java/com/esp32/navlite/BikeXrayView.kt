package com.esp32.navlite

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

class BikeXrayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        /**
         * Ambient-aware CBR250R return-pipe to estimated engine temp curve.
         * Anchored at (ambient -> ambient) and (63C fan-on pipe -> 101C factory fan-on).
         */
        fun estimateEngineTemp(pipeTempC: Int, ambientTempC: Int = 26): Int {
            if (pipeTempC < 0) return -1
            val amb = ambientTempC.coerceIn(15, 42)
            if (pipeTempC <= amb) return pipeTempC
            val slope = (101f - amb) / (63f - amb)
            return (amb + (pipeTempC - amb) * slope).roundToInt().coerceIn(pipeTempC, 145)
        }
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity

    private var isConnected = false
    private var liveVolt = 0f
    private var livePipeTempC = -1
    private var liveAmbientTempC = 26
    private var lowVoltLim = 11.8f
    private var hotTempLim = 65

    private var pulseFactor = 0.65f
    private var pulseAnim: ValueAnimator? = null
    private var bikeBitmap: Bitmap? = null
    private var bitmapChecked = false

    private val clipPath = Path()
    private val imgRect = RectF()
    private val rectTemp = RectF()

    private val blackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.FILL
    }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val coreStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
    }
    private val leaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.3f)
        strokeCap = Paint.Cap.ROUND
    }
    private val boxBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC0D1017")
        style = Paint.Style.FILL
    }
    private val boxBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }
    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(8.2f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.08f
    }
    private val valueTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(12.2f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val subValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        textSize = sp(8.5f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val logoCbrPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F1F5F9")
        textSize = sp(15.5f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
        letterSpacing = 0.06f
    }
    private val logoModelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        textSize = sp(10.5f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
        letterSpacing = 0.10f
    }
    private val logoRedLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DC2626")
        strokeWidth = dp(1.8f)
        strokeCap = Paint.Cap.ROUND
    }
    private val missingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textSize = sp(11f)
        textAlign = Paint.Align.CENTER
    }

    fun updateState(
        connected: Boolean,
        volt: Float,
        tempC: Int,
        lowVoltLimit: Float,
        hotTempLimit: Int,
        ambientTempC: Int = 26
    ) {
        isConnected = connected
        liveVolt = volt
        livePipeTempC = tempC
        lowVoltLim = lowVoltLimit
        hotTempLim = hotTempLimit
        if (ambientTempC in 10..50) liveAmbientTempC = ambientTempC

        if (connected && (isEngineHot() || isBatteryWarn())) {
            startPulse()
        } else {
            stopPulse()
        }
        invalidate()
    }

    private fun ensureBitmapLoaded() {
        if (bitmapChecked) return
        bitmapChecked = true
        val resId = resources.getIdentifier("img_cbr_xray", "drawable", context.packageName)
        if (resId != 0) {
            try {
                bikeBitmap = BitmapFactory.decodeResource(resources, resId)
            } catch (_: Exception) {
                bikeBitmap = null
            }
        }
    }

    private fun isEngineHot(): Boolean = isConnected && livePipeTempC >= hotTempLim

    private fun isBatteryWarn(): Boolean =
        isConnected && liveVolt >= 1.0f && (liveVolt < lowVoltLim || liveVolt > 14.8f)

    private fun engineZoneColor(): Int {
        if (!isConnected || livePipeTempC < 0) return Color.parseColor("#64748B")
        return when {
            livePipeTempC >= hotTempLim -> Color.parseColor("#EF4444") // Overheat Red
            livePipeTempC >= 58 -> Color.parseColor("#F97316")         // Fan/Hot Orange
            livePipeTempC >= 42 -> Color.parseColor("#22D3EE")         // Warming Cyan
            else -> Color.parseColor("#3B82F6")                        // Cold Ice Blue
        }
    }

    private fun batteryZoneColor(): Int {
        if (!isConnected || liveVolt < 1.0f) return Color.parseColor("#64748B")
        return if (liveVolt < lowVoltLim || liveVolt > 14.8f) {
            Color.parseColor("#FACC15") // Warning Yellow
        } else {
            Color.parseColor("#22C55E") // Healthy Green
        }
    }

    private fun startPulse() {
        if (pulseAnim?.isRunning == true) return
        pulseAnim = ValueAnimator.ofFloat(0.35f, 1.0f).apply {
            duration = 700L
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
        pulseFactor = 0.7f
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        clipPath.reset()
        clipPath.addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), dp(12f), dp(12f), Path.Direction.CW)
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

        ensureBitmapLoaded()

        val save = canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawRect(0f, 0f, w, h, blackPaint)

        val bmp = bikeBitmap
        if (bmp != null) {
            val imgAspect = bmp.width.toFloat() / bmp.height.toFloat()
            val drawW = w
            val drawH = drawW / imgAspect
            val imgTop = ((h - drawH) * 0.48f).coerceAtLeast(dp(10f))
            imgRect.set(0f, imgTop, drawW, imgTop + drawH)
            canvas.drawBitmap(bmp, null, imgRect, bmpPaint)

            // Mask the AI "CBR 25DR" typo cleanly (strictly above tail cowl)
            rectTemp.set(0f, 0f, drawW * 0.345f, imgTop + drawH * 0.188f)
            canvas.drawRect(rectTemp, blackPaint)
        } else {
            imgRect.set(0f, dp(24f), w, h - dp(24f))
            canvas.drawText("Upload img_cbr_xray.png to res/drawable", w / 2f, h / 2f, missingPaint)
        }

        // Crisp CBR 250R Racing Badge (Top-Left)
        canvas.drawText("CBR", dp(10f), dp(21f), logoCbrPaint)
        canvas.drawText("250R", dp(18f), dp(33f), logoModelPaint)
        canvas.drawLine(dp(10f), dp(37f), dp(68f), dp(37f), logoRedLinePaint)

        // Exact X-Ray Coordinates on 246876.png
        val battX = imgRect.left + imgRect.width() * 0.485f
        val battY = imgRect.top + imgRect.height() * 0.415f
        val engX = imgRect.left + imgRect.width() * 0.530f
        val engY = imgRect.top + imgRect.height() * 0.635f
        val cylX = imgRect.left + imgRect.width() * 0.568f
        val cylY = imgRect.top + imgRect.height() * 0.515f

        // 1. LIVE BATTERY X-RAY GLOW (Under Rider Seat)
        val battColor = batteryZoneColor()
        val battAlpha = when {
            isBatteryWarn() -> (130 + (110 * pulseFactor)).toInt()
            isConnected && liveVolt >= 1.0f -> 150
            else -> 55
        }
        val battR = imgRect.height() * 0.15f
        glowPaint.shader = RadialGradient(
            battX, battY, max(dp(16f), battR),
            Color.argb(battAlpha, Color.red(battColor), Color.green(battColor), Color.blue(battColor)),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(battX, battY, max(dp(16f), battR), glowPaint)
        glowPaint.shader = null

        val bw = imgRect.width() * 0.026f
        val bh = imgRect.height() * 0.052f
        coreStrokePaint.color = Color.argb(if (isConnected) 210 else 95, Color.red(battColor), Color.green(battColor), Color.blue(battColor))
        rectTemp.set(battX - bw, battY - bh, battX + bw, battY + bh)
        canvas.drawRoundRect(rectTemp, dp(2f), dp(2f), coreStrokePaint)

        // 2. LIVE ENGINE X-RAY GLOW (Clutch Cover + Cylinder Block)
        val engColor = engineZoneColor()
        val engAlpha = when {
            isEngineHot() -> (145 + (100 * pulseFactor)).toInt()
            isConnected && livePipeTempC >= 0 -> 175
            else -> 50
        }
        val engR = imgRect.height() * 0.22f
        glowPaint.shader = RadialGradient(
            engX, engY, max(dp(22f), engR),
            Color.argb(engAlpha, Color.red(engColor), Color.green(engColor), Color.blue(engColor)),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(engX, engY, max(dp(22f), engR), glowPaint)

        val cylR = imgRect.height() * 0.14f
        glowPaint.shader = RadialGradient(
            cylX, cylY, max(dp(14f), cylR),
            Color.argb((engAlpha * 0.65f).toInt(), Color.red(engColor), Color.green(engColor), Color.blue(engColor)),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cylX, cylY, max(dp(14f), cylR), glowPaint)
        glowPaint.shader = null

        // 3. OPTION A CALLOUT BOX 1 — BATTERY (Top Center)
        val battVal = if (isConnected && liveVolt >= 1.0f) {
            String.format(Locale.US, "%.1f V", liveVolt)
        } else "--.- V"
        val battTitle = when {
            isBatteryWarn() && liveVolt > 14.8f -> "BATT HIGH!"
            isBatteryWarn() -> "BATT LOW!"
            else -> "BATTERY"
        }
        drawHudBox(
            canvas = canvas,
            anchorX = battX,
            anchorY = battY - bh,
            boxCx = w * 0.44f,
            boxTop = dp(6f),
            line1 = battTitle,
            line2 = battVal,
            line3 = null,
            accent = battColor,
            anchorBelowBox = true
        )

        // 4. OPTION A CALLOUT BOX 2 — ENGINE + PIPE TEMP (Bottom Center-Right)
        val estEng = estimateEngineTemp(livePipeTempC, liveAmbientTempC)
        val engTitle = if (isEngineHot()) "ENG HOT!" else "ENGINE"
        val engMain = if (isConnected && estEng >= 0) "~${estEng}°C" else "-- °C"
        val pipeSub = if (isConnected && livePipeTempC >= 0) "PIPE ${livePipeTempC}°C" else "PIPE --°C"
        drawHudBox(
            canvas = canvas,
            anchorX = engX,
            anchorY = engY + imgRect.height() * 0.08f,
            boxCx = w * 0.59f,
            boxTop = h - dp(42f),
            line1 = engTitle,
            line2 = engMain,
            line3 = pipeSub,
            accent = engColor,
            anchorBelowBox = false
        )

        canvas.restoreToCount(save)
    }

    private fun drawHudBox(
        canvas: Canvas,
        anchorX: Float,
        anchorY: Float,
        boxCx: Float,
        boxTop: Float,
        line1: String,
        line2: String,
        line3: String?,
        accent: Int,
        anchorBelowBox: Boolean
    ) {
        val w1 = labelTextPaint.measureText(line1)
        val w2 = valueTextPaint.measureText(line2)
        val w3 = if (line3 != null) subValuePaint.measureText(line3) else 0f
        val boxW = max(dp(74f), max(w1, max(w2, w3)) + dp(18f))
        val boxH = if (line3 != null) dp(37f) else dp(28f)

        val clampedCx = boxCx.coerceIn(boxW / 2f + dp(6f), width - boxW / 2f - dp(6f))
        val boxBottom = boxTop + boxH

        // Leader line from box edge to bike component
        leaderPaint.color = accent
        val startY = if (anchorBelowBox) boxBottom else boxTop
        canvas.drawLine(clampedCx, startY, anchorX, anchorY, leaderPaint)
        glowPaint.color = accent
        canvas.drawCircle(anchorX, anchorY, dp(2.4f), glowPaint)

        // Translucent HUD card + neon border
        rectTemp.set(clampedCx - boxW / 2f, boxTop, clampedCx + boxW / 2f, boxBottom)
        canvas.drawRoundRect(rectTemp, dp(6f), dp(6f), boxBgPaint)
        boxBorderPaint.color = accent
        canvas.drawRoundRect(rectTemp, dp(6f), dp(6f), boxBorderPaint)

        labelTextPaint.color = accent
        canvas.drawText(line1, clampedCx, boxTop + dp(10.5f), labelTextPaint)

        valueTextPaint.color = Color.WHITE
        canvas.drawText(line2, clampedCx, boxTop + dp(23.5f), valueTextPaint)

        if (line3 != null) {
            canvas.drawText(line3, clampedCx, boxTop + dp(33.5f), subValuePaint)
        }
    }
}
