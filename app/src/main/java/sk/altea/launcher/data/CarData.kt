package sk.altea.launcher.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

// ======================================================================= modely

/** Jedno tankovanie. [km] = najazdené od predchádzajúceho tankovania. */
data class FuelEntry(
    val id: Long,
    val timeMs: Long,
    val liters: Double,
    val price: Double,
    val km: Double,
    val full: Boolean,
) {
    /** Spotreba l/100 km (metóda plná–plná nádrž). */
    val consumption: Double? get() = if (full && km >= 20.0) liters / km * 100.0 else null
}

enum class ReminderKind { DATE, KM }

/** Pripomienka: STK, PZP, olej… Kilometre sa vzťahujú k počítadlu „Celkovo najazdené“. */
data class Reminder(
    val id: Long,
    val name: String,
    val kind: ReminderKind,
    val dueDateMs: Long = 0L,
    val dueKm: Double = 0.0,
    val repeatMonths: Int = 0,
    val repeatKm: Int = 0,
)

enum class Severity { OK, SOON, OVERDUE }

data class ReminderStatus(val text: String, val severity: Severity)

/** Uložená jazda (kniha jázd). */
data class TripRecord(
    val startMs: Long,
    val endMs: Long,
    val distanceM: Double,
    val movingMs: Long,
    val maxKmh: Float,
    val startLat: Double?,
    val startLon: Double?,
    val endLat: Double?,
    val endLon: Double?,
) {
    val avgKmh: Double get() = if (movingMs < 60_000L) 0.0 else distanceM / 1000.0 / (movingMs / 3_600_000.0)
}

data class FuelStats(
    val avgL100: Double?,
    val lastL100: Double?,
    val costPerKm: Double?,
    val monthCost: Double,
    val totalLiters: Double,
    val totalCost: Double,
)

/** Predvoľby pripomienok. */
data class ReminderPreset(val name: String, val kind: ReminderKind, val repeat: Int)

val REMINDER_PRESETS = listOf(
    ReminderPreset("STK", ReminderKind.DATE, 24),
    ReminderPreset("Emisná kontrola", ReminderKind.DATE, 24),
    ReminderPreset("PZP", ReminderKind.DATE, 12),
    ReminderPreset("Diaľničná známka", ReminderKind.DATE, 12),
    ReminderPreset("Výmena oleja", ReminderKind.KM, 15000),
    ReminderPreset("Rozvody", ReminderKind.KM, 120000),
)

// ======================================================================= úložisko

/** Tankovanie, pripomienky a jazdy uložené v súbore cardata.json v rádiu. */
class CarDataRepository(context: Context) {

    private val file = File(context.filesDir, "cardata.json")

    private val _fuel = MutableStateFlow<List<FuelEntry>>(emptyList())
    val fuel: StateFlow<List<FuelEntry>> = _fuel.asStateFlow()

    private val _reminders = MutableStateFlow<List<Reminder>>(emptyList())
    val reminders: StateFlow<List<Reminder>> = _reminders.asStateFlow()

    private val _trips = MutableStateFlow<List<TripRecord>>(emptyList())
    val trips: StateFlow<List<TripRecord>> = _trips.asStateFlow()

    init {
        load()
    }

    // ---------- tankovanie ----------
    fun addFuel(e: FuelEntry) {
        _fuel.value = (_fuel.value + e).sortedByDescending { it.timeMs }
        save()
    }

    fun deleteFuel(id: Long) {
        _fuel.value = _fuel.value.filterNot { it.id == id }
        save()
    }

    // ---------- pripomienky ----------
    fun upsertReminder(r: Reminder) {
        _reminders.value = _reminders.value.filterNot { it.id == r.id } + r
        save()
    }

    fun deleteReminder(id: Long) {
        _reminders.value = _reminders.value.filterNot { it.id == id }
        save()
    }

    /** „Hotovo“: s opakovaním posunie termín, bez opakovania zmaže. */
    fun completeReminder(r: Reminder, totalKm: Double) {
        when {
            r.kind == ReminderKind.DATE && r.repeatMonths > 0 -> {
                val cal = Calendar.getInstance()
                cal.timeInMillis = maxOf(r.dueDateMs, System.currentTimeMillis())
                cal.add(Calendar.MONTH, r.repeatMonths)
                upsertReminder(r.copy(dueDateMs = cal.timeInMillis))
            }
            r.kind == ReminderKind.KM && r.repeatKm > 0 -> upsertReminder(r.copy(dueKm = totalKm + r.repeatKm))
            else -> deleteReminder(r.id)
        }
    }

    // ---------- jazdy ----------
    fun addTrip(t: TripRecord) {
        _trips.value = (listOf(t) + _trips.value).take(1000)
        save()
    }

    fun clearTrips() {
        _trips.value = emptyList()
        save()
    }

