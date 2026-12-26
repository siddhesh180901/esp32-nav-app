package com.esp32.navlite

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

data class FuelEntry(
    val id: Long,
    val timestampMs: Long,
    val odoKm: Int,
    val amountRs: Float,
    val litres: Float,
    val fullTank: Boolean,
    val fuelType: String,
    val note: String
)

data class ExpenseEntry(
    val id: Long,
    val timestampMs: Long,
    val category: String,
    val amountRs: Float,
    val odoKm: Int,
    val note: String
)

data class ServiceReminder(
    val id: Long,
    val title: String,
    val intervalKm: Int,   // 0 = disabled
    val intervalDays: Int, // 0 = disabled (e.g. 365 = 1 yr, 180 = 6 mo)
    val lastDoneOdo: Int,
    val lastDoneMs: Long
)

data class FuelComputedMeta(
    val mileageKmL: Float?,
    val tripKm: Int
)

data class MonthlySpendBar(
    val monthLabel: String,
    val fuelRs: Float,
    val serviceRs: Float
)

data class FuelStatsSummary(
    val avgMileage: Float?,
    val lastMileage: Float?,
    val bestMileage: Float?,
    val worstMileage: Float?,
    val totalFuelSpend: Float,
    val totalServiceSpend: Float,
    val totalLitres: Float,
    val totalKm: Int,
    val fuelCostPerKm: Float?,
    val totalCostPerKm: Float?,
    val mileagePoints: List<ChartPoint>,
    val monthlyBars: List<MonthlySpendBar>,
    val fuelPct: Float,
    val servicePct: Float,
    val otherPct: Float
)

object FuelServiceManager {

    private const val PREFS_NAME = "cbr_fuel_service_v1"
    private const val KEY_FUEL = "fuel_entries_json"
    private const val KEY_EXPENSES = "expense_entries_json"
    private const val KEY_REMINDERS = "service_reminders_json"
    private const val KEY_SEEDED = "reminders_seeded"
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    const val RANGE_1M = 0
    const val RANGE_3M = 1
    const val RANGE_1Y = 2
    const val RANGE_ALL = 3

    val EXPENSE_CATEGORIES = arrayOf(
        "Engine Oil",
        "Chain Lube",
        "Servicing",
        "Tyres",
        "Insurance / PUC",
        "Washing",
        "Mods / Spares",
        "Other"
    )

    // ---------------- FUEL CRUD ----------------

