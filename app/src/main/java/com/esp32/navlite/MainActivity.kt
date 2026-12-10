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
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity(), BleNavManager.Listener {

    companion object {
        private const val PREFS_NAME = "esp32_nav_hud_prefs"
        private const val KEY_AUTO_RECONNECT = "auto_reconnect"
        private const val KEY_BATT_CAL = "batt_calib_factor"
        private const val KEY_LOW_VOLT = "batt_low_limit"
        private const val KEY_HIGH_VOLT = "batt_high_limit"
        private const val KEY_HOT_TEMP = "engine_hot_limit"
        private const val KEY_OLED_MODE = "oled_theme_mode"
        private const val KEY_OLED_BRI = "oled_brightness_step"

        private const val KEY_FAV_HOME = "fav_place_home"
        private const val KEY_FAV_WORK = "fav_place_work"
        private const val KEY_FAV_FUEL = "fav_place_fuel"
        private const val KEY_FAV_CUSTOM_NAME = "fav_place_custom_name"
        private const val KEY_FAV_CUSTOM_ADDR = "fav_place_custom_addr"
        private const val KEY_RECENT_NAV = "recent_nav_json"

        private const val KEY_BATT_SHEET = "sheet_batt_json"
        private const val KEY_TEMP_SHEET = "sheet_temp_json"

        private const val KEY_OIL_KM = "svc_oil_km"
        private const val KEY_OIL_TS = "svc_oil_ts"
        private const val KEY_CHAIN_KM = "svc_chain_km"
        private const val KEY_CHAIN_TS = "svc_chain_ts"
        private const val KEY_COOLANT_DATE = "svc_coolant_date"
        private const val KEY_COOLANT_TS = "svc_coolant_ts"
    }

    // Header & Tabs
    private lateinit var tvBlePill: TextView
    private lateinit var tabHome: LinearLayout
    private lateinit var tabNav: LinearLayout
    private lateinit var tabData: LinearLayout
    private lateinit var tabSetting: LinearLayout

    private lateinit var navTabHome: LinearLayout
    private lateinit var navTabNav: LinearLayout
    private lateinit var navTabData: LinearLayout
    private lateinit var navTabSetting: LinearLayout
    private lateinit var icTabHome: TextView
    private lateinit var lblTabHome: TextView
    private lateinit var icTabNav: TextView
    private lateinit var lblTabNav: TextView
    private lateinit var icTabData: TextView
    private lateinit var lblTabData: TextView
    private lateinit var icTabSetting: TextView
    private lateinit var lblTabSetting: TextView

    // Tab 1: Home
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
    private lateinit var tvHomeQuickStatus: TextView
    private lateinit var btnHomeQuickConnect: Button

    // Tab 2: Nav
    private lateinit var etDestination: EditText
    private lateinit var btnStartNav: Button
    private lateinit var btnOpenMaps: Button
    private lateinit var btnEditPlaces: Button
    private lateinit var btnFavHome: Button
    private lateinit var btnFavWork: Button
    private lateinit var btnFavFuel: Button
    private lateinit var btnFavCustom: Button
    private lateinit var btnClearRecent: Button
    private lateinit var containerRecentNav: LinearLayout
    private lateinit var tvLiveNavPreview: TextView

    // Tab 3: Data
    private lateinit var btnSaveBattRow: Button
    private lateinit var btnExportBattCsv: Button
    private lateinit var tvBattSheetRows: TextView
    private lateinit var btnSaveTempRow: Button
    private lateinit var btnExportTempCsv: Button
    private lateinit var tvTempSheetRows: TextView
    private lateinit var btnServiceLog: Button
    private lateinit var tvServiceSummary: TextView

    // Tab 4: Setting
    private lateinit var switchMinimalMode: Switch
    private lateinit var btnModeAuto: Button
    private lateinit var btnModeDark: Button
    private lateinit var btnModeLight: Button
    private lateinit var tvBrightnessVal: TextView
    private lateinit var seekBrightness: SeekBar
    private lateinit var tvCurrentParams: TextView
    private lateinit var btnAutoCalib: Button
    private lateinit var btnHudSettings: Button
    private lateinit var switchAutoReconnect: Switch
    private lateinit var tvBleStatus: TextView
    private lateinit var tvNotifStatus: TextView
    private lateinit var btnScanConnect: Button
    private lateinit var btnDisconnect: Button
    private lateinit var btnNotifAccess: Button

    // Live State
    private var isBleConnected = false
    private var suppressMinimalSwitch = false
    private var battCalibFactor = 5.70f
    private var lowVoltLimit = 11.8f
    private var highVoltLimit = 14.8f
    private var hotTempLimit = 98
    private var oledMode = "AUTO"
    private var oledBrightnessStep = 5 // 1..5 -> 20%..100%

    // Session Telemetry Tracking (for Data Sheets)
    private var lastLiveVolt = 0f
    private var sessionMinV = 0f
    private var sessionMaxV = 0f
    private var sessionMaxTempC = -1
    private var sessionOverheatCount = 0
    private var lastTempWasHot = false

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
        setupHomeActions()
        setupNavActions()
        setupDataActions()
        setupSettingActions()

        refreshSavedPlacesUi()
        refreshRecentNavUi()
        refreshDataSheetsUi()
        refreshServiceSummaryUi()
        refreshParamsSummaryUi()

        HomeSyncManager.start(applicationContext)
    }

    private fun bindViews() {
        tvBlePill = findViewById(R.id.tvBlePill)
        tabHome = findViewById(R.id.tabHome)
        tabNav = findViewById(R.id.tabNav)
        tabData = findViewById(R.id.tabData)
        tabSetting = findViewById(R.id.tabSetting)

        navTabHome = findViewById(R.id.navTabHome)
        navTabNav = findViewById(R.id.navTabNav)
        navTabData = findViewById(R.id.navTabData)
        navTabSetting = findViewById(R.id.navTabSetting)
        icTabHome = findViewById(R.id.icTabHome)
        lblTabHome = findViewById(R.id.lblTabHome)
        icTabNav = findViewById(R.id.icTabNav)
        lblTabNav = findViewById(R.id.lblTabNav)
        icTabData = findViewById(R.id.icTabData)
        lblTabData = findViewById(R.id.lblTabData)
        icTabSetting = findViewById(R.id.icTabSetting)
        lblTabSetting = findViewById(R.id.lblTabSetting)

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
        tvHomeQuickStatus = findViewById(R.id.tvHomeQuickStatus)
        btnHomeQuickConnect = findViewById(R.id.btnHomeQuickConnect)

        etDestination = findViewById(R.id.etDestination)
        btnStartNav = findViewById(R.id.btnStartNav)
        btnOpenMaps = findViewById(R.id.btnOpenMaps)
        btnEditPlaces = findViewById(R.id.btnEditPlaces)
        btnFavHome = findViewById(R.id.btnFavHome)
        btnFavWork = findViewById(R.id.btnFavWork)
        btnFavFuel = findViewById(R.id.btnFavFuel)
        btnFavCustom = findViewById(R.id.btnFavCustom)
        btnClearRecent = findViewById(R.id.btnClearRecent)
        containerRecentNav = findViewById(R.id.containerRecentNav)
        tvLiveNavPreview = findViewById(R.id.tvLiveNavPreview)

        btnSaveBattRow = findViewById(R.id.btnSaveBattRow)
        btnExportBattCsv = findViewById(R.id.btnExportBattCsv)
        tvBattSheetRows = findViewById(R.id.tvBattSheetRows)
        btnSaveTempRow = findViewById(R.id.btnSaveTempRow)
        btnExportTempCsv = findViewById(R.id.btnExportTempCsv)
        tvTempSheetRows = findViewById(R.id.tvTempSheetRows)
        btnServiceLog = findViewById(R.id.btnServiceLog)
        tvServiceSummary = findViewById(R.id.tvServiceSummary)

        switchMinimalMode = findViewById(R.id.switchMinimalMode)
        btnModeAuto = findViewById(R.id.btnModeAuto)
        btnModeDark = findViewById(R.id.btnModeDark)
        btnModeLight = findViewById(R.id.btnModeLight)
        tvBrightnessVal = findViewById(R.id.tvBrightnessVal)
        seekBrightness = findViewById(R.id.seekBrightness)
        tvCurrentParams = findViewById(R.id.tvCurrentParams)
        btnAutoCalib = findViewById(R.id.btnAutoCalib)
        btnHudSettings = findViewById(R.id.btnHudSettings)
        switchAutoReconnect = findViewById(R.id.switchAutoReconnect)
        tvBleStatus = findViewById(R.id.tvBleStatus)
        tvNotifStatus = findViewById(R.id.tvNotifStatus)
        btnScanConnect = findViewById(R.id.btnScanConnect)
        btnDisconnect = findViewById(R.id.btnDisconnect)
        btnNotifAccess = findViewById(R.id.btnNotifAccess)
    }

    private fun loadPreferences() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        switchAutoReconnect.isChecked = prefs.getBoolean(KEY_AUTO_RECONNECT, true)
        battCalibFactor = prefs.getFloat(KEY_BATT_CAL, 5.70f)
        lowVoltLimit = prefs.getFloat(KEY_LOW_VOLT, 11.8f)
        highVoltLimit = prefs.getFloat(KEY_HIGH_VOLT, 14.8f)
        hotTempLimit = prefs.getInt(KEY_HOT_TEMP, 98)
        oledMode = prefs.getString(KEY_OLED_MODE, "AUTO") ?: "AUTO"
        oledBrightnessStep = prefs.getInt(KEY_OLED_BRI, 5).coerceIn(1, 5)
        seekBrightness.progress = oledBrightnessStep - 1
        tvBrightnessVal.text = "${oledBrightnessStep * 20}%"
        updateModeButtonsUi()
    }

    // ================= BOTTOM 4-TAB SWITCHER =================
    private fun setupBottomTabs() {
        navTabHome.setOnClickListener { selectTab(0) }
        navTabNav.setOnClickListener { selectTab(1) }
        navTabData.setOnClickListener { selectTab(2) }
        navTabSetting.setOnClickListener { selectTab(3) }
        selectTab(0)
    }

    private fun selectTab(index: Int) {
        tabHome.visibility = if (index == 0) View.VISIBLE else View.GONE
        tabNav.visibility = if (index == 1) View.VISIBLE else View.GONE
        tabData.visibility = if (index == 2) View.VISIBLE else View.GONE
        tabSetting.visibility = if (index == 3) View.VISIBLE else View.GONE

        val activeIcon = 0xFFEF4444.toInt()
        val activeLbl = 0xFFFFFFFF.toInt()
        val muted = 0xFF64748B.toInt()

        icTabHome.setTextColor(if (index == 0) activeIcon else muted)
        lblTabHome.setTextColor(if (index == 0) activeLbl else muted)
        icTabNav.setTextColor(if (index == 1) activeIcon else muted)
        lblTabNav.setTextColor(if (index == 1) activeLbl else muted)
        icTabData.setTextColor(if (index == 2) activeIcon else muted)
        lblTabData.setTextColor(if (index == 2) activeLbl else muted)
        icTabSetting.setTextColor(if (index == 3) activeIcon else muted)
        lblTabSetting.setTextColor(if (index == 3) activeLbl else muted)
    }

    // ================= TAB 1: HOME ACTIONS =================
    private fun setupHomeActions() {
        btnResetVolt.setOnClickListener {
            sessionMinV = if (lastLiveVolt >= 5f) lastLiveVolt else 0f
            sessionMaxV = if (lastLiveVolt >= 5f) lastLiveVolt else 0f
            if (BleNavManager.sendRemoteCommand("RST_BATT")) {
                Toast.makeText(this, "Ride Min/Max reset", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Connect ESP32 first", Toast.LENGTH_SHORT).show()
            }
        }

        btnHomeQuickConnect.setOnClickListener {
            if (isBleConnected) {
                BleNavManager.disconnect()
            } else {
                ensureBlePermissionsAndConnect()
            }
        }
    }

    // ================= TAB 2: NAV ACTIONS =================
    private fun setupNavActions() {
        etDestination.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                launchDirectBikeNavigation(etDestination.text?.toString()?.trim().orEmpty(), saveRecent = true)
                true
            } else false
        }

        btnStartNav.setOnClickListener {
            launchDirectBikeNavigation(etDestination.text?.toString()?.trim().orEmpty(), saveRecent = true)
        }

        btnOpenMaps.setOnClickListener { openGoogleMapsApp() }
        btnEditPlaces.setOnClickListener { showEditSavedPlacesDialog() }

        btnFavHome.setOnClickListener { launchSavedPlace(KEY_FAV_HOME, "Home") }
        btnFavWork.setOnClickListener { launchSavedPlace(KEY_FAV_WORK, "Work") }
        btnFavFuel.setOnClickListener {
            val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val addr = prefs.getString(KEY_FAV_FUEL, "Petrol pump near me").orEmpty().ifBlank { "Petrol pump near me" }
            launchDirectBikeNavigation(addr, saveRecent = false)
        }
        btnFavCustom.setOnClickListener { launchSavedPlace(KEY_FAV_CUSTOM_ADDR, "Custom Spot") }

        btnClearRecent.setOnClickListener {
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().remove(KEY_RECENT_NAV).apply()
            refreshRecentNavUi()
            Toast.makeText(this, "Recent destinations cleared", Toast.LENGTH_SHORT).show()
        }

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
            tvLiveNavPreview.text = "Idle — Start Google Maps for live turn preview"
        }
    }

    private fun launchSavedPlace(prefKey: String, label: String) {
        val addr = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(prefKey, "").orEmpty().trim()
        if (addr.isEmpty()) {
            Toast.makeText(this, "Set $label address first", Toast.LENGTH_SHORT).show()
            showEditSavedPlacesDialog()
        } else {
            launchDirectBikeNavigation(addr, saveRecent = false)
        }
    }

    private fun refreshSavedPlacesUi() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val customName = prefs.getString(KEY_FAV_CUSTOM_NAME, "").orEmpty().trim()
        btnFavCustom.text = if (customName.isNotEmpty()) customName.uppercase(Locale.US).take(12) else "CUSTOM SPOT"
    }

    private fun showEditSavedPlacesDialog() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }

        val etHome = EditText(this).apply {
            hint = "Home address / area"
            setText(prefs.getString(KEY_FAV_HOME, ""))
        }
        val etWork = EditText(this).apply {
            hint = "Work / College address"
            setText(prefs.getString(KEY_FAV_WORK, ""))
        }
        val etFuel = EditText(this).apply {
            hint = "Petrol pump near me"
            setText(prefs.getString(KEY_FAV_FUEL, "Petrol pump near me"))
        }
        val etCustomName = EditText(this).apply {
            hint = "Custom label (e.g. Garage / Gym)"
            setText(prefs.getString(KEY_FAV_CUSTOM_NAME, ""))
        }
        val etCustomAddr = EditText(this).apply {
            hint = "Custom destination address"
            setText(prefs.getString(KEY_FAV_CUSTOM_ADDR, ""))
        }

        container.addView(TextView(this).apply { text = "HOME:" })
        container.addView(etHome)
        container.addView(TextView(this).apply { text = "\nWORK / COLLEGE:" })
        container.addView(etWork)
        container.addView(TextView(this).apply { text = "\nPETROL PUMP:" })
        container.addView(etFuel)
        container.addView(TextView(this).apply { text = "\nCUSTOM BUTTON NAME:" })
        container.addView(etCustomName)
        container.addView(TextView(this).apply { text = "CUSTOM ADDRESS:" })
        container.addView(etCustomAddr)

        AlertDialog.Builder(this)
            .setTitle("Edit 1-Tap Saved Places")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit()
                    .putString(KEY_FAV_HOME, etHome.text.toString().trim())
                    .putString(KEY_FAV_WORK, etWork.text.toString().trim())
                    .putString(KEY_FAV_FUEL, etFuel.text.toString().trim().ifEmpty { "Petrol pump near me" })
                    .putString(KEY_FAV_CUSTOM_NAME, etCustomName.text.toString().trim())
                    .putString(KEY_FAV_CUSTOM_ADDR, etCustomAddr.text.toString().trim())
                    .apply()
                refreshSavedPlacesUi()
                Toast.makeText(this, "Saved places updated", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun saveRecentDestination(dest: String) {
        if (dest.isBlank()) return
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = try { JSONArray(prefs.getString(KEY_RECENT_NAV, "[]")) } catch (_: Exception) { JSONArray() }
        val list = mutableListOf(dest)
        for (i in 0 until arr.length()) {
            val item = arr.optString(i).trim()
            if (item.isNotEmpty() && !item.equals(dest, ignoreCase = true) && list.size < 5) {
                list.add(item)
            }
        }
        val out = JSONArray()
        list.forEach { out.put(it) }
        prefs.edit().putString(KEY_RECENT_NAV, out.toString()).apply()
        refreshRecentNavUi()
    }

    private fun refreshRecentNavUi() {
        containerRecentNav.removeAllViews()
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = try { JSONArray(prefs.getString(KEY_RECENT_NAV, "[]")) } catch (_: Exception) { JSONArray() }

        if (arr.length() == 0) {
            containerRecentNav.addView(TextView(this).apply {
                text = "No recent searches yet."
                setTextColor(0xFF64748B.toInt())
                textSize = 12f
                setPadding(4, 6, 4, 6)
            })
            return
        }

        for (i in 0 until arr.length()) {
            val place = arr.optString(i)
            val row = TextView(this).apply {
                text = "➤  $place"
                setTextColor(0xFFE2E8F0.toInt())
                textSize = 13f
                setPadding(16, 20, 16, 20)
                setBackgroundColor(if (i % 2 == 0) 0xFF1A1D24.toInt() else 0xFF14171D.toInt())
                setOnClickListener {
                    etDestination.setText(place)
                    launchDirectBikeNavigation(place, saveRecent = true)
                }
            }
            containerRecentNav.addView(row)
        }
    }

    // ================= TAB 3: DATA SHEETS & SERVICE LOG =================
    private fun setupDataActions() {
        btnSaveBattRow.setOnClickListener {
            if (sessionMaxV >= 1.0f || lastLiveVolt >= 1.0f) {
                appendBattSheetRow()
                Toast.makeText(this, "Battery snapshot saved to sheet", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "No live bike voltage yet", Toast.LENGTH_SHORT).show()
            }
        }

        btnExportBattCsv.setOnClickListener { exportSheetCsv(KEY_BATT_SHEET, "CBR250R_Battery_Sheet.csv", isTemp = false) }

        btnSaveTempRow.setOnClickListener {
            if (sessionMaxTempC >= 0) {
                appendTempSheetRow()
                Toast.makeText(this, "Engine temp saved to sheet", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Connect NTC probe on GPIO 35 first", Toast.LENGTH_SHORT).show()
            }
        }

        btnExportTempCsv.setOnClickListener { exportSheetCsv(KEY_TEMP_SHEET, "CBR250R_EngineTemp_Sheet.csv", isTemp = true) }
        btnServiceLog.setOnClickListener { showServiceLogDialog() }
    }

    private fun appendBattSheetRow() {
        val vLast = lastLiveVolt
        val vMin = if (sessionMinV >= 1f) sessionMinV else vLast
        val vMax = if (sessionMaxV >= 1f) sessionMaxV else vLast
        if (vMax < 1f) return

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = try { JSONArray(prefs.getString(KEY_BATT_SHEET, "[]")) } catch (_: Exception) { JSONArray() }
        val row = JSONObject().apply {
            put("dt", SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date()))
            put("min", String.format(Locale.US, "%.1f", vMin))
            put("max", String.format(Locale.US, "%.1f", vMax))
            put("last", String.format(Locale.US, "%.1f", vLast))
        }
        val next = JSONArray()
        next.put(row)
        for (i in 0 until minOf(arr.length(), 29)) next.put(arr.getJSONObject(i))
        prefs.edit().putString(KEY_BATT_SHEET, next.toString()).apply()
        refreshDataSheetsUi()
    }

    private fun appendTempSheetRow() {
        if (sessionMaxTempC < 0) return
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = try { JSONArray(prefs.getString(KEY_TEMP_SHEET, "[]")) } catch (_: Exception) { JSONArray() }
        val row = JSONObject().apply {
            put("dt", SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date()))
            put("max", sessionMaxTempC)
            put("hot", sessionOverheatCount)
        }
        val next = JSONArray()
        next.put(row)
        for (i in 0 until minOf(arr.length(), 29)) next.put(arr.getJSONObject(i))
        prefs.edit().putString(KEY_TEMP_SHEET, next.toString()).apply()
        refreshDataSheetsUi()
    }

    private fun refreshDataSheetsUi() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // Battery Sheet
        val bArr = try { JSONArray(prefs.getString(KEY_BATT_SHEET, "[]")) } catch (_: Exception) { JSONArray() }
        if (bArr.length() == 0) {
            tvBattSheetRows.text = "No voltage logs yet.\nAuto-logs on disconnect or tap LOG NOW."
        } else {
            val sb = StringBuilder("DATE         | MIN   | MAX   | LAST\n------------------------------------\n")
            for (i in 0 until minOf(bArr.length(), 8)) {
                val o = bArr.getJSONObject(i)
                sb.append(
                    String.format(
                        Locale.US,
                        "%-12s | %4sV | %4sV | %4sV\n",
                        o.optString("dt"),
                        o.optString("min"),
                        o.optString("max"),
                        o.optString("last")
                    )
                )
            }
            tvBattSheetRows.text = sb.toString().trimEnd()
        }

        // Temp Sheet
        val tArr = try { JSONArray(prefs.getString(KEY_TEMP_SHEET, "[]")) } catch (_: Exception) { JSONArray() }
        if (tArr.length() == 0) {
            tvTempSheetRows.text = "No engine temp logs yet.\nConnect 10k NTC probe on GPIO 35 to start tracking."
        } else {
            val sb = StringBuilder("DATE         | MAX TEMP | OVERHEATS\n-----------------------------------\n")
            for (i in 0 until minOf(tArr.length(), 8)) {
                val o = tArr.getJSONObject(i)
                sb.append(
                    String.format(
                        Locale.US,
                        "%-12s |   %3d°C  |    %d\n",
                        o.optString("dt"),
                        o.optInt("max"),
                        o.optInt("hot")
                    )
                )
            }
            tvTempSheetRows.text = sb.toString().trimEnd()
        }
    }

    private fun exportSheetCsv(prefKey: String, title: String, isTemp: Boolean) {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = try { JSONArray(prefs.getString(prefKey, "[]")) } catch (_: Exception) { JSONArray() }
        if (arr.length() == 0) {
            Toast.makeText(this, "Sheet is empty — log data first", Toast.LENGTH_SHORT).show()
            return
        }
        val sb = StringBuilder()
        if (isTemp) {
            sb.append("Date,Max_Temp_C,Overheat_Alerts\n")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                sb.append("${o.optString("dt")},${o.optInt("max")},${o.optInt("hot")}\n")
            }
        } else {
            sb.append("Date,Ride_Min_V,Ride_Max_V,Last_V\n")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                sb.append("${o.optString("dt")},${o.optString("min")},${o.optString("max")},${o.optString("last")}\n")
            }
        }

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, sb.toString())
        }
        startActivity(Intent.createChooser(shareIntent, "Export $title"))
    }

    private fun daysAgoLabel(ts: Long): String {
        if (ts <= 0L) return ""
        val days = ((System.currentTimeMillis() - ts) / 86_400_000L).coerceAtLeast(0L)
        return when (days) {
            0L -> " (Today)"
            1L -> " (1 day ago)"
            else -> " ($days days ago)"
        }
    }

    private fun refreshServiceSummaryUi() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val oil = prefs.getString(KEY_OIL_KM, "").orEmpty()
        val chain = prefs.getString(KEY_CHAIN_KM, "").orEmpty()
        val coolant = prefs.getString(KEY_COOLANT_DATE, "").orEmpty()

        if (oil.isEmpty() && chain.isEmpty() && coolant.isEmpty()) {
            tvServiceSummary.text = "Tap UPDATE to log Engine Oil, Chain Lube & Coolant dates."
            return
        }

        val oilAge = daysAgoLabel(prefs.getLong(KEY_OIL_TS, 0L))
        val chainAge = daysAgoLabel(prefs.getLong(KEY_CHAIN_TS, 0L))
        val coolAge = daysAgoLabel(prefs.getLong(KEY_COOLANT_TS, 0L))

        tvServiceSummary.text = buildString {
            append("• Engine Oil: ${oil.ifEmpty { "--" }}$oilAge\n")
            append("• Chain Lube: ${chain.ifEmpty { "--" }}$chainAge\n")
            append("• Coolant / Batt: ${coolant.ifEmpty { "--" }}$coolAge")
        }
    }

    private fun showServiceLogDialog() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val oldOil = prefs.getString(KEY_OIL_KM, "").orEmpty()
        val oldChain = prefs.getString(KEY_CHAIN_KM, "").orEmpty()
        val oldCool = prefs.getString(KEY_COOLANT_DATE, "").orEmpty()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }

        val etOil = EditText(this).apply {
            hint = "e.g. 42,500 km (Next +3500 km)"
            setText(oldOil)
        }
        val etChain = EditText(this).apply {
            hint = "e.g. 43,100 km (Every 500 km)"
            setText(oldChain)
        }
        val etCoolant = EditText(this).apply {
            hint = "e.g. Dec 2026 / Battery Date"
            setText(oldCool)
        }

        container.addView(TextView(this).apply { text = "Last Engine Oil Change:" })
        container.addView(etOil)
        container.addView(TextView(this).apply { text = "\nLast Chain Clean & Lube:" })
        container.addView(etChain)
        container.addView(TextView(this).apply { text = "\nCoolant / Battery / Air Filter:" })
        container.addView(etCoolant)

        AlertDialog.Builder(this)
            .setTitle("CBR250R Service Log")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val now = System.currentTimeMillis()
                val newOil = etOil.text.toString().trim()
                val newChain = etChain.text.toString().trim()
                val newCool = etCoolant.text.toString().trim()

                val ed = prefs.edit()
                    .putString(KEY_OIL_KM, newOil)
                    .putString(KEY_CHAIN_KM, newChain)
                    .putString(KEY_COOLANT_DATE, newCool)
                if (newOil != oldOil && newOil.isNotEmpty()) ed.putLong(KEY_OIL_TS, now)
                if (newChain != oldChain && newChain.isNotEmpty()) ed.putLong(KEY_CHAIN_TS, now)
                if (newCool != oldCool && newCool.isNotEmpty()) ed.putLong(KEY_COOLANT_TS, now)
                ed.apply()

                refreshServiceSummaryUi()
                Toast.makeText(this, "Service log updated", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ================= TAB 4: SETTING ACTIONS =================
    private fun setupSettingActions() {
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

        btnModeAuto.setOnClickListener { setOledModeRemote("AUTO") }
        btnModeDark.setOnClickListener { setOledModeRemote("DARK") }
        btnModeLight.setOnClickListener { setOledModeRemote("LIGHT") }

        seekBrightness.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                oledBrightnessStep = progress + 1
                tvBrightnessVal.text = "${oledBrightnessStep * 20}%"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putInt(KEY_OLED_BRI, oledBrightnessStep).apply()
                if (isBleConnected) {
                    BleNavManager.sendRemoteCommand("BRI:$oledBrightnessStep")
                }
            }
        })

        btnAutoCalib.setOnClickListener { showMultimeterAutoCalibDialog() }
        btnHudSettings.setOnClickListener { showWarningLimitsDialog() }

        switchAutoReconnect.setOnCheckedChangeListener { _, isChecked ->
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_AUTO_RECONNECT, isChecked).apply()
            if (isChecked && !isBleConnected) {
                BleNavManager.ensureAutoReconnect(this)
            }
        }

        btnScanConnect.setOnClickListener { ensureBlePermissionsAndConnect() }
        btnDisconnect.setOnClickListener { BleNavManager.disconnect() }
        btnNotifAccess.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    private fun setOledModeRemote(mode: String) {
        oledMode = mode
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_OLED_MODE, mode).apply()
        updateModeButtonsUi()
        if (isBleConnected) {
            BleNavManager.sendRemoteCommand("MODE:$mode")
            Toast.makeText(this, "OLED Mode: $mode", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Saved $mode (connect ESP32 to apply)", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateModeButtonsUi() {
        val active = 0xFFEF4444.toInt()
        val normal = 0xFFCBD5E1.toInt()
        btnModeAuto.setTextColor(if (oledMode == "AUTO") active else normal)
        btnModeDark.setTextColor(if (oledMode == "DARK") active else normal)
        btnModeLight.setTextColor(if (oledMode == "LIGHT") active else normal)
    }

    private fun refreshParamsSummaryUi() {
        tvCurrentParams.text = String.format(
            Locale.US,
            "BVM Ratio: %.2f · Low: %.1fV · High: %.1fV · Hot: %d°C",
            battCalibFactor, lowVoltLimit, highVoltLimit, hotTempLimit
        )
    }

    private fun showMultimeterAutoCalibDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }

        val liveInfo = if (lastLiveVolt >= 1.0f) {
            String.format(Locale.US, "ESP32 currently reads: %.2f V (Ratio %.2f)", lastLiveVolt, battCalibFactor)
        } else {
            "ESP32 live voltage unavailable — enter manual ratio below."
        }

        val etMultimeter = EditText(this).apply {
            hint = "Actual Multimeter Voltage (e.g. 12.60)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            isEnabled = (lastLiveVolt >= 1.0f)
        }

        val etManualRatio = EditText(this).apply {
            hint = "OR Manual Ratio (e.g. 5.70)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(String.format(Locale.US, "%.2f", battCalibFactor))
        }

        container.addView(TextView(this).apply { text = "$liveInfo\n" })
        container.addView(TextView(this).apply { text = "1) Smart Auto-Calibrate (Multimeter V):" })
        container.addView(etMultimeter)
        container.addView(TextView(this).apply { text = "\n2) OR Direct Ratio Override:" })
        container.addView(etManualRatio)

        AlertDialog.Builder(this)
            .setTitle("BVM Smart Calibration")
            .setView(container)
            .setPositiveButton("Apply & Sync") { _, _ ->
                val mmV = etMultimeter.text.toString().toFloatOrNull()
                val newRatio = if (mmV != null && mmV >= 2.0f && lastLiveVolt >= 1.0f) {
                    (battCalibFactor * (mmV / lastLiveVolt)).coerceIn(3.0f, 9.0f)
                } else {
                    (etManualRatio.text.toString().toFloatOrNull() ?: battCalibFactor).coerceIn(3.0f, 9.0f)
                }

                battCalibFactor = newRatio
                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putFloat(KEY_BATT_CAL, newRatio).apply()
                refreshParamsSummaryUi()

                if (isBleConnected) {
                    BleNavManager.sendRemoteCommand(String.format(Locale.US, "CAL:%.2f", newRatio))
                    Toast.makeText(this, String.format(Locale.US, "Calibrated! Ratio = %.2f", newRatio), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, String.format(Locale.US, "Saved Ratio = %.2f (connect to sync)", newRatio), Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showWarningLimitsDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }

        val etLowV = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(String.format(Locale.US, "%.1f", lowVoltLimit))
        }
        val etHighV = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(String.format(Locale.US, "%.1f", highVoltLimit))
        }
        val etHotC = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(hotTempLimit.toString())
        }

        container.addView(TextView(this).apply { text = "Low Battery Warning (V):" })
        container.addView(etLowV)
        container.addView(TextView(this).apply { text = "\nOvercharge Alert (V):" })
        container.addView(etHighV)
        container.addView(TextView(this).apply { text = "\nEngine High Temp Alert (°C):" })
        container.addView(etHotC)

        AlertDialog.Builder(this)
            .setTitle("Warning Parameters")
            .setView(container)
            .setPositiveButton("Save & Sync") { _, _ ->
                lowVoltLimit = (etLowV.text.toString().toFloatOrNull() ?: lowVoltLimit).coerceIn(9.0f, 13.5f)
                highVoltLimit = (etHighV.text.toString().toFloatOrNull() ?: highVoltLimit).coerceIn(13.8f, 16.5f)
                hotTempLimit = (etHotC.text.toString().toIntOrNull() ?: hotTempLimit).coerceIn(70, 130)

                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                    .putFloat(KEY_LOW_VOLT, lowVoltLimit)
                    .putFloat(KEY_HIGH_VOLT, highVoltLimit)
                    .putInt(KEY_HOT_TEMP, hotTempLimit)
                    .apply()
                refreshParamsSummaryUi()

                if (isBleConnected) {
                    BleNavManager.sendRemoteCommand(String.format(Locale.US, "LIM:%.1f|%d", lowVoltLimit, hotTempLimit))
                    Toast.makeText(this, "Limits synced to ESP32!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Limits saved locally", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ================= MAPS & LIFECYCLE =================
    private fun launchDirectBikeNavigation(dest: String, saveRecent: Boolean) {
        if (dest.isEmpty()) {
            openGoogleMapsApp()
            return
        }
        if (saveRecent) saveRecentDestination(dest)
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

    // ================= BLE CALLBACKS =================
    override fun onStatusChanged(connected: Boolean, statusText: String, deviceName: String) {
        val wasConnected = isBleConnected
        isBleConnected = connected
        tvBleStatus.text = "BLE ($deviceName): $statusText"
        tvHomeQuickStatus.text = "$deviceName: $statusText"

        if (connected) {
            tvBlePill.text = if (HomeSyncManager.isBatterySaverActive()) "● ECO ON" else "● CONNECTED"
            tvBlePill.setTextColor(0xFF34D399.toInt())
            btnHomeQuickConnect.text = "DISCONNECT"
        } else {
            // Ride end -> Auto-log session summary into Data Sheets
            if (wasConnected) {
                if (sessionMaxV >= 5.0f) appendBattSheetRow()
                if (sessionMaxTempC >= 0) appendTempSheetRow()
                sessionMinV = 0f
                sessionMaxV = 0f
                sessionMaxTempC = -1
                sessionOverheatCount = 0
                lastTempWasHot = false
            }

            lastLiveVolt = 0f
            tvBlePill.text = "● STANDBY"
            tvBlePill.setTextColor(0xFF94A3B8.toInt())
            btnHomeQuickConnect.text = "CONNECT"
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
        lastLiveVolt = v

        if (v >= 1.0f) {
            if (v >= 5.0f) {
                if (sessionMinV <= 0.1f || v < sessionMinV) sessionMinV = v
                if (v > sessionMaxV) sessionMaxV = v
            }
            tvBikeVolt.text = String.format(Locale.US, "%.1f V", v)
            when {
                v > highVoltLimit -> {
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

        val showMin = if (telemetry.voltMin >= 1.0f) telemetry.voltMin else sessionMinV
        val showMax = if (telemetry.voltMax >= 1.0f) telemetry.voltMax else sessionMaxV

        tvBikeVoltMin.text = if (showMin >= 1.0f) {
            String.format(Locale.US, "RIDE MIN: %.1fV", showMin)
        } else "RIDE MIN: --.-V"

        tvBikeVoltMax.text = if (showMax >= 1.0f) {
            String.format(Locale.US, "RIDE MAX: %.1fV", showMax)
        } else "RIDE MAX: --.-V"

        if (telemetry.engineTempC >= 0) {
            val t = telemetry.engineTempC
            if (t > sessionMaxTempC) sessionMaxTempC = t
            val isHot = t >= hotTempLimit
            if (isHot && !lastTempWasHot) sessionOverheatCount++
            lastTempWasHot = isHot

            tvEngineTemp.text = "$t °C"
            if (isHot) {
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
        } else if (!dir.startsWith("#")) {
            tvLiveNavPreview.text = preview
        }
    }

    // ================= PERMISSIONS =================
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
