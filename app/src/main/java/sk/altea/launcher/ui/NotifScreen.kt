package sk.altea.launcher.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import sk.altea.launcher.KeepBarsHidden
import sk.altea.launcher.LauncherViewModel
import sk.altea.launcher.Screen
import sk.altea.launcher.notif.NotifPopup
import sk.altea.launcher.notif.PhoneNotif
import sk.altea.launcher.notif.PhoneNotifs
import sk.altea.launcher.notif.Popup
import sk.altea.launcher.ui.theme.Palette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.SimpleTimeZone

/** Celá obrazovka so zoznamom upozornení z mobilu. Mazanie platí iba v rádiu. */
@Composable
fun NotifScreen(vm: LauncherViewModel) {
    val list by PhoneNotifs.items.collectAsState()
    val device by PhoneNotifs.device.collectAsState()
    val enabled by PhoneNotifs.enabled.collectAsState()
    var pairing by remember { mutableStateOf(false) }

    // kým je obrazovka naozaj viditeľná, všetko je prečítané a okienka sa neukazujú
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            PhoneNotifs.setScreenOpen(true)
            try {
                awaitCancellation()
            } finally {
                PhoneNotifs.setScreenOpen(false)
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg0)
            .blockTouches()
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.screen = Screen.HOME }, modifier = Modifier.size(56.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Späť", modifier = Modifier.size(30.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text("Upozornenia", fontSize = 28.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (list.isNotEmpty()) {
                Row(
                    Modifier
                        .height(56.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White.copy(alpha = 0.07f))
                        .clickable { PhoneNotifs.deleteAll() }
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.DeleteSweep, null, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Vymazať všetko", fontSize = 18.sp)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (list.isEmpty()) {
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Rounded.NotificationsNone, null, tint = Palette.TextMuted, modifier = Modifier.size(72.dp))
                Spacer(Modifier.height(14.dp))
                Text("Žiadne upozornenia", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    when {
                        !enabled -> "Upozornenia z mobilu sú vypnuté v Nastaveniach."
                        device == null -> "Rádio ešte nie je spárované s mobilom."
                        else -> "Nové upozornenia z mobilu sa ukážu tu."
                    },
                    fontSize = 17.sp, color = Palette.TextSecondary, textAlign = TextAlign.Center,
                )
                if (enabled && device == null) {
                    Spacer(Modifier.height(18.dp))
                    BigButton("Spárovať s mobilom") { pairing = true }
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(list, key = { it.id }) { n -> NotifRow(n, Modifier.animateItem()) }
            }
        }
    }
    if (pairing) PairDialog { pairing = false }
}

@Composable
private fun NotifRow(n: PhoneNotif, modifier: Modifier) {
    GlassCard(modifier.fillMaxWidth(), RoundedCornerShape(22.dp)) {
        Row(Modifier.padding(start = 18.dp, top = 14.dp, bottom = 14.dp, end = 8.dp)) {
            NotifIcon(n, 48.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${n.app} · ${notifTime(n)}", fontSize = 15.sp, color = Palette.TextSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (n.title.isNotEmpty()) Text(n.title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                if (n.text.isNotEmpty()) {
                    Text(n.text, fontSize = 18.sp, lineHeight = 25.sp, color = Color.White.copy(alpha = 0.88f))
                }
            }
            IconButton(onClick = { PhoneNotifs.delete(n.id) }, modifier = Modifier.size(60.dp)) {
                Icon(Icons.Rounded.Delete, "Vymazať", tint = Palette.TextSecondary, modifier = Modifier.size(28.dp))
            }
        }
    }
}

@Composable
private fun NotifIcon(n: PhoneNotif, size: Dp) {
    val version by PhoneNotifs.iconVersion.collectAsState()
    val icon = remember(n.iconId, version) { PhoneNotifs.icon(n) }
    if (icon != null) {
        Image(icon, n.app, Modifier.size(size))
    } else {
        Box(
            Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Notifications, n.app, tint = MaterialTheme.colorScheme.primary) }
    }
}

/** Čas podľa mobilu: dnes „14:05“, inak „20.12. 14:05“. */
private fun notifTime(n: PhoneNotif): String {
    val zone = SimpleTimeZone(n.tz, "mobil")
    fun f(p: String, t: Long) = SimpleDateFormat(p, Locale.ROOT).apply { timeZone = zone }.format(Date(t))
    val today = f("yyyyMMdd", n.ts) == f("yyyyMMdd", System.currentTimeMillis())
    return f(if (today) "HH:mm" else "d.M. HH:mm", n.ts)
}

/** Okienko iba v launcheri – keď chýba povolenie „Zobrazovať cez iné aplikácie“. */
@Composable
fun InAppPopup(vm: LauncherViewModel, modifier: Modifier) {
    val popup by NotifPopup.inApp.collectAsState()
    val p = popup ?: return
    val (app, title, body) = NotifPopup.popupTexts(p)
    val shape = RoundedCornerShape(24.dp)
    Row(
        modifier
            .padding(top = 14.dp)
            .widthIn(max = 560.dp)
            .fillMaxWidth(0.8f)
            .clip(shape)
            .background(Palette.Dialog)
            .border(1.dp, Color.White.copy(alpha = 0.2f), shape)
            .clickable { vm.openNotifications() }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (p is Popup.Single) NotifIcon(p.notif, 48.dp)
        else Icon(Icons.Rounded.Notifications, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(app, fontSize = 14.sp, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (title.isNotEmpty()) {
                Text(title, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (body.isNotEmpty()) Text(body, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun BigButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .height(56.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (enabled) c else c.copy(alpha = 0.3f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
}

/** Jednorazové párovanie: opísanie 6-miestneho kódu z mobilu (vlastná číselnica – klávesnica rádia by zakryla okno). */
@Composable
fun PairDialog(onClose: () -> Unit) {
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        KeepBarsHidden()
        Row(
            Modifier.width(760.dp).clip(RoundedCornerShape(26.dp)).background(Palette.Dialog).padding(24.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("Spárovať s mobilom", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                Text(
                    "1. Mobil musí byť pripojený k rádiu (Android Auto / Wi-Fi).\n" +
                        "2. V mobile otvor Polaris Addon → Upozornenia → „Spárovať rádio“.\n" +
                        "3. Opíš sem 6-miestny kód.",
                    fontSize = 16.sp, lineHeight = 23.sp, color = Palette.TextSecondary,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    code.padEnd(6, '•').chunked(3).joinToString("  "),
                    fontSize = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    if (busy) "Párujem…" else error.orEmpty(),
                    fontSize = 15.sp, color = if (busy) Palette.TextSecondary else Color(0xFFFF7A6B),
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onClose) { Text("Zavrieť", fontSize = 17.sp, color = Palette.TextSecondary) }
                    Spacer(Modifier.width(12.dp))
                    BigButton("Spárovať", enabled = code.length == 6 && !busy) {
                        busy = true
                        scope.launch {
                            error = PhoneNotifs.pair(code)
                            busy = false
                            code = ""
                            if (error == null) onClose()
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("123", "456", "789", " 0<").forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { k ->
                            Box(
                                Modifier
                                    .size(width = 84.dp, height = 68.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(if (k == ' ') Color.Transparent else Color.White.copy(alpha = 0.08f))
                                    .clickable(enabled = k != ' ' && !busy) {
                                        error = null
                                        if (k == '<') code = code.dropLast(1) else if (code.length < 6) code += k
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (k == '<') Icon(Icons.AutoMirrored.Rounded.Backspace, "Zmazať číslicu")
                                else if (k != ' ') Text(k.toString(), fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}
