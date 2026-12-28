package sk.altea.launcher.ui

import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import sk.altea.launcher.KeepBarsHidden
import sk.altea.launcher.LauncherViewModel
import sk.altea.launcher.MapOwner
import sk.altea.launcher.Screen
import sk.altea.launcher.location.GpsState
import sk.altea.launcher.location.SpeedRepository
import sk.altea.launcher.data.CarDataRepository
import sk.altea.launcher.data.Severity
import sk.altea.launcher.data.ReminderStatus
import sk.altea.launcher.data.ReminderKind
import sk.altea.launcher.data.Reminder
import sk.altea.launcher.media.MediaState
import sk.altea.launcher.media.NavInfo
import sk.altea.launcher.ui.theme.Palette
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

// farby dlaždíc bočného panela
private val NavBlue = Color(0xFF2F7BF5)
private val MusicGreen = Color(0xFF1DB954)
private val PhoneGreen = Color(0xFF34C759)
private val TileGray = Color(0xFF2A2A2E)
private val MapBg = Color(0xFF1B2230)
private val CardBg = Color(0xFF16181D)

private val HEADINGS = listOf("S", "SV", "V", "JV", "J", "JZ", "Z", "SZ")
private val SK = Locale.forLanguageTag("sk-SK")
private val DAYS = listOf("Ne", "Po", "Ut", "St", "Št", "Pi", "So")

private fun headingName(b: Float) = HEADINGS[(((b % 360f + 360f) % 360f + 22.5f) / 45f).toInt() % 8]

