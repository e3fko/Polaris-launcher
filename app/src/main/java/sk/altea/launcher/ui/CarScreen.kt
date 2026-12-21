package sk.altea.launcher.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import sk.altea.launcher.KeepBarsHidden
import sk.altea.launcher.LauncherViewModel
import sk.altea.launcher.Screen
import sk.altea.launcher.data.CarDataRepository
import sk.altea.launcher.data.FuelEntry
import sk.altea.launcher.data.REMINDER_PRESETS
import sk.altea.launcher.data.Reminder
import sk.altea.launcher.data.ReminderKind
import sk.altea.launcher.data.Severity
import sk.altea.launcher.location.SpeedRepository
import sk.altea.launcher.ui.theme.Palette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val SKL = Locale.forLanguageTag("sk-SK")
private val Panel = Color(0xFF16181D)
val ColorSoon = Color(0xFFF5A623)
val ColorOverdue = Color(0xFFE5383B)
private val ColorOk = Color(0xFF34C759)

fun severityColor(s: Severity) = when (s) {
    Severity.OK -> ColorOk
    Severity.SOON -> ColorSoon
    Severity.OVERDUE -> ColorOverdue
}

private fun num(v: Double, d: Int) = String.format(SKL, "%.${d}f", v)
private fun parseNum(s: String): Double? = s.trim().replace(" ", "").replace(',', '.').toDoubleOrNull()

/** Obrazovka „Auto“: tankovanie, pripomienky, história jázd, štatistiky. */
@Composable
fun CarScreen(vm: LauncherViewModel, onExportTrips: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg0.copy(alpha = 0.98f))
            .blockTouches()
            .padding(horizontal = 24.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.screen = Screen.HOME }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Späť")
            }
            Spacer(Modifier.width(8.dp))
            Text("Auto", fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(28.dp))
            listOf(
                Triple(0, Icons.Rounded.LocalGasStation, "Tankovanie"),
                Triple(1, Icons.Rounded.NotificationsActive, "Pripomienky"),
                Triple(2, Icons.Rounded.Route, "História jázd"),
                Triple(3, Icons.Rounded.BarChart, "Štatistiky"),
            ).forEach { (i, icon, label) ->
                val sel = vm.carTab == i
                Row(
                    Modifier
                        .padding(end = 10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (sel) accent else Color.White.copy(alpha = 0.06f))
                        .clickable { vm.carTab = i }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icon, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(label, fontSize = 16.sp)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (vm.carTab) {
                0 -> FuelTab(vm)
                1 -> RemindersTab(vm)
                2 -> TripsTab(vm, onExportTrips)
                else -> StatsTab(vm)
            }
        }
    }
}

// ======================================================================= tankovanie

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FuelTab(vm: LauncherViewModel) {
    val list by vm.car.fuel.collectAsState()
    val trip by vm.speed.trip.collectAsState()
    var showAdd by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<FuelEntry?>(null) }
    val stats = CarDataRepository.fuelStats(list, System.currentTimeMillis())
    val df = remember { SimpleDateFormat("d.M.yyyy", SKL) }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.width(300.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
            BigStat("Priemerná spotreba", stats.avgL100?.let { "${num(it, 1)} l/100 km" } ?: "–", highlight = true)
            BigStat("Posledná nádrž", stats.lastL100?.let { "${num(it, 1)} l/100 km" } ?: "–")
            BigStat("Cena za 1 km", stats.costPerKm?.let { "${num(it, 3)} €" } ?: "–")
            BigStat("Tento mesiac", "${num(stats.monthCost, 2)} €")
            BigStat("Od tankovania", "${num(trip.refuelM / 1000.0, 1)} km")
            Spacer(Modifier.height(4.dp))
            PrimaryButton(Icons.Rounded.Add, "Pridať tankovanie") { showAdd = true }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            SectionLabel("Tankovania · spolu ${num(stats.totalLiters, 0)} l · ${num(stats.totalCost, 0)} €", Palette.TextSecondary)
            Spacer(Modifier.height(8.dp))
            if (list.isEmpty()) {
                EmptyHint("Zatiaľ žiadne tankovanie. Po natankovaní plnej nádrže ťukni na „Pridať tankovanie“ – " +
                    "kilometre sa doplnia samé z počítadla od posledného tankovania.")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(list, key = { it.id }) { e ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Panel)
                                .combinedClickable(onClick = {}, onLongClick = { toDelete = e })
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(df.format(Date(e.timeMs)), fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    "${num(e.liters, 2)} l · ${num(e.price, 2)} € · ${num(e.km, 0)} km" +
                                        if (!e.full) " · nie plná" else "",
                                    fontSize = 14.sp, color = Palette.TextSecondary,
                                )
                            }
                            Text(
                                e.consumption?.let { "${num(it, 1)} l/100" } ?: "–",
                                fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        FuelDialog(
            defaultKm = trip.refuelM / 1000.0,
            onDismiss = { showAdd = false },
            onSave = { l, p, km, full ->
                vm.addFuel(l, p, km, full)
                showAdd = false
            },
        )
    }
    toDelete?.let { e ->
        ConfirmDialog("Zmazať tankovanie z ${df.format(Date(e.timeMs))}?", onDismiss = { toDelete = null }) {
            vm.deleteFuel(e)
            toDelete = null
        }
    }
}

