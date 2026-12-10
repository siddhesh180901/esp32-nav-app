package com.esp32.navlite

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

object HomeSyncManager : LocationListener {

    private var appContext: Context? = null
    private var started = false
    private var locationStarted = false

    @Volatile
    var isNavActive: Boolean = false
        private set

    @Volatile
    private var bleConnected = false

    @Volatile
    private var uiVisible = false

    @Volatile
    private var minimalPowerMode = false

    @Volatile
    private var lastBatteryPct = 100

    private val mainHandler = Handler(Looper.getMainLooper())
    private var locationManager: LocationManager? = null

    private var currentTime = "--:--"
    private var currentBattery = "--"
    private var currentTemp = "--"
    private var currentCity = "Loc..."
    private var currentWeather = ""
    private var currentSunriseMin = 390
    private var currentSunsetMin = 1110
    private var currentAltitude = ""
    private var currentAqi = ""

    private var lastSentPayload = ""
    private var lastSendMs = 0L
    private var lastWeatherFetchMs = 0L
    private var lastWeatherLat = 0.0
    private var lastWeatherLon = 0.0
    private var lastGeoFetchMs = 0L
    private var lastGeoLat = 0.0
    private var lastGeoLon = 0.0

    fun isBatterySaverActive(): Boolean = minimalPowerMode || (lastBatteryPct in 1..20)

    fun setBatterySaverEnabled(enabled: Boolean) {
        // Legacy compatibility (GPS & Compass permanently removed)
        if (enabled && !minimalPowerMode) {
            mainHandler.post { applyLocationState() }
        }
    }

    fun setBleConnected(connected: Boolean) {
        bleConnected = connected
        mainHandler.post { applyLocationState() }
    }

    fun setUiVisible(visible: Boolean) {
        uiVisible = visible
        mainHandler.post {
            applyLocationState()
            if (visible) {
                refreshTimeAndBattery()
                if (!minimalPowerMode && !isNavActive) {
                    sendHomePacket(force = true)
                }
            }
        }
    }

    fun setMinimalPowerMode(enabled: Boolean) {
        if (minimalPowerMode == enabled) return
        minimalPowerMode = enabled
        mainHandler.post {
            applyLocationState()
            refreshTimeAndBattery()
            if (enabled) {
                sendMinimalTimeBatteryPacket(force = true)
            } else {
                sendHomePacket(force = true)
            }
        }
    }

    private val periodicSync = object : Runnable {
        override fun run() {
            refreshTimeAndBattery()
            applyLocationState()

            val now = System.currentTimeMillis()
            val elapsed = now - lastSendMs

            if (minimalPowerMode) {
                if (bleConnected) {
                    sendMinimalTimeBatteryPacket(force = elapsed >= 30_000L)
                }
                mainHandler.postDelayed(this, 15_000L)
                return
            }

            if (bleConnected || uiVisible) {
                val forceInterval = when {
                    !bleConnected -> 30_000L
                    isNavActive -> 20_000L
                    else -> 15_000L
                }
                if (elapsed >= forceInterval) {
                    sendHomePacket(force = true)
                } else if (!isNavActive) {
                    sendHomePacket(force = false)
                }
            }

            val nextDelay = if (bleConnected) 10_000L else 30_000L
            mainHandler.postDelayed(this, nextDelay)
        }
    }

    fun start(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        refreshTimeAndBattery()

        if (!started) {
            started = true
            mainHandler.removeCallbacks(periodicSync)
            mainHandler.post(periodicSync)
        }

        applyLocationState()
        if (minimalPowerMode) {
            sendMinimalTimeBatteryPacket(force = true)
        } else if (!isNavActive) {
            sendHomePacket(force = true)
        }
    }

    fun setNavigationActive(active: Boolean) {
        isNavActive = active
        if (!active && !minimalPowerMode) {
            mainHandler.postDelayed({
                if (!isNavActive && !minimalPowerMode) {
                    refreshTimeAndBattery()
                    sendHomePacket(force = true)
                }
            }, 600L)
        }
    }

