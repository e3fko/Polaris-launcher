package sk.altea.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sk.altea.launcher.LauncherViewModel
import sk.altea.launcher.LocalSystemBars
import sk.altea.launcher.location.AutoZoom
import sk.altea.launcher.notif.NotifSound
import sk.altea.launcher.ui.theme.Palette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val Warning = Color(0xFFFFB74D)

@Composable
private fun Hint(text: String, color: Color = Palette.TextSecondary) =
    Text(text, fontSize = 13.sp, color = color, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))

private fun clock(ms: Long) = if (ms == 0L) "zatiaľ nie" else SimpleDateFormat("H:mm:ss", Locale.ROOT).format(Date(ms))

/** Miesto pre stavový riadok a diagnostika lišty (skrývanie robí SystemBars). */
@Composable
internal fun BarSettings(vm: LauncherViewModel) {
    SwitchRow(
        "Miesto pre stavový riadok",
        "Zapni iba vtedy, keď lišta rádia ostáva hore aj pri zapnutej celej obrazovke. " +
            "Celý Polaris sa posunie pod ňu, takže nezakryje hodiny ani mapu.",
        vm.statusBarSpace, vm::updateStatusBarSpace,
    )
    if (vm.statusBarSpace) {
        Hint("Výška miesta – ak lišta stále niečo prekrýva, zvoľ viac")
        Spacer(Modifier.height(6.dp))
        ChoiceRow(listOf(0, 32, 40, 48, 60), vm.statusBarDp, { if (it == 0) "Podľa systému" else "$it" }, vm::updateStatusBarDp)
        Spacer(Modifier.height(8.dp))
    }
    val bars = LocalSystemBars.current ?: return
    val s by bars.status.collectAsState()
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.05f)).padding(12.dp),
    ) {
        Text("Diagnostika lišty", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Systém hlási lištu: ${if (s.visible) "viditeľná" else "skrytá"}\n" +
                "Hlásená výška: hore ${s.topPx} px, dole ${s.bottomPx} px (zobrazená hore ${s.fullTopPx} px)\n" +
                if (!vm.fullscreen) "Skrývanie je vypnuté – zapni „Celá obrazovka“"
                else "Posledné skrytie: ${clock(s.hiddenAt)}" + (if (s.count > 0) " – ${s.trigger} (spolu ${s.count}×)" else "") +
                    "\nPosledná tichá kontrola: ${clock(s.checkedAt)}",
            fontSize = 13.sp, color = Palette.TextSecondary, lineHeight = 19.sp,
        )
        if (vm.fullscreen) {
            Text(
                "Ak je tu „skrytá“, no lištu hore vidíš, kreslí ju samotné rádio a Android ju skryť nevie – " +
                    "vtedy zapni „Miesto pre stavový riadok“.",
                fontSize = 12.sp, color = Palette.TextMuted,
            )
        }
    }
}

/** Automatické priblíženie mapy: stupeň pre každé pásmo rýchlosti. */
@Composable
internal fun AutoZoomSettings(vm: LauncherViewModel) {
    SwitchRow(
        "Automatické priblíženie podľa rýchlosti",
        "V meste bližšie, na diaľnici ďalej. Keď mapu priblížiš alebo posunieš sám, na 15 sekúnd počká.",
        vm.autoZoom, vm::updateAutoZoom,
    )
    if (!vm.autoZoom) return
    AutoZoom.LABELS.forEachIndexed { i, label ->
        val z = vm.autoZoomLevels[i]
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(label, fontSize = 16.sp, modifier = Modifier.weight(1f))
            ZoomButton(Icons.Rounded.Remove, "ďalej", z > LauncherViewModel.MIN_ZOOM) { vm.updateAutoZoomLevel(i, z - 1) }
            Text("$z", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.width(32.dp))
            ZoomButton(Icons.Rounded.Add, "bližšie", z < LauncherViewModel.MAX_ZOOM) { vm.updateAutoZoomLevel(i, z + 1) }
        }
    }
    Hint("Vyššie číslo = bližší pohľad (${LauncherViewModel.MIN_ZOOM} až ${LauncherViewModel.MAX_ZOOM}).")
    ActionRow(
        Icons.Rounded.RestartAlt, "Obnoviť predvolené priblíženia", AutoZoom.DEFAULTS.joinToString(" · "),
    ) { vm.chooseAutoZoomLevels(AutoZoom.DEFAULTS) }
}

@Composable
private fun ZoomButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val color = if (enabled) Color.White else Palette.TextMuted
    Column(
        Modifier.size(width = 76.dp, height = 60.dp).clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = if (enabled) 0.10f else 0.04f))
            .clickable(enabled = enabled, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(26.dp))
        Text(label, fontSize = 13.sp, color = color)
    }
}

/** Zvuk pri novom upozornení z mobilu. */
@Composable
internal fun NotifSoundSettings() {
    val s by NotifSound.settings.collectAsState()
    val status by NotifSound.status.collectAsState()
    SwitchRow(
        "Zvuk upozornenia", "Zaznie z rádia aj cez Android Auto a aj s vypnutými okienkami",
        s.enabled,
    ) { v -> NotifSound.update { it.copy(enabled = v) } }
    if (!s.enabled) return
    var volume by remember(s.volume) { mutableFloatStateOf(s.volume.toFloat()) }
    Hint("Hlasitosť zvuku ${volume.roundToInt()} % (hlasitosť rádia sa nemení)")
    Slider(
        value = volume,
        onValueChange = { volume = it },
        onValueChangeFinished = { NotifSound.update { it.copy(volume = volume.roundToInt()) } },
        valueRange = 5f..100f,
        modifier = Modifier.padding(horizontal = 6.dp),
    )
    Column(Modifier.padding(horizontal = 6.dp)) {
        ChoiceRow(NotifSound.NAMES.indices.toList(), s.sound, { NotifSound.NAMES[it] }) { v ->
            NotifSound.update { it.copy(sound = v) }
        }
        Spacer(Modifier.height(12.dp))
        Text("Zvukový kanál", fontSize = 15.sp, color = Palette.TextSecondary)
        Spacer(Modifier.height(6.dp))
        ChoiceRow(listOf(true, false), s.mediaChannel, { if (it) "Médiá" else "Upozornenia" }) { v ->
            NotifSound.update { it.copy(mediaChannel = v) }
        }
    }
    val (now, max) = NotifSound.channelVolume(s.mediaChannel)
    Hint(
        if (now == 0) "⚠ Tento kanál má rádio stlmený – prepni na druhý alebo zvýš hlasitosť rádia"
        else "Hlasitosť kanála v rádiu: $now z $max. Ak zvuk nepočuť, vyskúšaj druhý kanál.",
        if (now == 0) Warning else Palette.TextSecondary,
    )
    SwitchRow(
        "Stíšiť hudbu počas zvuku",
        "Ak rádio hudbu namiesto stíšenia zastaví, vypni to – zvuk zaznie cez hudbu",
        s.duck,
    ) { v -> NotifSound.update { it.copy(duck = v) } }
    ActionRow(
        Icons.Rounded.VolumeUp, "Vyskúšať zvuk",
        if (status.isEmpty()) "Prehrá zvolený zvuk" else "Posledný zvuk: $status",
    ) { NotifSound.test() }
}
