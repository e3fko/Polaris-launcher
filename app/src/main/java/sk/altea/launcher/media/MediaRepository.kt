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
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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
    /** false = hudba ide cez ZLink / Android Auto z mobilu – tlačidlá prehrávania sa skryjú. */
    val controllable: Boolean = true,
    /** Údaje poslal doplnok Polaris Addon z mobilu (ovládanie ide späť do mobilu). */
    val fromPhone: Boolean = false,
)

/** Skladba z rozhlasového oznámenia „metachanged“ (niektoré prehrávače a prijímače ho posielajú). */
private data class BroadcastMeta(val title: String, val artist: String, val playing: Boolean?, val time: Long)

private const val TAG = "PolarisMedia"

class MediaRepository(private val context: Context) {

    private val _state = MutableStateFlow(MediaState())
    val state: StateFlow<MediaState> = _state.asStateFlow()

    private val handler = Handler(Looper.getMainLooper())
    private val listenerComponent = ComponentName(context, MediaListenerService::class.java)
    private var sessionManager: MediaSessionManager? = null
    private var controller: MediaController? = null
    private var scope: CoroutineScope? = null
    private var broadcastMeta: BroadcastMeta? = null
    private var receiverRegistered = false

    /** Balík aplikácie Android Auto vybranej v nastaveniach (ZLink…) – berie sa ako hudba z mobilu. */
    var projectionPackage: String? = null
        set(v) {
            field = v
            MediaNotifs.projectionPackage = v
        }

