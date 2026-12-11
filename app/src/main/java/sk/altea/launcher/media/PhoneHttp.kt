package sk.altea.launcher.media

import android.content.Context
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PhoneHttpStatus(
    val running: Boolean = false,
    /** IP mobilu, ktorý odpovedá (null = hľadá sa). */
    val phoneIp: String? = null,
    val device: String = "",
    /** Čo sa práve deje („Hľadám 192.168.43.2–254“, „Pripojené“…). */
    val phase: String = "",
    val lastResponse: String = "",
    /** Čas poslednej úspešnej odpovede (HH:mm:ss). */
    val lastOkTime: String = "",
    val errorsInRow: Int = 0,
    val errorsTotal: Int = 0,
    val lastError: String = "",
    val scans: Int = 0,
)

/**
 * Hlavná cesta k doplnku **Polaris Addon** (od v2.16): rádio sa pýta mobilu cez HTTP.
 *
 * Pri bezdrôtovom Android Auto si Wi-Fi k rádiu vyžiada aplikácia Android Auto (`WifiNetworkSpecifier`) a iné
 * aplikácie v mobile cez ňu nevedia nič poslať (ich spojenia idú mobilnými dátami). Prijať spojenie z wlan0 však
 * vedia a odpoveď odíde tou istou sieťou – preto sa pýta rádio:
 * - nájdenie mobilu: posledná funkčná IP (SharedPreferences), inak sken /24 podsiete vlastných rozhraní rádia
 *   (32 súbežných `GET /ping`, timeout 300 ms, prvá odpoveď vyhráva), opakuje sa každých 10 s;
 * - potom `GET /now` každú sekundu (timeout 800 ms), pri zmene `artId` `GET /art`;
 *   3 chyby po sebe = mobil stratený → späť na hľadanie;
 * - príkazy `GET /cmd?c=play_pause|play|pause|next|prev`.
 * Protokol je opísaný aj v doplnku (`Protocol.kt`, `RadioServer.kt`) – meniť obe strany naraz.
 */
object PhoneHttp {
    const val PORT = 47802
    private const val TAG = "PolarisLink"
    private const val PING_TIMEOUT = 300
    private const val NOW_TIMEOUT = 800
    private const val ART_TIMEOUT = 2000
    /** Skladba z /now platí 4 s od poslednej úspešnej odpovede. */
    const val FRESH_MS = 4000L

    private val _status = MutableStateFlow(PhoneHttpStatus())
    val status: StateFlow<PhoneHttpStatus> = _status.asStateFlow()

    /** elapsedRealtime poslednej úspešnej odpovede /now (0 = nikdy). */
    @Volatile var lastOkAt = 0L
        private set

