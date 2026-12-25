package com.esp32.navlite

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class HealthLogEntry(
    val timestampMs: Long,
    val volt: Float,
    val voltMin: Float,
    val tempC: Int,
    val tag: String,
    val rideId: Long
)

object HealthLogManager {

    private const val PREFS_NAME = "cbr_health_logs_v1"
    private const val KEY_ENTRIES = "entries_json"
    private const val KEY_INTERVAL_MIN = "auto_log_interval_min"
    private const val MAX_ENTRIES = 600

    const val FILTER_LAST_RIDE = 0
    const val FILTER_TODAY = 1
    const val FILTER_WEEK = 2

    private var currentRideId: Long = 0L
    private var rideStartMs: Long = 0L
    private var rideMinVolt: Float = 0f
    private var rideMaxVolt: Float = 0f
    private var ridePeakTempC: Int = -1
    private var rideAlertCount: Int = 0

    private var hasLoggedRideStart: Boolean = false
    private var lastAutoLogMs: Long = 0L
    private var lastAlertLogMs: Long = 0L

    fun onBleConnectionChanged(connected: Boolean) {
        if (connected) {
            if (rideStartMs == 0L) {
                val now = System.currentTimeMillis()
                rideStartMs = now
                currentRideId = now
                rideMinVolt = 0f
                rideMaxVolt = 0f
                ridePeakTempC = -1
                rideAlertCount = 0
                hasLoggedRideStart = false
                lastAutoLogMs = 0L
                lastAlertLogMs = 0L
            }
        } else {
            rideStartMs = 0L
            hasLoggedRideStart = false
        }
    }

