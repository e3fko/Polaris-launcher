package sk.altea.launcher.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap

data class AppInfo(
    val label: String,
    val packageName: String,
    val activityName: String,
    val icon: ImageBitmap,
) {
    val key: String get() = "$packageName/$activityName"
}

object AppRepository {
    private const val ICON_PX = 144

    /**
     * Predvolené aplikácie pre bočný panel, sloty 0..3.
     * 0 = navigácia, 1 = hudba, 2 = telefón (BT), 3 = obľúbená (rádio).
     * Obsahuje aj balíky typické pre čínske rádiá (FYT / SYU, MTCD / Microntek).
     */
    private val DEFAULT_CANDIDATES = listOf(
        listOf("com.google.android.apps.maps", "cz.seznam.mapy", "net.osmand.plus", "net.osmand", "com.waze", "com.sygic.aura"),
        listOf("com.spotify.music", "com.google.android.apps.youtube.music", "com.syu.music", "com.microntek.music", "com.android.music", "deezer.android.app"),
        listOf("com.syu.bt", "com.microntek.bluetooth", "com.fyt.bt", "com.google.android.dialer", "com.android.dialer"),
        listOf("com.syu.radio", "com.microntek.radio", "com.android.fmradio", "com.caf.fmradio"),
    )

    fun load(context: Context): List<AppInfo> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return query(pm, intent).asSequence()
            .filter { it.activityInfo.packageName != context.packageName }
            .mapNotNull { ri ->
                runCatching {
                    AppInfo(
                        label = ri.loadLabel(pm).toString(),
                        packageName = ri.activityInfo.packageName,
                        activityName = ri.activityInfo.name,
                        icon = ri.loadIcon(pm).toBitmap(ICON_PX, ICON_PX).asImageBitmap(),
                    )
                }.getOrNull()
            }
            .distinctBy { it.key }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    fun launch(context: Context, app: AppInfo): Boolean = try {
        val i = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(app.packageName, app.activityName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        context.startActivity(i)
        true
    } catch (e: Exception) {
        false
    }

    fun defaultFor(context: Context, slot: Int, apps: List<AppInfo>): AppInfo? {
        val candidates = DEFAULT_CANDIDATES.getOrNull(slot) ?: return null
        for (pkg in candidates) {
            apps.firstOrNull { it.packageName == pkg }?.let { return it }
        }
        val fallback = when (slot) {
            0 -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q="))
            1 -> Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
            2 -> Intent(Intent.ACTION_DIAL)
            else -> null
        } ?: return null
        val pkg = runCatching { resolvePackage(context.packageManager, fallback) }.getOrNull() ?: return null
        return apps.firstOrNull { it.packageName == pkg }
    }

    @Suppress("DEPRECATION")
    private fun query(pm: PackageManager, intent: Intent): List<ResolveInfo> =
        if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            pm.queryIntentActivities(intent, 0)
        }

    @Suppress("DEPRECATION")
    private fun resolvePackage(pm: PackageManager, intent: Intent): String? {
        val ri = if (Build.VERSION.SDK_INT >= 33) {
            pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
        } else {
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }
        return ri?.activityInfo?.packageName
    }
}
