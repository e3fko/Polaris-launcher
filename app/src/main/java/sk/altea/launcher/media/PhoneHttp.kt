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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withTimeoutOrNull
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
    /** Čo sa práve deje („Hľadám mobil (254 adries, skúšam 192.168.43.54)“, „Pripojené“…). */
    val phase: String = "",
    /** Počet kandidátov pri poslednom hľadaní a práve skúšaná IP. */
    val candidates: Int = 0,
    val trying: String = "",
    /** Zdroje kandidátov („ručne 1 · posledná 2 · arp 1 · wlan0 192.168.43.2–254 …“). */
    val sources: String = "",
    val lastResponse: String = "",
    /** Čas poslednej úspešnej odpovede (HH:mm:ss). */
    val lastOkTime: String = "",
    val errorsInRow: Int = 0,
    val errorsTotal: Int = 0,
    val lastError: String = "",
    val scans: Int = 0,
    /** Čas spustenia hľadania (HH:mm:ss). */
    val startedTime: String = "",
)

/**
 * Hlavná cesta k doplnku **Polaris Addon** (od v2.16): rádio sa pýta mobilu cez HTTP.
 *
 * Pri bezdrôtovom Android Auto si Wi-Fi k rádiu vyžiada aplikácia Android Auto (`WifiNetworkSpecifier`) a iné
 * aplikácie v mobile cez ňu nevedia nič poslať (ich spojenia idú mobilnými dátami). Prijať spojenie z wlan0 však
 * vedia a odpoveď odíde tou istou sieťou – preto sa pýta rádio.
 *
 * Kandidáti IP mobilu (v tomto poradí, bez duplikátov, bez vlastných IP rádia – [candidates]):
 * a) ručne zadaná IP (Nastavenia → Hudba), b) posledná funkčná IP + IP, ktoré mobil hlásil v `/ping` („ips“),
 * c) klienti hotspotu z /proc/net/arp (flags 0x2, wlan… / ap…), d) sken podsietí rádia (prefix < 16 alebo ≥ 31 → /24,
 * 16–23 → /24 okolo vlastnej IP) + vždy 192.168.43.2–254 a 192.168.49.2–254. Zoznam teda nikdy nie je prázdny.
 * 32 súbežných `GET /ping` (connect 300 ms), prvá odpoveď vyhráva; neúspech → ďalšie kolo o 10 s.
 * Potom `GET /now` každú sekundu (800 ms), pri zmene `artId` `GET /art`; 3 chyby po sebe = mobil stratený.
 * Protokol je opísaný aj v doplnku (`Protocol.kt`, `RadioServer.kt`) – meniť obe strany naraz.
 */
object PhoneHttp {
    const val PORT = 47802
    private const val TAG = "PolarisLink"
    private const val PING_TIMEOUT = 300
    private const val NOW_TIMEOUT = 800
    private const val ART_TIMEOUT = 2000
    private const val WORKERS = 32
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
    /** Prebudenie z čakania medzi kolami hľadania (zmena ručnej IP). */
    private val wake = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var researchRequested = false

    fun isFresh(): Boolean = lastOkAt > 0 && SystemClock.elapsedRealtime() - lastOkAt < FRESH_MS

    fun isRunning(): Boolean = job?.isActive == true

    /** Spustí hľadanie; ak už beží, nič nerobí. Volá [PhoneLink.ensureRunning]. */
    @Synchronized
    fun start(context: Context) {
        if (job?.isActive == true) return
        scope?.cancel()
        appContext = context.applicationContext
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = sc
        val prevScans = _status.value.scans
        _status.value = PhoneHttpStatus(running = true, phase = "Štart", scans = prevScans, startedTime = fmt.format(Date()))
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
        _status.value = PhoneHttpStatus(running = false, phase = "Vypnuté", scans = _status.value.scans)
    }

    /** Hneď začni hľadať nanovo (napr. po zadaní ručnej IP). */
    fun searchNow() {
        researchRequested = true
        wake.trySend(Unit)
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
        while (isActive) {
            try {
                searchAndPoll()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                // slučka nesmie potichu skončiť – zaznamenaj a pokračuj
                Log.w(TAG, "HTTP slučka: $e")
                update { it.copy(phoneIp = null, lastError = "${fmt.format(Date())} slučka: ${e.javaClass.simpleName}: ${e.message}") }
                delay(3000)
            }
        }
    }

