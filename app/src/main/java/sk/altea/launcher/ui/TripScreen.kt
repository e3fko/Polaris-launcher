package sk.altea.launcher.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sk.altea.launcher.LauncherViewModel
import sk.altea.launcher.Screen
import sk.altea.launcher.location.SpeedRepository
import sk.altea.launcher.ui.theme.Palette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val SK_LOCALE = Locale.forLanguageTag("sk-SK")
private val TileBg = Color(0xFF16181D)
private val DIRS = listOf("S", "SV", "V", "JV", "J", "JZ", "Z", "SZ")

private fun km(m: Double) = String.format(SK_LOCALE, "%.1f km", m / 1000.0)
private fun kmBig(m: Double) = String.format(SK_LOCALE, "%,.0f km", m / 1000.0)

/** Celá obrazovka palubného počítača. */
@Composable
fun TripScreen(vm: LauncherViewModel) {
    val now by rememberNow()
    val gps by vm.speed.state.collectAsState()
    val trip by vm.speed.trip.collectAsState()
    val accent = MaterialTheme.colorScheme.primary
    val hasFix = gps.fixElapsedMs > 0 && SystemClock.elapsedRealtime() - gps.fixElapsedMs < 5000
    val timeFmt = SimpleDateFormat("HH:mm", SK_LOCALE)

    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg0.copy(alpha = 0.98f))
            .blockTouches()
            .padding(horizontal = 24.dp, vertical = 14.dp),
    ) {
        // ---------- hlavička ----------
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.screen = Screen.HOME }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Späť")
            }
            Spacer(Modifier.width(8.dp))
            Text("Palubný počítač", fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text(
                if (hasFix) gps.speedKmh.roundToInt().toString() else "--",
                fontSize = 40.sp, fontWeight = FontWeight.Bold, color = accent,
            )
            Spacer(Modifier.width(6.dp))
            Text("km/h", fontSize = 16.sp, color = Palette.TextSecondary)
        }
        Spacer(Modifier.height(10.dp))

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            SectionLabel("Aktuálna jazda")
            Spacer(Modifier.height(8.dp))
            TileRow {
                Tile("Vzdialenosť", km(trip.distanceM), big = true)
                Tile("Čas jazdy", SpeedRepository.formatDuration(trip.movingMs))
                Tile("Celkový čas", SpeedRepository.formatDuration(trip.totalMs(now)))
                Tile("Státie", SpeedRepository.formatDuration(trip.stoppedMs(now)))
            }
            TileRow {
                Tile("Priemer v pohybe", "${trip.avgKmh.roundToInt()} km/h")
                Tile("Priemer celkovo", "${trip.avgTotalKmh(now).roundToInt()} km/h")
                Tile("Max. rýchlosť", "${trip.maxKmh.roundToInt()} km/h")
                Tile("Začiatok jazdy", if (trip.startWall > 0) timeFmt.format(Date(trip.startWall)) else "–")
            }

            Spacer(Modifier.height(10.dp))
            SectionLabel("Výška a GPS")
            Spacer(Modifier.height(8.dp))
            TileRow {
                Tile("Nadmorská výška", gps.altitude?.let { "${it.roundToInt()} m" } ?: "–")
                Tile("Stúpanie ↑", "${trip.ascentM.roundToInt()} m")
                Tile("Klesanie ↓", "${trip.descentM.roundToInt()} m")
                val b = gps.bearing
                Tile(
                    "Smer jazdy",
                    if (b != null) "${DIRS[((b + 22.5f) / 45f).toInt() % 8]} · ${b.roundToInt()}°" else "–",
                )
            }
            TileRow {
                Tile("Satelity", "${gps.satsUsed} / ${gps.satsVisible}", sub = "použité / viditeľné")
                Tile("Presnosť GPS", gps.accuracyM?.let { "± ${it.roundToInt()} m" } ?: "–")
                Tile(
                    "Poloha",
                    if (gps.lat != null && gps.lon != null) {
                        String.format(Locale.US, "%.5f, %.5f", gps.lat, gps.lon)
                    } else "–",
                    weight = 2f,
                )
            }

            Spacer(Modifier.height(10.dp))
            SectionLabel("Výkon a počítadlá")
            Spacer(Modifier.height(8.dp))
            TileRow {
                Tile("0–100 km/h posledné", SpeedRepository.formatSeconds(trip.last0100Ms), sub = "rozbeh zo stoja")
                Tile("0–100 km/h najlepšie", SpeedRepository.formatSeconds(trip.best0100Ms))
                Tile("Od tankovania", km(trip.refuelM), sub = "podrž = vynulovať", onLongClick = { vm.resetRefuel() })
                Tile("Celkovo najazdené", kmBig(trip.totalM), sub = "od inštalácie")
            }

            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionChip(Icons.Rounded.RestartAlt, "Nová jazda") { vm.resetTrip() }
                ActionChip(Icons.Rounded.LocalGasStation, "Natankoval som") { vm.resetRefuel() }
                ActionChip(Icons.Rounded.Timer, "Vymazať 0–100") { vm.reset0100() }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "Údaje sa počítajú z GPS rádia. Spotreba, otáčky a teplota motora by potrebovali OBD adaptér.",
                fontSize = 13.sp, color = Palette.TextMuted,
            )
        }
    }
}

@Composable
private fun TileRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun RowScope.Tile(
    label: String,
    value: String,
    sub: String? = null,
    big: Boolean = false,
    weight: Float = 1f,
    onLongClick: (() -> Unit)? = null,
) {
    Column(
        Modifier
            .weight(weight)
            .height(92.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(TileBg)
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(onClick = {}, onLongClick = onLongClick)
                } else Modifier
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(label, fontSize = 12.sp, color = Palette.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f))
        Text(
            value,
            fontSize = if (big) 26.sp else 22.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (big) MaterialTheme.colorScheme.primary else Color.White,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (sub != null) Text(sub, fontSize = 11.sp, color = Palette.TextMuted, maxLines = 1)
    }
}

@Composable
private fun ActionChip(icon: ImageVector, text: String, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(accent.copy(alpha = 0.15f))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 15.sp)
    }
}