    // ---------- súbor ----------
    private fun load() {
        if (!file.exists()) return
        try {
            val root = JSONObject(file.readText())
            _fuel.value = root.optJSONArray("fuel").objects().map {
                FuelEntry(
                    it.getLong("id"), it.getLong("time"), it.getDouble("liters"),
                    it.getDouble("price"), it.getDouble("km"), it.optBoolean("full", true),
                )
            }.sortedByDescending { it.timeMs }
            _reminders.value = root.optJSONArray("reminders").objects().map {
                Reminder(
                    id = it.getLong("id"),
                    name = it.getString("name"),
                    kind = if (it.optString("kind") == "KM") ReminderKind.KM else ReminderKind.DATE,
                    dueDateMs = it.optLong("dueDate", 0L),
                    dueKm = it.optDouble("dueKm", 0.0),
                    repeatMonths = it.optInt("repMonths", 0),
                    repeatKm = it.optInt("repKm", 0),
                )
            }
            _trips.value = root.optJSONArray("trips").objects().map {
                TripRecord(
                    it.getLong("start"), it.getLong("end"), it.getDouble("dist"), it.getLong("moving"),
                    it.optDouble("max", 0.0).toFloat(),
                    it.optNullableDouble("sLat"), it.optNullableDouble("sLon"),
                    it.optNullableDouble("eLat"), it.optNullableDouble("eLon"),
                )
            }
        } catch (_: Exception) {
            // poškodený súbor – začneme odznova, pôvodný si odložíme
            runCatching { file.copyTo(File(file.parentFile, "cardata.broken.json"), overwrite = true) }
        }
    }

    private fun save() {
        val root = JSONObject()
        root.put("fuel", JSONArray().apply {
            _fuel.value.forEach {
                put(
                    JSONObject().put("id", it.id).put("time", it.timeMs).put("liters", it.liters)
                        .put("price", it.price).put("km", it.km).put("full", it.full)
                )
            }
        })
        root.put("reminders", JSONArray().apply {
            _reminders.value.forEach {
                put(
                    JSONObject().put("id", it.id).put("name", it.name).put("kind", it.kind.name)
                        .put("dueDate", it.dueDateMs).put("dueKm", it.dueKm)
                        .put("repMonths", it.repeatMonths).put("repKm", it.repeatKm)
                )
            }
        })
        root.put("trips", JSONArray().apply {
            _trips.value.forEach {
                val o = JSONObject().put("start", it.startMs).put("end", it.endMs).put("dist", it.distanceM)
                    .put("moving", it.movingMs).put("max", it.maxKmh.toDouble())
                it.startLat?.let { v -> o.put("sLat", v) }
                it.startLon?.let { v -> o.put("sLon", v) }
                it.endLat?.let { v -> o.put("eLat", v) }
                it.endLon?.let { v -> o.put("eLon", v) }
                put(o)
            }
        })
        val tmp = File(file.parentFile, "cardata.tmp")
        tmp.writeText(root.toString())
        if (!tmp.renameTo(file)) {
            file.writeText(root.toString())
            tmp.delete()
        }
    }

    companion object {
        fun fuelStats(list: List<FuelEntry>, nowMs: Long): FuelStats {
            val withKm = list.filter { it.consumption != null }
            val sumL = withKm.sumOf { it.liters }
            val sumKm = withKm.sumOf { it.km }
            val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
            val month = cal.get(Calendar.MONTH)
            val year = cal.get(Calendar.YEAR)
            val monthCost = list.filter {
                val c = Calendar.getInstance().apply { timeInMillis = it.timeMs }
                c.get(Calendar.MONTH) == month && c.get(Calendar.YEAR) == year
            }.sumOf { it.price }
            return FuelStats(
                avgL100 = if (sumKm >= 20.0) sumL / sumKm * 100.0 else null,
                lastL100 = list.firstOrNull()?.consumption,
                costPerKm = if (sumKm >= 20.0) withKm.sumOf { it.price } / sumKm else null,
                monthCost = monthCost,
                totalLiters = list.sumOf { it.liters },
                totalCost = list.sumOf { it.price },
            )
        }

        fun status(r: Reminder, nowMs: Long, totalKm: Double): ReminderStatus = when (r.kind) {
            ReminderKind.DATE -> {
                val days = ceil((r.dueDateMs - nowMs) / 86_400_000.0).toLong()
                when {
                    days < 0 -> ReminderStatus("po termíne ${-days} ${dni(-days)}", Severity.OVERDUE)
                    days == 0L -> ReminderStatus("dnes", Severity.OVERDUE)
                    days <= 30 -> ReminderStatus("o $days ${dni(days)}", Severity.SOON)
                    else -> ReminderStatus("o $days ${dni(days)}", Severity.OK)
                }
            }
            ReminderKind.KM -> {
                val left = (r.dueKm - totalKm).toLong()
                when {
                    left < 0 -> ReminderStatus("prekročené o ${-left} km", Severity.OVERDUE)
                    left <= 1000 -> ReminderStatus("o $left km", Severity.SOON)
                    else -> ReminderStatus("o $left km", Severity.OK)
                }
            }
        }

        private fun dni(n: Long) = when (n) {
            1L -> "deň"
            2L, 3L, 4L -> "dni"
            else -> "dní"
        }
    }
}

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun JSONObject.optNullableDouble(key: String): Double? =
    if (has(key) && !isNull(key)) optDouble(key) else null