@Composable
private fun FuelDialog(defaultKm: Double, onDismiss: () -> Unit, onSave: (Double, Double, Double, Boolean) -> Unit) {
    var liters by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var km by remember { mutableStateOf(num(defaultKm, 0)) }
    var full by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    FormDialog("Pridať tankovanie", onDismiss, onConfirm = {
        val l = parseNum(liters)
        val p = parseNum(price)
        val k = parseNum(km)
        when {
            l == null || l <= 0 || l > 200 -> error = "Zadaj počet litrov"
            p == null || p < 0 -> error = "Zadaj cenu spolu v €"
            k == null || k < 0 -> error = "Zadaj najazdené kilometre"
            else -> onSave(l ?: 0.0, p ?: 0.0, k ?: 0.0, full)
        }
        Unit
    }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumField("Litre", liters, { liters = it; error = null }, Modifier.weight(1f))
            NumField("Cena spolu (€)", price, { price = it; error = null }, Modifier.weight(1f))
            NumField("Najazdené km", km, { km = it; error = null }, Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).clickable { full = !full }.padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(full, { full = it }, colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary))
            Text("Plná nádrž (potrebné pre výpočet spotreby)", fontSize = 15.sp)
        }
        error?.let { Text(it, color = ColorOverdue, fontSize = 14.sp) }
    }
}

// ======================================================================= pripomienky

@Composable
private fun RemindersTab(vm: LauncherViewModel) {
    val list by vm.car.reminders.collectAsState()
    val trip by vm.speed.trip.collectAsState()
    var edit by remember { mutableStateOf<Reminder?>(null) }
    var adding by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Reminder?>(null) }
    val now = System.currentTimeMillis()
    val totalKm = trip.totalM / 1000.0
    val df = remember { SimpleDateFormat("d.M.yyyy", SKL) }

    val sorted = list.sortedWith(
        compareByDescending<Reminder> { CarDataRepository.status(it, now, totalKm).severity.ordinal }
            .thenBy { if (it.kind == ReminderKind.DATE) it.dueDateMs.toDouble() else (it.dueKm - totalKm) * 100_000.0 }
    )

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Kilometre sa počítajú z GPS počítadla „Celkovo najazdené“ (${num(totalKm, 0)} km).",
                fontSize = 14.sp, color = Palette.TextSecondary, modifier = Modifier.weight(1f),
            )
            PrimaryButton(Icons.Rounded.Add, "Pridať pripomienku") { adding = true }
        }
        Spacer(Modifier.height(12.dp))
        if (sorted.isEmpty()) {
            EmptyHint("Pridaj si STK, emisnú kontrolu, PZP, diaľničnú známku alebo výmenu oleja. " +
                "Keď sa termín blíži, upozornenie sa zobrazí na domovskej obrazovke.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(sorted, key = { it.id }) { r ->
                    val st = CarDataRepository.status(r, now, totalKm)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Panel)
                            .clickable { edit = r }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(severityColor(st.severity)))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.name, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                            Text(
                                (if (r.kind == ReminderKind.DATE) "do ${df.format(Date(r.dueDateMs))}" else "pri ${num(r.dueKm, 0)} km") +
                                    when {
                                        r.kind == ReminderKind.DATE && r.repeatMonths > 0 -> " · každých ${r.repeatMonths} mes."
                                        r.kind == ReminderKind.KM && r.repeatKm > 0 -> " · každých ${r.repeatKm} km"
                                        else -> ""
                                    },
                                fontSize = 14.sp, color = Palette.TextSecondary,
                            )
                        }
                        Text(st.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = severityColor(st.severity))
                        Spacer(Modifier.width(12.dp))
                        SmallButton(Icons.Rounded.Check, "Hotovo") { vm.completeReminder(r) }
                        Spacer(Modifier.width(6.dp))
                        SmallButton(Icons.Rounded.Delete, "Zmazať") { toDelete = r }
                    }
                }
            }
        }
    }

    if (adding || edit != null) {
        ReminderDialog(
            initial = edit,
            totalKm = totalKm,
            onDismiss = { adding = false; edit = null },
            onSave = {
                vm.saveReminder(it)
                adding = false
                edit = null
            },
        )
    }
    toDelete?.let { r ->
        ConfirmDialog("Zmazať pripomienku „${r.name}“?", onDismiss = { toDelete = null }) {
            vm.deleteReminder(r)
            toDelete = null
        }
    }
}

