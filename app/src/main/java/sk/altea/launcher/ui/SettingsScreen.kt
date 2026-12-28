package sk.altea.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sk.altea.launcher.AA_SLOT
import sk.altea.launcher.KeepBarsHidden
import sk.altea.launcher.LauncherViewModel
import sk.altea.launcher.data.MapStore
import sk.altea.launcher.Screen
import sk.altea.launcher.data.BackupManager
import sk.altea.launcher.data.FoundBackup
import sk.altea.launcher.ui.theme.Accents
import sk.altea.launcher.ui.theme.Palette

@Composable
fun SettingsScreen(
    vm: LauncherViewModel,
    onRequestLocation: () -> Unit,
    onImportMap: () -> Unit,
    onEnableBt: () -> Unit,
    onPickBackupDir: (Boolean) -> Unit,
    onRestoreBackup: () -> Unit,
) {
    LaunchedEffect(Unit) { vm.refreshBackupList() }
    // podstránka „Čo zobrazovať na mape“
    var layersOpen by rememberSaveable { mutableStateOf(false) }
    val leftScroll = rememberScrollState() // mimo podstránky, aby sa po návrate zachovalo posunutie
    vm.restorePending?.let { RestoreConfirm(vm, it.label) }
    vm.restoreList?.let {
        RestorePage(vm, it)
        return
    }
    if (layersOpen) {
        MapLayersPage(vm) { layersOpen = false }
        return
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg0.copy(alpha = 0.98f))
            .blockTouches()
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.screen = Screen.HOME }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Späť")
            }
            Spacer(Modifier.width(8.dp))
            Text("Nastavenia", fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // ---------- vzhľad ----------
            GlassCard(Modifier.weight(1f).fillMaxHeight()) {
                Column(Modifier.fillMaxSize().verticalScroll(leftScroll).padding(20.dp)) {
                    SectionLabel("Vzhľad")
                    Spacer(Modifier.height(14.dp))
                    Text("Farba zvýraznenia", fontSize = 17.sp)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Accents.forEachIndexed { i, a ->
                            val selected = i == vm.accentIndex
                            Box(
                                Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(a.color)
                                    .border(if (selected) 3.dp else 0.dp, Color.White, CircleShape)
                                    .clickable { vm.selectAccent(i) },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) Icon(Icons.Rounded.Check, null, tint = Color.White)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(Accents[vm.accentIndex].name, fontSize = 13.sp, color = Palette.TextSecondary)

                    Spacer(Modifier.height(18.dp))
                    OutlinedTextField(
                        value = vm.carName,
                        onValueChange = vm::updateCarName,
                        label = { Text("Názov auta (horný pás)") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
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
                    Spacer(Modifier.height(10.dp))
                    SwitchRow("24-hodinový čas", null, vm.use24h, vm::updateUse24h)
                    SwitchRow("Zobraziť sekundy", null, vm.showSeconds, vm::updateShowSeconds)
                    SwitchRow(
                        "Celá obrazovka",
                        "Skryje systémové lišty rádia (potiahnutím od okraja sa zobrazia)",
                        vm.fullscreen, vm::updateFullscreen,
                    )
                    BarSettings(vm)

                    Spacer(Modifier.height(18.dp))
                    SectionLabel("Jas displeja")
                    Spacer(Modifier.height(4.dp))
                    SwitchRow(
                        "Jas podľa slnka",
                        "Cez deň ${vm.brightDay} %, v noci ${vm.brightNight} % – plynulo pri súmraku, podľa tvojej polohy",
                        vm.autoBrightness, vm::updateAutoBrightness,
                    )
                    if (vm.autoBrightness) {
                        Text("Cez deň", fontSize = 15.sp, color = Palette.TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        ChoiceRow(listOf(60, 80, 100), vm.brightDay, { "$it %" }, vm::updateBrightDay)
                        Spacer(Modifier.height(10.dp))
                        Text("V noci", fontSize = 15.sp, color = Palette.TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        ChoiceRow(listOf(5, 15, 25, 40, 60), vm.brightNight, { "$it %" }, vm::updateBrightNight)
                        Spacer(Modifier.height(4.dp))
                        ActionRow(
                            Icons.Rounded.BrightnessAuto,
                            "Meniť jas celého rádia",
                            if (vm.canWriteSettings) "Povolené ✓ – platí aj v Android Auto a iných aplikáciách"
                            else "Nepovolené – jas sa mení iba keď je na obrazovke launcher",
                        ) { vm.openWriteSettingsPermission() }
                    }

                    Spacer(Modifier.height(18.dp))
                    SectionLabel("Hudba")
                    Spacer(Modifier.height(4.dp))
                    SwitchRow(
                        "Po naštartovaní pustiť hudbu",
                        "Pokračuje aplikácia, ktorá hrala naposledy (Spotify, YouTube Music…)",
                        vm.resumeMusic, vm::updateResumeMusic,
                    )
                    ActionRow(
                        Icons.Rounded.MusicNote,
                        "Hudobná aplikácia",
                        vm.appFor(1)?.label ?: "Nevybraná – otvorí sa, keď nič nehrá",
                    ) { vm.pickerSlot = 1 }
                    PhoneLinkSettings()
                    ActionRow(
                        Icons.Rounded.ContentCopy,
                        "Diagnostika hudby",
                        "Skopíruje, čo launcher vidí (keď ZLink neukazuje skladbu)",
                    ) { vm.copyMediaDiagnostics() }

                    Spacer(Modifier.height(18.dp))
                    SectionLabel("Upozornenia z mobilu")
                    Spacer(Modifier.height(4.dp))
                    PhoneNotifSettings(vm)

                    Spacer(Modifier.height(18.dp))
                    SectionLabel("Spánková obrazovka")
                    Spacer(Modifier.height(8.dp))
                    Text("Zapnúť po nečinnosti", fontSize = 17.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 1, 2, 5, 10).forEach { min ->
                            val sel = vm.sleepMinutes == min
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (sel) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.07f))
                                    .clickable { vm.updateSleepMinutes(min) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                Text(if (min == 0) "Vyp." else "$min min", fontSize = 15.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Spánok zapneš aj ťuknutím na mesiac v rohu mapy či na hodiny v bočnom paneli.", fontSize = 13.sp, color = Palette.TextSecondary)

                    Spacer(Modifier.height(18.dp))
                    SectionLabel("Offline mapa")
                    Spacer(Modifier.height(6.dp))
                    ActionRow(
                        Icons.Rounded.Map,
                        if (vm.mapAvailable) "Pridať alebo aktualizovať mapy" else "Nahrať mapy",
                        when {
                            vm.mapImporting -> "Nahrávam…"
                            else -> {
                                val missing = MapStore.missing(vm.mapFiles)
                                (if (missing.isEmpty()) "" else "Chýba: ${missing.joinToString()}. ") +
                                    "Vyber súbory .map z USB kľúča alebo Stiahnutých, aj viac naraz"
                            }
                        },
                    ) { onImportMap() }
                    vm.mapFiles.forEach { f ->
                        ActionRow(
                            Icons.Rounded.Delete, "Odstrániť mapu: ${MapStore.labelOf(f.name)}",
                            "Uvoľní ${f.length() shr 20} MB v rádiu",
                        ) { vm.deleteMap(f) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Farba mapy", fontSize = 17.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "Automaticky", 1 to "Svetlá", 2 to "Tmavá").forEach { (mode, label) ->
                            val sel = vm.mapMode == mode
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (sel) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.07f))
                                    .clickable { vm.updateMapMode(mode) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                            ) { Text(label, fontSize = 15.sp) }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Automaticky = tmavá od západu do východu slnka podľa tvojej polohy (funguje offline).",
                        fontSize = 13.sp, color = Palette.TextSecondary,
                    )

                    Spacer(Modifier.height(8.dp))
                    ActionRow(
                        Icons.Rounded.Home,
                        if (vm.home == null) "Nastaviť domov" else "Domov je nastavený – zmeniť",
                        if (vm.home == null) "Uloží aktuálnu polohu. Na mape potom uvidíš čas cesty domov."
                        else "Ťukni, keď si doma, a uloží sa aktuálna poloha",
                    ) { vm.setHomeHere() }
                    if (vm.home != null) {
                        ActionRow(Icons.Rounded.Delete, "Zmazať domov", "Skryje domček a čas cesty domov") { vm.clearHome() }
                    }
                    ActionRow(
                        Icons.Rounded.Layers,
                        "Čo zobrazovať na mape",
                        "Zapnuté ${MAP_LAYERS.count { it.id in vm.mapLayers }} z ${MAP_LAYERS.size} – reštaurácie, vrcholy, názvy…",
                    ) { layersOpen = true }

                    Spacer(Modifier.height(10.dp))
                    SwitchRow(
                        "Otáčať mapu podľa smeru jazdy",
                        "Smer jazdy je vždy hore. Keď je vypnuté, hore je sever.",
                        vm.rotateMap, vm::updateRotateMap,
                    )
                    AutoZoomSettings(vm)
                }
            }

            // ---------- systém ----------
            GlassCard(Modifier.weight(1f).fillMaxHeight()) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
                    SectionLabel("Systém a povolenia")
                    Spacer(Modifier.height(8.dp))
                    ActionRow(
                        Icons.Rounded.NotificationsActive, "Prístup k médiám",
                        if (vm.mediaAccess) "Povolené ✓" else "Nepovolené – potrebné pre widget hudby",
                    ) { vm.openNotificationAccess() }
                    ActionRow(
                        Icons.Rounded.LocationOn, "Poloha (rýchlomer)",
                        if (vm.locationGranted) "Povolené ✓" else "Nepovolené – klepni pre povolenie",
                    ) { if (vm.locationGranted) vm.openLocationSettings() else onRequestLocation() }
                    ActionRow(Icons.Rounded.Home, "Predvolený launcher", "Nastav Polaris ako domovskú obrazovku") {
                        vm.openHomeSettings()
                    }
                    ActionRow(Icons.Rounded.Settings, "Systémové nastavenia", "Nastavenia Androidu v rádiu") {
                        vm.openSystemSettings()
                    }
                    ActionRow(Icons.Rounded.Apps, "Všetky aplikácie", "Zoznam aplikácií nainštalovaných v rádiu") {
                        vm.screen = Screen.APPS
                    }
                    ActionRow(
                        Icons.Rounded.Navigation,
                        "Navigačná aplikácia",
                        (vm.appFor(0)?.label ?: "Nevybraná") + " – spustí sa ťuknutím na čas cesty domov",
                    ) { vm.pickerSlot = 0 }
                    ActionRow(Icons.Rounded.Speed, "Vynulovať palubný počítač", "Alebo podrž kartu palubného počítača") {
                        vm.resetTrip()
                    }
                    Spacer(Modifier.height(14.dp))
                    BackupSection(vm, onPickBackupDir, onRestoreBackup)

                    Spacer(Modifier.height(14.dp))
                    SectionLabel("Android Auto")
                    Spacer(Modifier.height(6.dp))
                    ActionRow(
                        Icons.Rounded.PhoneAndroid,
                        "Aplikácia Android Auto",
                        vm.aaAppInfo()?.label ?: "Nevybraná – vyber ZLink / TLink / AutoKit…",
                    ) { vm.pickerSlot = AA_SLOT }
                    SwitchRow("Spustiť po pripojení cez USB", "Mobil zapojený káblom", vm.aaOnUsb, vm::updateAaOnUsb)
                    SwitchRow(
                        "Spustiť po pripojení cez Bluetooth",
                        "Pre bezdrôtové Android Auto",
                        vm.aaOnBt,
                    ) { on -> if (on) onEnableBt() else vm.updateAaOnBt(false) }
                    SwitchRow("Po odpojení späť na launcher", null, vm.aaReturnHome, vm::updateAaReturnHome)
                    ActionRow(
                        Icons.Rounded.Layers,
                        "Zobrazovať cez iné aplikácie",
                        if (vm.canDrawOverlays()) "Povolené ✓" else "Odporúčané – inak sa Android Auto nemusí spustiť samo",
                    ) { vm.openOverlayPermission() }

                    Spacer(Modifier.height(14.dp))
                    SectionLabel("Tipy", Palette.TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "• Nastavenia otvoríš podržaním hodín v bočnom paneli.\n" +
                            "• Mapou posúvaš prstom, ťuknutím na hodiny zapneš spánok.\n" +
                            "• Ak rádio nemá obrazovku prístupu k upozorneniam, povoľ ho cez ADB:",
                        fontSize = 14.sp, color = Palette.TextSecondary, lineHeight = 20.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "adb shell cmd notification allow_listener sk.altea.launcher/sk.altea.launcher.media.MediaListenerService",
                        fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Color.White,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .padding(10.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("Polaris ${vm.versionName}", fontSize = 12.sp, color = Palette.TextMuted)
                }
            }
        }
    }
}

/** Denná záloha na USB kľúč (5 posledných dní) + obnova. */
@Composable
private fun BackupSection(vm: LauncherViewModel, onPickBackupDir: (Boolean) -> Unit, onRestoreBackup: () -> Unit) {
    val df = java.text.SimpleDateFormat("d.M.yyyy HH:mm", java.util.Locale.forLanguageTag("sk-SK"))
    SectionLabel("Záloha na USB kľúč")
    Spacer(Modifier.height(4.dp))
    SwitchRow(
        "Denná záloha",
        "Raz denne uloží jazdy, tankovanie, pripomienky a nastavenia. Drží ${BackupManager.KEEP} posledných dní.",
        vm.backupEnabled, vm::updateBackupEnabled,
    )
    if (vm.backupDirect) {
        DirectBackupRows(vm, df, onPickBackupDir)
    } else ActionRow(
        Icons.Rounded.Usb,
        if (vm.backupTarget == null) "Vybrať USB kľúč" else "USB kľúč: ${vm.backupTarget}",
        if (vm.backupTarget == null) "Otvor USB kľúč, vytvor priečinok AlteaZaloha, otvor ho a ťukni „Použiť tento priečinok“"
        else "Ťukni pre výber iného kľúča / priečinka",
    ) { onPickBackupDir(true) }
    if (!vm.backupDirect && vm.backupTarget != null) {
        val status = when {
            vm.backupRunning -> "Zálohujem…"
            vm.backupError.isNotEmpty() -> "⚠ ${vm.backupError}"
            vm.backupLastMs > 0 -> "Posledná záloha: ${df.format(java.util.Date(vm.backupLastMs))}"
            else -> "Ešte nezálohované"
        }
        ActionRow(Icons.Rounded.Backup, "Zálohovať teraz", status) { vm.backupNow() }
        val list = vm.backupList
        Text(
            when {
                list == null -> "USB kľúč nie je pripojený"
                list.isEmpty() -> "Na kľúči zatiaľ nie sú zálohy"
                else -> "Na kľúči (${list.size}/${BackupManager.KEEP}): " +
                    list.joinToString(", ") { it.removePrefix(BackupManager.PREFIX).removeSuffix(".zip").split('-').let { p -> "${p[2].toInt()}.${p[1].toInt()}." } }
            },
            fontSize = 13.sp, color = Palette.TextSecondary,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        Spacer(Modifier.height(4.dp))
    }
    ActionRow(
        Icons.Rounded.SettingsBackupRestore,
        "Obnoviť zo zálohy",
        if (vm.backupDirect) "Zoznam záloh z USB kľúča a z pamäte rádia" else
            "Vyber súbor altea_….zip z priečinka ${BackupManager.DIR_NAME} – prepíše súčasné dáta",
    ) { onRestoreBackup() }
}

/** Rádio bez systémového výberu priečinka: kľúč sa hľadá sám, tu je vidno kde je záloha a čo zlyhalo. */
@Composable
private fun DirectBackupRows(vm: LauncherViewModel, df: java.text.SimpleDateFormat, onPickBackupDir: (Boolean) -> Unit) {
    ActionRow(
        Icons.Rounded.Usb,
        "Zálohovať na USB teraz",
        when {
            vm.backupRunning -> "Zálohujem…"
            vm.backupList == null -> "USB kľúč nie je pripojený"
            else -> "USB kľúč je pripojený – nájde sa sám, nič netreba vyberať"
        },
    ) { onPickBackupDir(false) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.05f)).padding(12.dp),
    ) {
        if (vm.backupPath.isEmpty()) {
            Text("Ešte nezálohované", fontSize = 14.sp, color = Palette.TextSecondary)
        } else {
            Text(
                "Posledná záloha ${df.format(java.util.Date(vm.backupLastMs))} – " +
                    if (vm.backupOnUsb) "${vm.backupPlace} ✓" else "iba v pamäti rádia, NIE na USB",
                fontSize = 15.sp, color = if (vm.backupOnUsb) Color.White else Color(0xFFFFB74D),
            )
            Text(vm.backupPath, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Palette.TextSecondary)
            if (vm.backupOnUsb && vm.backupAppFolder) {
                Text(
                    "Android dovolil iba priečinok aplikácie. Pri odinštalovaní Polarisu ho zmaže aj z kľúča – " +
                        "predtým si zálohu skopíruj inam.",
                    fontSize = 13.sp, color = Color(0xFFFFB74D),
                )
            }
        }
        if (vm.backupError.isNotEmpty()) {
            Text("⚠ ${vm.backupError}", fontSize = 14.sp, color = Color(0xFFFFB74D))
            Text("USB sa skúša znova každých 10 minút a po zasunutí kľúča.", fontSize = 13.sp, color = Palette.TextSecondary)
        }
        vm.backupList?.takeIf { it.isNotEmpty() }?.let {
            Text("Na kľúči: ${it.size}/${BackupManager.KEEP} záloh", fontSize = 13.sp, color = Palette.TextSecondary)
        }
        if (vm.backupReport.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text("Posledné hľadanie (povolenie na úložisko: ${if (vm.storageGranted) "áno" else "nie"}):", fontSize = 12.sp, color = Palette.TextMuted)
            Text(vm.backupReport, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Palette.TextMuted)
        }
    }
    if (remember { vm.folderPickerAvailable() }) {
        ActionRow(Icons.Rounded.Folder, "Vybrať priečinok ručne", "Systémový výber priečinka na USB kľúči") { onPickBackupDir(true) }
    }
}

/** Zoznam nájdených záloh (USB aj pamäť rádia) – náhrada systémového výberu súboru. */
@Composable
private fun RestorePage(vm: LauncherViewModel, list: List<FoundBackup>) {
    BackHandler { vm.closeRestoreList() }
    Column(
        Modifier.fillMaxSize().background(Palette.Bg0.copy(alpha = 0.98f)).blockTouches()
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.closeRestoreList() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Späť") }
            Spacer(Modifier.width(8.dp))
            Text("Obnoviť zo zálohy", fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(14.dp))
        GlassCard(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
                if (list.isEmpty()) {
                    Text("Nenašla sa žiadna záloha", fontSize = 20.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Hľadám súbory altea_….zip v priečinku ${BackupManager.DIR_NAME} na USB kľúči a v pamäti rádia. " +
                            "Zasuň kľúč, chvíľu počkaj a skús to znova.",
                        fontSize = 15.sp, color = Palette.TextSecondary,
                    )
                    Spacer(Modifier.height(10.dp))
                    ActionRow(Icons.Rounded.Usb, "Hľadať znova", "") { vm.openRestoreList() }
                }
                list.forEach { b ->
                    val day = b.file.name.removePrefix(BackupManager.PREFIX).removeSuffix(".zip").split('-')
                    ActionRow(
                        if (b.onUsb) Icons.Rounded.Usb else Icons.Rounded.PhoneAndroid,
                        "${day[2].toInt()}.${day[1].toInt()}.${day[0]}",
                        "${b.place} · ${(b.file.length() / 1024).coerceAtLeast(1)} kB · ${b.file.parent}",
                    ) { vm.askRestore(b) }
                }
            }
        }
    }
}

@Composable
private fun RestoreConfirm(vm: LauncherViewModel, label: String) {
    AlertDialog(
        onDismissRequest = { vm.restorePending = null },
        containerColor = Palette.Dialog,
        title = {
            KeepBarsHidden()
            Text("Obnoviť zálohu?")
        },
        text = {
            Text(
                "$label\n\nSúčasné jazdy, tankovania, pripomienky a nastavenia sa prepíšu údajmi zo zálohy. " +
                    "Vrátiť sa to nedá. Launcher sa potom reštartuje.",
                fontSize = 16.sp,
            )
        },
        confirmButton = { TextButton(onClick = { vm.confirmRestore() }) { Text("Prepísať a obnoviť", fontSize = 17.sp) } },
        dismissButton = {
            TextButton(onClick = { vm.restorePending = null }) { Text("Zrušiť", fontSize = 17.sp, color = Palette.TextSecondary) }
        },
    )
}

/** Upozornenia z mobilu: zapnutie, okienka, párovanie. */
@Composable
private fun PhoneNotifSettings(vm: LauncherViewModel) {
    val n = sk.altea.launcher.notif.PhoneNotifs
    val enabled by n.enabled.collectAsState()
    val popups by n.popups.collectAsState()
    val device by n.device.collectAsState()
    val status by n.status.collectAsState()
    var pairing by remember { mutableStateOf(false) }
    SwitchRow("Upozornenia z mobilu", "Zoznam otvoríš zvončekom v bočnom paneli", enabled, n::setEnabled)
    if (enabled) {
        SwitchRow(
            "Okienko pri novom upozornení",
            if (vm.canDrawOverlays()) "Na 5 sekúnd, aj cez Android Auto"
            else "Iba v launcheri – cez Android Auto treba povoliť „Zobrazovať cez iné aplikácie“ (vpravo)",
            popups, n::setPopups,
        )
        NotifSoundSettings()
        ActionRow(
            Icons.Rounded.Link,
            if (device == null) "Spárovať s mobilom" else "Spárované: $device",
            if (device == null) "Potrebné raz – aby správy nemohol čítať nikto iný na tej istej Wi-Fi"
            else status.ifEmpty { "Čakám na spojenie s mobilom" } + " · ťukni pre nové párovanie",
        ) { pairing = true }
        if (device != null) {
            ActionRow(Icons.Rounded.LinkOff, "Zrušiť párovanie", "Upozornenia prestanú chodiť, zoznam ostane") { n.unpair() }
        }
    }
    if (pairing) PairDialog { pairing = false }
}

/** Podstránka nastavení: zaškrtávacie políčka, čo sa má na hlavnej mape zobrazovať. */
@Composable
private fun MapLayersPage(vm: LauncherViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack) // tlačidlo Späť zavrie iba podstránku
    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg0.copy(alpha = 0.98f))
            .blockTouches()
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Späť")
            }
            Spacer(Modifier.width(8.dp))
            Text("Čo zobrazovať na mape", fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(14.dp))
        GlassCard(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
                MapLayersPicker(vm)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MapLayersPicker(vm: LauncherViewModel) {
    val accent = MaterialTheme.colorScheme.primary
    Text(
        "Cesty, obce, mestá a názvy ulíc sú vždy. Menej detailov = prehľadnejšia mapa a rýchlejšie kreslenie.",
        fontSize = 13.sp, color = Palette.TextSecondary,
    )
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            "Len podstatné" to DEFAULT_MAP_LAYERS,
            "Všetko" to MAP_LAYERS.map { it.id }.toSet(),
            "Nič" to emptySet(),
        ).forEach { (label, set) ->
            val sel = vm.mapLayers == set
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (sel) accent.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.07f))
                    .clickable { vm.chooseMapLayers(set) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) { Text(label, fontSize = 14.sp) }
        }
    }
    Spacer(Modifier.height(8.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MAP_LAYERS.forEach { layer ->
            val on = layer.id in vm.mapLayers
            Row(
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (on) accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.05f))
                    .border(1.dp, if (on) accent else Palette.CardBorder, RoundedCornerShape(14.dp))
                    .clickable { vm.toggleMapLayer(layer.id) }
                    .padding(start = 10.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (on) accent else Color.Transparent)
                        .border(2.dp, if (on) accent else Palette.TextMuted, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (on) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(layer.label, fontSize = 15.sp)
                    if (layer.hint.isNotBlank()) Text(layer.hint, fontSize = 12.sp, color = Palette.TextSecondary)
                }
            }
        }
    }
}

