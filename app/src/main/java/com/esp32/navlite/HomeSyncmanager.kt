package com.esp32.navlite

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

object HomeSyncManager : SensorEventListener, LocationListener {

    private var appContext: Context? = null
    private var started = false
    private var locationStarted = false
    private var sensorsRegistered = false
    private var isHighPowerLocation = false

    @Volatile
    var isNavActive: Boolean = false
        private set

    @Volatile
    private var bleConnected = false

    @Volatile
    private var uiVisible = false

    @Volatile
    private var isSleeping = true

    @Volatile
    private var manualBatterySaver = false

    @Volatile
    private var minimalPowerMode = false

    @Volatile
    private var lastBatteryPct = 100

    private val mainHandler = Handler(Looper.getMainLooper())
    private var sensorManager: SensorManager? = null
    private var locationManager: LocationManager? = null

    private var lastAccel: FloatArray? = null
    private var lastMag: FloatArray? = null
    private var smoothSin = 0.0
    private var smoothCos = 1.0
    private var hasSmoothInit = false
    private var lastGpsBearingTime = 0L

    private var currentTime = "--:--"
    private var currentBattery = "--"
    private var currentTemp = "--"
    private var currentCity = "Loc..."
    private var currentWeather = ""
    private var currentSpeedKmh = 0
    private var lastSpeedUpdateMs = 0L
    private var currentHeading = "N"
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

    private fun shouldBeAwake(): Boolean = bleConnected || uiVisible

    private val sleepRunnable = Runnable {
        if (!shouldBeAwake()) {
            enterDeepSleep()
        }
    }

    fun isAutoEcoActive(): Boolean = lastBatteryPct in 1..20

    fun isBatterySaverActive(): Boolean = minimalPowerMode || manualBatterySaver || isAutoEcoActive()

    fun setBleConnected(connected: Boolean) {
        bleConnected = connected
        mainHandler.post {
            if (connected) {
                wakeUpAndSync()
            } else {
                scheduleSleepIfIdle()
            }
        }
    }

    fun setUiVisible(visible: Boolean) {
        uiVisible = visible
        mainHandler.post {
            if (visible) {
                wakeUpAndSync()
            } else {
                scheduleSleepIfIdle()
            }
        }
    }

    fun setMinimalPowerMode(enabled: Boolean) {
        if (minimalPowerMode == enabled) return
        minimalPowerMode = enabled
        mainHandler.post {
            if (isSleeping || !shouldBeAwake()) return@post
            applyPowerMode()
            if (enabled) {
                currentSpeedKmh = 0
                refreshTimeAndBattery()
                sendMinimalTimeBatteryPacket(force = true)
            } else {
                tryStartLocationUpdates()
                sendHomePacket(force = true)
            }
        }
    }

    fun setBatterySaverEnabled(enabled: Boolean) {
        if (manualBatterySaver == enabled) return
        manualBatterySaver = enabled
        mainHandler.post {
            if (isSleeping || !shouldBeAwake()) return@post
            applyPowerMode()
            if (isBatterySaverActive()) {
                currentSpeedKmh = 0
            }
            sendHomePacket(force = true)
        }
    }

    private fun scheduleSleepIfIdle() {
        if (shouldBeAwake()) return
        mainHandler.removeCallbacks(sleepRunnable)
        mainHandler.postDelayed(sleepRunnable, 10_000L)
    }

    private fun enterDeepSleep() {
        if (shouldBeAwake()) return
        isSleeping = true
        mainHandler.removeCallbacks(periodicSync)
        unregisterCompassSensors()
        stopAllLocationUpdates()
    }

    private fun wakeUpAndSync() {
        mainHandler.removeCallbacks(sleepRunnable)
        if (appContext == null) return
        val wasSleeping = isSleeping
        isSleeping = false
        refreshTimeAndBattery()
        applyPowerMode()

        if (minimalPowerMode) {
            sendMinimalTimeBatteryPacket(force = true)
        } else {
            tryStartLocationUpdates()
            if (!isNavActive) {
                sendHomePacket(force = true)
            }
        }

        if (wasSleeping) {
            mainHandler.removeCallbacks(periodicSync)
            mainHandler.post(periodicSync)
        }
    }

    private val periodicSync = object : Runnable {
        override fun run() {
            if (isSleeping || !shouldBeAwake()) {
                enterDeepSleep()
                return
            }

            refreshTimeAndBattery()
            applyPowerMode()

            val now = System.currentTimeMillis()

            // Strict Minimal Mode: Only Time & Phone Battery (No GPS, No Weather, No Sensors)
            if (minimalPowerMode) {
                val elapsed = now - lastSendMs
                sendMinimalTimeBatteryPacket(force = elapsed >= 30_000L)
                mainHandler.postDelayed(this, 10_000L)
                return
            }

            tryStartLocationUpdates()
            val eco = isBatterySaverActive()

            if (eco) {
                currentSpeedKmh = 0
            } else if (currentSpeedKmh > 0 && (now - lastSpeedUpdateMs) > 8_000L) {
                currentSpeedKmh = 0
            }

            val elapsed = now - lastSendMs
            val forceInterval = when {
                eco -> 30_000L
                isNavActive -> 15_000L
                else -> 10_000L
            }

            if (elapsed >= forceInterval) {
                sendHomePacket(force = true)
            } else if (!isNavActive) {
                sendHomePacket(force = false)
            }

            val nextDelay = if (eco) 20_000L else 5_000L
            mainHandler.postDelayed(this, nextDelay)
        }
    }

