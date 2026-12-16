package sk.altea.launcher.media

import android.content.Context
import android.graphics.BitmapFactory
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList

/** Skladba, ktorú poslal doplnok „Polaris Addon“ z mobilu (Spotify…). */
data class PhoneTrack(
    val device: String,
    val pkg: String,
    val app: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val positionMs: Long,
    val playing: Boolean,
    val speed: Float,
    /** SystemClock.elapsedRealtime() prijatia – od neho sa dopočítava pozícia. */
    val receivedAt: Long,
    val artId: String,
    val art: ImageBitmap?,
    /** true = z HTTP odpovede /now (rádio sa pýta mobilu), false = mobil sa pripojil cez TCP (záloha). */
    val viaHttp: Boolean = false,
) {
    fun positionNow(): Long {
        var p = positionMs
        if (playing) p += ((SystemClock.elapsedRealtime() - receivedAt) * speed).toLong()
        if (durationMs > 0) p = p.coerceAtMost(durationMs)
        return p.coerceAtLeast(0L)
    }
}

data class PhoneLinkStatus(
    val running: Boolean = false,
    /** „Pixel 7 (192.168.43.120)“ pripojených mobilov. */
    val clients: List<String> = emptyList(),
    val error: String? = null,
)

/**
 * Prijímač pre mobilnú aplikáciu **Polaris Addon** (repozitár e3fko/android_auto_addon).
 *
 * ZLink / Android Auto prijímač nedáva launcheru názov skladby, preto ho posiela mobil cez Wi‑Fi:
 * - TCP [TCP_PORT] – riadky JSON (UTF‑8, každá správa končí `\n`):
 *   mobil → rádio: `hello`, `state` (názov, interpret, dĺžka, pozícia, hrá), `art` (JPEG v base64), `ping`;
 *   rádio → mobil: `hello`, `cmd` (`toggle` / `play` / `pause` / `next` / `prev`), `ping`.
 * - UDP [DISCOVERY_PORT] – rádio počúva `{"t":"discover"}` a odpovedá majákom;
 *   zároveň každé 2 s vysiela maják `{"t":"polaris",…}` na všetky broadcast adresy, port [BEACON_PORT].
 * Protokol je opísaný aj v README doplnku – pri zmene upraviť obe strany.
 *
 * Od v2.16 je hlavnou cestou opačný smer – rádio sa pýta HTTP servera v mobile ([PhoneHttp]); TCP/UDP tu ostáva
 * ako záloha (napr. rádio pripojené na hotspot mobilu). Ak je odpoveď z HTTP čerstvá, správy `state` z TCP sa ignorujú.
 */
object PhoneLink {
    const val TCP_PORT = 47800
    const val DISCOVERY_PORT = 47801
    const val BEACON_PORT = 47802
    const val PROTOCOL = 1
    private const val TAG = "PolarisLink"
    private const val MAX_LINE = 2 * 1024 * 1024
    private const val READ_TIMEOUT_MS = 15_000

    private val _track = MutableStateFlow<PhoneTrack?>(null)
    val track: StateFlow<PhoneTrack?> = _track.asStateFlow()

    private val _status = MutableStateFlow(PhoneLinkStatus())
    val status: StateFlow<PhoneLinkStatus> = _status.asStateFlow()

    // ---------------------------------------------------------------- jediný zdroj pravdy (v2.17)
    // Prepínač v Nastaveniach, dialóg na karte aj samotné spojenie čítajú [enabled] (SharedPreferences
    // „altea_launcher“, kľúč „phoneLink“ – ten istý ako Prefs.phoneLink). PhoneLink žije s procesom, nie s ViewModelom:
    // v2.16 ho zastavoval onCleared() starého ViewModelu, keď sa domovská aktivita vytvorila nanovo (singleTask),
    // takže prepínač ukazoval „zapnuté“, ale nič nebežalo.
    const val PREFS = "altea_launcher"
    const val KEY_ENABLED = "phoneLink"
    const val KEY_MANUAL_IP = "phoneManualIp"

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _manualIp = MutableStateFlow("")
    /** Ručne zadaná IP mobilu (prázdne = automaticky). */
    val manualIp: StateFlow<String> = _manualIp.asStateFlow()

    private var ctx: Context? = null

    /** Čas spustenia procesu launchera (System.currentTimeMillis). */
    var startedAtWall: Long = 0L
        private set