@Composable
fun HomeScreen(vm: LauncherViewModel, onImportMap: () -> Unit) {
    val now by rememberNow()
    val gps by vm.speed.state.collectAsState()
    // čítanie `now` zaručí prepočet každú sekundu
    val hasFix = now > 0 && gps.fixElapsedMs > 0 && SystemClock.elapsedRealtime() - gps.fixElapsedMs < 5000

    Row(
        Modifier.fillMaxSize().padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SideRail(vm, now, Modifier.width(92.dp).fillMaxHeight())
        MapCard(vm, gps, hasFix, onImportMap, Modifier.weight(1f).fillMaxHeight())
        Column(
            Modifier.weight(0.62f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            MediaCard(vm, Modifier.weight(1.15f).fillMaxWidth())
            TripCard(vm, gps, hasFix, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

// ================================================================ bočný panel

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SideRail(vm: LauncherViewModel, now: Long, modifier: Modifier) {
    val cal = Calendar.getInstance().apply { timeInMillis = now }
    val h = cal.get(Calendar.HOUR_OF_DAY)
    val m = cal.get(Calendar.MINUTE)
    val time = if (vm.use24h) "%02d:%02d".format(h, m) else "%d:%02d".format(if (h % 12 == 0) 12 else h % 12, m)
    val date = "${DAYS[cal.get(Calendar.DAY_OF_WEEK) - 1]} ${cal.get(Calendar.DAY_OF_MONTH)}.${cal.get(Calendar.MONTH) + 1}."

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        // ťuknutie na hodiny = spánková obrazovka, podržanie = nastavenia (skryté, aby sa nestláčali omylom)
        Column(
            Modifier
                .clip(RoundedCornerShape(14.dp))
                .combinedClickable(onClick = { vm.goSleep() }, onLongClick = { vm.screen = Screen.SETTINGS })
                .padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(time, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(date, fontSize = 13.sp, color = Palette.TextSecondary, maxLines = 1)
        }

        Spacer(Modifier.weight(1f))
        // upozornenia z mobilu – svietiaca bodka = neprečítané
        val notifs by sk.altea.launcher.notif.PhoneNotifs.items.collectAsState()
        Box {
            PlainTile(TileGray, Icons.Rounded.Notifications, "Upozornenia") { vm.openNotifications() }
            if (notifs.any { it.unread }) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(14.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary).border(2.dp, Palette.Bg0, CircleShape)
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        // Auto: tankovanie, pripomienky, jazdy – bodka = blíži sa termín
        val worst = reminderWorst(vm)
        Box {
            PlainTile(TileGray, Icons.Rounded.DirectionsCar, "Auto") { vm.openCar(if (worst != null) 1 else 0) }
            if (worst != null) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(14.dp).clip(CircleShape)
                        .background(severityColor(worst)).border(2.dp, Palette.Bg0, CircleShape)
                )
            }
        }
    }
}

@Composable
private fun PlainTile(color: Color, icon: ImageVector, desc: String, size: Dp = 58.dp, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(20.dp)).background(color).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = Color.White, modifier = Modifier.size(28.dp))
    }
}

// ================================================================ mapa

@Composable
private fun MapCard(vm: LauncherViewModel, gps: GpsState, hasFix: Boolean, onImportMap: () -> Unit, modifier: Modifier) {
    val nav by NavInfo.state.collectAsState()
    Box(modifier.clip(RoundedCornerShape(26.dp)).background(MapBg)) {
        when {
            vm.mapImporting -> MapMessage(
                icon = null,
                title = "Nahrávam mapu ${vm.mapImportStep}… ${(vm.mapImportProgress * 100).roundToInt()} %",
                text = "Môže to trvať aj niekoľko minút. Nevypínaj rádio.",
                button = null, onClick = {},
            )
            !vm.mapAvailable -> MapMessage(
                icon = Icons.Rounded.Map,
                title = "Offline mapa nie je nahratá",
                text = "Stiahni mapy Slovenska, Česka a Poľska (.map) z download.mapsforge.org, " +
                    "nahraj ich na USB kľúč a vyber ich tu (aj naraz). Potom fungujú bez internetu.",
                button = "Vybrať mapové súbory", onClick = onImportMap,
            )
            else -> {
                // počas spánku beží iba obrysová mapa – dve mapy naraz si miešali dlaždice (pozri MapOwner)
                if (vm.mapOwner == MapOwner.MAIN) key(vm.mapVersion) {
                    OfflineMap(
                        files = vm.mapFiles,
                        lat = gps.lat,
                        lon = gps.lon,
                        bearing = gps.bearing,
                        hasFix = hasFix,
                        follow = vm.mapFollow,
                        zoom = vm.shownZoom,
                        dark = vm.isMapDark(System.currentTimeMillis() / 60_000L * 60_000L, gps.lat, gps.lon),
                        onUserMove = vm::onMapUserMove,
                        onZoomChanged = vm::onMapZoomChanged,
                        modifier = Modifier.fillMaxSize(),
                        layers = vm.mapLayers,
                        home = vm.home,
                        heading = if (vm.rotateMap) vm.mapHeading else null,
                    )
                }
                // po 15 s bez dotyku sa mapa vráti na polohu
                LaunchedEffect(vm.mapFollow, vm.mapTouchCount) {
                    if (!vm.mapFollow) {
                        delay(15_000)
                        vm.recenterMap()
                    }
                }
                ZoomButtons(vm, Modifier.align(Alignment.BottomEnd).padding(16.dp))
            }
        }

        Column(
            Modifier.align(Alignment.TopStart).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
        // pokyn z navigácie (Google Mapy, Mapy.com, Waze…)
        nav?.let { n ->
            Row(
                Modifier
                    .widthIn(max = 290.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black.copy(alpha = 0.82f))
                    .clickable { vm.launchSlot(0) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.TurnRight, null, tint = NavBlue, modifier = Modifier.size(34.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(n.title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (n.text.isNotBlank()) {
                        Text(n.text, fontSize = 15.sp, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        // cesta domov (ak je nastavený domov a poznáme polohu)
        HomeChip(vm, gps)
        }

        // spánkový režim (hodiny + obrysová mapa)
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp)
                .size(52.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.8f))
                .border(1.dp, MapButtonEdge, CircleShape)
                .clickable { vm.goSleep() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Bedtime, "Spánkový režim", tint = Color.White, modifier = Modifier.size(26.dp))
        }

        // rýchlosť
        SpeedChip(vm, gps, hasFix, Modifier.align(Alignment.BottomStart).padding(16.dp))

        // najbližšia pripomienka (STK, olej…), ak sa blíži
        ReminderChip(vm, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
    }
}

/** Najhorší stav pripomienok (null = nič sa neblíži). */
@Composable
private fun reminderWorst(vm: LauncherViewModel): Severity? {
    val list by vm.car.reminders.collectAsState()
    val trip by vm.speed.trip.collectAsState()
    val now = System.currentTimeMillis()
    return list.map { CarDataRepository.status(it, now, trip.totalM / 1000.0).severity }
        .filter { it != Severity.OK }
        .maxByOrNull { it.ordinal }
}

/** „Domov · 12 km · cca 15 min“ so šípkou smeru; ťuknutie spustí navigáciu domov. */
@Composable
private fun HomeChip(vm: LauncherViewModel, gps: GpsState) {
    val lat = gps.lat ?: return
    val lon = gps.lon ?: return
    val est = vm.homeEstimate(lat, lon) ?: return
    if (est.airKm < 0.15) return // si doma
    val km = if (est.roadKm < 10) String.format(java.util.Locale.forLanguageTag("sk-SK"), "%.1f", est.roadKm)
    else est.roadKm.roundToInt().toString()
    val time = if (est.minutes < 60) "${est.minutes} min" else "${est.minutes / 60} h ${est.minutes % 60} min"
    Row(
        Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black.copy(alpha = 0.82f))
            .clickable { vm.navigateHome() }
            .padding(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape).background(HomeGreen),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Home, null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text("Domov · cca $time", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text("asi $km km po cestách", fontSize = 13.sp, color = Palette.TextSecondary)
        }
        Spacer(Modifier.width(10.dp))
        // smer domov vzhľadom na otočenie mapy
        Icon(
            Icons.Rounded.Navigation, "Smer domov", tint = HomeGreen,
            modifier = Modifier.size(22.dp).rotate(est.bearing - vm.mapHeading),
        )
    }
}

private val HomeGreen = Color(0xFF2E9E5B)

/** Jemný svetlý okraj tlačidiel na mape – aby nezanikli na tmavej (čiernej) mape. */
private val MapButtonEdge = Color.White.copy(alpha = 0.28f)

@Composable
private fun ReminderChip(vm: LauncherViewModel, modifier: Modifier) {
    val list by vm.car.reminders.collectAsState()
    val trip by vm.speed.trip.collectAsState()
    val now = System.currentTimeMillis()
    val top = list.map { it to CarDataRepository.status(it, now, trip.totalM / 1000.0) }
        .filter { it.second.severity != Severity.OK }
        .maxByOrNull { it.second.severity.ordinal }
        ?: return
    val (r, st) = top
    Row(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black.copy(alpha = 0.82f))
            .clickable { vm.openCar(1) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(severityColor(st.severity)))
        Spacer(Modifier.width(8.dp))
        Text("${r.name} ${st.text}", fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PositionMarker(bearing: Float?, hasFix: Boolean, modifier: Modifier) {
    val c = if (hasFix) NavBlue else Palette.TextMuted
    Box(modifier.size(52.dp).clip(CircleShape).background(c.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(30.dp).clip(CircleShape).background(c).border(3.dp, Color.White, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Navigation, null, tint = Color.White,
                modifier = Modifier.size(18.dp).rotate(bearing ?: 0f),
            )
        }
    }
}

@Composable
private fun ZoomButtons(vm: LauncherViewModel, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!vm.mapFollow) {
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(NavBlue).clickable { vm.recenterMap() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.MyLocation, "Na moju polohu", tint = Color.White, modifier = Modifier.size(26.dp))
            }
        }
        listOf(Icons.Rounded.Add to vm::zoomIn, Icons.Rounded.Remove to vm::zoomOut).forEach { (icon, action) ->
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.8f))
                    .border(1.dp, MapButtonEdge, CircleShape).clickable { action() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
        }
    }
}

@Composable
private fun SpeedChip(vm: LauncherViewModel, gps: GpsState, hasFix: Boolean, modifier: Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black.copy(alpha = 0.82f))
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        when {
            !vm.locationGranted -> Text("Povoľ polohu v nastaveniach", fontSize = 15.sp, color = Palette.TextSecondary)
            !hasFix -> Text(
                if (gps.enabled) "Hľadám GPS…" else "GPS vypnuté",
                fontSize = 17.sp, color = Palette.TextSecondary,
            )
            else -> {
                Text(gps.speedKmh.roundToInt().toString(), fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(6.dp))
                Text("km/h", fontSize = 16.sp, color = Palette.TextSecondary, modifier = Modifier.padding(bottom = 5.dp))
            }
        }
    }
}

@Composable
private fun MapMessage(icon: ImageVector?, title: String, text: String, button: String?, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Box(Modifier.size(84.dp).clip(CircleShape).background(NavBlue.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = NavBlue, modifier = Modifier.size(42.dp))
            }
        } else {
            CircularProgressIndicator(color = NavBlue)
        }
        Spacer(Modifier.height(18.dp))
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(text, fontSize = 15.sp, color = Palette.TextSecondary, textAlign = TextAlign.Center, lineHeight = 21.sp)
        if (button != null) {
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = onClick,
                colors = ButtonDefaults.buttonColors(containerColor = NavBlue, contentColor = Color.White),
                shape = RoundedCornerShape(16.dp),
            ) { Text(button, fontSize = 16.sp) }
        }
    }
}