    private var lastArtSource: Bitmap? = null
    private var lastArt: ImageBitmap? = null
    private val labelCache = HashMap<String, String>()
    private var lastLog = ""

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { list -> selectController(list) }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onSessionDestroyed() = refresh()
    }

    private val metaReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val ex = intent?.extras ?: return
            val title = (ex.get("track") ?: ex.get("title"))?.toString()?.trim().orEmpty()
            val artist = ex.get("artist")?.toString()?.trim().orEmpty()
            val playing = if (ex.containsKey("playing")) ex.getBoolean("playing") else null
            if (title.isEmpty() && playing == null) return
            val prev = broadcastMeta
            broadcastMeta = BroadcastMeta(
                title.ifEmpty { prev?.title.orEmpty() },
                if (title.isEmpty()) prev?.artist.orEmpty() else artist,
                playing ?: prev?.playing,
                System.currentTimeMillis(),
            )
            publish()
        }
    }

    fun hasAccess(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun start() {
        stop()
        if (!receiverRegistered) {
            val f = IntentFilter().apply { META_ACTIONS.forEach { addAction(it) } }
            runCatching { ContextCompat.registerReceiver(context, metaReceiver, f, ContextCompat.RECEIVER_EXPORTED) }
                .onSuccess { receiverRegistered = true }
        }
        // skladba z mobilu (Polaris Addon) – funguje aj bez prístupu k upozorneniam
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { sc ->
            sc.launch { PhoneLink.track.collect { publish() } }
        }
        if (!hasAccess()) {
            publish()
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
        // hudobné upozornenia (ZLink) -> doplnenie názvu skladby / prepnutie na reláciu z upozornenia
        scope?.launch { MediaNotifs.state.collect { refresh() } }
    }

    fun stop() {
        scope?.cancel()
        scope = null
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
        val all = ArrayList<MediaController>(list.orEmpty())
        // relácie, ktoré nie sú medzi aktívnymi, ale ukazuje ich upozornenie (napr. ZLink)
        for (n in MediaNotifs.state.value) {
            val t = n.token ?: continue
            if (all.none { it.sessionToken == t }) runCatching { all += MediaController(context, t) }
        }
        val best = all.maxByOrNull { score(it) }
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

    /** Hrajúca relácia s názvom skladby má prednosť. */
    private fun score(c: MediaController): Int {
        var s = 0
        val st = c.playbackState?.state
        if (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING) s += 4
        if (metaTitle(c.metadata).isNotEmpty()) s += 2
        if (c.packageName == context.packageName) s -= 10
        return s
    }

    private fun metaTitle(md: MediaMetadata?): String = clean(
        md?.getString(MediaMetadata.METADATA_KEY_TITLE),
        md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
    )

    private fun metaArtist(md: MediaMetadata?): String = clean(
        md?.getString(MediaMetadata.METADATA_KEY_ARTIST),
        md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
        md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
        md?.getString(MediaMetadata.METADATA_KEY_AUTHOR),
        md?.getString(MediaMetadata.METADATA_KEY_ALBUM),
    )

    private fun publish() {
        val c = controller
        val pkg = c?.packageName
        val md = c?.metadata
        val pb = c?.playbackState
        val notifs = MediaNotifs.state.value

        // mobil cez Polaris Addon má prednosť, keď je aktívna relácia ZLinku / Android Auto, alebo keď na rádiu
        // nehrá vlastný prehrávač s názvom skladby (FM, USB…). Skladba z HTTP /now ostáva počas výpadku KEEP_TRACK_MS (30 s).
        val phone = PhoneLink.track.value?.takeIf { !it.viaHttp || PhoneHttp.trackValid() }
        val localTitled = c != null && !isProjectionApp(pkg, projectionPackage) && metaTitle(md).isNotEmpty() &&
            pb?.state.let { it == PlaybackState.STATE_PLAYING || it == PlaybackState.STATE_BUFFERING }
        if (phone != null && !localTitled) {
            publishPhone(phone)
            return
        }

        var title = metaTitle(md)
        var artist = metaArtist(md)
        var bmp: Bitmap? = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        var srcPkg = pkg
        var projection = isProjectionApp(pkg, projectionPackage)

        // chýba názov -> upozornenie tej istej aplikácie, alebo ZLinku (hudba z mobilu)
        if (title.isEmpty() || bmp == null) {
            val n = notifs.firstOrNull { it.packageName == pkg && songTitle(it).isNotEmpty() }
                ?: if (c == null || projection || title.isEmpty()) {
                    notifs.firstOrNull { isProjectionApp(it.packageName, projectionPackage) && songTitle(it).isNotEmpty() }
                } else null
            if (n != null) {
                if (title.isEmpty()) {
                    title = songTitle(n)
                    artist = clean(n.text, n.subText).takeIf { it != title }.orEmpty()
                    srcPkg = n.packageName
                    projection = projection || isProjectionApp(n.packageName, projectionPackage)
                }
                if (bmp == null && (n.packageName == srcPkg)) bmp = n.art
            }
        }
        // stále nič -> rozhlasové „metachanged“ (iba čerstvé)
        val bm = broadcastMeta
        if (title.isEmpty() && bm != null && System.currentTimeMillis() - bm.time < 30 * 60_000L &&
            (c == null || projection)
        ) {
            title = bm.title
            artist = bm.artist
        }

        if (c == null && title.isEmpty()) {
            _state.value = MediaState()
            logOnce("žiadna relácia")
            return
        }
        val art = if (bmp != null && bmp === lastArtSource) {
            lastArt
        } else {
            lastArtSource = bmp
            lastArt = bmp?.let { runCatching { downscale(it).asImageBitmap() }.getOrNull() }
            lastArt
        }

        val st = pb?.state
        if (c != null && st == PlaybackState.STATE_PLAYING) onPlaying?.invoke(c.packageName)
        val playing = if (c == null) bm?.playing ?: true
        else st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING
        val p = srcPkg ?: ""
        _state.value = MediaState(
            hasSession = true,
            title = title,
            artist = artist,
            art = art,
            isPlaying = playing,
            durationMs = if (projection) 0L else md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            packageName = p,
            appLabel = labelFor(p),
            controllable = c != null && !projection,
        )
        logOnce("zdroj=$p ($pkg) projekcia=$projection názov='$title' interpret='$artist' obrázok=${art != null}")
    }

    private fun publishPhone(t: PhoneTrack) {
        _state.value = MediaState(
            hasSession = true,
            title = t.title,
            artist = t.artist,
            art = t.art,
            isPlaying = t.playing,
            durationMs = t.durationMs,
            packageName = t.pkg,
            appLabel = "${t.app} · mobil",
            controllable = true,
            fromPhone = true,
        )
        logOnce("mobil ${t.device}: ${t.app} '${t.title}' / '${t.artist}' hrá=${t.playing} obrázok=${t.art != null}")
    }

    private fun logOnce(msg: String) {
        if (msg != lastLog) {
            lastLog = msg
            Log.i(TAG, msg)
        }
    }

    /** Názov skladby z upozornenia – nie „ZLink beží“, „Pripojené“ a pod. */
    private fun songTitle(n: MediaNotif): String {
        val t = clean(n.title)
        if (t.isEmpty()) return ""
        val l = t.lowercase()
        if (t.equals(labelFor(n.packageName), ignoreCase = true)) return ""
        if (STATUS_WORDS.any { l.contains(it) }) return ""
        return t
    }

    /** Prvý neprázdny text, ktorý nie je zástupný („Unknown“, „Neznámy zdroj“…). */
    private fun clean(vararg v: String?): String =
        v.asSequence().map { it?.trim().orEmpty() }.firstOrNull { it.isNotEmpty() && !isPlaceholder(it) }.orEmpty()

    private fun isPlaceholder(s: String): Boolean {
        val l = s.lowercase()
        return l.contains("unknown") || l.contains("neznám") || l.contains("未知") ||
            l == "-" || l == "null" || l == "<unknown>"
    }

    /** Text na kopírovanie – čo launcher vidí (pomôže, keď ZLink neukazuje skladbu). */
    fun diagnostics(): String = buildString {
        appendLine("Prístup k upozorneniam: ${hasAccess()}")
        appendLine("Aplikácia Android Auto: ${projectionPackage ?: "-"}")
        val sessions = runCatching {
            (context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager).getActiveSessions(listenerComponent)
        }.getOrElse { emptyList() }
        appendLine()
        appendLine("Relácie (${sessions.size}):")
        for (c in sessions) {
            appendLine("• ${c.packageName} stav=${c.playbackState?.state} akcie=${c.playbackState?.actions}")
            val md = c.metadata
            md?.keySet()?.sorted()?.forEach { k ->
                val v = runCatching { md.getText(k)?.toString() }.getOrNull()
                    ?: runCatching { md.getBitmap(k)?.let { "[obrázok ${it.width}×${it.height}]" } }.getOrNull()
                    ?: runCatching { md.getLong(k).toString() }.getOrNull()
                appendLine("    ${k.removePrefix("android.media.metadata.")} = $v")
            }
            c.queueTitle?.let { appendLine("    queueTitle = $it") }
        }
        val notifs = MediaNotifs.state.value
        appendLine()
        appendLine("Hudobné upozornenia (${notifs.size}):")
        for (n in notifs) {
            appendLine("• ${n.packageName} '${n.title}' / '${n.text}' / '${n.subText}' obrázok=${n.art != null} relácia=${n.token != null}")
        }
        broadcastMeta?.let { appendLine(); appendLine("Oznámenie metachanged: '${it.title}' / '${it.artist}' hrá=${it.playing}") }
        appendLine()
        val s = state.value
        appendLine("Zobrazené: ${s.appLabel} '${s.title}' / '${s.artist}' obrázok=${s.art != null} ovládanie=${s.controllable} z mobilu=${s.fromPhone}")
        appendLine()
        append(PhoneLink.diagnostics())
        appendLine("Launcher spustený: ${java.text.SimpleDateFormat("d.M. HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date(PhoneLink.startedAtWall))}, reštartov spojenia: ${PhoneLink.restarts}")
        appendLine("Posledný pád: ${sk.altea.launcher.CrashLog.readLast(context)?.lineSequence()?.take(20)?.joinToString("\n") ?: "žiadny"}")
        appendLine()
        appendLine("Všetky upozornenia:")
        append(MediaNotifs.dumpAll())
        appendLine()
        appendLine("Nainštalované projekčné aplikácie:")
        val launchable = runCatching {
            context.packageManager.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0,
            ).map { it.activityInfo.packageName }.distinct()
        }.getOrElse { emptyList() }
        val proj = launchable.filter { isProjectionApp(it, projectionPackage) }
        if (proj.isEmpty()) appendLine("  (žiadna podľa názvu) – všetky: ${launchable.sorted().joinToString()}")
        else proj.forEach { appendLine("• $it (${labelFor(it)})") }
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
        if (state.value.fromPhone) {
            PhoneLink.command("play")
            return true
        }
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
        if (state.value.fromPhone) return PhoneLink.command(if (state.value.isPlaying) "pause" else "play")
        val c = controller ?: return
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
        else c.transportControls.play()
    }

    fun next() {
        if (state.value.fromPhone) return PhoneLink.command("next")
        controller?.transportControls?.skipToNext()
    }

    fun previous() {
        if (state.value.fromPhone) return PhoneLink.command("prev")
        controller?.transportControls?.skipToPrevious()
    }

    fun currentPositionMs(): Long {
        if (state.value.fromPhone) return PhoneLink.track.value?.positionNow() ?: 0L
        val pb = controller?.playbackState ?: return 0L
        var pos = pb.position
        if (pb.state == PlaybackState.STATE_PLAYING && pb.lastPositionUpdateTime > 0) {
            pos += ((SystemClock.elapsedRealtime() - pb.lastPositionUpdateTime) * pb.playbackSpeed).toLong()
        }
        return pos.coerceAtLeast(0L)
    }

    /** Otvorí aplikáciu, ktorá práve hrá. */
    fun openPlayer(): Boolean {
        if (state.value.fromPhone) return false // VM otvorí aplikáciu Android Auto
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

private val STATUS_WORDS = listOf(
    "running", "connected", "connecting", "beží", "pripojen", "spusten", "waiting", "čaká", "usb", "bluetooth",
    "android auto", "carplay", "tap to", "ťukni",
)

private val META_ACTIONS = listOf(
    "com.android.music.metachanged",
    "com.android.music.playstatechanged",
    "com.spotify.music.metadatachanged",
    "com.spotify.music.playbackstatechanged",
    "com.zjinnova.zlink.metachanged",
    "com.miui.player.metachanged",
    "com.htc.music.metachanged",
    "com.sec.android.app.music.metachanged",
)
