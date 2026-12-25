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
import android.view.View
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity(), BleNavManager.Listener {

    companion object {
        private const val PREFS_NAME = "esp32_nav_hud_prefs"
        private const val KEY_AUTO_RECONNECT = "auto_reconnect"
        private const val KEY_POCKET_ALERT = "pocket_alert"
        private const val KEY_BATT_CAL = "batt_calib_factor"
        private const val KEY_LOW_VOLT = "batt_low_limit"
        private const val KEY_HOT_TEMP = "engine_hot_limit"
        private const val KEY_OTA_IP = "esp32_ota_ip"
        private const val KEY_OIL_KM = "svc_oil_km"
        private const val KEY_CHAIN_KM = "svc_chain_km"
        private const val KEY_COOLANT_DATE = "svc_coolant_date"
    }

    // Tabs
    private lateinit var tabHome: View
    private lateinit var tabNav: View
    private lateinit var tabData: View
    private lateinit var tabSetting: View
    private lateinit var navHome: Button
    private lateinit var navNav: Button
    private lateinit var navData: Button
    private lateinit var navSetting: Button

    // Home Views
    private lateinit var tvBlePill: TextView
    private lateinit var tvBikeVolt: TextView
    private lateinit var tvBikeVoltStatus: TextView
    private lateinit var tvCrankGrade: TextView
    private lateinit var tvBikeVoltMin: TextView
    private lateinit var tvBikeVoltMax: TextView
    private lateinit var btnResetVolt: Button
    private lateinit var tvRideSummary: TextView
    private lateinit var tvEngineTemp: TextView
    private lateinit var tvEngineTempStatus: TextView
    private lateinit var tvCardTemp: TextView
    private lateinit var tvCardCity: TextView
    private lateinit var tvCardAqi: TextView
    private lateinit var tvCardAlt: TextView
    private lateinit var tvHomeBleStatus: TextView
    private lateinit var btnHomeConnect: Button

    // Nav Views
    private lateinit var etDestination: EditText
    private lateinit var btnStartNav: Button
    private lateinit var btnOpenMaps: Button
    private lateinit var btnNearestPump: Button

    // Data Views
    private lateinit var btnExportCsv: Button
    private lateinit var btnSubHealth: Button
    private lateinit var btnSubStats: Button
    private lateinit var btnSubFuel: Button
    private lateinit var btnSubService: Button
    private lateinit var panelHealth: View
    private lateinit var panelPhase2: View
    private lateinit var panelService: View
    private lateinit var tvPhase2Title: TextView
    private lateinit var btnFilterRide: Button
    private lateinit var btnFilterToday: Button
    private lateinit var btnFilterWeek: Button
    private lateinit var btnLogNow: Button
    private lateinit var chartVolt: HealthChartView
    private lateinit var chartTemp: HealthChartView
    private lateinit var tvVoltGraphMeta: TextView
    private lateinit var tvVoltStatsRow: TextView
    private lateinit var tvTempGraphMeta: TextView
    private lateinit var tvTempStatsRow: TextView
    private lateinit var tvHealthLogs: TextView
    private lateinit var btnClearHealthLogs: Button
    private lateinit var tvServiceSummary: TextView
    private lateinit var btnServiceLog: Button

    // Setting Views
    private lateinit var btnInt5m: Button
    private lateinit var btnInt15m: Button
    private lateinit var btnInt30m: Button
    private lateinit var btnIntOff: Button
    private lateinit var switchAutoReconnect: Switch
    private lateinit var switchMinimalMode: Switch
    private lateinit var switchPocketAlert: Switch
    private lateinit var btnHudSettings: Button
    private lateinit var btnAutoCalib: Button
    private lateinit var etOtaIp: EditText
    private lateinit var btnOpenOta: Button
    private lateinit var tvBleStatus: TextView
    private lateinit var tvNotifStatus: TextView
    private lateinit var btnScanConnect: Button
    private lateinit var btnDisconnect: Button
    private lateinit var btnNotifAccess: Button

    private var isBleConnected = false
    private var suppressMinimalSwitch = false
    private var lowVoltLimit = 11.8f
    private var hotTempLimit = 70
    private var lastTelemetry = BikeTelemetry()
    private var healthFilterMode = HealthLogManager.FILTER_LAST_RIDE
    private var activeTabIdx = 0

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
        setupBottomTabs()
        setupDataSubTabs()
        setupSettingControls()
        setupNavControls()
        refreshServiceSummary()
        refreshHealthCharts()

        HomeSyncManager.start(applicationContext)

        btnResetVolt.setOnClickListener {
            if (BleNavManager.sendRemoteCommand("RST_BATT")) {
                Toast.makeText(this, "Battery Min/Max reset", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Connect ESP32 first", Toast.LENGTH_SHORT).show()
            }
        }

        btnHomeConnect.setOnClickListener {
            if (isBleConnected) BleNavManager.disconnect() else ensureBlePermissionsAndConnect()
        }
    }

    private fun bindViews() {
        tabHome = findViewById(R.id.tabHome)
        tabNav = findViewById(R.id.tabNav)
        tabData = findViewById(R.id.tabData)
        tabSetting = findViewById(R.id.tabSetting)
        navHome = findViewById(R.id.navHome)
        navNav = findViewById(R.id.navNav)
        navData = findViewById(R.id.navData)
        navSetting = findViewById(R.id.navSetting)

        tvBlePill = findViewById(R.id.tvBlePill)
        tvBikeVolt = findViewById(R.id.tvBikeVolt)
        tvBikeVoltStatus = findViewById(R.id.tvBikeVoltStatus)
        tvCrankGrade = findViewById(R.id.tvCrankGrade)
        tvBikeVoltMin = findViewById(R.id.tvBikeVoltMin)
        tvBikeVoltMax = findViewById(R.id.tvBikeVoltMax)
        btnResetVolt = findViewById(R.id.btnResetVolt)
        tvRideSummary = findViewById(R.id.tvRideSummary)
        tvEngineTemp = findViewById(R.id.tvEngineTemp)
        tvEngineTempStatus = findViewById(R.id.tvEngineTempStatus)
        tvCardTemp = findViewById(R.id.tvCardTemp)
        tvCardCity = findViewById(R.id.tvCardCity)
        tvCardAqi = findViewById(R.id.tvCardAqi)
        tvCardAlt = findViewById(R.id.tvCardAlt)
        tvHomeBleStatus = findViewById(R.id.tvHomeBleStatus)
        btnHomeConnect = findViewById(R.id.btnHomeConnect)

        etDestination = findViewById(R.id.etDestination)
        btnStartNav = findViewById(R.id.btnStartNav)
        btnOpenMaps = findViewById(R.id.btnOpenMaps)
        btnNearestPump = findViewById(R.id.btnNearestPump)

        btnExportCsv = findViewById(R.id.btnExportCsv)
        btnSubHealth = findViewById(R.id.btnSubHealth)
        btnSubStats = findViewById(R.id.btnSubStats)
        btnSubFuel = findViewById(R.id.btnSubFuel)
        btnSubService = findViewById(R.id.btnSubService)
        panelHealth = findViewById(R.id.panelHealth)
        panelPhase2 = findViewById(R.id.panelPhase2)
        panelService = findViewById(R.id.panelService)
        tvPhase2Title = findViewById(R.id.tvPhase2Title)
        btnFilterRide = findViewById(R.id.btnFilterRide)
        btnFilterToday = findViewById(R.id.btnFilterToday)
        btnFilterWeek = findViewById(R.id.btnFilterWeek)
        btnLogNow = findViewById(R.id.btnLogNow)
        chartVolt = findViewById(R.id.chartVolt)
        chartTemp = findViewById(R.id.chartTemp)
        tvVoltGraphMeta = findViewById(R.id.tvVoltGraphMeta)
        tvVoltStatsRow = findViewById(R.id.tvVoltStatsRow)
        tvTempGraphMeta = findViewById(R.id.tvTempGraphMeta)
        tvTempStatsRow = findViewById(R.id.tvTempStatsRow)
        tvHealthLogs = findViewById(R.id.tvHealthLogs)
        btnClearHealthLogs = findViewById(R.id.btnClearHealthLogs)
        tvServiceSummary = findViewById(R.id.tvServiceSummary)
        btnServiceLog = findViewById(R.id.btnServiceLog)

        btnInt5m = findViewById(R.id.btnInt5m)
        btnInt15m = findViewById(R.id.btnInt15m)
        btnInt30m = findViewById(R.id.btnInt30m)
        btnIntOff = findViewById(R.id.btnIntOff)
        switchAutoReconnect = findViewById(R.id.switchAutoReconnect)
        switchMinimalMode = findViewById(R.id.switchMinimalMode)
        switchPocketAlert = findViewById(R.id.switchPocketAlert)
        btnHudSettings = findViewById(R.id.btnHudSettings)
        btnAutoCalib = findViewById(R.id.btnAutoCalib)
        etOtaIp = findViewById(R.id.etOtaIp)
        btnOpenOta = findViewById(R.id.btnOpenOta)
        tvBleStatus = findViewById(R.id.tvBleStatus)
        tvNotifStatus = findViewById(R.id.tvNotifStatus)
        btnScanConnect = findViewById(R.id.btnScanConnect)
        btnDisconnect = findViewById(R.id.btnDisconnect)
        btnNotifAccess = findViewById(R.id.btnNotifAccess)
    }

    private fun loadPreferences() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        switchAutoReconnect.isChecked = prefs.getBoolean(KEY_AUTO_RECONNECT, true)
        switchPocketAlert.isChecked = prefs.getBoolean(KEY_POCKET_ALERT, true)
        lowVoltLimit = prefs.getFloat(KEY_LOW_VOLT, 11.8f)
        hotTempLimit = prefs.getInt(KEY_HOT_TEMP, 70)
        etOtaIp.setText(prefs.getString(KEY_OTA_IP, "192.168.43.100"))
        updateIntervalButtonsUi(HealthLogManager.getIntervalMinutes(this))
    }

    private fun setupBottomTabs() {
        navHome.setOnClickListener { switchMainTab(0) }
        navNav.setOnClickListener { switchMainTab(1) }
        navData.setOnClickListener { switchMainTab(2) }
        navSetting.setOnClickListener { switchMainTab(3) }
        switchMainTab(0)
    }

    private fun switchMainTab(idx: Int) {
        activeTabIdx = idx
        tabHome.visibility = if (idx == 0) View.VISIBLE else View.GONE
        tabNav.visibility = if (idx == 1) View.VISIBLE else View.GONE
        tabData.visibility = if (idx == 2) View.VISIBLE else View.GONE
        tabSetting.visibility = if (idx == 3) View.VISIBLE else View.GONE

        val activeColor = 0xFFEF4444.toInt()
        val idleColor = 0xFF64748B.toInt()
        navHome.setTextColor(if (idx == 0) activeColor else idleColor)
        navNav.setTextColor(if (idx == 1) activeColor else idleColor)
        navData.setTextColor(if (idx == 2) activeColor else idleColor)
        navSetting.setTextColor(if (idx == 3) activeColor else idleColor)

        if (idx == 2) {
            refreshHealthCharts()
            refreshServiceSummary()
        }
    }

    private fun setupDataSubTabs() {
        btnSubHealth.setOnClickListener { selectDataSubTab(0) }
        btnSubStats.setOnClickListener { selectDataSubTab(1) }
        btnSubFuel.setOnClickListener { selectDataSubTab(2) }
        btnSubService.setOnClickListener { selectDataSubTab(3) }
        selectDataSubTab(0)

        btnFilterRide.setOnClickListener { setHealthFilter(HealthLogManager.FILTER_LAST_RIDE) }
        btnFilterToday.setOnClickListener { setHealthFilter(HealthLogManager.FILTER_TODAY) }
        btnFilterWeek.setOnClickListener { setHealthFilter(HealthLogManager.FILTER_WEEK) }

        btnLogNow.setOnClickListener {
            if (HealthLogManager.logManualSnapshot(this, lastTelemetry)) {
                Toast.makeText(this, "Live reading logged!", Toast.LENGTH_SHORT).show()
                refreshHealthCharts()
            } else {
                Toast.makeText(this, "Connect ESP32 first (Long-press for preview)", Toast.LENGTH_SHORT).show()
            }
        }

        btnLogNow.setOnLongClickListener {
            HealthLogManager.insertDemoPreview(this)
            Toast.makeText(this, "Demo ride preview added (Tap CLEAR to remove)", Toast.LENGTH_SHORT).show()
            refreshHealthCharts()
            true
        }

        btnClearHealthLogs.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Clear Health Logs?")
                .setMessage("Delete all saved Battery & Engine Temp graph records?")
                .setPositiveButton("Clear") { _, _ ->
                    HealthLogManager.clearAll(this)
                    refreshHealthCharts()
                    Toast.makeText(this, "Logs cleared", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        btnExportCsv.setOnClickListener {
            val csv = HealthLogManager.buildCsvExport(this)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "CBR250R_Health_Logs.csv")
                putExtra(Intent.EXTRA_TEXT, csv)
            }
            startActivity(Intent.createChooser(sendIntent, "Export CBR250R Health CSV"))
        }

        btnServiceLog.setOnClickListener { showServiceLogDialog() }
    }

    private fun selectDataSubTab(subIdx: Int) {
        panelHealth.visibility = if (subIdx == 0) View.VISIBLE else View.GONE
        panelPhase2.visibility = if (subIdx == 1 || subIdx == 2) View.VISIBLE else View.GONE
        panelService.visibility = if (subIdx == 3) View.VISIBLE else View.GONE

        if (subIdx == 1) tvPhase2Title.text = "STATS & MILEAGE CHARTS (PHASE 2)"
        if (subIdx == 2) tvPhase2Title.text = "PETROL ENTRY LOG (PHASE 2)"

        val btns = listOf(btnSubHealth, btnSubStats, btnSubFuel, btnSubService)
        btns.forEachIndexed { i, b ->
            if (i == subIdx) {
                b.setBackgroundColor(0xFFB51720.toInt())
                b.setTextColor(0xFFFFFFFF.toInt())
            } else {
                b.setBackgroundColor(0xFF1D2027.toInt())
                b.setTextColor(0xFF94A3B8.toInt())
            }
        }
    }

    private fun setHealthFilter(mode: Int) {
        healthFilterMode = mode
        val btns = listOf(btnFilterRide, btnFilterToday, btnFilterWeek)
        btns.forEachIndexed { i, b ->
            if (i == mode) {
                b.setBackgroundColor(0xFF334155.toInt())
                b.setTextColor(0xFFFFFFFF.toInt())
            } else {
                b.setBackgroundColor(0xFF16181E.toInt())
                b.setTextColor(0xFF94A3B8.toInt())
            }
        }
        refreshHealthCharts()
    }

    private fun refreshHealthCharts() {
        val interval = HealthLogManager.getIntervalMinutes(this)
        tvVoltGraphMeta.text = if (interval > 0) "Auto: ${interval}m" else "Auto: OFF"
        tvTempGraphMeta.text = "Limit: ${hotTempLimit}°C"

        val entries = HealthLogManager.getEntries(this, healthFilterMode)

        val voltPts = entries.filter { it.volt >= 1.0f }.map {
            val alert = it.volt < lowVoltLimit || it.volt > 14.8f || it.tag == "CRANK"
            ChartPoint(it.timestampMs, it.volt, it.tag, alert)
        }
        chartVolt.setChartData(
            data = voltPts,
            unitLabel = "V",
            lineColor = 0xFF38BDF8.toInt(),
            yMinDefault = 10.5f,
            yMaxDefault = 15.0f,
            lowLimitVal = lowVoltLimit,
            highLimitVal = 14.8f,
            decimalPlaces = 1
        )
        if (voltPts.isNotEmpty()) {
            val startV = voltPts.first().value
            val minV = voltPts.minOf { it.value }
            val maxV = voltPts.maxOf { it.value }
            tvVoltStatsRow.text = String.format(Locale.US, "Start: %.1fV  |  Min: %.1fV  |  Max: %.1fV", startV, minV, maxV)
        } else {
            tvVoltStatsRow.text = "Start: --.-V  |  Min: --.-V  |  Max: --.-V"
        }

        val tempPts = entries.filter { it.tempC >= 0 }.map {
            ChartPoint(it.timestampMs, it.tempC.toFloat(), it.tag, it.tempC >= hotTempLimit)
        }
        chartTemp.setChartData(
            data = tempPts,
            unitLabel = "°",
            lineColor = 0xFFFBBF24.toInt(),
            yMinDefault = 25f,
            yMaxDefault = (hotTempLimit + 10).coerceAtLeast(75).toFloat(),
            lowLimitVal = null,
            highLimitVal = hotTempLimit.toFloat(),
            decimalPlaces = 0
        )
        if (tempPts.isNotEmpty()) {
            val avgT = tempPts.map { it.value }.average().toInt()
            val peakT = tempPts.maxOf { it.value }.toInt()
            val hotCount = tempPts.count { it.isAlert }
            tvTempStatsRow.text = "Avg: ${avgT}°C  |  Peak: ${peakT}°C  |  Alerts: $hotCount"
        } else {
            tvTempStatsRow.text = "Avg: --°C  |  Peak: --°C  |  Alerts: 0"
        }

        if (entries.isEmpty()) {
            tvHealthLogs.text = "No logs saved yet.\nTip: Long-press +LOG for a preview graph."
        } else {
            val fmt = SimpleDateFormat("dd MMM HH:mm", Locale.US)
            val lines = entries.takeLast(14).reversed().joinToString("\n") { e ->
                val vStr = if (e.volt >= 1.0f) String.format(Locale.US, "%.1fV", e.volt) else "--.-V"
                val tStr = if (e.tempC >= 0) "${e.tempC}°C" else "--°C"
                "• ${fmt.format(Date(e.timestampMs))}  $vStr  $tStr  [${e.tag}]"
            }
            tvHealthLogs.text = lines
        }
    }

    private fun setupNavControls() {
        etDestination.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                launchDirectBikeNavigation()
                true
            } else false
        }
        btnStartNav.setOnClickListener { launchDirectBikeNavigation() }
        btnOpenMaps.setOnClickListener { openGoogleMapsApp() }
        btnNearestPump.setOnClickListener { openNearestPetrolPump() }

        findViewById<Button>(R.id.btnTestLeft).setOnClickListener {
            HomeSyncManager.setNavigationActive(true)
            BleNavManager.sendNavigation(NavData(true, "200 m", "Turn Left", "MG Road", "5 min", "11:15 AM"), force = true)
        }
        findViewById<Button>(R.id.btnTestStraight).setOnClickListener {
            HomeSyncManager.setNavigationActive(true)
            BleNavManager.sendNavigation(NavData(true, "500 m", "Straight", "Highway", "8 min", "11:18 AM"), force = true)
        }
        findViewById<Button>(R.id.btnTestRight).setOnClickListener {
            HomeSyncManager.setNavigationActive(true)
            BleNavManager.sendNavigation(NavData(true, "150 m", "Turn Right", "Station Rd", "4 min", "11:14 AM"), force = true)
        }
        findViewById<Button>(R.id.btnTestUTurn).setOnClickListener {
            HomeSyncManager.setNavigationActive(true)
            BleNavManager.sendNavigation(NavData(true, "50 m", "U-Turn", "Main Chowk", "2 min", "11:12 AM"), force = true)
        }
        findViewById<Button>(R.id.btnTestStop).setOnClickListener {
            BleNavManager.sendNavigation(NavData(active = false), force = true)
            HomeSyncManager.setNavigationActive(false)
        }
    }

    private fun setupSettingControls() {
        btnInt5m.setOnClickListener { selectAutoLogInterval(5) }
        btnInt15m.setOnClickListener { selectAutoLogInterval(15) }
        btnInt30m.setOnClickListener { selectAutoLogInterval(30) }
        btnIntOff.setOnClickListener { selectAutoLogInterval(0) }

        switchAutoReconnect.setOnCheckedChangeListener { _, isChecked ->
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_AUTO_RECONNECT, isChecked).apply()
            if (isChecked && !isBleConnected) BleNavManager.ensureAutoReconnect(this)
        }

        switchPocketAlert.setOnCheckedChangeListener { _, isChecked ->
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_POCKET_ALERT, isChecked).apply()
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

        btnHudSettings.setOnClickListener { showHudCalibrationDialog() }
        btnAutoCalib.setOnClickListener { showSmartAutoCalibDialog() }
        btnOpenOta.setOnClickListener { openWebOtaPage() }
        btnScanConnect.setOnClickListener { ensureBlePermissionsAndConnect() }
        btnDisconnect.setOnClickListener { BleNavManager.disconnect() }
        btnNotifAccess.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    private fun selectAutoLogInterval(minutes: Int) {
        HealthLogManager.setIntervalMinutes(this, minutes)
        updateIntervalButtonsUi(minutes)
        refreshHealthCharts()
        val label = if (minutes > 0) "Auto-log set to every $minutes min" else "Periodic auto-log OFF (Alerts still active)"
        Toast.makeText(this, label, Toast.LENGTH_SHORT).show()
    }

    private fun updateIntervalButtonsUi(minutes: Int) {
        val pairs = listOf(5 to btnInt5m, 15 to btnInt15m, 30 to btnInt30m, 0 to btnIntOff)
        for ((m, btn) in pairs) {
            if (m == minutes) {
                btn.setBackgroundColor(0xFFB51720.toInt())
                btn.setTextColor(0xFFFFFFFF.toInt())
            } else {
                btn.setBackgroundColor(0xFF1D2027.toInt())
                btn.setTextColor(0xFF94A3B8.toInt())
            }
        }
    }

    private fun openWebOtaPage() {
        val raw = etOtaIp.text?.toString()?.trim().orEmpty().ifEmpty { "192.168.43.100" }
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putString(KEY_OTA_IP, raw).apply()
        val base = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "http://$raw"
        val finalUrl = if (base.endsWith("/update")) base else "$base/update"
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(finalUrl)))
        } catch (_: Exception) {
            Toast.makeText(this, "Could not open $finalUrl", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showSmartAutoCalibDialog() {
        val liveV = lastTelemetry.voltNow
        if (!isBleConnected || liveV < 5.0f) {
            Toast.makeText(this, "Connect ESP32 with bike battery ON first", Toast.LENGTH_LONG).show()
            return
        }
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val currentCal = prefs.getFloat(KEY_BATT_CAL, 5.70f)

        val etReal = EditText(this).apply {
            hint = "Multimeter reading (e.g. 12.6)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(String.format(Locale.US, "%.2f", liveV))
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 20, 48, 8)
            addView(TextView(this@MainActivity).apply {
                text = String.format(Locale.US, "ESP32 currently reads: %.2f V (Ratio %.2f)\nEnter exact Multimeter voltage:", liveV, currentCal)
            })
            addView(etReal)
        }

        AlertDialog.Builder(this)
            .setTitle("Smart Auto-Calibrate")
            .setView(container)
            .setPositiveButton("Calculate & Sync") { _, _ ->
                val actualV = etReal.text.toString().toFloatOrNull()
                if (actualV == null || actualV < 6.0f || actualV > 16.5f) {
                    Toast.makeText(this, "Enter valid voltage (6V–16.5V)", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val newCal = (currentCal * (actualV / liveV)).coerceIn(3.0f, 9.0f)
                prefs.edit().putFloat(KEY_BATT_CAL, newCal).apply()
                BleNavManager.sendRemoteCommand(String.format(Locale.US, "CAL:%.2f", newCal))
                Toast.makeText(this, String.format(Locale.US, "Synced new ratio: %.2f", newCal), Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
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
            hint = "High Engine Temp °C (60–120, e.g. 70)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(hotTempLimit.toString())
        }

        container.addView(TextView(this).apply { text = "BVM Calibration Ratio:" })
        container.addView(etCal)
        container.addView(TextView(this).apply { text = "\nLow Battery Warning (V):" })
        container.addView(etLowV)
        container.addView(TextView(this).apply { text = "\nEngine High Temp Alert (60–120 °C):" })
        container.addView(etHotC)

        AlertDialog.Builder(this)
            .setTitle("HUD Calibration & Limits")
            .setView(container)
            .setPositiveButton("Save & Sync") { _, _ ->
                val newCal = (etCal.text.toString().toFloatOrNull() ?: calVal).coerceIn(3.0f, 9.0f)
                val newLow = (etLowV.text.toString().toFloatOrNull() ?: lowVoltLimit).coerceIn(9.0f, 13.5f)
                val newHot = (etHotC.text.toString().toIntOrNull() ?: hotTempLimit).coerceIn(60, 120)

                lowVoltLimit = newLow
                hotTempLimit = newHot
                prefs.edit()
                    .putFloat(KEY_BATT_CAL, newCal)
                    .putFloat(KEY_LOW_VOLT, newLow)
                    .putInt(KEY_HOT_TEMP, newHot)
                    .apply()
                refreshHealthCharts()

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

    private fun refreshServiceSummary() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val oil = prefs.getString(KEY_OIL_KM, "").orEmpty().ifEmpty { "Not set" }
        val chain = prefs.getString(KEY_CHAIN_KM, "").orEmpty().ifEmpty { "Not set" }
        val cool = prefs.getString(KEY_COOLANT_DATE, "").orEmpty().ifEmpty { "Not set" }
        tvServiceSummary.text = "Engine Oil: $oil\nChain Lube: $chain\nCoolant / Battery: $cool"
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
                refreshServiceSummary()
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
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode(dest)}")))
            } catch (_: Exception) {
                Toast.makeText(this, "Google Maps not found", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openNearestPetrolPump() {
        try {
            val uri = Uri.parse("geo:0,0?q=petrol+pump")
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage("com.google.android.apps.maps")
            }
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=petrol+pump")))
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
        if (activeTabIdx == 2) refreshHealthCharts()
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
        HealthLogManager.onBleConnectionChanged(connected)
        tvBleStatus.text = "BLE ($deviceName): $statusText"
        tvHomeBleStatus.text = "ESP32: $statusText"
        btnHomeConnect.text = if (connected) "DISCONNECT" else "CONNECT"
        tvRideSummary.text = HealthLogManager.getRideSummaryText()

        if (connected) {
            tvBlePill.text = if (HomeSyncManager.isBatterySaverActive()) "● ECO ON" else "● CONNECTED"
            tvBlePill.setTextColor(0xFF34D399.toInt())
        } else {
            tvBlePill.text = "● STANDBY"
            tvBlePill.setTextColor(0xFF94A3B8.toInt())
            tvBikeVolt.text = "--.- V"
            tvBikeVoltStatus.text = "WAITING FOR ESP32..."
            tvBikeVoltStatus.setTextColor(0xFFE2E8F0.toInt())
            tvCrankGrade.text = "• CRANK: --"
            tvCrankGrade.setTextColor(0xFFCBD5E1.toInt())
        }
    }

    override fun onTelemetryUpdated(telemetry: BikeTelemetry) {
        lastTelemetry = telemetry
        if (switchMinimalMode.isChecked != telemetry.minimalMode) {
            suppressMinimalSwitch = true
            switchMinimalMode.isChecked = telemetry.minimalMode
            suppressMinimalSwitch = false
        }

        if (!isBleConnected) return

        val alertMsg = HealthLogManager.recordTelemetry(applicationContext, telemetry, lowVoltLimit, hotTempLimit)
        if (alertMsg != null && switchPocketAlert.isChecked) {
            Toast.makeText(this, alertMsg, Toast.LENGTH_LONG).show()
        }

        tvRideSummary.text = HealthLogManager.getRideSummaryText()
        if (activeTabIdx == 2) refreshHealthCharts()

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

        val (gradeLabel, gradeColor) = HealthLogManager.getCrankingGrade(telemetry.voltMin)
        tvCrankGrade.text = "• $gradeLabel"
        tvCrankGrade.setTextColor(gradeColor)

        tvBikeVoltMin.text = if (telemetry.voltMin >= 1.0f) {
            String.format(Locale.US, "CRANK MIN: %.1fV", telemetry.voltMin)
        } else "CRANK MIN: --.-V"

        tvBikeVoltMax.text = if (telemetry.voltMax >= 1.0f) {
            String.format(Locale.US, "MAX: %.1fV", telemetry.voltMax)
        } else "MAX: --.-V"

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
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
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