    /** Načíta nastavenie a spustí spojenie, ak je zapnuté. Volá sa pri štarte VM aj pri každom onStart. */
    @Synchronized
    fun init(context: Context) {
        if (ctx == null) {
            val app = context.applicationContext
            ctx = app
            val sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            _enabled.value = sp.getBoolean(KEY_ENABLED, true)
            _manualIp.value = sp.getString(KEY_MANUAL_IP, "") ?: ""
            startedAtWall = runCatching {
                System.currentTimeMillis() - (SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime())
            }.getOrDefault(System.currentTimeMillis())
            // strážca: ak sa čokoľvek zastaví (výnimka, zrušenie), do 3 s to znova spustí, kým je prepínač zapnutý
            Thread({
                while (true) {
                    SystemClock.sleep(3000)
                    try {
                        ensureRunning()
                    } catch (e: Throwable) {
                        Log.w(TAG, "strážca: $e")
                    }
                }
            }, "PolarisLink-watchdog").apply { isDaemon = true }.start()
        }
        ensureRunning()
    }

    /** Vlákna TCP / UDP žijú (nastavuje ich slučka). */
    @Volatile private var tcpAlive = false
    @Volatile private var udpAlive = false
    @Volatile private var generation = 0

    /** Prepínač „Skladba z mobilu“ – uloží a hneď spustí / zastaví. */
    @Synchronized
    fun setEnabled(v: Boolean) {
        val c = ctx ?: return
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, v).apply()
        _enabled.value = v
        if (v) ensureRunning() else stop()
    }

    /** Ak je zapnuté, ale niečo nebeží (zastavené, spadnutá slučka), spustí to znova. */
    @Synchronized
    fun ensureRunning() {
        val c = ctx ?: return
        if (!_enabled.value) return
        if (running && (!tcpAlive || !udpAlive)) {
            Log.w(TAG, "vlákno skončilo (tcp=$tcpAlive udp=$udpAlive) – reštart")
            restarts++
            stop()
        }
        if (!running) start(c)
        if (!PhoneHttp.isRunning()) {
            if (PhoneHttp.status.value.running) restarts++ // slučka skončila sama
            PhoneHttp.start(c)
        }
    }

    /** Koľkokrát strážca niečo reštartoval. */
    @Volatile var restarts = 0
        private set

    fun isValidManualIp(s: String): Boolean = s.isBlank() || PhoneHttp.isPrivateIpv4(s.trim())

    /** Ručná IP mobilu; vracia false, ak nie je zo súkromného rozsahu (10.x, 172.16–31.x, 192.168.x). */
    fun setManualIp(s: String): Boolean {
        val v = s.trim()
        if (!isValidManualIp(v)) return false
        ctx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putString(KEY_MANUAL_IP, v)?.apply()
        _manualIp.value = v
        PhoneHttp.searchNow()
        return true
    }

    private class Client(val socket: Socket, val out: OutputStream) {
        @Volatile var name: String = socket.inetAddress?.hostAddress ?: "?"
        @Volatile var lastState: Long = 0L
        val label get() = "$name (${socket.inetAddress?.hostAddress})"
        fun send(json: JSONObject) {
            val bytes = (json.toString() + "\n").toByteArray(Charsets.UTF_8)
            synchronized(this) { out.write(bytes); out.flush() }
        }
    }

    private val clients = CopyOnWriteArrayList<Client>()
    @Volatile private var running = false
    private var server: ServerSocket? = null
    private var udp: DatagramSocket? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var appName = "Polaris"
    /** Obrázky podľa id (posledné 3) – po opätovnom pripojení netreba čakať na nový. */
    private val artCache = LinkedHashMap<String, ImageBitmap>()

    @Synchronized
    private fun start(context: Context) {
        if (running) return
        running = true
        appName = "Polaris (${android.os.Build.MODEL})"
        runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicastLock = wm.createMulticastLock("polaris-link").apply { setReferenceCounted(false); acquire() }
        }
        _status.value = PhoneLinkStatus(running = true)
        val gen = ++generation
        tcpAlive = true
        udpAlive = true
        // príznak zhodí iba vlákno aktuálneho behu (staré vlákno po reštarte nie)
        Thread({ try { serverLoop() } finally { if (generation == gen) tcpAlive = false } }, "PolarisLink-tcp")
            .apply { isDaemon = true }.start()
        Thread({ try { udpLoop() } finally { if (generation == gen) udpAlive = false } }, "PolarisLink-udp")
            .apply { isDaemon = true }.start()
        PhoneHttp.start(context)
        Log.i(TAG, "spustené, TCP $TCP_PORT, UDP $DISCOVERY_PORT")
    }

    @Synchronized
    private fun stop() {
        PhoneHttp.stop()
        if (!running) return
        running = false
        runCatching { server?.close() }
        runCatching { udp?.close() }
        clients.forEach { runCatching { it.socket.close() } }
        clients.clear()
        runCatching { multicastLock?.release() }
        multicastLock = null
        _track.value = null
        _status.value = PhoneLinkStatus(running = false)
        Log.i(TAG, "zastavené")
    }

    /** Príkaz prehrávaču v mobile: toggle / play / pause / next / prev. */
    fun command(c: String) {
        if (PhoneHttp.command(c)) return
        val target = clients.maxByOrNull { it.lastState } ?: return
        Thread {
            runCatching { target.send(JSONObject().put("t", "cmd").put("c", c)) }
                .onFailure { Log.w(TAG, "príkaz $c sa neodoslal: $it") }
        }.start()
    }

    /** IPv4 adresy rádia (pre ručné zadanie v mobile). */
    fun localAddresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { ni -> ni.inetAddresses.toList().filterIsInstance<Inet4Address>().map { "${it.hostAddress} (${ni.name})" } }
    }.getOrElse { emptyList() }

    fun diagnostics(): String = buildString {
        append(PhoneHttp.diagnostics())
        val s = status.value
        appendLine("Záloha – mobil sa pripája k rádiu (TCP $TCP_PORT): beží=${s.running} chyba=${s.error ?: "-"}")
        appendLine("  IP rádia: ${localAddresses().joinToString().ifEmpty { "-" }}")
        appendLine("  Pripojené: ${s.clients.joinToString().ifEmpty { "nič" }}")
        track.value?.let {
            appendLine("  Skladba: ${it.app} '${it.title}' / '${it.artist}' hrá=${it.playing} " +
                "${it.positionNow() / 1000}/${it.durationMs / 1000} s obrázok=${it.art != null}")
        }
    }

    // ---------------------------------------------------------------- TCP

    private fun serverLoop() {
        while (running) {
            try {
                ServerSocket().use { ss ->
                    ss.reuseAddress = true
                    ss.bind(InetSocketAddress(TCP_PORT))
                    server = ss
                    setError(null)
                    while (running) {
                        val s = ss.accept()
                        Thread({ handle(s) }, "PolarisLink-client").apply { isDaemon = true }.start()
                    }
                }
            } catch (e: Exception) {
                if (!running) break
                Log.w(TAG, "server: $e")
                setError("TCP: ${e.message}")
                SystemClock.sleep(3000)
            }
        }
    }

    private fun handle(socket: Socket) {
        val c = try {
            socket.soTimeout = READ_TIMEOUT_MS
            socket.tcpNoDelay = true
            Client(socket, socket.getOutputStream())
        } catch (e: Exception) {
            runCatching { socket.close() }
            return
        }
        clients += c
        publishStatus()
        Log.i(TAG, "pripojený ${socket.inetAddress?.hostAddress}")
        try {
            c.send(JSONObject().put("t", "hello").put("v", PROTOCOL).put("name", appName))
            val input = socket.getInputStream()
            while (running) {
                val line = readLine(input) ?: break
                if (line.isBlank()) continue
                val j = runCatching { JSONObject(line) }.getOrNull() ?: continue
                onMessage(c, j)
            }
        } catch (e: SocketTimeoutException) {
            Log.i(TAG, "mobil ${c.label} neodpovedá")
        } catch (e: Exception) {
            if (running) Log.i(TAG, "spojenie ${c.label}: $e")
        } finally {
            runCatching { socket.close() }
            clients -= c
            publishStatus()
            // posledný mobil odišiel -> skladbu už nevieme
            if (clients.isEmpty() && _track.value?.viaHttp != true) _track.value = null
            Log.i(TAG, "odpojený ${c.label}")
        }
    }

    private fun onMessage(c: Client, j: JSONObject) {
        when (j.optString("t")) {
            "hello" -> {
                c.name = j.optString("device").ifBlank { c.name }
                publishStatus()
            }
            "ping" -> runCatching { c.send(JSONObject().put("t", "pong")) }
            "state" -> {
                c.lastState = SystemClock.elapsedRealtime()
                if (PhoneHttp.isFresh()) return // hlavná cesta (HTTP) má prednosť
                val title = j.optString("title")
                if (title.isBlank() && !j.optBoolean("playing")) {
                    // mobil nič neprehráva
                    if (clients.none { it !== c && it.lastState > 0 }) _track.value = null
                    return
                }
                val artId = j.optString("artId")
                val prev = _track.value
                val art = when {
                    artId.isEmpty() -> null
                    prev?.artId == artId -> prev.art
                    else -> synchronized(artCache) { artCache[artId] }
                }
                _track.value = PhoneTrack(
                    device = c.name,
                    pkg = j.optString("pkg"),
                    app = appLabel(j.optString("app"), j.optString("pkg")),
                    title = title,
                    artist = j.optString("artist"),
                    album = j.optString("album"),
                    durationMs = j.optLong("dur"),
                    positionMs = j.optLong("pos"),
                    playing = j.optBoolean("playing"),
                    speed = j.optDouble("speed", 1.0).toFloat().takeIf { it > 0f } ?: 1f,
                    receivedAt = SystemClock.elapsedRealtime(),
                    artId = artId,
                    art = art,
                )
            }
            "art" -> {
                val id = j.optString("id")
                val data = j.optString("jpg")
                if (id.isEmpty() || data.isEmpty()) return
                val img = runCatching {
                    val bytes = Base64.decode(data, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull() ?: return
                synchronized(artCache) {
                    artCache[id] = img
                    while (artCache.size > 3) artCache.remove(artCache.keys.first())
                }
                val t = _track.value
                if (t != null && t.artId == id) _track.value = t.copy(art = img)
            }
        }
    }

    /** Riadok UTF‑8 do `\n`, najviac [MAX_LINE] bajtov (ochrana pamäte). */
    private fun readLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream(256)
        while (true) {
            val b = input.read()
            if (b < 0) return if (buf.size() == 0) null else buf.toString("UTF-8")
            if (b == '\n'.code) return buf.toString("UTF-8")
            buf.write(b)
            if (buf.size() > MAX_LINE) throw IllegalStateException("príliš dlhá správa")
        }
    }

    // ---------------------------------------------------------------- UDP vyhľadávanie

    private fun udpLoop() {
        while (running) {
            try {
                DatagramSocket(null).use { ds ->
                    ds.reuseAddress = true
                    ds.broadcast = true
                    ds.bind(InetSocketAddress(DISCOVERY_PORT))
                    ds.soTimeout = 1000
                    udp = ds
                    val buf = ByteArray(1024)
                    var lastBeacon = 0L
                    while (running) {
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastBeacon >= 2000) {
                            lastBeacon = now
                            sendBeacons(ds)
                        }
                        val p = DatagramPacket(buf, buf.size)
                        try {
                            ds.receive(p)
                        } catch (_: SocketTimeoutException) {
                            continue
                        }
                        val msg = runCatching { JSONObject(String(p.data, p.offset, p.length, Charsets.UTF_8)) }.getOrNull()
                        if (msg?.optString("t") == "discover") {
                            val reply = beacon().toByteArray(Charsets.UTF_8)
                            runCatching { ds.send(DatagramPacket(reply, reply.size, p.address, p.port)) }
                        }
                    }
                }
            } catch (e: Exception) {
                if (!running) break
                Log.w(TAG, "udp: $e")
                SystemClock.sleep(3000)
            }
        }
    }

    private fun beacon(): String =
        JSONObject().put("t", "polaris").put("v", PROTOCOL).put("port", TCP_PORT).put("name", appName).toString()

    private fun sendBeacons(ds: DatagramSocket) {
        val data = beacon().toByteArray(Charsets.UTF_8)
        val targets = LinkedHashSet<InetAddress>()
        runCatching {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (ia in ni.interfaceAddresses) ia.broadcast?.let { targets += it }
            }
        }
        runCatching { targets += InetAddress.getByName("255.255.255.255") }
        for (t in targets) runCatching { ds.send(DatagramPacket(data, data.size, t, BEACON_PORT)) }
    }

    private val labelCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * Názov aplikácie z mobilu. Addon 1.0/1.1 posielal v „app“ niekedy názov balíka (Android 11+ mu bez
     * <queries> nedovolil zistiť názov) → skús PackageManager rádia, inak známe názvy, inak „Spotify“.
     */
    fun appLabel(app: String, pkg: String): String {
        val a = app.trim()
        val looksLikePackage = a.isEmpty() || (a == pkg) || (a.contains('.') && !a.contains(' '))
        if (!looksLikePackage) return a
        val p = pkg.ifBlank { a }
        return labelCache.getOrPut(p) {
            ctx?.let { c ->
                runCatching { c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(p, 0)).toString() }
                    .getOrNull()?.takeIf { it.isNotBlank() && it != p }
            } ?: KNOWN_APPS[p] ?: "Spotify"
        }
    }

    private val KNOWN_APPS = mapOf(
        "com.spotify.music" to "Spotify",
        "com.google.android.apps.youtube.music" to "YouTube Music",
        "com.google.android.youtube" to "YouTube",
        "deezer.android.app" to "Deezer",
        "com.apple.android.music" to "Apple Music",
        "com.amazon.mp3" to "Amazon Music",
        "com.soundcloud.android" to "SoundCloud",
        "com.aspiro.tidal" to "TIDAL",
    )

    // ---------------------------------------------------------------- HTTP (PhoneHttp)

    fun hasArt(id: String): Boolean = synchronized(artCache) { artCache.containsKey(id) }

    fun putArt(id: String, img: ImageBitmap) {
        synchronized(artCache) {
            artCache[id] = img
            while (artCache.size > 3) artCache.remove(artCache.keys.first())
        }
        val t = _track.value
        if (t != null && t.artId == id) _track.value = t.copy(art = img)
    }

    /** elapsedRealtime prvej /now s prázdnym názvom v rade (0 = názov je). */
    @Volatile private var emptySince = 0L

    /** Odpoveď `/now` z mobilu (null = mobil stratený / odpoveď zastaraná). */
    fun setHttpTrack(j: JSONObject?, device: String = "") {
        if (j == null) {
            emptySince = 0
            if (_track.value?.viaHttp == true) _track.value = null
            return
        }
        val title = j.optString("title")
        if (title.isBlank()) {
            // v2.19: Spotify pri prepínaní skladby / obnove relácie na chvíľu nemá názov – karta nemá hneď zmiznúť.
            // Prázdny názov zmaže skladbu až po PhoneHttp.EMPTY_GRACE_MS v kuse.
            val now = SystemClock.elapsedRealtime()
            if (emptySince == 0L) emptySince = now
            val prevT = _track.value
            if (prevT == null || !prevT.viaHttp || now - emptySince >= PhoneHttp.EMPTY_GRACE_MS) {
                if (prevT != null) Log.i(TAG, "HTTP: mobil nehrá nič (prázdny názov ${PhoneHttp.secs(now - emptySince)})")
                _track.value = null // mobil nič neprehráva
            }
            return
        }
        if (emptySince > 0) {
            Log.i(TAG, "HTTP: názov skladby späť po ${PhoneHttp.secs(SystemClock.elapsedRealtime() - emptySince)}")
            emptySince = 0
        }
        val artId = j.optString("artId")
        val prev = _track.value
        val art = when {
            artId.isEmpty() -> null
            prev?.artId == artId && prev.art != null -> prev.art
            else -> synchronized(artCache) { artCache[artId] }
        }
        val pkg = j.optString("pkg")
        val t = PhoneTrack(
            device = device,
            pkg = pkg,
            app = appLabel(j.optString("app"), pkg),
            title = title,
            artist = j.optString("artist"),
            album = j.optString("album"),
            durationMs = j.optLong("dur"),
            positionMs = j.optLong("pos"),
            playing = j.optBoolean("playing"),
            speed = j.optDouble("speed", 1.0).toFloat().takeIf { it > 0f } ?: 1f,
            receivedAt = SystemClock.elapsedRealtime(),
            artId = artId,
            art = art,
            viaHttp = true,
        )
        // rovnaký obsah (okrem pozície, ktorá sa dopočítava) -> nevysielať zbytočne každú sekundu
        if (prev != null && prev.copy(positionMs = 0, receivedAt = 0) == t.copy(positionMs = 0, receivedAt = 0) &&
            kotlin.math.abs(prev.positionNow() - t.positionMs) < 1500
        ) return
        _track.value = t
    }

    private fun publishStatus() {
        _status.value = _status.value.copy(running = running, clients = clients.map { it.label })
    }

    private fun setError(e: String?) {
        _status.value = _status.value.copy(error = e)
    }
}
