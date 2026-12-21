package sk.altea.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import sk.altea.launcher.AA_SLOT
import sk.altea.launcher.KeepBarsHidden
import sk.altea.launcher.LauncherViewModel
import sk.altea.launcher.MapOwner
import sk.altea.launcher.Screen
import sk.altea.launcher.SystemBars
import sk.altea.launcher.ui.theme.Palette

/** Pauza medzi zničením jednej mapy a vytvorením druhej (vlákna Mapsforge sa zastavujú až ~400 ms). */
private const val MAP_HANDOFF_MS = 500L

@Composable
fun LauncherRoot(
    vm: LauncherViewModel,
    onRequestLocation: () -> Unit,
    onImportMap: () -> Unit,
    onExportTrips: () -> Unit,
    onEnableBt: () -> Unit,
    onPickBackupDir: (Boolean) -> Unit,
    onRestoreBackup: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary

    // Launcher sa nikdy nezavrie tlačidlom Späť – iba zatvorí prekrytia.
    BackHandler(enabled = true) { if (vm.screen == Screen.SLEEP) vm.wake() else vm.goHome() }

    // Odovzdanie mapy medzi domovskou obrazovkou a spánkom: najprv sa stará mapa úplne zničí (NONE),
    // až potom sa vytvorí nová. Inak by na chvíľu bežali dve mapy naraz a miešali by sa im dlaždice.
    val sleeping = vm.screen == Screen.SLEEP
    LaunchedEffect(sleeping) {
        val target = if (sleeping) MapOwner.SLEEP else MapOwner.MAIN
        if (vm.mapOwner != target) {
            vm.mapOwner = MapOwner.NONE
            delay(MAP_HANDOFF_MS)
            vm.mapOwner = target
        }
    }

    // automatický spánok po X minútach bez dotyku (iba z domovskej obrazovky)
    LaunchedEffect(vm.activityTick, vm.sleepMinutes, vm.screen) {
        if (vm.sleepMinutes > 0 && vm.screen == Screen.HOME && vm.pickerSlot == null) {
            delay(vm.sleepMinutes * 60_000L)
            vm.goSleep()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                // každý dotyk (bez jeho spotrebovania) = aktivita používateľa
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        vm.onUserActivity()
                    }
                }
            }
            .background(Brush.verticalGradient(listOf(Palette.Bg1, Palette.Bg0)))
            .drawBehind {
                // jemná farebná žiara v rohoch podľa zvolenej farby
                val r1 = size.width * 0.55f
                val c1 = Offset(size.width * 0.12f, 0f)
                drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.20f), Color.Transparent), c1, r1), r1, c1)
                val r2 = size.width * 0.40f
                val c2 = Offset(size.width, size.height)
                drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.10f), Color.Transparent), c2, r2), r2, c2)
            },
    ) {
        // Rádio má stavový riadok skrytý, no aj tak hlási jeho výšku -> bez tejto úpravy ostal hore prázdny pás.
        // „Miesto pre stavový riadok“ je preto pevná výška, nezávislá od toho, čo systém práve hlási.
        val context = LocalContext.current
        val reserved = SystemBars.reservedTop(context, vm.statusBarSpace, vm.statusBarDp)
        val insets = WindowInsets.safeDrawing.exclude(WindowInsets.statusBars).union(WindowInsets(top = reserved))
        Box(Modifier.fillMaxSize().windowInsetsPadding(insets)) {
            HomeScreen(vm, onImportMap)

            AnimatedVisibility(
                visible = vm.screen == Screen.APPS,
                enter = fadeIn() + slideInVertically { it / 10 },
                exit = fadeOut() + slideOutVertically { it / 10 },
            ) {
                AppDrawer(vm)
            }

            AnimatedVisibility(
                visible = vm.screen == Screen.TRIP,
                enter = fadeIn() + slideInVertically { it / 10 },
                exit = fadeOut() + slideOutVertically { it / 10 },
            ) {
                TripScreen(vm)
            }

            AnimatedVisibility(
                visible = vm.screen == Screen.CAR,
                enter = fadeIn() + slideInVertically { it / 10 },
                exit = fadeOut() + slideOutVertically { it / 10 },
            ) {
                CarScreen(vm, onExportTrips)
            }

            AnimatedVisibility(
                visible = vm.screen == Screen.SLEEP,
                enter = fadeIn(tween(800)),
                exit = fadeOut(tween(300)),
            ) {
                SleepScreen(vm)
            }

            AnimatedVisibility(
                visible = vm.screen == Screen.SETTINGS,
                enter = fadeIn() + slideInVertically { it / 10 },
                exit = fadeOut() + slideOutVertically { it / 10 },
            ) {
                SettingsScreen(vm, onRequestLocation, onImportMap, onEnableBt, onPickBackupDir, onRestoreBackup)
            }

            AnimatedVisibility(
                visible = vm.screen == Screen.NOTIFS,
                enter = fadeIn() + slideInVertically { it / 10 },
                exit = fadeOut() + slideOutVertically { it / 10 },
            ) {
                NotifScreen(vm)
            }

            InAppPopup(vm, Modifier.align(Alignment.TopCenter))
        }

        vm.lastCrash?.let { text ->
            Dialog(onDismissRequest = { vm.dismissCrash() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                KeepBarsHidden()
                Column(
                    Modifier
                        .fillMaxWidth(0.85f)
                        .fillMaxHeight(0.85f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Palette.Dialog)
                        .padding(22.dp),
                ) {
                    Text("Launcher naposledy spadol", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Skopíruj tento záznam a pošli ho, podľa neho sa chyba opraví.",
                        fontSize = 14.sp, color = Palette.TextSecondary,
                    )
                    Spacer(Modifier.height(12.dp))
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.Black.copy(alpha = 0.4f))
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                    ) {
                        Text(text, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Palette.TextSecondary)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { vm.dismissCrash() }) { Text("Zavrieť", color = Palette.TextSecondary, fontSize = 16.sp) }
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { vm.copyCrash() }) {
                            Text("Kopírovať", color = MaterialTheme.colorScheme.primary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        vm.pickerSlot?.takeIf { it == AA_SLOT }?.let {
            AppPickerDialog(
                title = "Vyber aplikáciu Android Auto v rádiu",
                apps = vm.apps,
                selectedKey = vm.aaApp,
                onPick = {
                    vm.chooseAaApp(it.key)
                    vm.pickerSlot = null
                },
                onClear = {
                    vm.chooseAaApp(null)
                    vm.pickerSlot = null
                },
                onDismiss = { vm.pickerSlot = null },
            )
        }
        vm.pickerSlot?.takeIf { it != AA_SLOT }?.let { slot ->
            AppPickerDialog(
                title = "Vyber aplikáciu – ${vm.slotName(slot)}",
                apps = vm.apps,
                selectedKey = vm.dock[slot],
                onPick = {
                    vm.setDock(slot, it.key)
                    vm.pickerSlot = null
                },
                onClear = {
                    vm.setDock(slot, null)
                    vm.pickerSlot = null
                },
                onDismiss = { vm.pickerSlot = null },
            )
        }
    }
}
