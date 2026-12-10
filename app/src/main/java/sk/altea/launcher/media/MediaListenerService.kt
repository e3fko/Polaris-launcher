package sk.altea.launcher.media

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.media.session.MediaSession
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Pokyn z navigácie, napr. title = "300 m", text = "Hlavná ulica". */
data class NavInstruction(val title: String, val text: String, val packageName: String)

/** Pokyny čítané z upozornení navigačných aplikácií (Google Mapy, Mapy.com, Waze, OsmAnd…). */
object NavInfo {
    val NAV_PACKAGES = setOf(
        "com.google.android.apps.maps",
        "cz.seznam.mapy",
        "com.waze",
        "net.osmand",
        "net.osmand.plus",
        "com.sygic.aura",
    )

    private val _state = MutableStateFlow<NavInstruction?>(null)
    val state: StateFlow<NavInstruction?> = _state.asStateFlow()

    internal fun update(v: NavInstruction?) {
        _state.value = v
    }
}

/**
 * Hudobné upozornenie (prehrávač alebo ZLink / Android Auto prijímač v rádiu). ZLink často nedáva názov skladby
 * do MediaSession, ale ukazuje ho v upozornení – odtiaľ ho launcher prečíta aj s obrázkom albumu.
 */
data class MediaNotif(
    val packageName: String,
    val title: String,
    val text: String,
    val subText: String,
    val art: Bitmap?,
    val token: MediaSession.Token?,
    val postTime: Long,
    val ongoing: Boolean,
)

object MediaNotifs {
    /** Aplikácia Android Auto vybraná v nastaveniach (aj keď sa nevolá ako ZLink). */
    @Volatile
    var projectionPackage: String? = null

    private val _state = MutableStateFlow<List<MediaNotif>>(emptyList())
    val state: StateFlow<List<MediaNotif>> = _state.asStateFlow()

    internal fun update(v: List<MediaNotif>) {
        _state.value = v
    }

    @Volatile
    internal var service: java.lang.ref.WeakReference<MediaListenerService>? = null

    /** Všetky aktívne upozornenia (bez filtra) – pre diagnostiku, keď ZLink skladbu neukáže. */
    fun dumpAll(): String {
        val s = service?.get() ?: return "  (služba upozornení nie je pripojená)\n"
        val list = runCatching { s.activeNotifications }.getOrNull() ?: return "  (nedá sa prečítať)\n"
        return buildString {
            for (sbn in list) {
                val n = sbn.notification ?: continue
                val ex = n.extras
                fun t(k: String) = runCatching { ex?.getCharSequence(k)?.toString() }.getOrNull()?.take(60) ?: ""
                append("• ${sbn.packageName} kat=${n.category} trvalé=${sbn.isOngoing} ")
                append("relácia=${ex?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true} ")
                append("štýl=${ex?.getString(Notification.EXTRA_TEMPLATE)?.substringAfterLast('$')} ")
                append("vlastnéView=${n.contentView != null || n.bigContentView != null}\n")
                append("    '${t(Notification.EXTRA_TITLE)}' / '${t(Notification.EXTRA_TEXT)}' / '${t(Notification.EXTRA_SUB_TEXT)}'\n")
            }
            if (list.isEmpty()) append("  (žiadne)\n")
        }
    }
}

/** ZLink, CarPlay/Android Auto prijímače a podobné aplikácie, cez ktoré hrá hudba z mobilu. */
fun isProjectionApp(pkg: String?, extra: String? = null): Boolean {
    if (pkg.isNullOrEmpty()) return false
    if (extra != null && pkg == extra) return true
    val p = pkg.lowercase()
    return PROJECTION_HINTS.any { p.contains(it) }
}

private val PROJECTION_HINTS = listOf(
    "zlink", "zjinnova", "carlink", "autokit", "carplay", "tlink", "easyconn", "androidauto",
    "com.google.android.projection", "ucarlink", "boxtoplay", "carbit",
)

