package sk.altea.launcher.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class MediaState(
    val hasSession: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val art: ImageBitmap? = null,
    val isPlaying: Boolean = false,
    val durationMs: Long = 0L,
    val packageName: String = "",
    val appLabel: String = "",
)

class MediaRepository(private val context: Context) {

    private val _state = MutableStateFlow(MediaState())
    val state: StateFlow<MediaState> = _state.asStateFlow()

    private val handler = Handler(Looper.getMainLooper())
    private val listenerComponent = ComponentName(context, MediaListenerService::class.java)
    private var sessionManager: MediaSessionManager? = null
    private var controller: MediaController? = null

    private var lastArtSource: Bitmap? = null
    private var lastArt: ImageBitmap? = null
    private val labelCache = HashMap<String, String>()

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { list -> selectController(list) }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onSessionDestroyed() = refresh()
    }

    fun hasAccess(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun start() {
        stop()
        if (!hasAccess()) {
            _state.value = MediaState()
            return
        }
        val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent, handler)
            sessionManager = msm
            selectController(msm.getActiveSessions(listenerComponent))
        } catch (e: SecurityException) {
            _state.value = MediaState()
        }
    }

    fun stop() {
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (_: Exception) {
        }
        sessionManager = null
        controller?.unregisterCallback(callback)
        controller = null
    }

    private fun refresh() {
        val msm = sessionManager ?: return
        try {
            selectController(msm.getActiveSessions(listenerComponent))
        } catch (_: SecurityException) {
        }
    }

    private fun selectController(list: List<MediaController>?) {
        val best = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list?.firstOrNull()
        val current = controller
        if (best != null && current != null && best.sessionToken == current.sessionToken) {
            publish()
            return
        }
        current?.unregisterCallback(callback)
        controller = best
        best?.registerCallback(callback, handler)
        publish()
    }

    private fun publish() {
        val c = controller
        if (c == null) {
            _state.value = MediaState()
            return
        }
        val md = c.metadata
        val pb = c.playbackState

        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: ""
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: ""

        val bmp = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val art = if (bmp != null && bmp === lastArtSource) {
            lastArt
        } else {
            lastArtSource = bmp
            lastArt = bmp?.let { runCatching { downscale(it).asImageBitmap() }.getOrNull() }
            lastArt
        }

        val st = pb?.state
        if (st == PlaybackState.STATE_PLAYING) onPlaying?.invoke(c.packageName)
        _state.value = MediaState(
            hasSession = true,
            title = title,
            artist = artist,
            art = art,
            isPlaying = st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING,
            durationMs = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            packageName = c.packageName,
            appLabel = labelFor(c.packageName),
        )
    }

    private fun labelFor(pkg: String): String = labelCache.getOrPut(pkg) {
        runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
    }

    private fun downscale(src: Bitmap): Bitmap {
        val max = 512
        if (src.width <= max && src.height <= max) return src
        val scale = max.toFloat() / maxOf(src.width, src.height)
        return Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true)
    }

    // ---------- ovládanie ----------

    /** Volané, keď niečo hrá (balík prehrávača) – launcher si pamätá posledný prehrávač. */
    var onPlaying: ((String) -> Unit)? = null

    /**
     * Pokračuj v prehrávaní (po naštartovaní auta). Ak prehrávač ešte beží (pozastavený), stačí play;
     * inak pošle tlačidlo PLAY priamo poslednému prehrávaču (Spotify, YouTube Music, rádiá… to podporujú).
     * @return false, ak nie je komu poslať (vtedy použi [systemPlayKey]).
     */
    fun resume(lastPackage: String?): Boolean {
        val c = controller
        if (c != null && (lastPackage == null || c.packageName == lastPackage)) {
            c.transportControls.play()
            return true
        }
        if (lastPackage == null) return false
        for (action in listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) {
            val i = Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(lastPackage)
                .putExtra(Intent.EXTRA_KEY_EVENT, android.view.KeyEvent(action, android.view.KeyEvent.KEYCODE_MEDIA_PLAY))
            runCatching { context.sendBroadcast(i) }
        }
        return true
    }

    /** Tlačidlo PLAY ako zo slúchadiel/volantu – Android ho doručí aplikácii, ktorá hrala naposledy. */
    fun systemPlayKey() {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return
        for (action in listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) {
            runCatching { am.dispatchMediaKeyEvent(android.view.KeyEvent(action, android.view.KeyEvent.KEYCODE_MEDIA_PLAY)) }
        }
    }

    fun playPause() {
        val c = controller ?: return
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
        else c.transportControls.play()
    }

    fun next() {
        controller?.transportControls?.skipToNext()
    }

    fun previous() {
        controller?.transportControls?.skipToPrevious()
    }

    fun currentPositionMs(): Long {
        val pb = controller?.playbackState ?: return 0L
        var pos = pb.position
        if (pb.state == PlaybackState.STATE_PLAYING && pb.lastPositionUpdateTime > 0) {
            pos += ((SystemClock.elapsedRealtime() - pb.lastPositionUpdateTime) * pb.playbackSpeed).toLong()
        }
        return pos.coerceAtLeast(0L)
    }

    /** Otvorí aplikáciu, ktorá práve hrá. */
    fun openPlayer(): Boolean {
        val c = controller ?: return false
        c.sessionActivity?.let {
            try {
                it.send()
                return true
            } catch (_: Exception) {
            }
        }
        val i = context.packageManager.getLaunchIntentForPackage(c.packageName) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(i) }.isSuccess
    }
}