    private fun applyLocationState() {
        val shouldRunNetworkLoc = !minimalPowerMode && (bleConnected || uiVisible)
        if (shouldRunNetworkLoc) {
            tryStartLocationUpdates()
        } else {
            stopAllLocationUpdates()
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopAllLocationUpdates() {
        if (!locationStarted) return
        try {
            locationManager?.removeUpdates(this)
        } catch (_: Exception) {}
        locationStarted = false
    }

    @SuppressLint("MissingPermission")
    fun tryStartLocationUpdates() {
        if (minimalPowerMode || (!bleConnected && !uiVisible)) return
        val ctx = appContext ?: return
        if (!hasLocationPermission(ctx)) {
            if (currentCity == "Loc...") currentCity = "No Loc"
            return
        }
        if (locationStarted) return

        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        locationManager = lm
        locationStarted = true

        try {
            val bestLast = listOf(
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER,
                LocationManager.GPS_PROVIDER
            ).mapNotNull { provider ->
                try { lm.getLastKnownLocation(provider) } catch (_: Exception) { null }
            }.maxByOrNull { it.time }

            if (bestLast != null) {
                handleNewLocation(bestLast)
            }

            // Ultra low-power Network Location only (Zero continuous GPS drain)
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    60_000L,
                    500f,
                    this,
                    Looper.getMainLooper()
                )
            }
        } catch (_: Exception) {
            locationStarted = false
        }
    }

    private fun hasLocationPermission(ctx: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    private fun refreshTimeAndBattery() {
        val ctx = appContext ?: return
        currentTime = SimpleDateFormat("h:mm a", Locale.US)
            .format(Date())
            .lowercase(Locale.US)

        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val cap = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val pct = if (cap in 0..100) {
            cap
        } else {
            val intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (level >= 0 && scale > 0) (level * 100) / scale else -1
        }
        if (pct in 0..100) {
            lastBatteryPct = pct
            currentBattery = pct.toString()
        }
    }

    override fun onLocationChanged(location: Location) {
        if (minimalPowerMode) return
        handleNewLocation(location)
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    private fun handleNewLocation(loc: Location) {
        if (minimalPowerMode) return
        val now = System.currentTimeMillis()
        val lat = loc.latitude
        val lon = loc.longitude

        // Highway API Limit 1: City update every 3 km (or 10 min)
        val geoDist = FloatArray(1)
        if (lastGeoFetchMs > 0L) {
            Location.distanceBetween(lastGeoLat, lastGeoLon, lat, lon, geoDist)
        }
        val needCity = (currentCity == "Loc..." || currentCity == "No Loc") && (now - lastGeoFetchMs) > 25_000L
        if (needCity || (now - lastGeoFetchMs) > 600_000L || geoDist[0] >= 3_000f) {
            lastGeoFetchMs = now
            lastGeoLat = lat
            lastGeoLon = lon
            fetchCityName(lat, lon)
        }

        // Highway API Limit 2: Weather + AQI update every 10 km (or 30 min)
        val weatherDist = FloatArray(1)
        if (lastWeatherFetchMs > 0L) {
            Location.distanceBetween(lastWeatherLat, lastWeatherLon, lat, lon, weatherDist)
        }
        val needTemp = (currentTemp == "--") && (now - lastWeatherFetchMs) > 30_000L
        if (needTemp || (now - lastWeatherFetchMs) > 1_800_000L || weatherDist[0] >= 10_000f) {
            lastWeatherFetchMs = now
            lastWeatherLat = lat
            lastWeatherLon = lon
            fetchWeatherTemp(lat, lon)
        }
    }

    @Suppress("DEPRECATION")
    private fun fetchCityName(lat: Double, lon: Double) {
        if (minimalPowerMode) return
        val ctx = appContext ?: return
        Thread {
            try {
                val geocoder = Geocoder(ctx, Locale.ENGLISH)
                val list = geocoder.getFromLocation(lat, lon, 1)
                val addr = list?.firstOrNull() ?: return@Thread
                var name = addr.subLocality
                    ?: addr.locality
                    ?: addr.subAdminArea
                    ?: addr.adminArea
                    ?: return@Thread

                name = name.trim()
                if (name.length > 10) {
                    name = name
                        .replace(" West", "", ignoreCase = true)
                        .replace(" East", "", ignoreCase = true)
                        .replace(" North", "", ignoreCase = true)
                        .replace(" South", "", ignoreCase = true)
                        .trim()
                }
                val cleanCity = name.replace("|", " ").take(10)
                if (cleanCity.isNotEmpty() && !minimalPowerMode) {
                    mainHandler.post {
                        currentCity = cleanCity
                        if (!isNavActive && !minimalPowerMode) sendHomePacket(force = true)
                    }
                }
            } catch (_: Exception) {}
        }.start()
    }

    private fun weatherCodeToLabel(code: Int, isDay: Int): String {
        return when (code) {
            0 -> if (isDay == 1) "Sunny" else "Clear"
            1, 2 -> "Cloudy"
            3 -> "Overcast"
            45, 48 -> "Foggy"
            51, 53, 55, 56, 57 -> "Drizzle"
            61, 63, 65, 66, 67, 80, 81, 82 -> "Rain!"
            95, 96, 99 -> "Storm!"
            else -> ""
        }
    }

    private fun parseIsoTimeToMinutes(iso: String?): Int? {
        if (iso.isNullOrBlank()) return null
        val tIdx = iso.indexOf('T')
        if (tIdx < 0) return null
        val parts = iso.substring(tIdx + 1).split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val m = parts.getOrNull(1)?.take(2)?.toIntOrNull() ?: return null
        return h * 60 + m
    }

    private fun fetchWeatherTemp(lat: Double, lon: Double) {
        if (minimalPowerMode) return
        Thread {
            try {
                val urlStr = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code,is_day&daily=sunrise,sunset&timezone=auto&forecast_days=1"
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8_000
                    readTimeout = 8_000
                }
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val root = JSONObject(body)
                    val cur = root.getJSONObject("current")
                    val temp = cur.getDouble("temperature_2m").roundToInt().toString()
                    val code = cur.optInt("weather_code", -1)
                    val isDay = cur.optInt("is_day", 1)
                    val label = weatherCodeToLabel(code, isDay)

                    val elev = root.optDouble("elevation", Double.NaN)
                    val altLabel = if (!elev.isNaN()) "${elev.roundToInt()}m" else ""

                    val daily = root.optJSONObject("daily")
                    val riseMin = parseIsoTimeToMinutes(daily?.optJSONArray("sunrise")?.optString(0))
                    val setMin = parseIsoTimeToMinutes(daily?.optJSONArray("sunset")?.optString(0))

                    mainHandler.post {
                        currentTemp = temp
                        currentWeather = label
                        if (altLabel.isNotEmpty()) currentAltitude = altLabel
                        if (riseMin != null) currentSunriseMin = riseMin
                        if (setMin != null) currentSunsetMin = setMin
                        if (!minimalPowerMode) sendHomePacket(force = true)
                    }
                }
                conn.disconnect()
            } catch (_: Exception) {}

            try {
                val aqiUrl = "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$lat&longitude=$lon&current=us_aqi"
                val conn = (URL(aqiUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8_000
                    readTimeout = 8_000
                }
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val aqiVal = JSONObject(body)
                        .optJSONObject("current")
                        ?.optDouble("us_aqi", Double.NaN) ?: Double.NaN
                    if (!aqiVal.isNaN() && aqiVal >= 0.0) {
                        val aqiStr = aqiVal.roundToInt().toString()
                        mainHandler.post {
                            currentAqi = aqiStr
                            if (!minimalPowerMode) sendHomePacket(force = true)
                        }
                    }
                }
                conn.disconnect()
            } catch (_: Exception) {}
        }.start()
    }

