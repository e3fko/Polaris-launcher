package sk.altea.launcher.notif

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import sk.altea.launcher.media.PhoneHttp
import sk.altea.launcher.media.PhoneLink
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Upozornenia z mobilu (od 3.0). Rádio sa ich pýta doplnku Android Addon tým istým smerom ako skladbu
 * ([PhoneHttp] drží IP mobilu), každé [POLL_MS]. Protokol (rovnaký opis je v addone, `Protocol.kt`):
 *
 * - `GET /pair?p=<verejný kľúč hex>&m=<HMAC>&name=<rádio>` → `{"p","m","id","device"}`, 403 = zlý kód / okno zatvorené
 * - `GET /notif?id=<párovanie>&e=<beh>&s=<posledné q>&n=<náhodné>&m=<HMAC>` → zašifrované
 *   `{"v":1,"e","head","next","more","off","items":[{"q","id","rev","pkg","app","icon","title","text","ts","tz","age","alert"}]}`
 * - `GET /nicon?id=…&p=<balík>&n=…&m=…` → zašifrované PNG 96×96
 * - 401 = mobil toto párovanie nepozná, 404 = starý addon bez upozornení
 *
 * `e` je číslo behu servera v mobile, `q` poradie zmeny v ňom. Pri novom `e` pošle mobil všetko, čo je v ňom práve
 * zobrazené – to sa zaradí do zoznamu potichu. Beží s procesom (nie s aktivitou), hudba od tohto kódu nezávisí.
 *
 * SÚKROMIE: obsah upozornení sa nikdy nezapisuje do logu ani do diagnostiky (ani text výnimky – JSONException
 * v ňom cituje dáta).
 */
object PhoneNotifs {
    private const val TAG = "PolarisNotif"
    private const val PREFS = "altea_launcher"
    private const val POLL_MS = 2000L
    private const val MAX_BYTES = 1024 * 1024
    private val ICON_ID = Regex("[0-9a-f]{1,32}")

    private lateinit var app: Context
    private var started = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** Všetky zmeny zoznamu a zápisy na disk idú po jednom. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val single = Dispatchers.IO.limitedParallelism(1)
    private val store = NotifStore()

    private class Pairing(val id: String, val key: ByteArray, val device: String)
    @Volatile private var pairing: Pairing? = null

    private val _items = MutableStateFlow<List<PhoneNotif>>(emptyList())
    val items: StateFlow<List<PhoneNotif>> = _items.asStateFlow()

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _popups = MutableStateFlow(true)
    val popups: StateFlow<Boolean> = _popups.asStateFlow()

    /** Názov spárovaného mobilu, null = nespárované. */
    private val _device = MutableStateFlow<String?>(null)
    val device: StateFlow<String?> = _device.asStateFlow()

    /** Stav pre Nastavenia (bez obsahu upozornení). */
    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status.asStateFlow()

    /** Obrazovka upozornení je práve viditeľná – nové sú hneď prečítané a okienko netreba. */
    @Volatile private var screenOpen = false

    private val icons = ConcurrentHashMap<String, ImageBitmap>()
    private val _iconVersion = MutableStateFlow(0)
    /** Zmení sa po stiahnutí ikony (prekreslenie zoznamu). */
    val iconVersion: StateFlow<Int> = _iconVersion.asStateFlow()

    private val storeFile get() = File(app.noBackupFilesDir, "phone_notifs.json")
    private val pairFile get() = File(app.noBackupFilesDir, "phone_pair.json")
    private val iconDir get() = File(app.filesDir, "notif_icons").apply { mkdirs() }

    @Synchronized
    fun init(context: Context) {
        if (started) return
        started = true
        app = context.applicationContext
        NotifSound.init(app)
        val sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _enabled.value = sp.getBoolean("phoneNotifs", true)
        _popups.value = sp.getBoolean("phoneNotifPopup", true)
        runCatching {
            if (pairFile.exists()) {
                val j = JSONObject(pairFile.readText())
                pairing = Pairing(j.getString("id"), PairCrypto.unhex(j.getString("key")), j.getString("device"))
                _device.value = pairing?.device
            }
        }.onFailure { Log.w(TAG, "párovanie sa nedá načítať: ${it.javaClass.simpleName}") }
        runCatching { if (storeFile.exists()) store.load(storeFile.readText()) }
            .onFailure { Log.w(TAG, "zoznam sa nedá načítať: ${it.javaClass.simpleName}") }
        _items.value = store.items
        scope.launch(Dispatchers.IO) { loop() }
    }