@Composable
private fun ReminderDialog(initial: Reminder?, totalKm: Double, onDismiss: () -> Unit, onSave: (Reminder) -> Unit) {
    val df = remember { SimpleDateFormat("d.M.yyyy", SKL).apply { isLenient = false } }
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var kind by remember { mutableStateOf(initial?.kind ?: ReminderKind.DATE) }
    var date by remember { mutableStateOf(initial?.takeIf { it.kind == ReminderKind.DATE }?.let { df.format(Date(it.dueDateMs)) } ?: "") }
    var kmIn by remember {
        mutableStateOf(initial?.takeIf { it.kind == ReminderKind.KM }?.let { num((it.dueKm - totalKm).coerceAtLeast(0.0), 0) } ?: "")
    }
    var repeat by remember {
        mutableStateOf(
            initial?.let { if (it.kind == ReminderKind.DATE) it.repeatMonths else it.repeatKm }
                ?.takeIf { it > 0 }?.toString() ?: ""
        )
    }
    var error by remember { mutableStateOf<String?>(null) }

    FormDialog(if (initial == null) "Nová pripomienka" else "Upraviť pripomienku", onDismiss, onConfirm = {
        val rep = repeat.trim().toIntOrNull() ?: 0
        when {
            name.isBlank() -> error = "Zadaj názov"
            kind == ReminderKind.DATE -> {
                val d = runCatching { df.parse(date.trim()) }.getOrNull()
                if (d == null) {
                    error = "Dátum zadaj v tvare 15.6.2027"
                } else {
                    onSave(
                        Reminder(
                            id = initial?.id ?: System.currentTimeMillis(), name = name.trim(), kind = kind,
                            dueDateMs = d.time + 12 * 3_600_000L, repeatMonths = rep,
                        )
                    )
                }
            }
            else -> {
                val k = parseNum(kmIn)
                if (k == null || k < 0) {
                    error = "Zadaj, o koľko km to bude"
                } else {
                    onSave(
                        Reminder(
                            id = initial?.id ?: System.currentTimeMillis(), name = name.trim(), kind = kind,
                            dueKm = totalKm + k, repeatKm = rep,
                        )
                    )
                }
            }
        }
        Unit
    }) {
        if (initial == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                REMINDER_PRESETS.forEach { p ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.07f))
                            .clickable {
                                name = p.name
                                kind = p.kind
                                repeat = p.repeat.toString()
                                if (p.kind == ReminderKind.KM && kmIn.isBlank()) kmIn = p.repeat.toString()
                                error = null
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) { Text(p.name, fontSize = 13.sp) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextFieldStyled("Názov", name, { name = it; error = null }, Modifier.weight(1.3f), numeric = false)
            Toggle("Dátum", kind == ReminderKind.DATE) { kind = ReminderKind.DATE }
            Toggle("Kilometre", kind == ReminderKind.KM) { kind = ReminderKind.KM }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (kind == ReminderKind.DATE) {
                TextFieldStyled("Termín (napr. 15.6.2027)", date, { date = it; error = null }, Modifier.weight(1f), numeric = false)
                NumField("Opakovať o (mesiacov)", repeat, { repeat = it }, Modifier.weight(1f))
            } else {
                NumField("O koľko km", kmIn, { kmIn = it; error = null }, Modifier.weight(1f))
                NumField("Opakovať o (km)", repeat, { repeat = it }, Modifier.weight(1f))
            }
        }
        error?.let { Text(it, color = ColorOverdue, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp)) }
    }
}

