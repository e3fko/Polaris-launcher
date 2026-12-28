package sk.altea.launcher.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sk.altea.launcher.LauncherViewModel
import sk.altea.launcher.MapOwner
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// tlmené farby – nič jasné, nič biele (šetrí oči v noci)
private val SleepText = Color(0xFF8C8C8C)
private val SleepDim = Color(0xFF4E4E4E)

/**
 * Spánková obrazovka: celá čierna, obrysová mapa okolia na celej ploche (stlmená),
 * hodiny vľavo na tmavom prechode. Ťuknutie kdekoľvek ju zavrie.
 */
@Composable
fun SleepScreen(vm: LauncherViewModel) {
    val now by rememberNow()
    val gps by vm.speed.state.collectAsState()
    val media by vm.media.state.collectAsState()
    val locale = remember { Locale.forLanguageTag("sk-SK") }
    val dateFmt = remember { SimpleDateFormat("EEEE, d. MMMM", locale) }
    val hasFix = gps.fixElapsedMs > 0 && SystemClock.elapsedRealtime() - gps.fixElapsedMs < 5000

    val cal = Calendar.getInstance().apply { timeInMillis = now }
    val h = cal.get(Calendar.HOUR_OF_DAY)
    val m = cal.get(Calendar.MINUTE)
    val time = if (vm.use24h) "%02d:%02d".format(h, m) else "%d:%02d".format(if (h % 12 == 0) 12 else h % 12, m)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // 1) obrysová mapa na celej obrazovke
        // mapa iba keď ju má spánok „pridelenú“ – počas zmiznutia (fade-out) už nebeží (pozri MapOwner)
        if (vm.mapAvailable && vm.mapOwner == MapOwner.SLEEP) {
            OfflineMap(
                files = vm.mapFiles,
                lat = gps.lat,
                lon = gps.lon,
                bearing = gps.bearing,
                hasFix = hasFix,
                follow = true,
                zoom = 14,
                dark = false,
                onUserMove = {},
                onZoomChanged = {},
                modifier = Modifier.fillMaxSize(),
                outline = true,
                heading = if (vm.rotateMap) vm.mapHeading else null,
            )
            // 2) stlmenie celej mapy + tmavý prechod pod hodinami
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.62f)
                    .background(
                        Brush.horizontalGradient(
                            0f to Color.Black,
                            0.55f to Color.Black.copy(alpha = 0.92f),
                            1f to Color.Transparent,
                        )
                    )
            )
        }

        // 3) hodiny
        Column(
            Modifier
                .fillMaxHeight()
                .padding(start = 64.dp, top = 40.dp, bottom = 36.dp),
        ) {
            Spacer(Modifier.weight(1f))
            Text(
                time,
                fontSize = 128.sp,
                fontWeight = FontWeight.Light,
                color = SleepText,
                letterSpacing = (-3).sp,
                maxLines = 1,
            )
            Text(
                dateFmt.format(Date(now)).replaceFirstChar { it.uppercase() },
                fontSize = 22.sp,
                color = SleepDim,
            )
            Spacer(Modifier.height(26.dp))

            if (hasFix && gps.speedKmh > 0f) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(gps.speedKmh.roundToInt().toString(), fontSize = 36.sp, color = SleepText)
                    Spacer(Modifier.width(6.dp))
                    Text("km/h", fontSize = 15.sp, color = SleepDim, modifier = Modifier.padding(bottom = 6.dp))
                }
                Spacer(Modifier.height(12.dp))
            }

            if (media.hasSession && media.title.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth(0.4f)) {
                    Icon(Icons.Rounded.MusicNote, null, tint = SleepDim, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        listOf(media.title, media.artist).filter { it.isNotBlank() }.joinToString(" – "),
                        fontSize = 16.sp, color = SleepDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
        }

        // 4) ťuknutie kdekoľvek = späť (nad mapou, aby dotyk nezachytila ona)
        Box(
            Modifier.fillMaxSize().clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { vm.wake() }
        )
    }
}