// ================================================================ hudba

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaCard(vm: LauncherViewModel, modifier: Modifier) {
    val st by vm.media.state.collectAsState()
    val accent = MaterialTheme.colorScheme.primary
    // podržanie karty = diagnostika spojenia s mobilom (Android Addon)
    var diag by remember { mutableStateOf(false) }
    if (diag) PhoneDiagDialog(vm) { diag = false }
    Box(
        modifier.clip(RoundedCornerShape(26.dp)).background(CardBg)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null,
                onClick = {}, onLongClick = { diag = true },
            ),
    ) {
        when {
            // bez prístupu k upozorneniam alebo keď nič nehrá: pripomienka, súhrn mesiaca, „Pustiť hudbu“
            (!vm.mediaAccess && !st.fromPhone) || !st.hasSession -> IdleMediaCard(vm)
            // hudba z mobilu cez ZLink / Android Auto: iba názov a obrázok, ovláda sa na mobile alebo v ZLinku
            !st.controllable -> PhoneMediaCard(vm, st) { diag = true }
            else -> {
                val pos by produceState(0L, st) {
                    while (true) {
                        value = vm.media.currentPositionMs()
                        delay(500)
                    }
                }
                st.art?.let {
                    Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(0.22f))
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(CardBg.copy(alpha = 0.3f), CardBg))))
                }
                Column(Modifier.fillMaxSize().padding(18.dp)) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .combinedClickable(onClick = { vm.openMusic() }, onLongClick = { diag = true }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(84.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.06f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            val art = st.art
                            if (art != null) Image(art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            else Icon(Icons.Rounded.MusicNote, null, tint = accent, modifier = Modifier.size(38.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                st.title.ifBlank { "Neznámy názov" }, fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 23.sp,
                            )
                            Text(
                                listOf(st.artist, st.appLabel).filter { it.isNotBlank() }.joinToString(" · "),
                                fontSize = 14.sp, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (st.durationMs > 0) {
                        val f = (pos.toFloat() / st.durationMs).coerceIn(0f, 1f)
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.12f))) {
                            Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(Color.White))
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                            Text(formatMs(pos), fontSize = 12.sp, color = Palette.TextSecondary)
                            Spacer(Modifier.weight(1f))
                            Text(formatMs(st.durationMs), fontSize = 12.sp, color = Palette.TextSecondary)
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RoundButton(Icons.Rounded.SkipPrevious, "Predchádzajúca", 54.dp, Color.White.copy(alpha = 0.08f)) { vm.media.previous() }
                        RoundButton(
                            if (st.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            if (st.isPlaying) "Pauza" else "Prehrať", 68.dp, accent,
                        ) { vm.media.playPause() }
                        RoundButton(Icons.Rounded.SkipNext, "Ďalšia", 54.dp, Color.White.copy(alpha = 0.08f)) { vm.media.next() }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhoneMediaCard(vm: LauncherViewModel, st: MediaState, onLongClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    st.art?.let {
        Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(0.25f))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(CardBg.copy(alpha = 0.2f), CardBg))))
    }
    Column(
        Modifier.fillMaxSize().clip(RoundedCornerShape(26.dp))
            .combinedClickable(onClick = { vm.openMusic() }, onLongClick = onLongClick).padding(18.dp),
    ) {
        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .sizeIn(maxWidth = 150.dp, maxHeight = 150.dp)
                    .fillMaxHeight()
                    .aspectRatio(1f, matchHeightConstraintsFirst = true)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White.copy(alpha = 0.06f)),
                contentAlignment = Alignment.Center,
            ) {
                val art = st.art
                if (art != null) Image(art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Icon(Icons.Rounded.MusicNote, null, tint = accent, modifier = Modifier.size(48.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    st.title.ifBlank { "Hudba z mobilu" }, fontSize = 21.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 3, overflow = TextOverflow.Ellipsis, lineHeight = 25.sp,
                )
                if (st.artist.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        st.artist, fontSize = 16.sp, color = Palette.TextSecondary,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.PhoneAndroid, null, tint = accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                "Z mobilu" + (st.appLabel.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                fontSize = 14.sp, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Stav spojenia s mobilom (Android Addon) – číta priamo PhoneLink / PhoneHttp (ten istý stav ako prepínač),
 * IP rádia a mobilu, kandidáti, posledná odpoveď, chyby, štart launchera a posledný pád. Obnovuje sa živo.
 */
@Composable
private fun PhoneDiagDialog(vm: LauncherViewModel, onDismiss: () -> Unit) {
    val link = sk.altea.launcher.media.PhoneLink
    val enabled by link.enabled.collectAsState()
    val http by sk.altea.launcher.media.PhoneHttp.status.collectAsState()
    val tcp by link.status.collectAsState()
    val manual by link.manualIp.collectAsState()
    val radio = remember(http.scans, http.phoneIp) { sk.altea.launcher.media.PhoneHttp.radioAddresses() }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val crash = remember { sk.altea.launcher.CrashLog.readLast(ctx) }
    val started = remember {
        java.text.SimpleDateFormat("d.M. HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date(link.startedAtWall))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            KeepBarsHidden()
            Text("Spojenie s mobilom")
        },
        text = {
            val lines = buildList {
                add("Prepínač: " + (if (enabled) "zapnutý" else "VYPNUTÝ (Nastavenia → Hudba)"))
                add(
                    "PhoneLink: " + when {
                        !enabled -> "vypnutý"
                        http.running && tcp.running -> "beží"
                        else -> "nebeží (http=${http.running}, tcp=${tcp.running}) – strážca ho reštartuje do 3 s"
                    } + (if (link.restarts > 0) " · reštartov: ${link.restarts}" else ""),
                )
                add("Stav: " + http.phase.ifBlank { "-" })
                add("IP rádia: " + radio.joinToString().ifEmpty { "žiadna sieť" })
                add("IP mobilu: " + (http.phoneIp?.let { ip -> ip + (http.device.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") } ?: "nenájdený") +
                    (if (manual.isNotBlank()) " · ručne: $manual" else ""))
                add("Kandidáti: ${http.candidates}" + (http.sources.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""))
                add("Skenov: ${http.scans}")
                add("Posledná odpoveď: " + http.lastOkTime.ifEmpty { "zatiaľ žiadna" })
                if (http.lastResponse.isNotBlank()) add(http.lastResponse)
                val ph = sk.altea.launcher.media.PhoneHttp
                if (http.outageSince > 0) {
                    add("PRÁVE VÝPADOK: ${ph.secs(android.os.SystemClock.elapsedRealtime() - http.outageSince)}")
                }
                add("Výpadky: ${http.outages} · najdlhší: " +
                    (if (http.outages > 0) "${ph.secs(http.longestOutageMs)} (${http.longestOutageAt})" else "-"))
                add("Chyby: ${http.errorsInRow} po sebe, ${http.errorsTotal} spolu")
                add("Posledná chyba: " + http.lastError.ifEmpty { "-" })
                add("Intervaly: POLL_NOW_MS=${ph.POLL_NOW_MS}, RETRY_LAST_IP_MS=${ph.RETRY_LAST_IP_MS}, " +
                    "LOST_AFTER_MS=${ph.LOST_AFTER_MS}, SCAN_AFTER_MS=${ph.SCAN_AFTER_MS}, " +
                    "SCAN_INTERVAL_MS=${ph.SCAN_INTERVAL_MS}, KEEP_TRACK_MS=${ph.KEEP_TRACK_MS}, " +
                    "EMPTY_GRACE_MS=${ph.EMPTY_GRACE_MS}, " +
                    "/now timeout ${ph.NOW_CONNECT_TIMEOUT_MS}/${ph.NOW_READ_TIMEOUT_MS} ms")
                add("Záznam chýb (čas, typ, trvanie výpadku):")
                if (http.events.isEmpty()) add("  žiadne") else http.events.forEach { add("  $it") }
                add("Záloha (TCP): " + tcp.clients.joinToString().ifEmpty { "nič pripojené" } + (tcp.error?.let { " · $it" } ?: ""))
                add("Launcher spustený: $started" + (http.startedTime.takeIf { it.isNotBlank() }?.let { " · hľadanie od $it" } ?: ""))
                add("")
                add("Posledný pád: " + (crash?.lineSequence()?.take(14)?.joinToString("\n") ?: "žiadny"))
            }
            Text(
                lines.joinToString("\n"), fontSize = 13.sp, lineHeight = 18.sp,
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Zavrieť") } },
        dismissButton = { TextButton(onClick = { vm.copyMediaDiagnostics() }) { Text("Kopírovať všetko") } },
    )
}

/**
 * Karta hudby, keď nič nehrá: namiesto prázdneho miesta ukáže najbližšiu pripomienku, súhrn mesiaca
 * a tlačidlo na pustenie hudby (pokračuje posledný prehrávač).
 */
@Composable
private fun IdleMediaCard(vm: LauncherViewModel) {
    val accent = MaterialTheme.colorScheme.primary
    val reminders by vm.car.reminders.collectAsState()
    val fuel by vm.car.fuel.collectAsState()
    val trip by vm.speed.trip.collectAsState()
    val now = System.currentTimeMillis()
    val totalKm = trip.totalM / 1000.0
    // najbližšia pripomienka: najhorší stav, potom najskorší termín
    val next = reminders
        .map { it to CarDataRepository.status(it, now, totalKm) }
        .sortedWith(
            compareByDescending<Pair<Reminder, ReminderStatus>> { it.second.severity.ordinal }
                .thenBy { if (it.first.kind == ReminderKind.DATE) it.first.dueDateMs else Long.MAX_VALUE }
        )
        .firstOrNull()
    val monthKm = remember(trip.startWall, (trip.distanceM / 100).toInt()) { vm.monthKm() }
    val monthCost = remember(fuel) { CarDataRepository.fuelStats(fuel, now).monthCost }
    val skl = java.util.Locale.forLanguageTag("sk-SK")

    Column(Modifier.fillMaxSize().padding(18.dp)) {
        // hudba
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(accent.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.MusicNote, null, tint = accent, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.width(12.dp))
            Text("Nič sa neprehráva", fontSize = 16.sp, color = Palette.TextSecondary, modifier = Modifier.weight(1f))
            Row(
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent)
                    .clickable { vm.playMusic() }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text("Pustiť hudbu", fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }

        Spacer(Modifier.weight(1f))

        // najbližšia pripomienka
        IdleRow(
            label = "Najbližšie",
            onClick = { vm.openCar(1) },
        ) {
            if (next == null) {
                Text("Žiadne pripomienky – pridaj STK, olej…", fontSize = 16.sp, color = Palette.TextSecondary)
            } else {
                Box(Modifier.size(10.dp).clip(CircleShape).background(severityColor(next.second.severity)))
                Spacer(Modifier.width(8.dp))
                Text(
                    "${next.first.name} ${next.second.text}",
                    fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        // tento mesiac
        IdleRow(label = "Tento mesiac", onClick = { vm.openCar(3) }) {
            Text(
                "${monthKm.roundToInt()} km",
                fontSize = 17.sp, fontWeight = FontWeight.Medium,
            )
            if (monthCost > 0) {
                Text(
                    " · ${String.format(skl, "%.0f", monthCost)} € za palivo",
                    fontSize = 17.sp, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (!vm.mediaAccess) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Povoľ prístup k upozorneniam, aby tu bolo vidieť, čo hrá ›",
                fontSize = 13.sp, color = accent, maxLines = 2,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { vm.openNotificationAccess() }.padding(vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun IdleRow(label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(label, fontSize = 12.sp, color = Palette.TextMuted)
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) { content() }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, desc: String, size: Dp, bg: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(bg).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = Color.White, modifier = Modifier.size(size * 0.52f))
    }
}

// ================================================================ palubný počítač

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TripCard(vm: LauncherViewModel, gps: GpsState, hasFix: Boolean, modifier: Modifier) {
    val trip by vm.speed.trip.collectAsState()
    Column(
        modifier
            .clip(RoundedCornerShape(26.dp))
            .background(CardBg)
            .combinedClickable(onClick = { vm.screen = Screen.TRIP }, onLongClick = { vm.resetTrip() })
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Palubný počítač", Palette.TextSecondary)
            Spacer(Modifier.weight(1f))
            Text("Viac ›", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(String.format(SK, "%.1f", trip.distanceM / 1000.0), fontSize = 38.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            Text("km", fontSize = 18.sp, color = Palette.TextSecondary, modifier = Modifier.padding(bottom = 6.dp))
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth()) {
            Stat("Čas jazdy", SpeedRepository.formatDuration(trip.movingMs), Modifier.weight(1f))
            Stat("Priemer", "${trip.avgKmh.roundToInt()} km/h", Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            Stat("Max", "${trip.maxKmh.roundToInt()} km/h", Modifier.weight(1f))
            val alt = gps.altitude
            val dir = gps.bearing
            Stat(
                "Výška · smer",
                (if (alt != null) "${alt.roundToInt()} m" else "– m") +
                    (if (hasFix && dir != null) " · ${headingName(dir)}" else ""),
                Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label, fontSize = 12.sp, color = Palette.TextMuted, maxLines = 1)
        Text(value, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