    fun getIntervalMinutes(ctx: Context): Int {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_INTERVAL_MIN, 5)
    }

    fun setIntervalMinutes(ctx: Context, minutes: Int) {
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_INTERVAL_MIN, minutes)
            .apply()
    }

    fun getRideDurationMinutes(): Int {
        if (rideStartMs == 0L) return 0
        return ((System.currentTimeMillis() - rideStartMs) / 60_000L).toInt().coerceAtLeast(0)
    }

    fun getRideSummaryText(): String {
        if (rideStartMs == 0L) return "RIDE: STANDBY  |  Connect ESP32 to auto-log"
        val mins = getRideDurationMinutes()
        val minVStr = if (rideMinVolt >= 1.0f) String.format(Locale.US, "%.1fV", rideMinVolt) else "--.-V"
        val peakTStr = if (ridePeakTempC >= 0) "${ridePeakTempC}°C" else "--°C"
        return "RIDE: ${mins}m  |  MIN $minVStr  |  PEAK $peakTStr"
    }

    fun getCrankingGrade(minV: Float): Pair<String, Int> {
        return when {
            minV < 1.0f -> "CRANK: --" to 0xFFCBD5E1.toInt()
            minV >= 10.5f -> "BATT: STRONG" to 0xFF6EE7B7.toInt()
            minV >= 9.6f -> "BATT: AGING" to 0xFFFDE68A.toInt()
            else -> "BATT: WEAK!" to 0xFFFCA5A5.toInt()
        }
    }

    /**
     * Auto-logs ride start, abnormal events (60s cooldown), and periodic readings.
     * Returns an alert string if a critical alert just fired, else null.
     */
    fun recordTelemetry(
        ctx: Context,
        telemetry: BikeTelemetry,
        lowVoltLimit: Float,
        hotTempLimit: Int
    ): String? {
        val hasVolt = telemetry.voltNow >= 1.0f
        val hasTemp = telemetry.engineTempC >= 0
        if (!hasVolt && !hasTemp) return null

        val now = System.currentTimeMillis()
        if (rideStartMs == 0L) {
            rideStartMs = now
            currentRideId = now
        }

        val prevMinVolt = rideMinVolt
        if (telemetry.voltMin >= 1.0f) {
            if (rideMinVolt < 1.0f || telemetry.voltMin < rideMinVolt) rideMinVolt = telemetry.voltMin
        } else if (hasVolt) {
            if (rideMinVolt < 1.0f || telemetry.voltNow < rideMinVolt) rideMinVolt = telemetry.voltNow
        }
        if (hasVolt && telemetry.voltNow > rideMaxVolt) rideMaxVolt = telemetry.voltNow
        if (hasTemp && telemetry.engineTempC > ridePeakTempC) ridePeakTempC = telemetry.engineTempC

        // 1. First reading of ride
        if (!hasLoggedRideStart) {
            hasLoggedRideStart = true
            lastAutoLogMs = now
            appendEntry(ctx, HealthLogEntry(now, telemetry.voltNow, telemetry.voltMin, telemetry.engineTempC, "START", currentRideId))
            return null
        }

        // 2. Instant abnormal event check (60s cooldown)
        if (now - lastAlertLogMs >= 60_000L) {
            var alertTag: String? = null
            var alertMsg: String? = null

            when {
                hasVolt && telemetry.voltNow > 14.8f -> {
                    alertTag = "HI V"
                    alertMsg = String.format(Locale.US, "OVERCHARGE ALERT: %.1fV!", telemetry.voltNow)
                }
                hasVolt && telemetry.voltNow < lowVoltLimit -> {
                    alertTag = "LOW V"
                    alertMsg = String.format(Locale.US, "LOW BATTERY ALERT: %.1fV!", telemetry.voltNow)
                }
                hasTemp && telemetry.engineTempC >= hotTempLimit -> {
                    alertTag = "HOT"
                    alertMsg = "HIGH ENGINE TEMP: ${telemetry.engineTempC}°C!"
                }
                telemetry.voltMin in 5.0f..11.2f && (prevMinVolt < 1.0f || telemetry.voltMin < prevMinVolt - 0.15f) -> {
                    alertTag = "CRANK"
                }
            }

            if (alertTag != null) {
                lastAlertLogMs = now
                if (alertMsg != null) rideAlertCount++
                appendEntry(ctx, HealthLogEntry(now, telemetry.voltNow, telemetry.voltMin, telemetry.engineTempC, alertTag, currentRideId))
                return alertMsg
            }
        }

        // 3. Periodic auto-log
        val intervalMin = getIntervalMinutes(ctx)
        if (intervalMin > 0 && (now - lastAutoLogMs) >= intervalMin * 60_000L) {
            lastAutoLogMs = now
            appendEntry(ctx, HealthLogEntry(now, telemetry.voltNow, telemetry.voltMin, telemetry.engineTempC, "AUTO", currentRideId))
        }

        return null
    }

    fun logManualSnapshot(ctx: Context, telemetry: BikeTelemetry): Boolean {
        if (telemetry.voltNow < 1.0f && telemetry.engineTempC < 0) return false
        val now = System.currentTimeMillis()
        val rId = if (currentRideId != 0L) currentRideId else now
        appendEntry(ctx, HealthLogEntry(now, telemetry.voltNow, telemetry.voltMin, telemetry.engineTempC, "MANUAL", rId))
        return true
    }

    fun insertDemoPreview(ctx: Context) {
        val now = System.currentTimeMillis()
        val rId = now - 30 * 60_000L
        val demoPoints = listOf(
            HealthLogEntry(now - 25 * 60_000L, 12.6f, 12.6f, 34, "START", rId),
            HealthLogEntry(now - 23 * 60_000L, 10.8f, 10.8f, 38, "CRANK", rId),
            HealthLogEntry(now - 18 * 60_000L, 14.1f, 10.8f, 52, "AUTO", rId),
            HealthLogEntry(now - 12 * 60_000L, 14.2f, 10.8f, 61, "AUTO", rId),
            HealthLogEntry(now - 6 * 60_000L, 11.6f, 10.8f, 63, "LOW V", rId),
            HealthLogEntry(now - 1 * 60_000L, 14.0f, 10.8f, 60, "AUTO", rId)
        )
        val all = loadAllEntries(ctx).toMutableList()
        all.addAll(demoPoints)
        saveAllEntries(ctx, all)
    }

    fun getEntries(ctx: Context, filterMode: Int): List<HealthLogEntry> {
        val all = loadAllEntries(ctx)
        if (all.isEmpty()) return emptyList()

        return when (filterMode) {
            FILTER_LAST_RIDE -> {
                val targetRide = if (currentRideId != 0L && all.any { it.rideId == currentRideId }) {
                    currentRideId
                } else {
                    all.last().rideId
                }
                all.filter { it.rideId == targetRide }
            }
            FILTER_TODAY -> {
                val cal = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val startOfDay = cal.timeInMillis
                all.filter { it.timestampMs >= startOfDay }
            }
            else -> {
                val weekAgo = System.currentTimeMillis() - (7L * 24L * 60L * 60L * 1000L)
                all.filter { it.timestampMs >= weekAgo }
            }
        }
    }

    fun clearAll(ctx: Context) {
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_ENTRIES)
            .apply()
    }

    fun buildCsvExport(ctx: Context): String {
        val all = loadAllEntries(ctx)
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.append("DateTime,Voltage_V,CrankMin_V,EngineTemp_C,Tag\n")
        for (e in all) {
            val dt = sdf.format(Date(e.timestampMs))
            val vStr = if (e.volt >= 1.0f) String.format(Locale.US, "%.2f", e.volt) else ""
            val vmStr = if (e.voltMin >= 1.0f) String.format(Locale.US, "%.2f", e.voltMin) else ""
            val tStr = if (e.tempC >= 0) e.tempC.toString() else ""
            sb.append("$dt,$vStr,$vmStr,$tStr,${e.tag}\n")
        }
        return sb.toString()
    }

    private fun appendEntry(ctx: Context, entry: HealthLogEntry) {
        val list = loadAllEntries(ctx).toMutableList()
        list.add(entry)
        saveAllEntries(ctx, list)
    }

    private fun loadAllEntries(ctx: Context): List<HealthLogEntry> {
        val raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ENTRIES, null) ?: return emptyList()
        val result = mutableListOf<HealthLogEntry>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                result.add(
                    HealthLogEntry(
                        timestampMs = o.optLong("ts", 0L),
                        volt = o.optDouble("v", 0.0).toFloat(),
                        voltMin = o.optDouble("vm", 0.0).toFloat(),
                        tempC = o.optInt("t", -1),
                        tag = o.optString("tag", "AUTO"),
                        rideId = o.optLong("r", 0L)
                    )
                )
            }
        } catch (_: Exception) {
        }
        return result
    }

    private fun saveAllEntries(ctx: Context, list: List<HealthLogEntry>) {
        val trimmed = if (list.size > MAX_ENTRIES) list.takeLast(MAX_ENTRIES) else list
        val arr = JSONArray()
        for (e in trimmed) {
            val o = JSONObject()
            o.put("ts", e.timestampMs)
            o.put("v", e.volt.toDouble())
            o.put("vm", e.voltMin.toDouble())
            o.put("t", e.tempC)
            o.put("tag", e.tag)
            o.put("r", e.rideId)
            arr.put(o)
        }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ENTRIES, arr.toString())
            .apply()
    }
}