    private var scope: CoroutineScope? = null
    private var job: Job? = null
    private var appContext: Context? = null
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.ROOT)

    fun isFresh(): Boolean = lastOkAt > 0 && SystemClock.elapsedRealtime() - lastOkAt < FRESH_MS

    @Synchronized
    fun start(context: Context) {
        if (job != null) return
        appContext = context.applicationContext
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = sc
        _status.value = PhoneHttpStatus(running = true, phase = "Štart")
        job = sc.launch { mainLoop() }
        Log.i(TAG, "HTTP: hľadám mobil (port $PORT)")
    }

    @Synchronized
    fun stop() {
        scope?.cancel()
        scope = null
        job = null
        lastOkAt = 0
        PhoneLink.setHttpTrack(null)
        _status.value = PhoneHttpStatus(running = false)
    }

    /** Príkaz do mobilu; vracia false, ak mobil cez HTTP nie je pripojený. */
    fun command(c: String): Boolean {
        val ip = _status.value.phoneIp ?: return false
        if (!isFresh()) return false
        val sc = scope ?: return false
        val arg = if (c == "toggle") "play_pause" else c
        sc.launch {
            val r = get(ip, "/cmd?c=$arg", NOW_TIMEOUT)
            if (r?.code != 200) Log.w(TAG, "HTTP príkaz $arg: ${r?.code ?: "bez odpovede"}")
        }
        return true
    }

    // ------------------------------------------------------------ hlavná slučka

    private suspend fun mainLoop() = coroutineScope {
        val prefs = appContext!!.getSharedPreferences("polaris_phone", Context.MODE_PRIVATE)
        while (isActive) {
            // 1. nájdi mobil
            var ip: String? = prefs.getString("ip", null)?.takeIf { ping(it) != null }
            if (ip == null) {
                ip = scan()
                if (ip == null) {
                    update { it.copy(phoneIp = null, phase = "Mobil nenájdený, ďalší pokus o 10 s") }
                    delay(10_000)
                    continue
                }
            }
            prefs.edit().putString("ip", ip).apply()
            val device = ping(ip)?.optString("device").orEmpty()
            Log.i(TAG, "HTTP: mobil $ip ($device)")
            update { it.copy(phoneIp = ip, device = device, phase = "Pripojené", errorsInRow = 0) }

            // 2. pýtaj sa každú sekundu
            var errors = 0
            var artId = ""
            while (isActive) {
                val t0 = SystemClock.elapsedRealtime()
                val r = get(ip, "/now", NOW_TIMEOUT)
                val j = r?.takeIf { it.code == 200 }?.let { runCatching { JSONObject(it.text()) }.getOrNull() }
                if (j != null) {
                    errors = 0
                    lastOkAt = SystemClock.elapsedRealtime()
                    val text = r.text()
                    update {
                        it.copy(
                            lastResponse = text.take(300), lastOkTime = fmt.format(Date()), errorsInRow = 0,
                            phase = "Pripojené",
                        )
                    }
                    val id = j.optString("artId")
                    PhoneLink.setHttpTrack(j, device.ifBlank { "Mobil" } + " ($ip)")
                    if (id != artId) {
                        artId = id
                        if (id.isNotEmpty() && !PhoneLink.hasArt(id)) fetchArt(ip, id)
                    }
                } else {
                    errors++
                    val why = if (r == null) "bez odpovede" else "HTTP ${r.code}"
                    update { it.copy(errorsInRow = errors, errorsTotal = it.errorsTotal + 1, lastError = "${fmt.format(Date())} /now $why") }
                    if (!isFresh()) PhoneLink.setHttpTrack(null)
                    if (errors >= 3) {
                        Log.i(TAG, "HTTP: mobil $ip stratený")
                        PhoneLink.setHttpTrack(null)
                        lastOkAt = 0
                        update { it.copy(phoneIp = null, phase = "Mobil stratený – hľadám") }
                        break
                    }
                }
                delay((1000 - (SystemClock.elapsedRealtime() - t0)).coerceAtLeast(50))
            }
        }
    }

    private fun fetchArt(ip: String, id: String) {
        val r = get(ip, "/art", ART_TIMEOUT, maxBytes = 512 * 1024)
        if (r?.code != 200) return
        val img = runCatching { BitmapFactory.decodeByteArray(r.body, 0, r.body.size)?.asImageBitmap() }.getOrNull() ?: return
        PhoneLink.putArt(id, img)
    }

    private fun ping(ip: String): JSONObject? {
        val r = get(ip, "/ping", PING_TIMEOUT, readTimeout = 600) ?: return null
        if (r.code != 200) return null
        return runCatching { JSONObject(r.text()) }.getOrNull()?.takeIf { it.optString("name") == "PolarisAddon" }
    }

    /** Sken podsietí rádia – 32 súbežných pokusov, prvý mobil, ktorý odpovie na /ping, vyhráva. */
    private suspend fun scan(): String? = coroutineScope {
        val targets = scanTargets()
        val ranges = targets.second
        update { it.copy(phase = "Hľadám mobil: " + ranges.joinToString().ifEmpty { "rádio nemá sieť" }, scans = it.scans + 1) }
        if (targets.first.isEmpty()) return@coroutineScope null
        val queue = Channel<String>(Channel.UNLIMITED)
        targets.first.forEach { queue.trySend(it) }
        queue.close()
        val found = CompletableDeferred<String?>()
        val workers = List(32) {
            launch {
                for (ip in queue) {
                    if (found.isCompleted) break
                    if (ping(ip) != null) {
                        found.complete(ip)
                        break
                    }
                }
            }
        }
        val waiter = launch {
            workers.forEach { it.join() }
            found.complete(null)
        }
        val ip = found.await()
        workers.forEach { it.cancel() }
        waiter.cancelAndJoin()
        ip
    }

    /** Adresy na sken (/24 okolo každej IPv4 rádia, Wi-Fi/AP rozhrania prvé) a popis rozsahov. */
    private fun scanTargets(): Pair<List<String>, List<String>> {
        val ifaces = runCatching { NetworkInterface.getNetworkInterfaces().toList() }.getOrElse { emptyList() }
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .sortedBy { if (isWifiName(it.name)) 0 else 1 }
        val out = LinkedHashSet<String>()
        val ranges = ArrayList<String>()
        for (ni in ifaces) {
            for (a in ni.inetAddresses.toList().filterIsInstance<Inet4Address>()) {
                if (!a.isSiteLocalAddress) continue
                val b = a.address
                val prefix = "${b[0].toInt() and 0xff}.${b[1].toInt() and 0xff}.${b[2].toInt() and 0xff}."
                val own = b[3].toInt() and 0xff
                ranges += "${ni.name} ${prefix}1–254"
                // vlastná IP nakoniec (test v jednom emulátore: addon beží na tom istom zariadení)
                for (i in 1..254) if (i != own) out += prefix + i
                out += prefix + own
            }
        }
        return out.toList() to ranges
    }

    private fun isWifiName(n: String): Boolean =
        n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("swlan") || n.startsWith("softap") || n.startsWith("p2p")

    /** IPv4 adresy rádia. */
    fun radioAddresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { ni -> ni.inetAddresses.toList().filterIsInstance<Inet4Address>().map { "${ni.name} ${it.hostAddress}" } }
    }.getOrElse { emptyList() }

    fun diagnostics(): String = buildString {
        val s = status.value
        appendLine("Mobil cez HTTP (port $PORT): beží=${s.running}")
        appendLine("  IP rádia: ${radioAddresses().joinToString().ifEmpty { "žiadna" }}")
        appendLine("  IP mobilu: ${s.phoneIp ?: "nenájdený"} ${s.device}")
        appendLine("  Stav: ${s.phase} · skenov: ${s.scans}")
        appendLine("  Posledná odpoveď: ${s.lastOkTime.ifEmpty { "-" }} ${s.lastResponse}")
        appendLine("  Chyby: ${s.errorsInRow} po sebe, ${s.errorsTotal} spolu · posledná: ${s.lastError.ifEmpty { "-" }}")
    }

    private fun update(f: (PhoneHttpStatus) -> PhoneHttpStatus) {
        synchronized(_status) { _status.value = f(_status.value) }
    }

    // ------------------------------------------------------------ HTTP klient (bez knižníc)

    class Response(val code: Int, val body: ByteArray) {
        fun text() = String(body, Charsets.UTF_8)
    }

    /** Jednoduchý HTTP/1.0 GET cez socket; null pri chybe / timeoute. */
    private fun get(ip: String, path: String, timeout: Int, readTimeout: Int = timeout, maxBytes: Int = 64 * 1024): Response? {
        val s = Socket()
        return try {
            s.connect(InetSocketAddress(InetAddress.getByName(ip), PORT), timeout)
            s.soTimeout = readTimeout
            s.tcpNoDelay = true
            s.getOutputStream().apply {
                write("GET $path HTTP/1.0\r\nHost: $ip\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                flush()
            }
            val input = s.getInputStream()
            val buf = ByteArrayOutputStream(1024)
            val tmp = ByteArray(4096)
            val deadline = SystemClock.elapsedRealtime() + readTimeout + timeout
            while (true) {
                val n = input.read(tmp)
                if (n < 0) break
                buf.write(tmp, 0, n)
                if (buf.size() > maxBytes) return null
                if (SystemClock.elapsedRealtime() > deadline) return null
            }
            val all = buf.toByteArray()
            val sep = indexOf(all, "\r\n\r\n".toByteArray())
            if (sep < 0) return null
            val head = String(all, 0, sep, Charsets.ISO_8859_1)
            val code = head.lineSequence().first().split(' ').getOrNull(1)?.toIntOrNull() ?: return null
            Response(code, all.copyOfRange(sep + 4, all.size))
        } catch (_: Exception) {
            null
        } finally {
            runCatching { s.close() }
        }
    }

    private fun indexOf(a: ByteArray, p: ByteArray): Int {
        outer@ for (i in 0..a.size - p.size) {
            for (k in p.indices) if (a[i + k] != p[k]) continue@outer
            return i
        }
        return -1
    }
}