// ======================================================================= história jázd

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TripsTab(vm: LauncherViewModel, onExportTrips: () -> Unit) {
    val trips by vm.car.trips.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    val df = remember { SimpleDateFormat("EEE d.M.", SKL) }
    val tf = remember { SimpleDateFormat("HH:mm", SKL) }
    val monthStart = remember {
        java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.DAY_OF_MONTH, 1)
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
        }.timeInMillis
    }
    val monthKm = trips.filter { it.startMs >= monthStart }.sumOf { it.distanceM } / 1000.0

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${trips.size} jázd · tento mesiac ${num(monthKm, 0)} km",
                fontSize = 16.sp, color = Palette.TextSecondary, modifier = Modifier.weight(1f),
            )
            if (trips.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }) { Text("Vymazať všetko", color = Palette.TextSecondary) }
                Spacer(Modifier.width(8.dp))
            }
            PrimaryButton(Icons.Rounded.FileDownload, "Exportovať (CSV)", onClick = onExportTrips)
        }
        Spacer(Modifier.height(12.dp))
        if (trips.isEmpty()) {
            EmptyHint("Jazda sa uloží, keď skončí – po 2 hodinách státia alebo tlačidlom „Nová jazda“ " +
                "v palubnom počítači. Krátke presuny pod 300 m sa neukladajú.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(trips, key = { it.startMs }) { t ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Panel)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.width(160.dp)) {
                            Text(df.format(Date(t.startMs)).replaceFirstChar { it.uppercase() }, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                            Text("${tf.format(Date(t.startMs))} – ${tf.format(Date(t.endMs))}", fontSize = 14.sp, color = Palette.TextSecondary)
                        }
                        TripValue("${num(t.distanceM / 1000.0, 1)} km", "vzdialenosť", Modifier.weight(1f), highlight = true)
                        TripValue(SpeedRepository.formatDuration(t.movingMs), "čas jazdy", Modifier.weight(1f))
                        TripValue("${t.avgKmh.roundToInt()} km/h", "priemer", Modifier.weight(1f))
                        TripValue("${t.maxKmh.roundToInt()} km/h", "max", Modifier.weight(1f))
                    }
                }
            }
        }
    }
    if (confirmClear) {
        ConfirmDialog("Vymazať celú históriu jázd?", onDismiss = { confirmClear = false }) {
            vm.clearTrips()
            confirmClear = false
        }
    }
}

@Composable
private fun TripValue(value: String, label: String, modifier: Modifier, highlight: Boolean = false) {
    Column(modifier) {
        Text(
            value, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (highlight) MaterialTheme.colorScheme.primary else Color.White,
        )
        Text(label, fontSize = 12.sp, color = Palette.TextMuted)
    }
}

// ======================================================================= štatistiky

/** Súhrn jedného mesiaca. */
private data class MonthStat(
    val year: Int,
    val month: Int, // 0–11
    val km: Double,
    val trips: Int,
    val liters: Double,
    val cost: Double,
    val l100: Double?,
)