    fun loadFuelEntries(ctx: Context): List<FuelEntry> {
        val raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_FUEL, null) ?: return emptyList()
        val list = mutableListOf<FuelEntry>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(
                    FuelEntry(
                        id = o.optLong("id", i.toLong()),
                        timestampMs = o.optLong("ts", 0L),
                        odoKm = o.optInt("odo", 0),
                        amountRs = o.optDouble("amt", 0.0).toFloat(),
                        litres = o.optDouble("lit", 0.0).toFloat(),
                        fullTank = o.optBoolean("full", true),
                        fuelType = o.optString("type", "Normal"),
                        note = o.optString("note", "")
                    )
                )
            }
        } catch (_: Exception) {
        }
        return list.sortedWith(compareBy<FuelEntry> { it.odoKm }.thenBy { it.timestampMs })
    }

    fun addFuelEntry(ctx: Context, entry: FuelEntry) {
        val list = loadFuelEntries(ctx).toMutableList()
        list.add(entry)
        saveFuelEntries(ctx, list)
    }

    fun deleteFuelEntry(ctx: Context, id: Long) {
        saveFuelEntries(ctx, loadFuelEntries(ctx).filter { it.id != id })
    }

    private fun saveFuelEntries(ctx: Context, list: List<FuelEntry>) {
        val sorted = list.sortedWith(compareBy<FuelEntry> { it.odoKm }.thenBy { it.timestampMs })
        val arr = JSONArray()
        for (e in sorted) {
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("ts", e.timestampMs)
                    put("odo", e.odoKm)
                    put("amt", e.amountRs.toDouble())
                    put("lit", e.litres.toDouble())
                    put("full", e.fullTank)
                    put("type", e.fuelType)
                    put("note", e.note)
                }
            )
        }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_FUEL, arr.toString()).apply()
    }

    fun getLatestOdo(ctx: Context): Int {
        val maxFuel = loadFuelEntries(ctx).maxOfOrNull { it.odoKm } ?: 0
        val maxExp = loadExpenses(ctx).maxOfOrNull { it.odoKm } ?: 0
        return max(maxFuel, maxExp)
    }

    fun getLastRatePerLitre(ctx: Context): Float {
        val last = loadFuelEntries(ctx).lastOrNull() ?: return 104.2f
        return if (last.litres > 0.05f) last.amountRs / last.litres else 104.2f
    }

    fun computeFuelMeta(entriesSortedAsc: List<FuelEntry>): Map<Long, FuelComputedMeta> {
        val map = mutableMapOf<Long, FuelComputedMeta>()
        var lastFullOdo: Int? = null
        var accLitres = 0f
        var prevOdo: Int? = null

        for (e in entriesSortedAsc) {
            val deltaKm = if (prevOdo != null && e.odoKm >= prevOdo) e.odoKm - prevOdo else 0
            prevOdo = e.odoKm

            if (lastFullOdo == null) {
                if (e.fullTank) {
                    lastFullOdo = e.odoKm
                    accLitres = 0f
                }
                map[e.id] = FuelComputedMeta(null, deltaKm)
            } else {
                accLitres += e.litres
                if (e.fullTank) {
                    val dist = e.odoKm - lastFullOdo
                    val kmL = if (dist > 0 && accLitres > 0.05f) dist.toFloat() / accLitres else null
                    map[e.id] = FuelComputedMeta(kmL, deltaKm)
                    lastFullOdo = e.odoKm
                    accLitres = 0f
                } else {
                    map[e.id] = FuelComputedMeta(null, deltaKm)
                }
            }
        }
        return map
    }

    // ---------------- EXPENSES CRUD ----------------

    fun loadExpenses(ctx: Context): List<ExpenseEntry> {
        val raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_EXPENSES, null) ?: return emptyList()
        val list = mutableListOf<ExpenseEntry>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(
                    ExpenseEntry(
                        id = o.optLong("id", i.toLong()),
                        timestampMs = o.optLong("ts", 0L),
                        category = o.optString("cat", "Servicing"),
                        amountRs = o.optDouble("amt", 0.0).toFloat(),
                        odoKm = o.optInt("odo", 0),
                        note = o.optString("note", "")
                    )
                )
            }
        } catch (_: Exception) {
        }
        return list.sortedByDescending { it.timestampMs }
    }

    fun addExpense(ctx: Context, entry: ExpenseEntry) {
        val list = loadExpenses(ctx).toMutableList()
        list.add(entry)
        saveExpenses(ctx, list)
    }

    fun deleteExpense(ctx: Context, id: Long) {
        saveExpenses(ctx, loadExpenses(ctx).filter { it.id != id })
    }

    private fun saveExpenses(ctx: Context, list: List<ExpenseEntry>) {
        val arr = JSONArray()
        for (e in list) {
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("ts", e.timestampMs)
                    put("cat", e.category)
                    put("amt", e.amountRs.toDouble())
                    put("odo", e.odoKm)
                    put("note", e.note)
                }
            )
        }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_EXPENSES, arr.toString()).apply()
    }

    // ---------------- DUAL-INTERVAL SERVICE REMINDERS ----------------

    fun ensureDefaultReminders(ctx: Context) {
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_SEEDED, false)) return
        val now = System.currentTimeMillis()
        val odo = getLatestOdo(ctx)
        val defaults = listOf(
            ServiceReminder(1L, "Chain Clean & Lube", 500, 30, odo, now),
            ServiceReminder(2L, "Engine Oil Change", 5000, 365, odo, now),
            ServiceReminder(3L, "PUC Certificate", 0, 180, odo, now),
            ServiceReminder(4L, "Bike Insurance", 0, 365, odo, now)
        )
        saveReminders(ctx, defaults)
        prefs.edit().putBoolean(KEY_SEEDED, true).apply()
    }

    fun loadReminders(ctx: Context): List<ServiceReminder> {
        ensureDefaultReminders(ctx)
        val raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_REMINDERS, null) ?: return emptyList()
        val list = mutableListOf<ServiceReminder>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                // Backward-compatible migration from Phase 2 single-interval JSON
                val iKm = when {
                    o.has("ikm") -> o.optInt("ikm", 0)
                    o.optBoolean("km", true) -> o.optInt("intv", 500)
                    else -> 0
                }
                val iDays = when {
                    o.has("idays") -> o.optInt("idays", 0)
                    !o.optBoolean("km", true) -> o.optInt("intv", 180)
                    else -> 0
                }
                list.add(
                    ServiceReminder(
                        id = o.optLong("id", i.toLong()),
                        title = o.optString("title", "Service"),
                        intervalKm = iKm.coerceAtLeast(0),
                        intervalDays = iDays.coerceAtLeast(0),
                        lastDoneOdo = o.optInt("lodo", 0),
                        lastDoneMs = o.optLong("lms", System.currentTimeMillis())
                    )
                )
            }
        } catch (_: Exception) {
        }
        return list
    }

    fun addReminder(ctx: Context, reminder: ServiceReminder) {
        val list = loadReminders(ctx).toMutableList()
        list.add(reminder)
        saveReminders(ctx, list)
    }

    fun updateReminder(ctx: Context, updated: ServiceReminder) {
        val list = loadReminders(ctx).map { if (it.id == updated.id) updated else it }
        saveReminders(ctx, list)
    }

    fun deleteReminder(ctx: Context, id: Long) {
        saveReminders(ctx, loadReminders(ctx).filter { it.id != id })
    }

    private fun saveReminders(ctx: Context, list: List<ServiceReminder>) {
        val arr = JSONArray()
        for (r in list) {
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("title", r.title)
                    put("ikm", r.intervalKm)
                    put("idays", r.intervalDays)
                    put("lodo", r.lastDoneOdo)
                    put("lms", r.lastDoneMs)
                }
            )
        }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_REMINDERS, arr.toString()).apply()
    }

    fun formatIntervalLabel(r: ServiceReminder): String {
        val parts = mutableListOf<String>()
        if (r.intervalKm > 0) parts.add("${r.intervalKm} km")
        if (r.intervalDays > 0) {
            val dStr = when {
                r.intervalDays % 365 == 0 -> "${r.intervalDays / 365} yr"
                r.intervalDays % 30 == 0 && r.intervalDays >= 60 -> "${r.intervalDays / 30} mo"
                else -> "${r.intervalDays}d"
            }
            parts.add(dStr)
        }
        return if (parts.isEmpty()) "Custom" else parts.joinToString(" / ")
    }

    /**
     * Evaluates both km and days intervals ("whichever comes first").
     * Returns (maxProgress, statusText, isUrgent >= 85%).
     */
    fun evaluateReminder(r: ServiceReminder, currentOdo: Int): Triple<Float, String, Boolean> {
        var maxProg = 0f
        val statusParts = mutableListOf<String>()

        if (r.intervalKm > 0) {
            if (currentOdo <= 0 && r.lastDoneOdo <= 0) {
                statusParts.add("Set Odo")
            } else {
                val baseOdo = if (r.lastDoneOdo > 0) r.lastDoneOdo else currentOdo
                val used = (currentOdo - baseOdo).coerceAtLeast(0)
                val left = r.intervalKm - used
                val prog = used.toFloat() / r.intervalKm.toFloat()
                if (prog > maxProg) maxProg = prog
                statusParts.add(if (left <= 0) "OVERDUE ${-left}km!" else "${left}km left")
            }
        }

        if (r.intervalDays > 0) {
            val daysPassed = ((System.currentTimeMillis() - r.lastDoneMs) / DAY_MS).toInt().coerceAtLeast(0)
            val left = r.intervalDays - daysPassed
            val prog = daysPassed.toFloat() / r.intervalDays.toFloat()
            if (prog > maxProg) maxProg = prog
            statusParts.add(if (left <= 0) "OVERDUE ${-left}d!" else "${left}d left")
        }

        val status = if (statusParts.isEmpty()) "No interval" else statusParts.joinToString(" • ")
        return Triple(maxProg, status, maxProg >= 0.85f)
    }

    fun getTopDueAlertForHome(ctx: Context): String? {
        val odo = getLatestOdo(ctx)
        val reminders = loadReminders(ctx)
        var worstProg = 0.84f
        var worstMsg: String? = null
        for (r in reminders) {
            val (prog, status, urgent) = evaluateReminder(r, odo)
            if (urgent && prog > worstProg) {
                worstProg = prog
                worstMsg = "⚠ ${r.title}: $status"
            }
        }
        return worstMsg
    }

    // ---------------- STATS & CHARTS ----------------

    fun computeStats(ctx: Context, rangeMode: Int): FuelStatsSummary {
        val allFuel = loadFuelEntries(ctx)
        val allMeta = computeFuelMeta(allFuel)
        val allExpenses = loadExpenses(ctx)

        val cutoffMs = when (rangeMode) {
            RANGE_1M -> Calendar.getInstance().apply {
                set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            RANGE_3M -> System.currentTimeMillis() - 90L * DAY_MS
            RANGE_1Y -> System.currentTimeMillis() - 365L * DAY_MS
            else -> 0L
        }

        val fuelFiltered = allFuel.filter { it.timestampMs >= cutoffMs }
        val expFiltered = allExpenses.filter { it.timestampMs >= cutoffMs }

        val validMileages = fuelFiltered.mapNotNull { e ->
            allMeta[e.id]?.mileageKmL?.let { kmL -> e to kmL }
        }

        val avgM = if (validMileages.isNotEmpty()) validMileages.map { it.second }.average().toFloat() else null
        val lastM = validMileages.lastOrNull()?.second
        val bestM = validMileages.maxOfOrNull { it.second }
        val worstM = validMileages.minOfOrNull { it.second }

        val totalFuelRs = fuelFiltered.sumOf { it.amountRs.toDouble() }.toFloat()
        val totalExpRs = expFiltered.sumOf { it.amountRs.toDouble() }.toFloat()
        val totalLitres = fuelFiltered.sumOf { it.litres.toDouble() }.toFloat()

        val totalKm = if (fuelFiltered.size >= 2) {
            (fuelFiltered.last().odoKm - fuelFiltered.first().odoKm).coerceAtLeast(0)
        } else {
            fuelFiltered.sumOf { allMeta[it.id]?.tripKm ?: 0 }
        }

        val fuelCostKm = if (totalKm > 0 && totalFuelRs > 0f) totalFuelRs / totalKm else null
        val totalCostKm = if (totalKm > 0 && (totalFuelRs + totalExpRs) > 0f) (totalFuelRs + totalExpRs) / totalKm else null

        val mileagePts = validMileages.map { (e, kmL) ->
            ChartPoint(e.timestampMs, kmL, e.fuelType, isAlert = kmL < 22f)
        }

        val monthFmt = SimpleDateFormat("MMM", Locale.US)
        val cal = Calendar.getInstance()
        val bars = mutableListOf<MonthlySpendBar>()
        for (i in 5 downTo 0) {
            val c = Calendar.getInstance().apply {
                timeInMillis = cal.timeInMillis
                add(Calendar.MONTH, -i)
            }
            val yr = c.get(Calendar.YEAR)
            val mo = c.get(Calendar.MONTH)
            var fSum = 0f
            var sSum = 0f
            for (f in allFuel) {
                val fc = Calendar.getInstance().apply { timeInMillis = f.timestampMs }
                if (fc.get(Calendar.YEAR) == yr && fc.get(Calendar.MONTH) == mo) fSum += f.amountRs
            }
            for (ex in allExpenses) {
                val ec = Calendar.getInstance().apply { timeInMillis = ex.timestampMs }
                if (ec.get(Calendar.YEAR) == yr && ec.get(Calendar.MONTH) == mo) sSum += ex.amountRs
            }
            bars.add(MonthlySpendBar(monthFmt.format(c.time), fSum, sSum))
        }

        val serviceCats = setOf("Engine Oil", "Chain Lube", "Servicing", "Tyres")
        val svcRs = expFiltered.filter { it.category in serviceCats }.sumOf { it.amountRs.toDouble() }.toFloat()
        val otherRs = expFiltered.filter { it.category !in serviceCats }.sumOf { it.amountRs.toDouble() }.toFloat()
        val grandTotal = totalFuelRs + svcRs + otherRs
        val fPct = if (grandTotal > 0f) (totalFuelRs / grandTotal) * 100f else 0f
        val sPct = if (grandTotal > 0f) (svcRs / grandTotal) * 100f else 0f
        val oPct = if (grandTotal > 0f) (otherRs / grandTotal) * 100f else 0f

        return FuelStatsSummary(
            avgMileage = avgM,
            lastMileage = lastM,
            bestMileage = bestM,
            worstMileage = worstM,
            totalFuelSpend = totalFuelRs,
            totalServiceSpend = totalExpRs,
            totalLitres = totalLitres,
            totalKm = totalKm,
            fuelCostPerKm = fuelCostKm,
            totalCostPerKm = totalCostKm,
            mileagePoints = mileagePts,
            monthlyBars = bars,
            fuelPct = fPct,
            servicePct = sPct,
            otherPct = oPct
        )
    }

    // ---------------- CSV EXPORT / IMPORT ----------------

    fun buildFullBackupCsv(ctx: Context): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val sb = StringBuilder()

        sb.append("[FUEL]\n")
        sb.append("Date,Odo_km,Amount_Rs,Litres,FullTank,FuelType,Note\n")
        for (e in loadFuelEntries(ctx)) {
            val cleanNote = e.note.replace(",", " ").replace("\n", " ")
            sb.append(
                String.format(
                    Locale.US,
                    "%s,%d,%.2f,%.2f,%d,%s,%s\n",
                    sdf.format(Date(e.timestampMs)),
                    e.odoKm,
                    e.amountRs,
                    e.litres,
                    if (e.fullTank) 1 else 0,
                    e.fuelType,
                    cleanNote
                )
            )
        }

        sb.append("\n[EXPENSES]\n")
        sb.append("Date,Category,Amount_Rs,Odo_km,Note\n")
        for (ex in loadExpenses(ctx)) {
            val cleanNote = ex.note.replace(",", " ").replace("\n", " ")
            sb.append(
                String.format(
                    Locale.US,
                    "%s,%s,%.2f,%d,%s\n",
                    sdf.format(Date(ex.timestampMs)),
                    ex.category.replace(",", " "),
                    ex.amountRs,
                    ex.odoKm,
                    cleanNote
                )
            )
        }

        sb.append("\n[HEALTH]\n")
        sb.append(HealthLogManager.buildCsvExport(ctx))
        return sb.toString()
    }

    fun importCsvBackup(ctx: Context, csvText: String): Int {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        var mode = "FUEL"
        var imported = 0
        val existingFuel = loadFuelEntries(ctx).toMutableList()
        val existingExp = loadExpenses(ctx).toMutableList()
        var baseId = System.currentTimeMillis()

        for (rawLine in csvText.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.equals("[FUEL]", true)) { mode = "FUEL"; continue }
            if (line.equals("[EXPENSES]", true)) { mode = "EXPENSES"; continue }
            if (line.equals("[HEALTH]", true)) { mode = "HEALTH"; continue }
            if (line.startsWith("Date,", true) || line.startsWith("DateTime,", true)) continue

            val parts = line.split(",")
            if (mode == "FUEL" && parts.size >= 5) {
                val ts = try { sdf.parse(parts[0].trim())?.time ?: System.currentTimeMillis() } catch (_: Exception) { System.currentTimeMillis() }
                val odo = parts[1].trim().toDoubleOrNull()?.roundToInt() ?: continue
                val amt = parts[2].trim().toFloatOrNull() ?: continue
                val lit = parts[3].trim().toFloatOrNull() ?: continue
                val full = parts[4].trim() != "0" && !parts[4].trim().equals("false", true)
                val type = parts.getOrNull(5)?.trim().orEmpty().ifEmpty { "Normal" }
                val note = parts.getOrNull(6)?.trim().orEmpty()
                existingFuel.add(FuelEntry(baseId++, ts, odo, amt, lit, full, type, note))
                imported++
            } else if (mode == "EXPENSES" && parts.size >= 4) {
                val ts = try { sdf.parse(parts[0].trim())?.time ?: System.currentTimeMillis() } catch (_: Exception) { System.currentTimeMillis() }
                val cat = parts[1].trim().ifEmpty { "Other" }
                val amt = parts[2].trim().toFloatOrNull() ?: continue
                val odo = parts[3].trim().toDoubleOrNull()?.roundToInt() ?: 0
                val note = parts.getOrNull(4)?.trim().orEmpty()
                existingExp.add(ExpenseEntry(baseId++, ts, cat, amt, odo, note))
                imported++
            }
        }

        if (imported > 0) {
            saveFuelEntries(ctx, existingFuel)
            saveExpenses(ctx, existingExp)
        }
        return imported
    }
}
