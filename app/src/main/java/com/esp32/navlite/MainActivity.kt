package com.esp32.navlite

import android.Manifest
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : AppCompatActivity(), BleNavManager.Listener {

    companion object {
        private const val PREFS_NAME = "esp32_nav_hud_prefs"
        private const val KEY_AUTO_RECONNECT = "auto_reconnect"
        private const val KEY_BATT_CAL = "batt_calib_factor"
        private const val KEY_LOW_VOLT = "batt_low_limit"
        private const val KEY_HOT_TEMP = "engine_hot_limit"
        private const val KEY_OIL_KM = "svc_oil_km"
        private const val KEY_CHAIN_KM = "svc_chain_km"
        private const val KEY_COOLANT_DATE = "svc_coolant_date"
    }

    private lateinit var tvBlePill: TextView
    private lateinit var tvBikeVolt: TextView
    private lateinit var tvBikeVoltStatus: TextView
    private lateinit var tvBikeVoltMin: TextView
    private lateinit var tvBikeVoltMax: TextView
    private lateinit var btnResetVolt: Button

    private lateinit var tvEngineTemp: TextView
    private lateinit var tvEngineTempStatus: TextView
    private lateinit var tvCardTemp: TextView
    private lateinit var tvCardCity: TextView
    private lateinit var tvCardAqi: TextView
    private lateinit var tvCardAlt: TextView
    private lateinit var tvBleStatus: TextView
    private lateinit var tvNotifStatus: TextView

    private lateinit var etDestination: EditText
    private lateinit var btnStartNav: Button
    private lateinit var btnOpenMaps: Button
    private lateinit var btnHudSettings: Button
    private lateinit var btnServiceLog: Button
    private lateinit var btnScanConnect: Button
    private lateinit var btnDisconnect: Button
    private lateinit var btnNotifAccess: Button
    private lateinit var switchAutoReconnect: Switch
    private lateinit var switchMinimalMode: Switch

    private var isBleConnected = false
    private var suppressMinimalSwitch = false
    private var lowVoltLimit = 11.8f
    private var hotTempLimit = 98

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        HomeSyncManager.tryStartLocationUpdates()
        val bleGranted = requiredBlePermissions().all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
        if (bleGranted) {
            BleNavManager.startScanAndConnect(this)
        } else {
            Toast.makeText(this, "Bluetooth permissions are required", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        loadPreferences()
        HomeSyncManager.start(applicationContext)

        btnResetVolt.setOnClickListener {
            if (BleNavManager.sendRemoteCommand("RST_BATT")) {
                Toast.makeText(this, "Battery Min/Max reset", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Connect ESP32 first", Toast.LENGTH_SHORT).show()
            }
        }

        btnHudSettings.setOnClickListener { showHudCalibrationDialog() }
        btnServiceLog.setOnClickListener { showServiceLogDialog() }

        etDestination.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                launchDirectBikeNavigation()
                true
            } else {
                false
            }
        }

        btnStartNav.setOnClickListener { launchDirectBikeNavigation() }
        btnOpenMaps.setOnClickListener { openGoogleMapsApp() }
        btnScanConnect.setOnClickListener { ensureBlePermissionsAndConnect() }
        btnDisconnect.setOnClickListener { BleNavManager.disconnect() }

        btnNotifAccess.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        switchAutoReconnect.setOnCheckedChangeListener { _, isChecked ->
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_AUTO_RECONNECT, isChecked).apply()
            if (isChecked && !isBleConnected) {
                BleNavManager.ensureAutoReconnect(this)
            }
        }

        switchMinimalMode.setOnCheckedChangeListener { _, isChecked ->
            if (suppressMinimalSwitch) return@setOnCheckedChangeListener
            if (!isBleConnected) {
                suppressMinimalSwitch = true
                switchMinimalMode.isChecked = false
                suppressMinimalSwitch = false
                Toast.makeText(this, "Connect ESP32 first", Toast.LENGTH_SHORT).show()
                return@setOnCheckedChangeListener
            }
            BleNavManager.sendRemoteCommand(if (isChecked) "MIN_ON" else "MIN_OFF")
        }

        findViewById<Button>(R.id.btnTestLeft).setOnClickListener {
            HomeSyncManager.setNavigationActive(true)
            BleNavManager.sendNavigation(
                NavData(true, "200 m", "Turn Left", "MG Road", "5 min", "11:15 AM"),
                force = true
            )
        }

        findViewById<Button>(R.id.btnTestStraight).setOnClickListener {
            HomeSyncManager.setNavigationActive(true)
            BleNavManager.sendNavigation(
                NavData(true, "500 m", "Straight", "Highway", "8 min", "11:18 AM"),
                force = true
            )
        }

        findViewById<Button>(R.id.btnTestRight).setOnClickListener {
            HomeSyncManager.setNavigationActive(true)
            BleNavManager.sendNavigation(
                NavData(true, "150 m", "Turn Right", "Station Rd", "4 min", "11:14 AM"),
                force = true
            )
        }

        findViewById<Button>(R.id.btnTestUTurn).setOnClickListener {
            HomeSyncManager.setNavigationActive(true)
            BleNavManager.sendNavigation(
                NavData(true, "50 m", "U-Turn", "Main Chowk", "2 min", "11:12 AM"),
                force = true
            )
        }

        findViewById<Button>(R.id.btnTestStop).setOnClickListener {
            BleNavManager.sendNavigation(NavData(active = false), force = true)
            HomeSyncManager.setNavigationActive(false)
        }
    }

    private fun bindViews() {
        tvBlePill = findViewById(R.id.tvBlePill)
        tvBikeVolt = findViewById(R.id.tvBikeVolt)
        tvBikeVoltStatus = findViewById(R.id.tvBikeVoltStatus)
        tvBikeVoltMin = findViewById(R.id.tvBikeVoltMin)
        tvBikeVoltMax = findViewById(R.id.tvBikeVoltMax)
        btnResetVolt = findViewById(R.id.btnResetVolt)

        tvEngineTemp = findViewById(R.id.tvEngineTemp)
        tvEngineTempStatus = findViewById(R.id.tvEngineTempStatus)
        tvCardTemp = findViewById(R.id.tvCardTemp)
        tvCardCity = findViewById(R.id.tvCardCity)
        tvCardAqi = findViewById(R.id.tvCardAqi)
        tvCardAlt = findViewById(R.id.tvCardAlt)
        tvBleStatus = findViewById(R.id.tvBleStatus)
        tvNotifStatus = findViewById(R.id.tvNotifStatus)

        etDestination = findViewById(R.id.etDestination)
        btnStartNav = findViewById(R.id.btnStartNav)
        btnOpenMaps = findViewById(R.id.btnOpenMaps)
        btnHudSettings = findViewById(R.id.btnHudSettings)
        btnServiceLog = findViewById(R.id.btnServiceLog)
        btnScanConnect = findViewById(R.id.btnScanConnect)
        btnDisconnect = findViewById(R.id.btnDisconnect)
        btnNotifAccess = findViewById(R.id.btnNotifAccess)
        switchAutoReconnect = findViewById(R.id.switchAutoReconnect)
        switchMinimalMode = findViewById(R.id.switchMinimalMode)
    }

    private fun loadPreferences() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        switchAutoReconnect.isChecked = prefs.getBoolean(KEY_AUTO_RECONNECT, true)
        lowVoltLimit = prefs.getFloat(KEY_LOW_VOLT, 11.8f)
        hotTempLimit = prefs.getInt(KEY_HOT_TEMP, 98)
    }

    private fun showHudCalibrationDialog() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val calVal = prefs.getFloat(KEY_BATT_CAL, 5.70f)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }

        val etCal = EditText(this).apply {
            hint = "Battery Calib Factor (e.g. 5.70)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(String.format(Locale.US, "%.2f", calVal))
        }
        val etLowV = EditText(this).apply {
            hint = "Low Battery Alert V (e.g. 11.8)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(String.format(Locale.US, "%.1f", lowVoltLimit))
        }
        val etHotC = EditText(this).apply {
            hint = "High Engine Temp °C (e.g. 98)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(hotTempLimit.toString())
        }

        container.addView(TextView(this).apply { text = "BVM Calibration Ratio:" })
        container.addView(etCal)
        container.addView(TextView(this).apply { text = "\nLow Battery Warning (V):" })
        container.addView(etLowV)
        container.addView(TextView(this).apply { text = "\nEngine High Temp Alert (°C):" })
        container.addView(etHotC)

        AlertDialog.Builder(this)
            .setTitle("HUD Calibration & Limits")
            .setView(container)
            .setPositiveButton("Save & Sync") { _, _ ->
                val newCal = etCal.text.toString().toFloatOrNull() ?: calVal
                val newLow = etLowV.text.toString().toFloatOrNull() ?: lowVoltLimit
                val newHot = etHotC.text.toString().toIntOrNull() ?: hotTempLimit

                lowVoltLimit = newLow
                hotTempLimit = newHot
                prefs.edit()
                    .putFloat(KEY_BATT_CAL, newCal)
                    .putFloat(KEY_LOW_VOLT, newLow)
                    .putInt(KEY_HOT_TEMP, newHot)
                    .apply()

                if (isBleConnected) {
                    BleNavManager.sendRemoteCommand(String.format(Locale.US, "CAL:%.2f", newCal))
                    BleNavManager.sendRemoteCommand(String.format(Locale.US, "LIM:%.1f|%d", newLow, newHot))
                    Toast.makeText(this, "Synced to ESP32!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Saved locally (connect ESP32 to sync)", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showServiceLogDialog() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }

        val etOil = EditText(this).apply {
            hint = "e.g. 42,500 km (Next +3500 km)"
            setText(prefs.getString(KEY_OIL_KM, ""))
        }
        val etChain = EditText(this).apply {
            hint = "e.g. 43,100 km (Every 500 km)"
            setText(prefs.getString(KEY_CHAIN_KM, ""))
        }
        val etCoolant = EditText(this).apply {
            hint = "e.g. Dec 2026 / Battery Date"
            setText(prefs.getString(KEY_COOLANT_DATE, ""))
        }

        container.addView(TextView(this).apply { text = "Last Engine Oil Change (km):" })
        container.addView(etOil)
        container.addView(TextView(this).apply { text = "\nLast Chain Clean & Lube (km):" })
        container.addView(etChain)
        container.addView(TextView(this).apply { text = "\nCoolant / Battery / Air Filter Note:" })
        container.addView(etCoolant)

        AlertDialog.Builder(this)
            .setTitle("CBR250R Service Log")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit()
                    .putString(KEY_OIL_KM, etOil.text.toString().trim())
                    .putString(KEY_CHAIN_KM, etChain.text.toString().trim())
                    .putString(KEY_COOLANT_DATE, etCoolant.text.toString().trim())
                    .apply()
                Toast.makeText(this, "CBR250R service log saved", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun launchDirectBikeNavigation() {
        val dest = etDestination.text?.toString()?.trim().orEmpty()
        if (dest.isEmpty()) {
            openGoogleMapsApp()
            return
        }
        try {
            val uri = Uri.parse("google.navigation:q=${Uri.encode(dest)}&mode=l")
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage("com.google.android.apps.maps")
            }
            startActivity(intent)
        } catch (_: Exception) {
            try {
                val fallbackUri = Uri.parse("google.navigation:q=${Uri.encode(dest)}")
                startActivity(Intent(Intent.ACTION_VIEW, fallbackUri))
            } catch (_: Exception) {
                Toast.makeText(this, "Google Maps not found", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openGoogleMapsApp() {
        val launchIntent = packageManager.getLaunchIntentForPackage("com.google.android.apps.maps")
        if (launchIntent != null) {
            startActivity(launchIntent)
        } else {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")))
            } catch (_: Exception) {
                Toast.makeText(this, "Google Maps not installed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        BleNavManager.setListener(this)
        updateNotificationAccessStatus()
        HomeSyncManager.setUiVisible(true)
        HomeSyncManager.start(applicationContext)
        if (switchAutoReconnect.isChecked && !isBleConnected) {
            BleNavManager.ensureAutoReconnect(this)
        }
    }

    override fun onPause() {
        super.onPause()
        HomeSyncManager.setUiVisible(false)
    }

    override fun onDestroy() {
        super.onDestroy()
        BleNavManager.setListener(null)
    }

    override fun onStatusChanged(connected: Boolean, statusText: String, deviceName: String) {
        isBleConnected = connected
        tvBleStatus.text = "BLE ($deviceName): $statusText"
        if (connected) {
            tvBlePill.text = if (HomeSyncManager.isBatterySaverActive()) "● ECO ON" else "● CONNECTED"
            tvBlePill.setTextColor(0xFF34D399.toInt())
        } else {
            tvBlePill.text = "● STANDBY"
            tvBlePill.setTextColor(0xFF94A3B8.toInt())
            tvBikeVolt.text = "--.- V"
            tvBikeVoltStatus.text = "WAITING FOR ESP32..."
            tvBikeVoltStatus.setTextColor(0xFFE2E8F0.toInt())
        }
    }

    override fun onTelemetryUpdated(telemetry: BikeTelemetry) {
        if (switchMinimalMode.isChecked != telemetry.minimalMode) {
            suppressMinimalSwitch = true
            switchMinimalMode.isChecked = telemetry.minimalMode
            suppressMinimalSwitch = false
        }

        if (!isBleConnected) return

        val v = telemetry.voltNow
        if (v >= 1.0f) {
            tvBikeVolt.text = String.format(Locale.US, "%.1f V", v)
            when {
                v > 14.8f -> {
                    tvBikeVoltStatus.text = "OVERCHARGE ALERT!"
                    tvBikeVoltStatus.setTextColor(0xFFFCA5A5.toInt())
                }
                v >= 13.4f -> {
                    tvBikeVoltStatus.text = "CHARGING OK"
                    tvBikeVoltStatus.setTextColor(0xFF6EE7B7.toInt())
                }
                v >= lowVoltLimit -> {
                    tvBikeVoltStatus.text = "KEY ON (IDLE)"
                    tvBikeVoltStatus.setTextColor(0xFFFDE68A.toInt())
                }
                else -> {
                    tvBikeVoltStatus.text = "LOW BATTERY!"
                    tvBikeVoltStatus.setTextColor(0xFFFCA5A5.toInt())
                }
            }
        } else {
            tvBikeVolt.text = "--.- V"
            tvBikeVoltStatus.text = "SENSOR IDLE"
            tvBikeVoltStatus.setTextColor(0xFFE2E8F0.toInt())
        }

        tvBikeVoltMin.text = if (telemetry.voltMin >= 1.0f) {
            String.format(Locale.US, "CRANK MIN: %.1fV", telemetry.voltMin)
        } else {
            "CRANK MIN: --.-V"
        }

        tvBikeVoltMax.text = if (telemetry.voltMax >= 1.0f) {
            String.format(Locale.US, "MAX: %.1fV", telemetry.voltMax)
        } else {
            "MAX: --.-V"
        }

        if (telemetry.engineTempC >= 0) {
            tvEngineTemp.text = "${telemetry.engineTempC} °C"
            if (telemetry.engineTempC >= hotTempLimit) {
                tvEngineTemp.setTextColor(0xFFF87171.toInt())
                tvEngineTempStatus.text = "HIGH TEMP!"
                tvEngineTempStatus.setTextColor(0xFFF87171.toInt())
            } else {
                tvEngineTemp.setTextColor(0xFFFFFFFF.toInt())
                tvEngineTempStatus.text = "COOLANT OK"
                tvEngineTempStatus.setTextColor(0xFF34D399.toInt())
            }
        } else {
            tvEngineTemp.text = "-- °C"
            tvEngineTemp.setTextColor(0xFFFFFFFF.toInt())
            tvEngineTempStatus.text = "NTC READY"
            tvEngineTempStatus.setTextColor(0xFF64748B.toInt())
        }
    }

    override fun onNavPreviewUpdated(preview: String) {
        val lines = preview.lines()
        val dir = lines.firstOrNull { it.startsWith("DIR") }?.substringAfter(":")?.trim().orEmpty()
        if (dir == "#HOME#") {
            val roadMeta = lines.firstOrNull { it.startsWith("ROAD") }?.substringAfter(":")?.trim().orEmpty()
            val etaMeta = lines.firstOrNull { it.startsWith("ETA") }?.substringAfter(":")?.trim().orEmpty()

            val metaParts = roadMeta.split("|")
            val temp = metaParts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "--"
            val city = metaParts.getOrNull(2)?.takeIf { it.isNotBlank() } ?: "Locating..."
            val weather = metaParts.getOrNull(3)?.takeIf { it.isNotBlank() } ?: ""

            val headParts = etaMeta.split("|")
            val alt = headParts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "--"
            val aqi = headParts.getOrNull(2)?.takeIf { it.isNotBlank() } ?: "--"

            tvCardTemp.text = if (weather.isNotEmpty()) "${temp}°C · $weather" else "${temp}°C"
            tvCardCity.text = city
            tvCardAqi.text = "AQI $aqi"
            tvCardAlt.text = "ALT $alt"
        }
    }

    private fun requiredBlePermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    private fun ensureBlePermissionsAndConnect() {
        val permsToAsk = mutableListOf<String>()
        permsToAsk.addAll(requiredBlePermissions())
        permsToAsk.add(Manifest.permission.ACCESS_COARSE_LOCATION)

        val missing = permsToAsk.distinct().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isEmpty()) {
            HomeSyncManager.tryStartLocationUpdates()
            BleNavManager.startScanAndConnect(this)
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun updateNotificationAccessStatus() {
        val enabled = isNotificationServiceEnabled()
        if (enabled) {
            tvNotifStatus.text = "Notification Access: ENABLED"
            tvNotifStatus.setTextColor(0xFF34D399.toInt())
            btnNotifAccess.text = "Notification Access Granted"
        } else {
            tvNotifStatus.text = "Notification Access: DISABLED (Tap below)"
            tvNotifStatus.setTextColor(0xFFEF4444.toInt())
            btnNotifAccess.text = "Enable Notification Access"
        }
    }

    private fun isNotificationServiceEnabled(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        val target = ComponentName(this, NavNotificationService::class.java).flattenToString()
        return flat.contains(target)
    }
}