    private suspend fun searchAndPoll() {
        val prefs = appContext!!.getSharedPreferences("polaris_phone", Context.MODE_PRIVATE)
        researchRequested = false
        // 1. nájdi mobil
        val ip = scan(prefs)
        if (ip == null) {
            update { it.copy(phoneIp = null, trying = "", phase = "Mobil nenájdený (${it.candidates} adries), ďalší pokus o 10 s") }
            withTimeoutOrNull(10_000) { wake.receive() }
            return
        }
        val pingJson = ping(ip)
        val device = pingJson?.optString("device").orEmpty()
        val ips = pingJson?.optJSONArray("ips")?.let { arr -> (0 until arr.length()).map { arr.optString(it) } }.orEmpty()
            .filter { isPrivateIpv4(it) }
        prefs.edit().putString("ip", ip).putString("ips", ips.joinToString(",")).apply()
        Log.i(TAG, "HTTP: mobil $ip ($device) ips=$ips")
        update { it.copy(phoneIp = ip, device = device, phase = "Pripojené", trying = "", errorsInRow = 0) }

        // 2. pýtaj sa každú sekundu
        var errors = 0
        var artId = ""
        while (currentCoroutineContext().isActive && !researchRequested) {
            val t0 = SystemClock.elapsedRealtime()
            val r = get(ip, "/now", NOW_TIMEOUT)
            val j = r?.takeIf { it.code == 200 }?.let { runCatching { JSONObject(it.text()) }.getOrNull() }
            if (j != null) {
                errors = 0
                lastOkAt = SystemClock.elapsedRealtime()
                val text = r.text()
                update { it.copy(lastResponse = text.take(300), lastOkTime = fmt.format(Date()), errorsInRow = 0, phase = "Pripojené") }
                val id = j.optString("artId")
                PhoneLink.setHttpTrack(j, device.ifBlank { "Mobil" } + " ($ip)")
                if (id != artId) {
                    artId = id
                    if (id.isNotEmpty() && !PhoneLink.hasArt(id)) fetchArt(ip, id)
                }
            } else {
                errors++
                val why = if (r == null) "bez odpovede" else "HTTP ${r.code}"
                update { it.copy(errorsInRow = errors, errorsTotal = it.errorsTotal + 1, lastError = "${fmt.format(Date())} $ip/now $why") }
                if (!isFresh()) PhoneLink.setHttpTrack(null)
                if (errors >= 3) {
                    Log.i(TAG, "HTTP: mobil $ip stratený")
                    PhoneLink.setHttpTrack(null)
                    lastOkAt = 0
                    update { it.copy(phoneIp = null, phase = "Mobil stratený – hľadám") }
                    return
                }
            }
            delay((1000 - (SystemClock.elapsedRealtime() - t0)).coerceAtLeast(50))
        }
    }