/** Posledných [count] mesiacov (najstarší prvý) – km z histórie jázd + prebiehajúcej jazdy, palivo z tankovaní. */
private fun monthStats(
    trips: List<sk.altea.launcher.data.TripRecord>,
    fuel: List<FuelEntry>,
    current: sk.altea.launcher.location.TripState,
    count: Int,
): List<MonthStat> {
    val cal = java.util.Calendar.getInstance()
    fun key(ms: Long): Int {
        cal.timeInMillis = ms
        return cal.get(java.util.Calendar.YEAR) * 12 + cal.get(java.util.Calendar.MONTH)
    }
    val nowKey = key(System.currentTimeMillis())
    val tripsBy = trips.groupBy { key(it.startMs) }
    val fuelBy = fuel.groupBy { key(it.timeMs) }
    // prebiehajúca jazda ešte nie je v histórii – pripočítame ju k jej mesiacu
    val curKey = if (current.startWall > 0 && current.distanceM > 0) key(current.startWall) else null
    return (count - 1 downTo 0).map { back ->
        val k = nowKey - back
        val t = tripsBy[k].orEmpty()
        val f = fuelBy[k].orEmpty()
        val curKm = if (curKey == k) current.distanceM / 1000.0 else 0.0
        val full = f.filter { it.consumption != null }
        val fullKm = full.sumOf { it.km }
        MonthStat(
            year = k / 12,
            month = k % 12,
            km = t.sumOf { it.distanceM } / 1000.0 + curKm,
            trips = t.size + if (curKey == k) 1 else 0,
            liters = f.sumOf { it.liters },
            cost = f.sumOf { it.price },
            l100 = if (fullKm >= 20) full.sumOf { it.liters } / fullKm * 100 else null,
        )
    }
}

private val MONTHS = listOf("jan", "feb", "mar", "apr", "máj", "jún", "júl", "aug", "sep", "okt", "nov", "dec")
private val MONTHS_LONG = listOf(
    "Január", "Február", "Marec", "Apríl", "Máj", "Jún", "Júl", "August", "September", "Október", "November", "December",
)

@Composable
private fun StatsTab(vm: LauncherViewModel) {
    val trips by vm.car.trips.collectAsState()
    val fuel by vm.car.fuel.collectAsState()
    val current by vm.speed.trip.collectAsState()
    // prebiehajúca jazda mení km stále – prepočet stačí po 100 m
    val months = remember(trips, fuel, current.startWall, (current.distanceM / 100).toInt()) {
        monthStats(trips, fuel, current, 12)
    }
    val fs = remember(fuel) { CarDataRepository.fuelStats(fuel, System.currentTimeMillis()) }
    var showCost by remember { mutableStateOf(false) }
    val thisMonth = months.last()
    val lastMonth = months[months.size - 2]
    val year = thisMonth.year
    val yearStats = months.filter { it.year == year }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        // súhrn
        Column(Modifier.width(260.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
            BigStat("Tento mesiac", "${num(thisMonth.km, 0)} km", highlight = true)
            BigStat("Minulý mesiac", "${num(lastMonth.km, 0)} km")
            BigStat("Rok $year", "${num(yearStats.sumOf { it.km }, 0)} km · ${yearStats.sumOf { it.trips }} jázd")
            BigStat("Palivo rok $year", "${num(yearStats.sumOf { it.cost }, 0)} € · ${num(yearStats.sumOf { it.liters }, 0)} l")
            BigStat("Priemerná spotreba", fs.avgL100?.let { "${num(it, 1)} l/100 km" } ?: "–")
        }
        // graf + tabuľka po mesiacoch
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (showCost) "Palivo za posledných 12 mesiacov (€)" else "Najazdené za posledných 12 mesiacov (km)",
                    fontSize = 16.sp, color = Palette.TextSecondary, modifier = Modifier.weight(1f),
                )
                Toggle("Kilometre", !showCost) { showCost = false }
                Spacer(Modifier.width(8.dp))
                Toggle("Palivo €", showCost) { showCost = true }
            }
            Spacer(Modifier.height(10.dp))
            MonthBars(
                values = months.map { if (showCost) it.cost else it.km },
                labels = months.map { MONTHS[it.month] },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Panel)
                    .padding(14.dp),
            )
            Spacer(Modifier.height(12.dp))
            val rows = months.asReversed().filter { it.km > 0 || it.liters > 0 }
            if (rows.isEmpty()) {
                EmptyHint("Zatiaľ žiadne údaje. Kilometre sa počítajú z jázd (História jázd) a palivo z tankovaní.")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(rows, key = { it.year * 12 + it.month }) { m ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Panel)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${MONTHS_LONG[m.month]} ${m.year}",
                                fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.width(150.dp),
                            )
                            TripValue("${num(m.km, 0)} km", "najazdené", Modifier.weight(1f), highlight = true)
                            TripValue("${m.trips}", "jázd", Modifier.weight(0.7f))
                            TripValue(if (m.liters > 0) "${num(m.liters, 1)} l" else "–", "natankované", Modifier.weight(1f))
                            TripValue(if (m.cost > 0) "${num(m.cost, 2)} €" else "–", "za palivo", Modifier.weight(1f))
                            TripValue(m.l100?.let { "${num(it, 1)} l" } ?: "–", "na 100 km", Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/** Jednoduchý stĺpcový graf (posledný stĺpec = aktuálny mesiac, zvýraznený). */
@Composable
private fun MonthBars(values: List<Double>, labels: List<String>, modifier: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val max = values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { i, v ->
            val last = i == values.lastIndex
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                // stĺpec zaberá najviac 70 % výšky, zvyšok je na čísla a popisy
                Spacer(Modifier.weight((1.0 - v / max * 0.7).toFloat().coerceAtLeast(0.01f)))
                if (v > 0) Text(num(v, 0), fontSize = 11.sp, color = if (last) Color.White else Palette.TextSecondary, maxLines = 1)
                Spacer(Modifier.height(3.dp))
                Box(
                    Modifier
                        .fillMaxWidth(0.7f)
                        .weight((v / max * 0.7).toFloat().coerceAtLeast(0.005f))
                        .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                        .background(if (last) accent else accent.copy(alpha = 0.4f)),
                )
                Spacer(Modifier.height(4.dp))
                Text(labels[i], fontSize = 12.sp, color = if (last) Color.White else Palette.TextMuted, maxLines = 1)
            }
        }
    }
}

