package com.esp32.navlite

import android.Manifest
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity(), BleNavManager.Listener {

    companion object {
        private const val PREFS_NAME = "esp32_nav_hud_prefs"
        private const val KEY_AUTO_RECONNECT = "auto_reconnect"
        private const val KEY_POCKET_ALERT = "pocket_alert"
        private const val KEY_BATT_CAL = "batt_calib_factor"
        private const val KEY_LOW_VOLT = "batt_low_limit"
        private const val KEY_HOT_TEMP = "engine_hot_limit"
        private const val KEY_OTA_IP = "esp32_ota_ip"
        private const val KEY_RECENT_DEST = "recent_destinations_json"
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
    private lateinit var bikeXrayView: BikeXrayView
    private lateinit var tvBikeVolt: TextView
    private lateinit var tvBikeVoltStatus: TextView
    private lateinit var tvCrankGrade: TextView
    private lateinit var tvBikeVoltMin: TextView
    private lateinit var tvBikeVoltMax: TextView
    private lateinit var btnResetVolt: Button
    private lateinit var tvRideSummary: TextView
    private lateinit var cardHomeServiceAlert: View
    private lateinit var tvHomeServiceAlert: TextView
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
    private lateinit var btnNearestMechanic: Button
    private lateinit var btnPlaceHome: Button
    private lateinit var btnPlaceWork: Button
    private lateinit var btnPlaceGarage: Button
    private lateinit var btnPlaceFav: Button
    private lateinit var tvNavMirrorTitle: TextView
    private lateinit var tvNavMirrorBody: TextView
    private lateinit var recentDestContainer: LinearLayout

    // Data Header & Sub-Tabs
    private lateinit var btnImportCsv: Button
    private lateinit var btnExportCsv: Button
    private lateinit var btnSubStats: Button
    private lateinit var btnSubFuel: Button
    private lateinit var btnSubService: Button
    private lateinit var btnSubHealth: Button
    private lateinit var panelStats: View
    private lateinit var panelFuel: View
    private lateinit var panelService: View
    private lateinit var panelHealth: View

    // Stats Views
    private lateinit var btnStats1M: Button
    private lateinit var btnStats3M: Button
    private lateinit var btnStats1Y: Button
    private lateinit var btnStatsAll: Button
    private lateinit var tvStatAvgMileage: TextView
    private lateinit var tvStatLastMileage: TextView
    private lateinit var tvStatFuelCostKm: TextView
    private lateinit var tvStatTotalCostKm: TextView
    private lateinit var tvStatTotalsRow: TextView
    private lateinit var tvStatBestWorstRow: TextView
    private lateinit var chartMileageTrend: HealthChartView
    private lateinit var chartMonthlySpend: MonthlySpendBarView
    private lateinit var chartExpenseBreakdown: ExpenseBreakdownBarView
    private lateinit var tvBreakdownLegend: TextView

    // Fuel Views
    private lateinit var tvFuelCurrentOdo: TextView
    private lateinit var tvFuelLastAgo: TextView
    private lateinit var btnAddPetrol: Button
    private lateinit var fuelListContainer: LinearLayout

    // Service Views
    private lateinit var btnAddReminder: Button
    private lateinit var reminderListContainer: LinearLayout
    private lateinit var btnAddExpense: Button
    private lateinit var expenseListContainer: LinearLayout

    // Health Views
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
    private var hotTempLimit = 65
    private var liveAmbientTempC = 26
    private var lastTelemetry = BikeTelemetry()
    private var healthFilterMode = HealthLogManager.FILTER_LAST_RIDE
    private var statsRangeMode = FuelServiceManager.RANGE_ALL
    private var activeTabIdx = 0

    private val dateDisplayFmt = SimpleDateFormat("dd MMM yyyy", Locale.US)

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
        FuelServiceManager.ensureDefaultReminders(this)
        setupBottomTabs()
        setupDataSubTabs()
        setupSettingControls()
        setupNavControls()
        refreshAllDataPanels()
        refreshSavedPlacesUi()
        refreshRecentDestinationsUi()
        updateBikeXrayUi()

        HomeSyncManager.start(applicationContext)

        bikeXrayView.setOnClickListener {
            switchMainTab(2)
            selectDataSubTab(3)
        }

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

        cardHomeServiceAlert.setOnClickListener {
            switchMainTab(2)
            selectDataSubTab(2)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

    private fun pickDate(initialMs: Long, onPicked: (Long) -> Unit) {
        val cal = Calendar.getInstance().apply { timeInMillis = initialMs }
        DatePickerDialog(
            this,
            { _, year, month, day ->
                val picked = Calendar.getInstance().apply {
                    set(Calendar.YEAR, year)
                    set(Calendar.MONTH, month)
                    set(Calendar.DAY_OF_MONTH, day)
                }
                onPicked(picked.timeInMillis)
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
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
        bikeXrayView = findViewById(R.id.bikeXrayView)
        tvBikeVolt = findViewById(R.id.tvBikeVolt)
        tvBikeVoltStatus = findViewById(R.id.tvBikeVoltStatus)
        tvCrankGrade = findViewById(R.id.tvCrankGrade)
        tvBikeVoltMin = findViewById(R.id.tvBikeVoltMin)
        tvBikeVoltMax = findViewById(R.id.tvBikeVoltMax)
        btnResetVolt = findViewById(R.id.btnResetVolt)
        tvRideSummary = findViewById(R.id.tvRideSummary)
        cardHomeServiceAlert = findViewById(R.id.cardHomeServiceAlert)
        tvHomeServiceAlert = findViewById(R.id.tvHomeServiceAlert)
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
        btnNearestMechanic = findViewById(R.id.btnNearestMechanic)
        btnPlaceHome = findViewById(R.id.btnPlaceHome)
        btnPlaceWork = findViewById(R.id.btnPlaceWork)
        btnPlaceGarage = findViewById(R.id.btnPlaceGarage)
        btnPlaceFav = findViewById(R.id.btnPlaceFav)
        tvNavMirrorTitle = findViewById(R.id.tvNavMirrorTitle)
        tvNavMirrorBody = findViewById(R.id.tvNavMirrorBody)
        recentDestContainer = findViewById(R.id.recentDestContainer)

        btnImportCsv = findViewById(R.id.btnImportCsv)
        btnExportCsv = findViewById(R.id.btnExportCsv)
        btnSubStats = findViewById(R.id.btnSubStats)
        btnSubFuel = findViewById(R.id.btnSubFuel)
        btnSubService = findViewById(R.id.btnSubService)
        btnSubHealth = findViewById(R.id.btnSubHealth)
        panelStats = findViewById(R.id.panelStats)
        panelFuel = findViewById(R.id.panelFuel)
        panelService = findViewById(R.id.panelService)
        panelHealth = findViewById(R.id.panelHealth)

        btnStats1M = findViewById(R.id.btnStats1M)
        btnStats3M = findViewById(R.id.btnStats3M)
        btnStats1Y = findViewById(R.id.btnStats1Y)
        btnStatsAll = findViewById(R.id.btnStatsAll)
        tvStatAvgMileage = findViewById(R.id.tvStatAvgMileage)
        tvStatLastMileage = findViewById(R.id.tvStatLastMileage)
        tvStatFuelCostKm = findViewById(R.id.tvStatFuelCostKm)
        tvStatTotalCostKm = findViewById(R.id.tvStatTotalCostKm)
        tvStatTotalsRow = findViewById(R.id.tvStatTotalsRow)
        tvStatBestWorstRow = findViewById(R.id.tvStatBestWorstRow)
        chartMileageTrend = findViewById(R.id.chartMileageTrend)
        chartMonthlySpend = findViewById(R.id.chartMonthlySpend)
        chartExpenseBreakdown = findViewById(R.id.chartExpenseBreakdown)
        tvBreakdownLegend = findViewById(R.id.tvBreakdownLegend)

        tvFuelCurrentOdo = findViewById(R.id.tvFuelCurrentOdo)
        tvFuelLastAgo = findViewById(R.id.tvFuelLastAgo)
        btnAddPetrol = findViewById(R.id.btnAddPetrol)
        fuelListContainer = findViewById(R.id.fuelListContainer)

        btnAddReminder = findViewById(R.id.btnAddReminder)
        reminderListContainer = findViewById(R.id.reminderListContainer)
        btnAddExpense = findViewById(R.id.btnAddExpense)
        expenseListContainer = findViewById(R.id.expenseListContainer)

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
        hotTempLimit = prefs.getInt(KEY_HOT_TEMP, 65).coerceIn(50, 130)
        etOtaIp.setText(prefs.getString(KEY_OTA_IP, "192.168.43.100"))
        updateIntervalButtonsUi(HealthLogManager.getIntervalMinutes(this))
    }

        private fun updateBikeXrayUi() {
        bikeXrayView.updateState(
            connected = isBleConnected,
            volt = lastTelemetry.voltNow,
            tempC = lastTelemetry.engineTempC,
            lowVoltLimit = lowVoltLimit,
            hotTempLimit = hotTempLimit,
            ambientTempC = liveAmbientTempC
        )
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

        if (idx == 0) refreshHomeDueBadge()
        if (idx == 2) refreshAllDataPanels()
    }

    private fun setupDataSubTabs() {
        btnSubStats.setOnClickListener { selectDataSubTab(0) }
        btnSubFuel.setOnClickListener { selectDataSubTab(1) }
        btnSubService.setOnClickListener { selectDataSubTab(2) }
        btnSubHealth.setOnClickListener { selectDataSubTab(3) }
        selectDataSubTab(0)

        btnStats1M.setOnClickListener { setStatsRange(FuelServiceManager.RANGE_1M) }
        btnStats3M.setOnClickListener { setStatsRange(FuelServiceManager.RANGE_3M) }
        btnStats1Y.setOnClickListener { setStatsRange(FuelServiceManager.RANGE_1Y) }
        btnStatsAll.setOnClickListener { setStatsRange(FuelServiceManager.RANGE_ALL) }

        btnAddPetrol.setOnClickListener { showAddPetrolDialog() }
        btnAddReminder.setOnClickListener { showReminderEditorDialog(null) }
        btnAddExpense.setOnClickListener { showAddExpenseDialog() }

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
            Toast.makeText(this, "Demo ride preview added", Toast.LENGTH_SHORT).show()
            refreshHealthCharts()
            true
        }

        btnClearHealthLogs.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Clear Health Logs?")
                .setMessage("Delete all saved Battery & Engine Temp records?")
                .setPositiveButton("Clear") { _, _ ->
                    HealthLogManager.clearAll(this)
                    refreshHealthCharts()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        btnExportCsv.setOnClickListener {
            val csv = FuelServiceManager.buildFullBackupCsv(this)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "CBR250R_Full_Backup.csv")
                putExtra(Intent.EXTRA_TEXT, csv)
            }
            startActivity(Intent.createChooser(sendIntent, "Backup CBR250R CSV"))
        }

        btnImportCsv.setOnClickListener { showImportCsvDialog() }
    }

    private fun selectDataSubTab(subIdx: Int) {
        panelStats.visibility = if (subIdx == 0) View.VISIBLE else View.GONE
        panelFuel.visibility = if (subIdx == 1) View.VISIBLE else View.GONE
        panelService.visibility = if (subIdx == 2) View.VISIBLE else View.GONE
        panelHealth.visibility = if (subIdx == 3) View.VISIBLE else View.GONE

        val btns = listOf(btnSubStats, btnSubFuel, btnSubService, btnSubHealth)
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

    private fun setStatsRange(mode: Int) {
        statsRangeMode = mode
        val btns = listOf(btnStats1M, btnStats3M, btnStats1Y, btnStatsAll)
        btns.forEachIndexed { i, b ->
            if (i == mode) {
                b.setBackgroundColor(0xFF334155.toInt())
                b.setTextColor(0xFFFFFFFF.toInt())
            } else {
                b.setBackgroundColor(0xFF16181E.toInt())
                b.setTextColor(0xFF94A3B8.toInt())
            }
        }
        refreshStatsPanel()
    }

    private fun refreshAllDataPanels() {
        refreshHomeDueBadge()
        refreshStatsPanel()
        refreshFuelPanel()
        refreshServicePanel()
        refreshHealthCharts()
    }

    private fun refreshHomeDueBadge() {
        val dueMsg = FuelServiceManager.getTopDueAlertForHome(this)
        if (dueMsg != null) {
            cardHomeServiceAlert.visibility = View.VISIBLE
            tvHomeServiceAlert.text = dueMsg
        } else {
            cardHomeServiceAlert.visibility = View.GONE
        }
    }

    // ---------------- STATS PANEL ----------------

    private fun refreshStatsPanel() {
        val s = FuelServiceManager.computeStats(this, statsRangeMode)

        tvStatAvgMileage.text = s.avgMileage?.let { String.format(Locale.US, "%.1f km/L", it) } ?: "-- km/L"
        tvStatLastMileage.text = s.lastMileage?.let { String.format(Locale.US, "Last: %.1f km/L", it) } ?: "Add 2 full tanks"
        tvStatFuelCostKm.text = s.fuelCostPerKm?.let { String.format(Locale.US, "₹%.2f /km", it) } ?: "₹-- /km"
        tvStatTotalCostKm.text = s.totalCostPerKm?.let { String.format(Locale.US, "Total: ₹%.2f/km", it) } ?: "Total: ₹--"

        val totalSpend = s.totalFuelSpend + s.totalServiceSpend
        tvStatTotalsRow.text = String.format(
            Locale.US,
            "SPEND: ₹%d  |  %.1f L  |  %d km",
            totalSpend.roundToInt(),
            s.totalLitres,
            s.totalKm
        )

        val bestStr = s.bestMileage?.let { String.format(Locale.US, "%.1f", it) } ?: "--"
        val worstStr = s.worstMileage?.let { String.format(Locale.US, "%.1f", it) } ?: "--"
        tvStatBestWorstRow.text = "Best: $bestStr km/L  |  Worst: $worstStr km/L"

        chartMileageTrend.setChartData(
            data = s.mileagePoints,
            unitLabel = "",
            lineColor = 0xFF34D399.toInt(),
            yMinDefault = 20f,
            yMaxDefault = 42f,
            lowLimitVal = null,
            highLimitVal = null,
            decimalPlaces = 1
        )

        chartMonthlySpend.setBars(s.monthlyBars)
        chartExpenseBreakdown.setPercentages(s.fuelPct, s.servicePct, s.otherPct)
        tvBreakdownLegend.text = String.format(
            Locale.US,
            "■ Fuel %d%%  •  ■ Service %d%%  •  ■ Other %d%%",
            s.fuelPct.roundToInt(),
            s.servicePct.roundToInt(),
            s.otherPct.roundToInt()
        )
    }

    // ---------------- FUEL PANEL (WITH PAST DATE PICKER) ----------------

    private fun refreshFuelPanel() {
        val entriesAsc = FuelServiceManager.loadFuelEntries(this)
        val metaMap = FuelServiceManager.computeFuelMeta(entriesAsc)
        val latestOdo = FuelServiceManager.getLatestOdo(this)

        tvFuelCurrentOdo.text = if (latestOdo > 0) "ODO: %,d km".format(Locale.US, latestOdo) else "ODO: -- km"
        val lastFuel = entriesAsc.lastOrNull()
        tvFuelLastAgo.text = if (lastFuel != null) {
            val days = ((System.currentTimeMillis() - lastFuel.timestampMs) / (24L * 60L * 60L * 1000L)).toInt().coerceAtLeast(0)
            if (days == 0) "Last fill: Today" else "Last fill: $days days ago"
        } else {
            "Tap + ADD PETROL to log your first fill-up"
        }

        fuelListContainer.removeAllViews()
        if (entriesAsc.isEmpty()) {
            fuelListContainer.addView(TextView(this).apply {
                text = "No petrol entries yet.\nTip: Add 2 Full Tank entries to unlock live km/L mileage & graphs."
                setTextColor(0xFF94A3B8.toInt())
                textSize = 12f
                setPadding(dp(4), dp(12), dp(4), dp(12))
            })
            return
        }

        val fmt = SimpleDateFormat("dd MMM yy", Locale.US)
        for (e in entriesAsc.reversed()) {
            val meta = metaMap[e.id]
            val rate = if (e.litres > 0.05f) e.amountRs / e.litres else 0f
            val badge = if (e.fullTank) "[FULL • ${e.fuelType}]" else "[PARTIAL • ${e.fuelType}]"
            val mileageStr = when {
                meta?.mileageKmL != null -> String.format(Locale.US, "%.1f km/L", meta.mileageKmL)
                !e.fullTank -> "Pending full tank"
                else -> "Baseline full tank"
            }

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(0xFF151820.toInt())
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }

            card.addView(TextView(this).apply {
                text = "${fmt.format(Date(e.timestampMs))}  •  %,d km   %s".format(Locale.US, e.odoKm, badge)
                setTextColor(0xFFF8FAFC.toInt())
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            card.addView(TextView(this).apply {
                text = String.format(Locale.US, "₹%.0f  •  %.2f L  (₹%.1f/L)", e.amountRs, e.litres, rate)
                setTextColor(0xFFCBD5E1.toInt())
                textSize = 12f
                setPadding(0, dp(3), 0, 0)
            })
            val tripText = if ((meta?.tripKm ?: 0) > 0) "+${meta?.tripKm} km   •   $mileageStr" else mileageStr
            card.addView(TextView(this).apply {
                text = tripText + if (e.note.isNotEmpty()) "\nNote: ${e.note}" else ""
                setTextColor(if (meta?.mileageKmL != null) 0xFF6EE7B7.toInt() else 0xFF94A3B8.toInt())
                textSize = 11f
                setPadding(0, dp(3), 0, 0)
            })

            card.setOnLongClickListener {
                AlertDialog.Builder(this)
                    .setTitle("Delete Petrol Entry?")
                    .setMessage("Remove ₹${e.amountRs.roundToInt()} entry at ${e.odoKm} km?")
                    .setPositiveButton("Delete") { _, _ ->
                        FuelServiceManager.deleteFuelEntry(this, e.id)
                        refreshAllDataPanels()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
                true
            }
            fuelListContainer.addView(card)
        }
    }

    private fun showAddPetrolDialog() {
        val lastOdo = FuelServiceManager.getLatestOdo(this)
        val lastRate = FuelServiceManager.getLastRatePerLitre(this)
        var selectedDateMs = System.currentTimeMillis()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 20, 48, 8)
        }

        val btnDate = Button(this).apply {
            text = "📅 Date: ${dateDisplayFmt.format(Date(selectedDateMs))} (Tap to change)"
            isAllCaps = false
            setOnClickListener {
                pickDate(selectedDateMs) { newMs ->
                    selectedDateMs = newMs
                    text = "📅 Date: ${dateDisplayFmt.format(Date(selectedDateMs))}"
                }
            }
        }
        val etOdo = EditText(this).apply {
            hint = if (lastOdo > 0) "Odometer km (Last: $lastOdo)" else "Current Odometer (km)"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val etAmt = EditText(this).apply {
            hint = "Amount paid (₹), e.g. 500"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        val etLitres = EditText(this).apply {
            hint = "Litres (L), e.g. 4.80"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        val tvRatePreview = TextView(this).apply {
            text = String.format(Locale.US, "Rate: -- ₹/L (Last: ₹%.1f/L)", lastRate)
            textSize = 11.5f
        }
        val cbFullTank = CheckBox(this).apply {
            text = "Full Tank (exact km/L)"
            isChecked = true
        }
        val spType = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                arrayOf("Normal", "XP95 / Power")
            )
        }
        val etNote = EditText(this).apply {
            hint = "Pump / Note (optional)"
        }

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val a = etAmt.text.toString().toFloatOrNull() ?: 0f
                val l = etLitres.text.toString().toFloatOrNull() ?: 0f
                tvRatePreview.text = if (a > 0f && l > 0.05f) {
                    String.format(Locale.US, "Calculated Rate: ₹%.2f / L", a / l)
                } else {
                    String.format(Locale.US, "Rate: -- ₹/L (Last: ₹%.1f/L)", lastRate)
                }
            }
        }
        etAmt.addTextChangedListener(watcher)
        etLitres.addTextChangedListener(watcher)

        container.addView(btnDate)
        container.addView(TextView(this).apply { text = "Odometer (km):" })
        container.addView(etOdo)
        container.addView(TextView(this).apply { text = "Amount (₹):" })
        container.addView(etAmt)
        container.addView(TextView(this).apply { text = "Litres (L):" })
        container.addView(etLitres)
        container.addView(tvRatePreview)
        container.addView(cbFullTank)
        container.addView(spType)
        container.addView(etNote)

        AlertDialog.Builder(this)
            .setTitle("Add Petrol Fill-Up")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val odo = etOdo.text.toString().trim().toIntOrNull()
                val amt = etAmt.text.toString().trim().toFloatOrNull()
                val lit = etLitres.text.toString().trim().toFloatOrNull()
                if (odo == null || odo <= 0 || amt == null || amt <= 0f || lit == null || lit <= 0f) {
                    Toast.makeText(this, "Enter valid Odo, Amount, and Litres", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val entry = FuelEntry(
                    id = System.currentTimeMillis(),
                    timestampMs = selectedDateMs,
                    odoKm = odo,
                    amountRs = amt,
                    litres = lit,
                    fullTank = cbFullTank.isChecked,
                    fuelType = spType.selectedItem.toString(),
                    note = etNote.text.toString().trim()
                )
                FuelServiceManager.addFuelEntry(this, entry)
                refreshAllDataPanels()
                Toast.makeText(this, "Petrol entry saved!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------------- SERVICE & EXPENSES (DUAL INTERVAL + PAST DATE) ----------------

    private fun refreshServicePanel() {
        val currentOdo = FuelServiceManager.getLatestOdo(this)
        val reminders = FuelServiceManager.loadReminders(this)
        val shortDate = SimpleDateFormat("dd MMM yy", Locale.US)

        reminderListContainer.removeAllViews()
        for (r in reminders) {
            val (prog, statusStr, urgent) = FuelServiceManager.evaluateReminder(r, currentOdo)
            val pct = (prog * 100f).coerceIn(0f, 100f)

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(0xFF1A1E28.toInt())
                setPadding(dp(10), dp(8), dp(10), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }

            val topRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            topRow.addView(TextView(this).apply {
                text = "${r.title} (${FuelServiceManager.formatIntervalLabel(r)})"
                setTextColor(0xFFF8FAFC.toInt())
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            topRow.addView(TextView(this).apply {
                text = statusStr
                setTextColor(if (urgent) 0xFFF87171.toInt() else 0xFF6EE7B7.toInt())
                textSize = 10.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            row.addView(topRow)

            val lastInfo = "Last done: ${shortDate.format(Date(r.lastDoneMs))}" +
                if (r.lastDoneOdo > 0) " • %,d km".format(Locale.US, r.lastDoneOdo) else ""
            row.addView(TextView(this).apply {
                text = lastInfo
                setTextColor(0xFF94A3B8.toInt())
                textSize = 10f
                setPadding(0, dp(2), 0, 0)
            })

            val barTrack = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setBackgroundColor(0xFF282E3D.toInt())
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(6)).apply {
                    topMargin = dp(5)
                }
            }
            val filledWeight = pct.coerceAtLeast(2f)
            val emptyWeight = (100f - filledWeight).coerceAtLeast(0.01f)
            barTrack.addView(View(this).apply {
                setBackgroundColor(
                    when {
                        prog >= 1.0f -> 0xFFEF4444.toInt()
                        urgent -> 0xFFFBBF24.toInt()
                        else -> 0xFF34D399.toInt()
                    }
                )
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, filledWeight)
            })
            barTrack.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, emptyWeight)
            })
            row.addView(barTrack)

            row.setOnClickListener { showReminderEditorDialog(r) }
            reminderListContainer.addView(row)
        }

        val expenses = FuelServiceManager.loadExpenses(this)
        expenseListContainer.removeAllViews()
        if (expenses.isEmpty()) {
            expenseListContainer.addView(TextView(this).apply {
                text = "No maintenance/expense records yet."
                setTextColor(0xFF94A3B8.toInt())
                textSize = 11.5f
                setPadding(0, dp(4), 0, dp(4))
            })
            return
        }

        for (ex in expenses) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(0xFF1A1E28.toInt())
                setPadding(dp(10), dp(8), dp(10), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
            }
            val odoTag = if (ex.odoKm > 0) " • %,d km".format(Locale.US, ex.odoKm) else ""
            row.addView(TextView(this).apply {
                text = "${shortDate.format(Date(ex.timestampMs))}  |  ${ex.category}  |  ₹${ex.amountRs.roundToInt()}"
                setTextColor(0xFFF8FAFC.toInt())
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            if (ex.note.isNotEmpty() || odoTag.isNotEmpty()) {
                row.addView(TextView(this).apply {
                    text = "${ex.note}$odoTag".trim()
                    setTextColor(0xFF94A3B8.toInt())
                    textSize = 11f
                    setPadding(0, dp(2), 0, 0)
                })
            }
            row.setOnLongClickListener {
                AlertDialog.Builder(this)
                    .setTitle("Delete Expense?")
                    .setMessage("Remove ${ex.category} (₹${ex.amountRs.roundToInt()})?")
                    .setPositiveButton("Delete") { _, _ ->
                        FuelServiceManager.deleteExpense(this, ex.id)
                        refreshAllDataPanels()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
                true
            }
            expenseListContainer.addView(row)
        }
    }

    private fun showReminderEditorDialog(existing: ServiceReminder?) {
        val latestOdo = FuelServiceManager.getLatestOdo(this)
        var selectedDoneMs = existing?.lastDoneMs ?: System.currentTimeMillis()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 20, 48, 8)
        }

        val etTitle = EditText(this).apply {
            hint = "Service Name (e.g. Engine Oil / Chain Lube)"
            setText(existing?.title.orEmpty())
        }
        val btnDoneDate = Button(this).apply {
            text = "📅 Last Done Date: ${dateDisplayFmt.format(Date(selectedDoneMs))}"
            isAllCaps = false
            setOnClickListener {
                pickDate(selectedDoneMs) { newMs ->
                    selectedDoneMs = newMs
                    text = "📅 Last Done Date: ${dateDisplayFmt.format(Date(selectedDoneMs))}"
                }
            }
        }
        val etDoneOdo = EditText(this).apply {
            hint = "Last Done Odometer km (e.g. $latestOdo)"
            inputType = InputType.TYPE_CLASS_NUMBER
            val initOdo = existing?.lastDoneOdo ?: latestOdo
            if (initOdo > 0) setText(initOdo.toString())
        }
        val etIntKm = EditText(this).apply {
            hint = "Km Interval (0 = off, e.g. 5000 or 500)"
            inputType = InputType.TYPE_CLASS_NUMBER
            if (existing != null && existing.intervalKm > 0) setText(existing.intervalKm.toString())
        }
        val etIntDays = EditText(this).apply {
            hint = "Days Interval (0 = off | 180=6m, 365=1yr)"
            inputType = InputType.TYPE_CLASS_NUMBER
            if (existing != null && existing.intervalDays > 0) setText(existing.intervalDays.toString())
        }

        container.addView(TextView(this).apply { text = "Reminder Title:" })
        container.addView(etTitle)
        container.addView(btnDoneDate)
        container.addView(TextView(this).apply { text = "Last Done Odometer (km):" })
        container.addView(etDoneOdo)
        container.addView(TextView(this).apply { text = "Change Interval — KM (optional):" })
        container.addView(etIntKm)
        container.addView(TextView(this).apply { text = "Change Interval — DAYS (365 = 1 yr, 180 = 6 mo):" })
        container.addView(etIntDays)

        val builder = AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Add Service Reminder" else "Edit / Update Reminder")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val title = etTitle.text.toString().trim()
                val kmInt = etIntKm.text.toString().trim().toIntOrNull() ?: 0
                val dayInt = etIntDays.text.toString().trim().toIntOrNull() ?: 0
                val doneOdo = etDoneOdo.text.toString().trim().toIntOrNull() ?: 0
                if (title.isEmpty() || (kmInt <= 0 && dayInt <= 0)) {
                    Toast.makeText(this, "Enter title and at least KM or Days interval", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                if (existing == null) {
                    FuelServiceManager.addReminder(
                        this,
                        ServiceReminder(System.currentTimeMillis(), title, kmInt, dayInt, doneOdo, selectedDoneMs)
                    )
                } else {
                    FuelServiceManager.updateReminder(
                        this,
                        existing.copy(
                            title = title,
                            intervalKm = kmInt,
                            intervalDays = dayInt,
                            lastDoneOdo = doneOdo,
                            lastDoneMs = selectedDoneMs
                        )
                    )
                }
                refreshAllDataPanels()
                Toast.makeText(this, "Reminder saved!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)

        if (existing != null) {
            builder.setNeutralButton("Delete") { _, _ ->
                FuelServiceManager.deleteReminder(this, existing.id)
                refreshAllDataPanels()
            }
        }
        builder.show()
    }

    private fun showAddExpenseDialog() {
        val lastOdo = FuelServiceManager.getLatestOdo(this)
        var selectedDateMs = System.currentTimeMillis()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 20, 48, 8)
        }
        val btnDate = Button(this).apply {
            text = "📅 Date: ${dateDisplayFmt.format(Date(selectedDateMs))} (Tap to change)"
            isAllCaps = false
            setOnClickListener {
                pickDate(selectedDateMs) { newMs ->
                    selectedDateMs = newMs
                    text = "📅 Date: ${dateDisplayFmt.format(Date(selectedDateMs))}"
                }
            }
        }
        val spCat = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                FuelServiceManager.EXPENSE_CATEGORIES
            )
        }
        val etAmt = EditText(this).apply {
            hint = "Amount (₹), e.g. 1150"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        val etOdo = EditText(this).apply {
            hint = "Odometer km (optional)"
            inputType = InputType.TYPE_CLASS_NUMBER
            if (lastOdo > 0) setText(lastOdo.toString())
        }
        val etNote = EditText(this).apply {
            hint = "Note (e.g. Motul 7100 10W30)"
        }
        container.addView(btnDate)
        container.addView(TextView(this).apply { text = "Category:" })
        container.addView(spCat)
        container.addView(etAmt)
        container.addView(etOdo)
        container.addView(etNote)

        AlertDialog.Builder(this)
            .setTitle("Add Bike Expense")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val amt = etAmt.text.toString().trim().toFloatOrNull()
                if (amt == null || amt <= 0f) {
                    Toast.makeText(this, "Enter valid amount", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val ex = ExpenseEntry(
                    id = System.currentTimeMillis(),
                    timestampMs = selectedDateMs,
                    category = spCat.selectedItem.toString(),
                    amountRs = amt,
                    odoKm = etOdo.text.toString().trim().toIntOrNull() ?: 0,
                    note = etNote.text.toString().trim()
                )
                FuelServiceManager.addExpense(this, ex)
                refreshAllDataPanels()
                Toast.makeText(this, "Expense saved!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showImportCsvDialog() {
        val etCsv = EditText(this).apply {
            hint = "Paste exported CSV backup here..."
            minLines = 5
            maxLines = 10
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 16, 40, 8)
            addView(etCsv)
        }
        AlertDialog.Builder(this)
            .setTitle("Import Fuel / Expenses CSV")
            .setView(container)
            .setPositiveButton("Import") { _, _ ->
                val count = FuelServiceManager.importCsvBackup(this, etCsv.text.toString())
                refreshAllDataPanels()
                Toast.makeText(this, "Imported $count entries!", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------------- HEALTH PANEL ----------------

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
            tvVoltStatsRow.text = String.format(
                Locale.US,
                "Start: %.1fV  |  Min: %.1fV  |  Max: %.1fV",
                voltPts.first().value,
                voltPts.minOf { it.value },
                voltPts.maxOf { it.value }
            )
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
            tvHealthLogs.text = entries.takeLast(14).reversed().joinToString("\n") { e ->
                val vStr = if (e.volt >= 1.0f) String.format(Locale.US, "%.1fV", e.volt) else "--.-V"
                val tStr = if (e.tempC >= 0) "${e.tempC}°C" else "--°C"
                "• ${fmt.format(Date(e.timestampMs))}  $vStr  $tStr  [${e.tag}]"
            }
        }
    }

    // ---------------- NAV UPGRADES (SAVED PLACES, PIT-STOP, RECENTS) ----------------

    private fun setupNavControls() {
        etDestination.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                launchDirectBikeNavigation()
                true
            } else false
        }
        btnStartNav.setOnClickListener { launchDirectBikeNavigation() }
        btnOpenMaps.setOnClickListener { openGoogleMapsApp() }
        btnNearestPump.setOnClickListener { openMapsSearch("petrol pump") }
        btnNearestMechanic.setOnClickListener { openMapsSearch("motorcycle repair puncture") }

        wireSavedPlace(btnPlaceHome, "place_home", "🏠 HOME")
        wireSavedPlace(btnPlaceWork, "place_work", "💼 WORK")
        wireSavedPlace(btnPlaceGarage, "place_garage", "🔧 GARAGE")
        wireSavedPlace(btnPlaceFav, "place_fav", "⭐ FAV RIDE")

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

    private fun wireSavedPlace(btn: Button, key: String, label: String) {
        btn.setOnClickListener {
            val saved = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(key, "").orEmpty()
            if (saved.isBlank()) {
                showEditSavedPlaceDialog(key, label)
            } else {
                navigateToDestination(saved)
            }
        }
        btn.setOnLongClickListener {
            showEditSavedPlaceDialog(key, label)
            true
        }
    }

    private fun showEditSavedPlaceDialog(key: String, label: String) {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val et = EditText(this).apply {
            hint = "Enter address or place name"
            setText(prefs.getString(key, ""))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 20, 48, 8)
            addView(et)
        }
        AlertDialog.Builder(this)
            .setTitle("Set $label")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit().putString(key, et.text.toString().trim()).apply()
                refreshSavedPlacesUi()
                Toast.makeText(this, "$label saved!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun refreshSavedPlacesUi() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        fun labelFor(key: String, base: String): String {
            val has = !prefs.getString(key, "").isNullOrBlank()
            return if (has) base else "$base (+)"
        }
        btnPlaceHome.text = labelFor("place_home", "🏠 HOME")
        btnPlaceWork.text = labelFor("place_work", "💼 WORK")
        btnPlaceGarage.text = labelFor("place_garage", "🔧 GARAGE")
        btnPlaceFav.text = labelFor("place_fav", "⭐ FAV RIDE")
    }

    private fun saveRecentDestination(dest: String) {
        val clean = dest.trim()
        if (clean.isEmpty()) return
        val list = loadRecentDestinations().filterNot { it.equals(clean, ignoreCase = true) }.toMutableList()
        list.add(0, clean)
        val arr = JSONArray()
        list.take(4).forEach { arr.put(it) }
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_RECENT_DEST, arr.toString()).apply()
        refreshRecentDestinationsUi()
    }

    private fun loadRecentDestinations(): List<String> {
        val raw = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_RECENT_DEST, null) ?: return emptyList()
        val out = mutableListOf<String>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "").trim()
                if (s.isNotEmpty()) out.add(s)
            }
        } catch (_: Exception) {
        }
        return out
    }

    private fun refreshRecentDestinationsUi() {
        val recents = loadRecentDestinations()
        recentDestContainer.removeAllViews()
        if (recents.isEmpty()) {
            recentDestContainer.addView(TextView(this).apply {
                text = "Your recent bike searches will appear here for 1-tap launch."
                setTextColor(0xFF64748B.toInt())
                textSize = 11f
            })
            return
        }
        for (place in recents) {
            val chip = TextView(this).apply {
                text = "↗  $place"
                setTextColor(0xFFE2E8F0.toInt())
                textSize = 12f
                setBackgroundColor(0xFF171A22.toInt())
                setPadding(dp(12), dp(9), dp(12), dp(9))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
                setOnClickListener { navigateToDestination(place) }
            }
            recentDestContainer.addView(chip)
        }
    }

    private fun launchDirectBikeNavigation() {
        val dest = etDestination.text?.toString()?.trim().orEmpty()
        if (dest.isEmpty()) {
            openGoogleMapsApp()
            return
        }
        saveRecentDestination(dest)
        navigateToDestination(dest)
    }

    private fun navigateToDestination(dest: String) {
        try {
            val uri = Uri.parse("google.navigation:q=${Uri.encode(dest)}&mode=l")
            startActivity(Intent(Intent.ACTION_VIEW, uri).apply { setPackage("com.google.android.apps.maps") })
        } catch (_: Exception) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode(dest)}")))
            } catch (_: Exception) {
                Toast.makeText(this, "Google Maps not found", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openMapsSearch(query: String) {
        try {
            val uri = Uri.parse("geo:0,0?q=${Uri.encode(query)}")
            startActivity(Intent(Intent.ACTION_VIEW, uri).apply { setPackage("com.google.android.apps.maps") })
        } catch (_: Exception) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(query)}")))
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

    // ---------------- SETTINGS (65C FIX: 50–130 RANGE) ----------------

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
        val label = if (minutes > 0) "Auto-log set to every $minutes min" else "Periodic auto-log OFF"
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
                text = String.format(Locale.US, "ESP32 reads: %.2f V (Ratio %.2f)\nEnter Multimeter voltage:", liveV, currentCal)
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
            hint = "High Engine Temp °C (50–130, e.g. 65)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(hotTempLimit.toString())
        }

        container.addView(TextView(this).apply { text = "BVM Calibration Ratio:" })
        container.addView(etCal)
        container.addView(TextView(this).apply { text = "\nLow Battery Warning (V):" })
        container.addView(etLowV)
        container.addView(TextView(this).apply { text = "\nEngine High Temp Alert (50–130 °C):" })
        container.addView(etHotC)

        AlertDialog.Builder(this)
            .setTitle("HUD Calibration & Limits")
            .setView(container)
            .setPositiveButton("Save & Sync") { _, _ ->
                val newCal = (etCal.text.toString().toFloatOrNull() ?: calVal).coerceIn(3.0f, 9.0f)
                val newLow = (etLowV.text.toString().toFloatOrNull() ?: lowVoltLimit).coerceIn(9.0f, 13.5f)
                val newHot = (etHotC.text.toString().toIntOrNull() ?: hotTempLimit).coerceIn(50, 130)

                lowVoltLimit = newLow
                hotTempLimit = newHot
                prefs.edit()
                    .putFloat(KEY_BATT_CAL, newCal)
                    .putFloat(KEY_LOW_VOLT, newLow)
                    .putInt(KEY_HOT_TEMP, newHot)
                    .apply()
                refreshHealthCharts()
                updateBikeXrayUi()

                if (isBleConnected) {
                    BleNavManager.sendRemoteCommand(String.format(Locale.US, "CAL:%.2f", newCal))
                    BleNavManager.sendRemoteCommand(String.format(Locale.US, "LIM:%.1f|%d", newLow, newHot))
                    Toast.makeText(this, "Saved & synced (${newHot}°C)!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Saved locally (${newHot}°C)", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------------- LIFECYCLE & BLE CALLBACKS ----------------

    override fun onResume() {
        super.onResume()
        BleNavManager.setListener(this)
        updateNotificationAccessStatus()
        HomeSyncManager.setUiVisible(true)
        HomeSyncManager.start(applicationContext)
        if (switchAutoReconnect.isChecked && !isBleConnected) {
            BleNavManager.ensureAutoReconnect(this)
        }
        refreshHomeDueBadge()
        if (activeTabIdx == 2) refreshAllDataPanels()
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
        updateBikeXrayUi()

        if (connected) {
            tvBlePill.text = if (HomeSyncManager.isBatterySaverActive()) "● ECO ON" else "● CONNECTED"
            tvBlePill.setTextColor(0xFF34D399.toInt())
        } else {
            tvBlePill.text = "● STANDBY"
            tvBlePill.setTextColor(0xFF94A3B8.toInt())
            tvBikeVolt.text = "--.- V"
            tvBikeVoltStatus.text = "WAITING ESP32"
            tvBikeVoltStatus.setTextColor(0xFFE2E8F0.toInt())
            tvCrankGrade.text = "CRANK: --"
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

        updateBikeXrayUi()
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
                    tvBikeVoltStatus.text = "OVERCHARGE!"
                    tvBikeVoltStatus.setTextColor(0xFFFACC15.toInt())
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
                    tvBikeVoltStatus.setTextColor(0xFFFACC15.toInt())
                }
            }
        } else {
            tvBikeVolt.text = "--.- V"
            tvBikeVoltStatus.text = "SENSOR IDLE"
            tvBikeVoltStatus.setTextColor(0xFFE2E8F0.toInt())
        }

        val (gradeLabel, gradeColor) = HealthLogManager.getCrankingGrade(telemetry.voltMin)
        tvCrankGrade.text = gradeLabel
        tvCrankGrade.setTextColor(gradeColor)

        tvBikeVoltMin.text = if (telemetry.voltMin >= 1.0f) {
            String.format(Locale.US, "CRANK MIN: %.1fV", telemetry.voltMin)
        } else "CRANK MIN: --.-V"

        tvBikeVoltMax.text = if (telemetry.voltMax >= 1.0f) {
            String.format(Locale.US, "MAX: %.1fV", telemetry.voltMax)
        } else "MAX: --.-V"

         if (telemetry.engineTempC >= 0) {
            val estEng = BikeXrayView.estimateEngineTemp(telemetry.engineTempC, liveAmbientTempC)
            tvEngineTemp.text = "~${estEng} °C"
            when {
                telemetry.engineTempC >= hotTempLimit -> {
                    tvEngineTemp.setTextColor(0xFFF87171.toInt())
                    tvEngineTempStatus.text = "PIPE ${telemetry.engineTempC}°C • HOT!"
                    tvEngineTempStatus.setTextColor(0xFFF87171.toInt())
                }
                telemetry.engineTempC < 42 -> {
                    tvEngineTemp.setTextColor(0xFF38BDF8.toInt())
                    tvEngineTempStatus.text = "PIPE ${telemetry.engineTempC}°C • COLD"
                    tvEngineTempStatus.setTextColor(0xFF38BDF8.toInt())
                }
                else -> {
                    tvEngineTemp.setTextColor(0xFFFFFFFF.toInt())
                    tvEngineTempStatus.text = "PIPE ${telemetry.engineTempC}°C • OK"
                    tvEngineTempStatus.setTextColor(0xFF34D399.toInt())
                }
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
        } else if (preview.contains("Stopped", ignoreCase = true)) {
            tvNavMirrorTitle.text = "OLED NAV MIRROR • STANDBY"
            tvNavMirrorTitle.setTextColor(0xFF94A3B8.toInt())
            tvNavMirrorBody.text = "Waiting for active Google Maps navigation..."
        } else if (dir.isNotEmpty() && !dir.startsWith("#")) {
            tvNavMirrorTitle.text = "OLED NAV MIRROR • LIVE"
            tvNavMirrorTitle.setTextColor(0xFF34D399.toInt())
            tvNavMirrorBody.text = preview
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