    /** Jedno kolo hľadania: 32 súbežných /ping nad zoznamom kandidátov, prvá odpoveď vyhráva. */
    private suspend fun scan(prefs: android.content.SharedPreferences): String? = coroutineScope {
        val c = candidates(prefs)
        update {
            it.copy(
                scans = it.scans + 1, candidates = c.ips.size, trying = c.ips.firstOrNull().orEmpty(), sources = c.sources,
                phase = searchingText(c.ips.size, c.ips.firstOrNull().orEmpty()),
            )
        }
        val queue = Channel<String>(Channel.UNLIMITED)
        c.ips.forEach { queue.trySend(it) }
        queue.close()
        val found = CompletableDeferred<String?>()
        var lastUi = 0L
        val workers = List(WORKERS) {
            launch {
                for (ip in queue) {
                    if (found.isCompleted) break
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastUi > 200) {
                        lastUi = now
                        update { st -> st.copy(trying = ip, phase = searchingText(c.ips.size, ip)) }
                    }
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

    private fun searchingText(n: Int, ip: String) = "Hľadám mobil ($n adries, skúšam $ip)"

    class Candidates(val ips: List<String>, val sources: String)

    /** Kandidáti a) ručná IP, b) posledná + hlásené IP, c) ARP, d) podsiete – v tomto poradí, bez duplikátov. */
    fun candidates(prefs: android.content.SharedPreferences): Candidates {
        val own = radioIpv4().map { it.second.hostAddress }.toSet()
        val out = LinkedHashSet<String>()
        val src = ArrayList<String>()
        fun addAll(label: String, list: List<String>) {
            val before = out.size
            list.forEach { if (it.isNotBlank() && it !in own) out += it }
            if (out.size > before) src += "$label ${out.size - before}"
        }
        // a) ručne zadaná
        addAll("ručne", listOfNotNull(PhoneLink.manualIp.value.trim().takeIf { isPrivateIpv4(it) }))
        // b) posledná funkčná + IP z /ping
        addAll(
            "posledná",
            listOfNotNull(prefs.getString("ip", null)) + (prefs.getString("ips", "") ?: "").split(',').filter { isPrivateIpv4(it) },
        )
        // c) klienti hotspotu
        addAll("arp", arpClients())
        // d) podsiete rádia + pevné rozsahy ZLinku / Wi-Fi Direct
        for ((ni, a) in radioIpv4()) {
            if (!a.isSiteLocalAddress) continue
            val r = subnetRange(a, ni.interfaceAddresses.firstOrNull { it.address == a }?.networkPrefixLength?.toInt() ?: 24)
            addAll("${ni.name} ${r.first.first()}–${r.first.last().substringAfterLast('.')}", r.first)
        }
        for (p in listOf("192.168.43.", "192.168.49.")) addAll("${p}2–254", (2..254).map { p + it })
        // iba debug zostava: vlastné IP nakoniec – test v jednom emulátore, kde addon beží na tom istom zariadení
        val debuggable = appContext?.applicationInfo?.let { (it.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0 } == true
        if (debuggable) own.forEach { if (out.add(it)) Unit }.also { if (own.isNotEmpty()) src += "vlastné (debug) ${own.size}" }
        return Candidates(out.toList(), src.joinToString(" · "))
    }

    /** Adresy podsiete; prefix < 16 alebo ≥ 31 → /24, 16–23 → /24 okolo vlastnej IP (celé /16 by trvalo minúty). */
    private fun subnetRange(a: Inet4Address, prefixIn: Int): Pair<List<String>, Int> {
        val prefix = if (prefixIn < 24 || prefixIn >= 31) 24 else prefixIn
        val ip = a.address.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xff) }
        val mask = (0xffffffffL shl (32 - prefix)) and 0xffffffffL
        val net = ip and mask
        val size = 1L shl (32 - prefix)
        val list = (1 until size - 1).map { off ->
            val v = net + off
            "${(v shr 24) and 0xff}.${(v shr 16) and 0xff}.${(v shr 8) and 0xff}.${v and 0xff}"
        }
        return list to prefix
    }

    /** Klienti z /proc/net/arp (flags 0x2 = kompletné, rozhranie wlan… / ap…); na novších Androidoch je zakázané – ignoruj. */
    private fun arpClients(): List<String> = runCatching {
        java.io.File("/proc/net/arp").readLines().drop(1).mapNotNull { line ->
            val c = line.trim().split(Regex("\\s+"))
            if (c.size < 6) return@mapNotNull null
            val dev = c[5]
            if (c[2] != "0x2") return@mapNotNull null
            if (!(dev.startsWith("wlan") || dev.startsWith("ap") || dev.startsWith("swlan") || dev.startsWith("softap"))) return@mapNotNull null
            c[0].takeIf { isPrivateIpv4(it) }
        }
    }.getOrElse { emptyList() }

    /** Súkromná IPv4 (10.x, 172.16–31.x, 192.168.x), posledný bajt 1–254. */
    fun isPrivateIpv4(s: String): Boolean {
        val p = s.trim().split('.')
        if (p.size != 4) return false
        val b = p.map { part -> if (part.isEmpty() || part.length > 3 || !part.all { it.isDigit() }) return false else part.toInt() }
        if (b.any { it > 255 } || b[3] == 0 || b[3] == 255) return false
        return b[0] == 10 || (b[0] == 172 && b[1] in 16..31) || (b[0] == 192 && b[1] == 168)
    }

    private fun radioIpv4(): List<Pair<NetworkInterface, Inet4Address>> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .sortedBy { if (isWifiName(it.name)) 0 else 1 }
            .flatMap { ni -> ni.inetAddresses.toList().filterIsInstance<Inet4Address>().map { ni to it } }
    }.getOrElse { emptyList() }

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
        appendLine("Mobil cez HTTP (port $PORT): zapnuté=${PhoneLink.enabled.value} beží=${s.running} (od ${s.startedTime.ifEmpty { "-" }})")
        appendLine("  IP rádia: ${radioAddresses().joinToString().ifEmpty { "žiadna" }}")
        appendLine("  IP mobilu: ${s.phoneIp ?: "nenájdený"} ${s.device} · ručne: ${PhoneLink.manualIp.value.ifEmpty { "-" }}")
        appendLine("  Stav: ${s.phase} · skenov: ${s.scans}")
        appendLine("  Kandidáti: ${s.candidates} (${s.sources})")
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