// ======================================================================= slnko

/** Východ a západ slnka z polohy (algoritmus NOAA) – funguje offline. */
object SunCalc {
    private const val ZENITH = 90.833 // oficiálny východ/západ

    /** true = je noc (slnko je pod obzorom) v danom čase a mieste. */
    fun isNight(nowMs: Long, lat: Double, lon: Double): Boolean {
        val cal = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = nowMs }
        val day = cal.get(Calendar.DAY_OF_YEAR)
        val rise = utcHour(day, lat, lon, true)
        val set = utcHour(day, lat, lon, false)
        if (rise == null || set == null) {
            // polárny deň / noc – podľa ročného obdobia
            val summer = cal.get(Calendar.MONTH) in 3..8
            return if (lat >= 0) !summer else summer
        }
        val now = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60.0
        val isDay = if (rise < set) now in rise..set else (now >= rise || now <= set)
        return !isDay
    }

    /**
     * Koľko je „dňa“: 1.0 = deň, 0.0 = noc, medzi tým plynulý prechod ±[rampMin] minút okolo
     * východu a západu slnka (súmrak). Používa sa na jas displeja.
     */
    fun dayFactor(nowMs: Long, lat: Double, lon: Double, rampMin: Double = 40.0): Double {
        val cal = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = nowMs }
        val day = cal.get(Calendar.DAY_OF_YEAR)
        val rise = utcHour(day, lat, lon, true)
        val set = utcHour(day, lat, lon, false)
        if (rise == null || set == null) return if (isNight(nowMs, lat, lon)) 0.0 else 1.0
        val now = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60.0 + cal.get(Calendar.SECOND) / 3600.0
        val ramp = rampMin / 60.0
        // vzdialenosť (v hodinách, po kruhu 24 h) od východu a západu
        fun diff(a: Double, b: Double): Double { var d = (a - b) % 24.0; if (d > 12) d -= 24; if (d < -12) d += 24; return d }
        val fromRise = diff(now, rise) // > 0 = po východe
        val toSet = diff(set, now)     // > 0 = pred západom
        val f = minOf((fromRise + ramp) / (2 * ramp), (toSet + ramp) / (2 * ramp))
        val isDay = !isNight(nowMs, lat, lon)
        // mimo prechodov rozhodne isNight (správne aj cez polnoc)
        return if (kotlin.math.abs(fromRise) > ramp && kotlin.math.abs(toSet) > ramp) (if (isDay) 1.0 else 0.0)
        else f.coerceIn(0.0, 1.0)
    }

    private fun utcHour(dayOfYear: Int, lat: Double, lon: Double, rising: Boolean): Double? {
        val lngHour = lon / 15.0
        val t = dayOfYear + ((if (rising) 6.0 else 18.0) - lngHour) / 24.0
        val m = 0.9856 * t - 3.289
        var l = m + 1.916 * sinD(m) + 0.020 * sinD(2 * m) + 282.634
        l = norm(l, 360.0)
        var ra = Math.toDegrees(atan(0.91764 * tanD(l)))
        ra = norm(ra, 360.0)
        val lQuad = floor(l / 90.0) * 90.0
        val raQuad = floor(ra / 90.0) * 90.0
        ra = (ra + (lQuad - raQuad)) / 15.0
        val sinDec = 0.39782 * sinD(l)
        val cosDec = cos(asin(sinDec))
        val cosH = (cosD(ZENITH) - sinDec * sinD(lat)) / (cosDec * cosD(lat))
        if (cosH > 1 || cosH < -1) return null
        val h = (if (rising) 360.0 - Math.toDegrees(acos(cosH)) else Math.toDegrees(acos(cosH))) / 15.0
        val localT = h + ra - 0.06571 * t - 6.622
        return norm(localT - lngHour, 24.0)
    }

    private fun sinD(d: Double) = sin(Math.toRadians(d))
    private fun cosD(d: Double) = cos(Math.toRadians(d))
    private fun tanD(d: Double) = tan(Math.toRadians(d))
    private fun norm(v: Double, max: Double): Double {
        var x = v % max
        if (x < 0) x += max
        return x
    }
}