    private fun sendMinimalTimeBatteryPacket(force: Boolean) {
        val meta = "$currentBattery||||||||"
        val payload = "MIN|$currentTime|$currentBattery"
        if (!force && payload == lastSentPayload) return

        lastSentPayload = payload
        lastSendMs = System.currentTimeMillis()

        val homePacket = NavData(
            active = true,
            distance = currentTime,
            directions = "#HOME#",
            title = meta,
            duration = "",
            eta = ""
        )

        mainHandler.post {
            BleNavManager.sendNavigation(homePacket, force = true)
        }
    }

    private fun sendHomePacket(force: Boolean) {
        if (minimalPowerMode) {
            sendMinimalTimeBatteryPacket(force)
            return
        }
        val meta = "$currentBattery|$currentTemp|$currentCity|$currentWeather|0|$currentSunriseMin|$currentSunsetMin|$currentAltitude|$currentAqi"
        val etaPayload = "|$currentAltitude|$currentAqi"
        val payload = "$currentTime|$meta|$etaPayload"
        if (!force && payload == lastSentPayload) return

        lastSentPayload = payload
        lastSendMs = System.currentTimeMillis()

        val homePacket = NavData(
            active = true,
            distance = currentTime,
            directions = "#HOME#",
            title = meta,
            duration = "",
            eta = etaPayload
        )

        mainHandler.post {
            BleNavManager.sendNavigation(homePacket, force = true)
        }
    }
}