    fun setEnabled(v: Boolean) {
        _enabled.value = v
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("phoneNotifs", v).apply()
        if (!v) NotifPopup.clear()
    }

    fun setPopups(v: Boolean) {
        _popups.value = v
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("phoneNotifPopup", v).apply()
        if (!v) NotifPopup.clear()
    }

    // ---------------------------------------------------------------- zoznam

    fun delete(id: String) = change { store.delete(id); true }
    fun deleteAll() = change { store.deleteAll(); true }

    fun setScreenOpen(open: Boolean) {
        screenOpen = open
        if (open) {
            NotifPopup.clear()
            change { store.markRead() }
        }
    }

    private fun change(f: () -> Boolean) {
        scope.launch(single) { if (f()) publish() }
    }

    /** Uloží na disk (cez .tmp, rádio môže kedykoľvek stratiť napájanie) a zobrazí. Iba na [single]. */
    private fun publish() {
        _items.value = store.items
        runCatching { writeSafely(storeFile, store.toJson()) }
            .onFailure { Log.w(TAG, "zoznam sa nedá uložiť: ${it.javaClass.simpleName}") }
    }

    private fun writeSafely(f: File, text: String) {
        val tmp = File(f.path + ".tmp")
        FileOutputStream(tmp).use { it.write(text.toByteArray()); it.fd.sync() }
        check(tmp.renameTo(f))
    }

    // ---------------------------------------------------------------- párovanie

    /** Spáruje rádio s mobilom kódom z obrazovky mobilu. @return null pri úspechu, inak text chyby */
    suspend fun pair(code: String): String? = withContext(Dispatchers.IO) {
        try {
            val own = PairCrypto.newKeyPair()
            val pub = PairCrypto.publicHex(own)
            val name = URLEncoder.encode("Polaris (${android.os.Build.MODEL})", "UTF-8")
            val r = PhoneHttp.request("/pair?p=$pub&m=${PairCrypto.radioMac(code, pub)}&name=$name", 8192)
                ?: return@withContext "Mobil neodpovedá – pripoj ho k rádiu (Android Auto / Wi-Fi) a skús znova"
            when (r.code) {
                200 -> Unit
                403 -> return@withContext "Nesprávny alebo starý kód – v mobile ťukni na „Spárovať rádio“ a opíš nový kód"
                404 -> return@withContext "Aktualizuj Android Addon v mobile na najnovšiu verziu"
                else -> return@withContext "Mobil párovanie odmietol (${r.code})"
            }
            val j = JSONObject(r.text())
            val phonePub = j.getString("p")
            if (!PairCrypto.sameText(j.getString("m"), PairCrypto.phoneMac(code, pub, phonePub))) {
                return@withContext "Odpoveď mobilu sa nedá overiť – skús to znova"
            }
            val p = Pairing(j.getString("id"), PairCrypto.sharedKey(own, phonePub, pub, phonePub), j.optString("device", "Mobil"))
            writeSafely(
                pairFile,
                JSONObject().put("id", p.id).put("key", PairCrypto.hex(p.key)).put("device", p.device).toString(),
            )
            pairing = p
            _device.value = p.device
            _status.value = "Spárované, čakám na upozornenia"
            Log.i(TAG, "spárované")
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "Párovanie sa nepodarilo (${e.javaClass.simpleName})"
        }
    }

    fun unpair() {
        pairFile.delete()
        pairing = null
        _device.value = null
        _status.value = ""
    }

    // ---------------------------------------------------------------- synchronizácia (stav mení iba slučka)

    private var synced: Pairing? = null
    private var epoch = ""
    private var since = 0L
    private var silentUntil = 0L

    private suspend fun loop() {
        while (true) {
            var more = false
            try {
                val p = pairing
                when {
                    p == null || !_enabled.value -> epoch = "" // po zapnutí začni nanovo a potichu
                    !PhoneLink.enabled.value -> _status.value = "Spojenie s mobilom je vypnuté (Hudba → Skladba z mobilu)"
                    !PhoneHttp.isFresh() -> _status.value = "Čakám na spojenie s mobilom"
                    else -> more = poll(p)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "synchronizácia: ${e.javaClass.simpleName}")
                _status.value = "Chyba synchronizácie (${e.javaClass.simpleName})"
            }
            delay(if (more) 50 else POLL_MS)
        }
    }