/** Rad tlačidiel na výber jednej hodnoty (rovnaký štýl ako výber času spánku). */
@Composable
internal fun <T> ChoiceRow(values: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { v ->
            val sel = v == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (sel) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.07f))
                    .clickable { onPick(v) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) { Text(label(v), fontSize = 15.sp) }
        }
    }
}

@Composable
internal fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onChange(!checked) }
            .padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp)
            subtitle?.let { Text(it, fontSize = 13.sp, color = Palette.TextSecondary) }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                checkedThumbColor = Color.White,
            ),
        )
    }
}

@Composable
internal fun ActionRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(accent.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = accent, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp)
            Text(subtitle, fontSize = 13.sp, color = Palette.TextSecondary)
        }
        Icon(
            Icons.AutoMirrored.Rounded.ArrowForwardIos, null,
            tint = Palette.TextMuted, modifier = Modifier.size(16.dp),
        )
    }
}

/** Nastavenia → Hudba → Skladba z mobilu. Prepínač aj stav čítajú priamo PhoneLink (jediný zdroj pravdy). */
@Composable
private fun PhoneLinkSettings() {
    val link = sk.altea.launcher.media.PhoneLink
    val enabled by link.enabled.collectAsState()
    SwitchRow(
        "Skladba z mobilu (Android Addon)",
        "Rádio sa cez Wi-Fi pýta aplikácie v mobile, čo hrá na Spotify – keď ZLink názov neukáže. Podrž kartu hudby = diagnostika",
        enabled, link::setEnabled,
    )
    if (!enabled) return
    val tcp by link.status.collectAsState()
    val http by sk.altea.launcher.media.PhoneHttp.status.collectAsState()
    val ips = remember(http.scans, http.phoneIp) { link.localAddresses() }
    Text(
        (http.phoneIp?.let { "Mobil: $it" + (http.lastOkTime.takeIf { t -> t.isNotBlank() }?.let { t -> " · odpoveď $t" } ?: "") }
            ?: http.phase.ifBlank { if (http.running) "Hľadám mobil…" else "Spojenie nebeží – reštartuje sa" }) +
            (if (tcp.clients.isEmpty()) "" else "\nZáloha (TCP): " + tcp.clients.joinToString()) +
            (tcp.error?.let { " · chyba: $it" } ?: "") +
            "\nIP rádia: " + ips.joinToString().ifEmpty { "žiadna sieť" },
        fontSize = 13.sp, color = Palette.TextSecondary,
        modifier = Modifier.padding(start = 6.dp, bottom = 6.dp),
    )
    // ručná IP mobilu – uloží sa, keď je platná (súkromný rozsah) alebo prázdna
    val saved by link.manualIp.collectAsState()
    var text by rememberSaveable { mutableStateOf(saved) }
    val valid = link.isValidManualIp(text)
    OutlinedTextField(
        value = text,
        onValueChange = { v ->
            text = v.filter { it.isDigit() || it == '.' }.take(15)
            if (link.isValidManualIp(text) && text.trim() != saved) link.setManualIp(text)
        },
        label = { Text("IP mobilu (nepovinné)") },
        supportingText = {
            Text(
                if (valid) "Prázdne = hľadať automaticky. IP nájdeš v Android Addon → Rádio → Rozhrania (wlan0)."
                else "Zadaj súkromnú IP (192.168.x.x, 10.x.x.x, 172.16–31.x.x)",
            )
        },
        isError = !valid,
        singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal,
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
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