    fun start(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx

        if (!started) {
            started = true
            sensorManager = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        }

        mainHandler.post {
            if (shouldBeAwake()) {
                wakeUpAndSync()
            } else {
                enterDeepSleep()
            }
        }
    }

    fun setNavigationActive(active: Boolean) {
        isNavActive = active
        if (!active && !minimalPowerMode) {
            mainHandler.postDelayed({
                if (!isNavActive && !minimalPowerMode && shouldBeAwake()) {
                    refreshTimeAndBattery()
                    sendHomePacket(force = true)
                }
            }, 600L)
        }
    }

    private fun registerCompassSensors() {
        if (sensorsRegistered || isSleeping || !shouldBeAwake()) return
        val sm = sensorManager ?: return
        val rotSensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (rotSensor != null) {
            sm.registerListener(this, rotSensor, SensorManager.SENSOR_DELAY_UI)
            sensorsRegistered = true
        } else {
            val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val mag = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
            if (acc != null && mag != null) {
                sm.registerListener(this, acc, SensorManager.SENSOR_DELAY_UI)
                sm.registerListener(this, mag, SensorManager.SENSOR_DELAY_UI)
                sensorsRegistered = true
            }
        }
    }

    private fun unregisterCompassSensors() {
        if (!sensorsRegistered) return
        try {
            sensorManager?.unregisterListener(this)
        } catch (_: Exception) {}
        sensorsRegistered = false
    }

    @SuppressLint("MissingPermission")
    private fun stopAllLocationUpdates() {
        if (!locationStarted) return
        try {
            locationManager?.removeUpdates(this)
        } catch (_: Exception) {}
        locationStarted = false
        isHighPowerLocation = false
    }