    /** Jedna požiadavka; vracia true, ak mobil hlási ďalšie. */
    private suspend fun poll(p: Pairing): Boolean {
        if (synced !== p) {
            synced = p
            epoch = ""
        }
        if (epoch.isEmpty()) since = 0
        val (code, body) = secure(p, "/notif?id=${p.id}&e=$epoch&s=$since") ?: return false
        if (pairing !== p) return false // medzitým zrušené / nové párovanie
        if (body == null) {
            _status.value = when (code) {
                200 -> "Odpoveď mobilu sa nedá overiť – spáruj ich znova"
                401 -> "Mobil toto rádio nepozná – spáruj ich znova"
                404 -> "Aktualizuj Android Addon v mobile na najnovšiu verziu"
                else -> "Mobil odpovedal chybou $code"
            }
            return false
        }
        val j = JSONObject(String(body, Charsets.UTF_8))
        val e = j.getString("e")
        if (e != epoch) {
            // prvý kontakt s týmto behom mobilu: všetko doterajšie ide do zoznamu potichu
            epoch = e
            silentUntil = j.getLong("head")
        }
        val arr = j.getJSONArray("items")
        val loud = HashSet<String>()
        val incoming = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val n = PhoneNotif(
                id = o.getString("id"), rev = o.getString("rev"), pkg = o.getString("pkg"), app = o.getString("app"),
                iconId = o.optString("icon").takeIf { it.matches(ICON_ID) }.orEmpty(),
                title = o.getString("title"), text = o.getString("text"), ts = o.getLong("ts"), tz = o.getInt("tz"),
            )
            if (SoundGate.isJustArrived(o.getLong("q"), silentUntil, o.getLong("age"))) loud += n.id
            Incoming(n, o.getBoolean("alert"))
        }
        if (incoming.isNotEmpty()) {
            incoming.map { it.notif }.distinctBy { it.iconId }.forEach { fetchIcon(p, it) }
            val fresh = withContext(single) {
                val f = store.merge(incoming)
                if (screenOpen) store.markRead()
                publish()
                f
            }
            val show = fresh.filter { it.id in loud }
            Log.i(TAG, "prijaté ${incoming.size}, nové ${fresh.size}, okienko ${show.size}")
            // zvuk nezávisí od okienok ani od otvorenej obrazovky; tiché zmeny a zmazané v `fresh` nie sú
            if (_enabled.value) NotifSound.onNew(show.size)
            if (show.isNotEmpty() && _popups.value && _enabled.value && !screenOpen) NotifPopup.show(app, show)
        }
        since = j.getLong("next") // až po uložení – pri chybe sa dávka vyžiada znova
        _status.value = if (j.optBoolean("off")) "Posielanie upozornení je v mobile vypnuté" else "Pripojené"
        return j.optBoolean("more")
    }

    /** Podpísaná požiadavka; (kód, rozšifrované telo alebo null), null = mobil neodpovedal. */
    private fun secure(p: Pairing, path: String): Pair<Int, ByteArray?>? {
        val target = "$path&n=${PairCrypto.randomHex(12)}"
        val r = PhoneHttp.request(PairCrypto.signTarget(p.key, target), MAX_BYTES) ?: return null
        return r.code to if (r.code == 200) PairCrypto.decrypt(p.key, target, r.body) else null
    }

    // ---------------------------------------------------------------- ikony

    fun icon(n: PhoneNotif): ImageBitmap? {
        if (n.iconId.isEmpty()) return null
        icons[n.iconId]?.let { return it }
        val b = runCatching { BitmapFactory.decodeFile(File(iconDir, "${n.iconId}.png").path) }.getOrNull() ?: return null
        return b.asImageBitmap().also { icons[n.iconId] = it }
    }

    fun iconBitmap(n: PhoneNotif) = icon(n)?.asAndroidBitmap()

    private fun fetchIcon(p: Pairing, n: PhoneNotif) {
        if (n.iconId.isEmpty() || icon(n) != null) return
        val png = secure(p, "/nicon?id=${p.id}&p=${URLEncoder.encode(n.pkg, "UTF-8")}")?.second ?: return
        if (BitmapFactory.decodeByteArray(png, 0, png.size) == null) return
        runCatching {
            // poistka proti hromadeniu ikon starých verzií aplikácií
            iconDir.listFiles()?.takeIf { it.size > 300 }?.sortedBy { it.lastModified() }?.take(100)?.forEach { it.delete() }
            File(iconDir, "${n.iconId}.png").writeBytes(png)
        }
        _iconVersion.value++
    }
}