// ======================================================================= spoločné prvky

@Composable
private fun BigStat(label: String, value: String, highlight: Boolean = false) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Panel)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(label, fontSize = 12.sp, color = Palette.TextMuted)
        Text(
            value, fontSize = if (highlight) 26.sp else 21.sp, fontWeight = FontWeight.SemiBold,
            color = if (highlight) MaterialTheme.colorScheme.primary else Color.White,
        )
    }
}

@Composable
private fun PrimaryButton(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SmallButton(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.07f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun Toggle(text: String, selected: Boolean, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .then(if (selected) Modifier.background(accent) else Modifier.border(1.dp, Palette.CardBorder, RoundedCornerShape(12.dp)))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) { Text(text, fontSize = 15.sp) }
}

@Composable
private fun EmptyHint(text: String) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).padding(24.dp),
    ) {
        Text(text, fontSize = 15.sp, color = Palette.TextSecondary, lineHeight = 21.sp)
    }
}

@Composable
private fun NumField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier) =
    TextFieldStyled(label, value, onChange, modifier, numeric = true)

@Composable
private fun TextFieldStyled(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier, numeric: Boolean) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = Palette.CardBorder,
            focusedLabelColor = MaterialTheme.colorScheme.primary,
            unfocusedLabelColor = Palette.TextSecondary,
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            cursorColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

@Composable
private fun FormDialog(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        KeepBarsHidden()
        Column(
            Modifier
                .fillMaxWidth(0.8f)
                .clip(RoundedCornerShape(24.dp))
                .background(Palette.Dialog)
                .padding(22.dp),
        ) {
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(14.dp))
            content()
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Zrušiť", color = Palette.TextSecondary, fontSize = 16.sp) }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onConfirm) {
                    Text("Uložiť", color = MaterialTheme.colorScheme.primary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun ConfirmDialog(text: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        KeepBarsHidden()
        Column(
            Modifier.clip(RoundedCornerShape(24.dp)).background(Palette.Dialog).padding(22.dp),
        ) {
            Text(text, fontSize = 18.sp)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Nie", color = Palette.TextSecondary, fontSize = 16.sp) }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onConfirm) { Text("Áno, zmazať", color = ColorOverdue, fontSize = 16.sp) }
            }
        }
    }
}