    @SuppressLint("MissingPermission")
    private fun applyPowerMode() {
        if (isSleeping || !shouldBeAwake()) return

        if (minimalPowerMode) {
            unregisterCompassSensors()
            stopAllLocationUpdates()
            currentSpeedKmh = 0
            return
        }

        val eco = isBatterySaverActive()
        if (eco) {
            unregisterCompassSensors()
            currentSpeedKmh = 0
            if (locationStarted && isHighPowerLocation) {
                stopAllLocationUpdates()
                tryStartLocationUpdates()
            }
        } else {
            registerCompassSensors()
            if (locationStarted && !isHighPowerLocation) {
                stopAllLocationUpdates()
                tryStartLocationUpdates()
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun tryStartLocationUpdates() {
        if (isSleeping || !shouldBeAwake() || minimalPowerMode) return
        val ctx = appContext ?: return
        if (!hasLocationPermission(ctx)) {
            if (currentCity == "Loc...") currentCity = "No GPS"
            return
        }
        val wantHighPower = !isBatterySaverActive()
        if (locationStarted && isHighPowerLocation == wantHighPower) return

        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        locationManager = lm

        try {
            lm.removeUpdates(this)
        } catch (_: Exception) {}

        locationStarted = true
        isHighPowerLocation = wantHighPower

        try {
            val bestLast = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            ).mapNotNull { provider ->
                try { lm.getLastKnownLocation(provider) } catch (_: Exception) { null }
            }.maxByOrNull { it.time }

            if (bestLast != null) {
                handleNewLocation(bestLast)
            }

            if (wantHighPower) {
                try {
                    if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                        lm.requestLocationUpdates(
                            LocationManager.GPS_PROVIDER,
                            2_000L,
                            3f,
                            this,
                            Looper.getMainLooper()
                        )
                    }
                } catch (_: Exception) {}

                try {
                    if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                        lm.requestLocationUpdates(
                            LocationManager.NETWORK_PROVIDER,
                            30_000L,
                            200f,
                            this,
                            Looper.getMainLooper()
                        )
                    }
                } catch (_: Exception) {}
            } else {
                try {
                    if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                        lm.requestLocationUpdates(
                            LocationManager.NETWORK_PROVIDER,
                            60_000L,
                            500f,
                            this,
                            Looper.getMainLooper()
                        )
                    }
                } catch (_: Exception) {}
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

    override fun onSensorChanged(event: SensorEvent) {
        if (isSleeping || isBatterySaverActive()) return
        if (System.currentTimeMillis() - lastGpsBearingTime < 4_000L) return

        var azimuthDeg: Float? = null
        val rotMatrix = FloatArray(9)
        val orientation = FloatArray(3)

        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                SensorManager.getOrientation(rotMatrix, orientation)
                azimuthDeg = ((Math.toDegrees(orientation[0].toDouble()) + 360.0) % 360.0).toFloat()
            }
            Sensor.TYPE_ACCELEROMETER -> {
                lastAccel = event.values.clone()
                val acc = lastAccel
                val mag = lastMag
                if (acc != null && mag != null && SensorManager.getRotationMatrix(rotMatrix, null, acc, mag)) {
                    SensorManager.getOrientation(rotMatrix, orientation)
                    azimuthDeg = ((Math.toDegrees(orientation[0].toDouble()) + 360.0) % 360.0).toFloat()
                }
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                lastMag = event.values.clone()
            }
        }

        val rawDeg = azimuthDeg ?: return
        val rad = Math.toRadians(rawDeg.toDouble())
        if (!hasSmoothInit) {
            smoothSin = sin(rad)
            smoothCos = cos(rad)
            hasSmoothInit = true
        } else {
            smoothSin = 0.78 * smoothSin + 0.22 * sin(rad)
            smoothCos = 0.78 * smoothCos + 0.22 * cos(rad)
        }
        val smoothDeg = ((Math.toDegrees(atan2(smoothSin, smoothCos)) + 360.0) % 360.0).toFloat()
        updateHeading(degreesToCardinal(smoothDeg))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun degreesToCardinal(deg: Float): String {
        val norm = ((deg % 360f) + 360f) % 360f
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val idx = (((norm + 22.5f) % 360f) / 45f).toInt().coerceIn(0, 7)
        return dirs[idx]
    }

    private fun updateHeading(newHeading: String) {
        if (minimalPowerMode || isSleeping) return
        if (newHeading == currentHeading) return
        currentHeading = newHeading
        val now = System.currentTimeMillis()
        if (!isNavActive && (now - lastSendMs) >= 1_200L) {
            sendHomePacket(force = true)
        }
    }

    override fun onLocationChanged(location: Location) {
        if (minimalPowerMode || isSleeping) return
        handleNewLocation(location)
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    private fun handleNewLocation(loc: Location) {
        if (minimalPowerMode || isSleeping) return
        val now = System.currentTimeMillis()

        if (!isBatterySaverActive()) {
            val rawKmh = if (loc.hasSpeed()) (loc.speed * 3.6f).roundToInt() else 0
            val cleanKmh = if (rawKmh >= 3) rawKmh else 0
            lastSpeedUpdateMs = now
            val speedChanged = (cleanKmh != currentSpeedKmh)
            currentSpeedKmh = cleanKmh

            if (loc.hasBearing() && loc.hasSpeed() && loc.speed > 2.0f) {
                lastGpsBearingTime = now
                updateHeading(degreesToCardinal(loc.bearing))
            }

            if (speedChanged && !isNavActive && (now - lastSendMs) >= 1_000L) {
                sendHomePacket(force = true)
            }
        } else {
            currentSpeedKmh = 0
        }

        val lat = loc.latitude
        val lon = loc.longitude

        val geoDist = FloatArray(1)
        if (lastGeoFetchMs > 0L) {
            Location.distanceBetween(lastGeoLat, lastGeoLon, lat, lon, geoDist)
        }
        val needCity = (currentCity == "Loc..." || currentCity == "No GPS") && (now - lastGeoFetchMs) > 20_000L
        if (needCity || (now - lastGeoFetchMs) > 120_000L || geoDist[0] > 500f) {
            lastGeoFetchMs = now
            lastGeoLat = lat
            lastGeoLon = lon
            fetchCityName(lat, lon)
        }

        val weatherDist = FloatArray(1)
        if (lastWeatherFetchMs > 0L) {
            Location.distanceBetween(lastWeatherLat, lastWeatherLon, lat, lon, weatherDist)
        }
        val needTemp = (currentTemp == "--") && (now - lastWeatherFetchMs) > 30_000L
        if (needTemp || (now - lastWeatherFetchMs) > 900_000L || weatherDist[0] > 2_000f) {
            lastWeatherFetchMs = now
            lastWeatherLat = lat
            lastWeatherLon = lon
            fetchWeatherTemp(lat, lon)
        }
    }

    @Suppress("DEPRECATION")
    private fun fetchCityName(lat: Double, lon: Double) {
        if (minimalPowerMode || isSleeping) return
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
                        if (!isNavActive && !minimalPowerMode && !isSleeping) sendHomePacket(force = true)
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
        if (minimalPowerMode || isSleeping) return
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
                        if (!minimalPowerMode && !isSleeping) sendHomePacket(force = true)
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
                            if (!minimalPowerMode && !isSleeping) sendHomePacket(force = true)
                        }
                    }
                }
                conn.disconnect()
            } catch (_: Exception) {}
        }.start()
    }

    private fun sendMinimalTimeBatteryPacket(force: Boolean) {
        if (isSleeping) return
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
        if (isSleeping) return
        if (minimalPowerMode) {
            sendMinimalTimeBatteryPacket(force)
            return
        }
        val meta = "$currentBattery|$currentTemp|$currentCity|$currentWeather|$currentSpeedKmh|$currentSunriseMin|$currentSunsetMin|$currentAltitude|$currentAqi"
        val etaPayload = "$currentHeading|$currentAltitude|$currentAqi"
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
