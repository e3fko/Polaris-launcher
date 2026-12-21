package sk.altea.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import sk.altea.launcher.KeepBarsHidden
import sk.altea.launcher.LauncherViewModel
import sk.altea.launcher.Screen
import sk.altea.launcher.data.AppInfo
import sk.altea.launcher.ui.theme.Palette

/** Zásuvka so všetkými aplikáciami. Dlhé podržanie = detail aplikácie. */
@Composable
fun AppDrawer(vm: LauncherViewModel) {
    var query by remember { mutableStateOf("") }
    val list = remember(vm.apps, query) {
        if (query.isBlank()) vm.apps else vm.apps.filter { it.label.contains(query.trim(), ignoreCase = true) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg0.copy(alpha = 0.97f))
            .blockTouches()
            .padding(horizontal = 24.dp, vertical = 18.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Aplikácie", fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(24.dp))
            SearchField(query, { query = it }, Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            IconButton(onClick = { vm.screen = Screen.HOME }) {
                Icon(Icons.Rounded.Close, "Zavrieť", modifier = Modifier.width(30.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "${list.size} aplikácií · podrž ikonu pre detail aplikácie",
            fontSize = 13.sp, color = Palette.TextMuted,
        )
        Spacer(Modifier.height(8.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(116.dp),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(list, key = { it.key }) { app ->
                AppTile(app, onClick = { vm.launch(app) }, onLongClick = { vm.openAppInfo(app) })
            }
        }
    }
}

/** Výber aplikácie pre slot v docku. */
@Composable
fun AppPickerDialog(
    title: String,
    apps: List<AppInfo>,
    selectedKey: String?,
    onPick: (AppInfo) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val list = remember(apps, query) {
        if (query.isBlank()) apps else apps.filter { it.label.contains(query.trim(), ignoreCase = true) }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        KeepBarsHidden()
        Column(
            Modifier
                .fillMaxWidth(0.82f)
                .fillMaxHeight(0.88f)
                .clip(RoundedCornerShape(28.dp))
                .background(Palette.Dialog)
                .padding(20.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = onClear) {
                    Text("Vyprázdniť", color = MaterialTheme.colorScheme.primary)
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "Zavrieť") }
            }
            Spacer(Modifier.height(10.dp))
            SearchField(query, { query = it }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            Box(Modifier.weight(1f)) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(108.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(list, key = { it.key }) { app ->
                        AppTile(app, onClick = { onPick(app) }, selected = app.key == selectedKey, iconSize = 52.dp)
                    }
                }
            }
        }
    }
}