/**
 * Služba "Prístup k upozorneniam".
 * 1) dáva launcheru právo čítať, čo práve hrá (MediaSessionManager)
 * 2) číta pokyny z navigácie, ktoré sa zobrazia na mape
 * 3) číta hudobné upozornenia (ZLink – názov skladby a obrázok, keď ich nie je v MediaSession)
 */
class MediaListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        MediaNotifs.service = java.lang.ref.WeakReference(this)
        scan()
    }

    override fun onListenerDisconnected() {
        MediaNotifs.service = null
        NavInfo.update(null)
        MediaNotifs.update(emptyList())
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null && isInteresting(sbn)) scan()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null && (isInteresting(sbn) || MediaNotifs.state.value.any { it.packageName == sbn.packageName })) scan()
    }

    private fun isInteresting(sbn: StatusBarNotification): Boolean =
        sbn.packageName in NavInfo.NAV_PACKAGES || isMedia(sbn)

    private fun isMedia(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification ?: return false
        return isProjectionApp(sbn.packageName, MediaNotifs.projectionPackage) ||
            n.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true ||
            n.category == Notification.CATEGORY_TRANSPORT
    }

    private fun scan() {
        val list = try {
            activeNotifications
        } catch (_: Exception) {
            null
        } ?: return
        val nav = list.asSequence()
            .filter { it.packageName in NavInfo.NAV_PACKAGES && it.isOngoing }
            .mapNotNull { parse(it) }
            .firstOrNull()
        NavInfo.update(nav)

        MediaNotifs.update(
            list.asSequence()
                .filter { it.packageName != packageName && isMedia(it) }
                .mapNotNull { parseMedia(it) }
                .sortedByDescending { it.postTime }
                .toList()
        )
    }

    private fun parse(sbn: StatusBarNotification): NavInstruction? {
        val ex = sbn.notification?.extras ?: return null
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return null
        return NavInstruction(title.ifEmpty { text }, if (title.isEmpty()) "" else text, sbn.packageName)
    }

    @Suppress("DEPRECATION")
    private fun parseMedia(sbn: StatusBarNotification): MediaNotif? {
        val n = sbn.notification ?: return null
        val ex = n.extras ?: return null
        val title = (ex.getCharSequence(Notification.EXTRA_TITLE) ?: ex.getCharSequence(Notification.EXTRA_TITLE_BIG))
            ?.toString()?.trim().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_TEXT) ?: ex.getCharSequence(Notification.EXTRA_BIG_TEXT))
            ?.toString()?.trim().orEmpty()
        val sub = ex.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val token = runCatching {
            if (Build.VERSION.SDK_INT >= 33) ex.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
            else ex.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION)
        }.getOrNull()
        if (title.isEmpty() && text.isEmpty() && token == null) return null
        return MediaNotif(sbn.packageName, title, text, sub, largeArt(n), token, sbn.postTime, sbn.isOngoing)
    }

    @Suppress("DEPRECATION")
    private fun largeArt(n: Notification): Bitmap? = runCatching {
        val ex = n.extras
        (ex.get(Notification.EXTRA_PICTURE) as? Bitmap)
            ?: (ex.get(Notification.EXTRA_LARGE_ICON_BIG) as? Bitmap)
            ?: (ex.get(Notification.EXTRA_LARGE_ICON) as? Bitmap)
            ?: n.largeIcon
            ?: n.getLargeIcon()?.let { iconBitmap(it) }
            ?: (ex.get(Notification.EXTRA_LARGE_ICON) as? Icon)?.let { iconBitmap(it) }
    }.getOrNull()

    private fun iconBitmap(icon: Icon): Bitmap? = runCatching {
        val d = icon.loadDrawable(this) ?: return null
        if (d is BitmapDrawable) return d.bitmap
        val w = d.intrinsicWidth.takeIf { it > 0 } ?: 256
        val h = d.intrinsicHeight.takeIf { it > 0 } ?: 256
        val b = Bitmap.createBitmap(w.coerceAtMost(512), h.coerceAtMost(512), Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        d.setBounds(0, 0, c.width, c.height)
        d.draw(c)
        b
    }.getOrNull()
}
