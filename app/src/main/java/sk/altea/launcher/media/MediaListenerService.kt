package sk.altea.launcher.media

import android.app.Notification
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
 * Služba "Prístup k upozorneniam".
 * 1) dáva launcheru právo čítať, čo práve hrá (MediaSessionManager)
 * 2) číta pokyny z navigácie, ktoré sa zobrazia na mape
 */
class MediaListenerService : NotificationListenerService() {

    override fun onListenerConnected() = scan()

    override fun onListenerDisconnected() = NavInfo.update(null)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null && sbn.packageName in NavInfo.NAV_PACKAGES) scan()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null && sbn.packageName in NavInfo.NAV_PACKAGES) scan()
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
    }

    private fun parse(sbn: StatusBarNotification): NavInstruction? {
        val ex = sbn.notification?.extras ?: return null
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return null
        return NavInstruction(title.ifEmpty { text }, if (title.isEmpty()) "" else text, sbn.packageName)
    }
}
