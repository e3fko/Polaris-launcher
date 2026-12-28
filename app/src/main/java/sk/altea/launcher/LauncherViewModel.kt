package sk.altea.launcher

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import org.mapsforge.map.reader.MapFile
import sk.altea.launcher.data.AppInfo
import sk.altea.launcher.data.MapStore
import sk.altea.launcher.data.BackupManager
import sk.altea.launcher.data.CarDataRepository
import sk.altea.launcher.data.FoundBackup
import sk.altea.launcher.data.FuelEntry
import sk.altea.launcher.data.Reminder
import sk.altea.launcher.data.SunCalc
import sk.altea.launcher.data.TripRecord
import sk.altea.launcher.data.AppRepository
import sk.altea.launcher.data.Prefs
import sk.altea.launcher.location.AutoZoom
import sk.altea.launcher.location.MapHeading
import sk.altea.launcher.location.SpeedRepository
import sk.altea.launcher.media.MediaRepository
import sk.altea.launcher.ui.DEFAULT_MAP_LAYERS
import sk.altea.launcher.ui.theme.Accents
import java.io.File

enum class Screen { HOME, APPS, SETTINGS, TRIP, SLEEP, CAR, NOTIFS }

/**
 * Ktorá mapa smie práve existovať. Hlavná (farebná) a spánková (obrysová) mapa nikdy nebežia naraz –
 * medzi nimi je vždy krátka pauza [MapOwner.NONE], kým sa stará mapa zničí a dobehnú jej vykresľovacie vlákna.
 */
enum class MapOwner { NONE, MAIN, SLEEP }

/** Bočný panel: 0 Navigácia, 1 Hudba, 2 Telefón, 3 obľúbená aplikácia. */
const val DOCK_SIZE = 4

/** Špeciálny „slot“ pre výber aplikácie Android Auto v dialógu. */
const val AA_SLOT = 99
val DOCK_FUNCTION_LABELS = listOf("Navigácia", "Hudba", "Telefón")

class LauncherViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx: Application get() = getApplication()
    private val prefs = Prefs(app)

    val media = MediaRepository(app)
    val speed = SpeedRepository(app)
    val car = CarDataRepository(app)

    var apps by mutableStateOf<List<AppInfo>>(emptyList())
        private set
    var screen by mutableStateOf(Screen.HOME)
    var pickerSlot by mutableStateOf<Int?>(null)

    var accentIndex by mutableIntStateOf(prefs.accentIndex.coerceIn(0, Accents.lastIndex))
        private set
    var use24h by mutableStateOf(prefs.use24h)
        private set
    var showSeconds by mutableStateOf(prefs.showSeconds)
        private set
    var fullscreen by mutableStateOf(prefs.fullscreen)
        private set
    var statusBarSpace by mutableStateOf(prefs.statusBarSpace)
        private set
    var statusBarDp by mutableIntStateOf(prefs.statusBarDp)
        private set
    var carName by mutableStateOf(prefs.carName)
        private set
    var mediaAccess by mutableStateOf(false)
        private set
    var locationGranted by mutableStateOf(false)
        private set

    // ---------- offline mapa ----------
    /** Mapové súbory (jeden na krajinu) sú skopírované do interného úložiska launchera. */
    private val mapStore = MapStore(File(app.filesDir, "maps")).apply { migrate(prefs.mapName) }
    var mapFiles by mutableStateOf(mapStore.list())
        private set
    val mapAvailable: Boolean get() = mapFiles.isNotEmpty()
    var mapVersion by mutableIntStateOf(0)
        private set
    /** Riadi LauncherRoot pri prechode do/zo spánku (pozri [MapOwner]). */
    var mapOwner by mutableStateOf(MapOwner.MAIN)
    var mapImporting by mutableStateOf(false)
        private set
    var mapImportProgress by mutableFloatStateOf(0f)
        private set
    /** „2/3“ pri nahrávaní viacerých máp naraz, inak prázdne. */
    var mapImportStep by mutableStateOf("")
        private set
    var mapZoom by mutableIntStateOf(prefs.mapZoom.coerceIn(MIN_ZOOM, MAX_ZOOM))
        private set
    /** Priblíženie, ktoré mapa práve ukazuje: ručné ([mapZoom], uložené) alebo automatické podľa rýchlosti. */
    var shownZoom by mutableIntStateOf(mapZoom)
        private set
    var autoZoom by mutableStateOf(prefs.autoZoom)
        private set
    var autoZoomLevels by mutableStateOf(prefs.autoZoomLevels.map { it.coerceIn(MIN_ZOOM, MAX_ZOOM) })
        private set
    private val zoomer = AutoZoom()
    private var zoomFixMs = 0L
    var rotateMap by mutableStateOf(prefs.rotateMap)
        private set
    /** Smer, ktorý je na mape hore (0 = sever). */
    var mapHeading by mutableFloatStateOf(0f)
        private set
    var darkMap by mutableStateOf(prefs.darkMap)
        private set

    /** true = mapa sleduje polohu z GPS; posun prstom ju vypne, po 15 s sa zapne sama. */
    var mapFollow by mutableStateOf(true)
        private set
    var mapTouchCount by mutableIntStateOf(0)
        private set

    // ---------- spánková obrazovka ----------
    var sleepMinutes by mutableIntStateOf(prefs.sleepMinutes)
        private set
    /** Mení sa pri každom dotyku – reštartuje odpočet do spánku. */
    var activityTick by mutableIntStateOf(0)
        private set

    // ---------- mapa deň / noc ----------
    var mapMode by mutableIntStateOf(prefs.mapMode)
        private set

    // ---------- Android Auto ----------
    var aaApp by mutableStateOf(prefs.aaApp)
        private set
    var aaOnUsb by mutableStateOf(prefs.aaOnUsb)
        private set
    var aaOnBt by mutableStateOf(prefs.aaOnBt)
        private set
    var aaReturnHome by mutableStateOf(prefs.aaReturnHome)
        private set
    private var aaJob: Job? = null

    // ---------- obrazovka Auto ----------
    var carTab by mutableIntStateOf(0)

    /** Text posledného pádu (null = nebol). */
    var lastCrash by mutableStateOf(CrashLog.read(app))
        private set

    val dock = mutableStateListOf<String?>().apply { repeat(DOCK_SIZE) { add(prefs.getDock(it)) } }

    val accentColor: Color get() = Accents[accentIndex].color

    init {
        refreshApps()
        viewModelScope.launch { speed.state.collect { autoZoomTick(it); headingTick(it) } }
        // ukončená jazda -> kniha jázd
        speed.onTripFinished = { t, end, lat, lon ->
            car.addTrip(
                TripRecord(t.startWall, end, t.distanceM, t.movingMs, t.maxKmh, t.startLat, t.startLon, lat, lon)
            )
        }
        // zapamätaj si prehrávač, ktorý hral naposledy (na pokračovanie po naštartovaní)
        media.projectionPackage = prefs.aaApp?.substringBefore('/')
        media.onPlaying = { pkg -> if (pkg != prefs.lastMediaPkg && pkg != ctx.packageName) prefs.lastMediaPkg = pkg }
        // skladba z mobilu (Android Addon) – beží s procesom, aj keď je na popredí Android Auto;
        // stav (zapnuté/vypnuté) drží iba PhoneLink.enabled
        sk.altea.launcher.media.PhoneLink.init(ctx)
    }

    // ---------- hudba po naštartovaní ----------

    var resumeMusic by mutableStateOf(prefs.resumeMusic)
        private set

    fun updateResumeMusic(v: Boolean) { resumeMusic = v; prefs.resumeMusic = v }

    private var startedOnce = false
    private var screenOffAt = 0L
    private var resumeJob: Job? = null

    /** Displej zhasol (ACC vypnuté / rádio uspané). */
    fun onScreenOff() {
        screenOffAt = android.os.SystemClock.elapsedRealtime()
        android.util.Log.i(MUSIC_TAG, "displej zhasol")
    }

    /** Displej sa rozsvietil – ak bolo rádio vypnuté aspoň minútu, je to nové naštartovanie. */
    fun onScreenOn() {
        val off = screenOffAt
        screenOffAt = 0L
        android.util.Log.i(MUSIC_TAG, "displej sa rozsvietil po ${if (off > 0) (android.os.SystemClock.elapsedRealtime() - off) / 1000 else -1} s")
        if (off > 0 && android.os.SystemClock.elapsedRealtime() - off >= 60_000L) scheduleMusicResume()
    }

    /** Po štarte rádia (prvé spustenie launchera alebo prebudenie) pokračuj v hudbe. */
    private fun scheduleMusicResume() {
        if (!resumeMusic) return
        resumeJob?.cancel()
        resumeJob = viewModelScope.launch {
            delay(5_000) // nech sa rádio prebudí, pripojí Bluetooth / USB…
            if (media.state.value.isPlaying) return@launch
            android.util.Log.i(MUSIC_TAG, "pokračujem v hudbe, posledný prehrávač: ${prefs.lastMediaPkg}")
            val sentDirect = media.resume(prefs.lastMediaPkg)
            if (sentDirect) {
                delay(4_000)
                // priamy príkaz nezabral (alebo nevieme, či hrá) -> systémové tlačidlo PLAY
                if (!mediaAccess || !media.state.value.isPlaying) media.systemPlayKey()
            } else {
                media.systemPlayKey()
            }
        }
    }

    /** Najazdené km v tomto mesiaci (uložené jazdy + prebiehajúca jazda). */
    fun monthKm(): Double {
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.DAY_OF_MONTH, 1)
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
        }
        val start = cal.timeInMillis
        val t = speed.trip.value
        val current = if (t.startWall >= start) t.distanceM else 0.0
        return (car.trips.value.filter { it.startMs >= start }.sumOf { it.distanceM } + current) / 1000.0
    }

    /** Tlačidlo „Pustiť hudbu“ na karte, keď nič nehrá. */
    fun playMusic() {
        if (prefs.lastMediaPkg == null && !media.state.value.hasSession) {
            launchSlot(1) // ešte nič nehralo -> otvor hudobnú aplikáciu
            return
        }
        viewModelScope.launch {
            if (!media.resume(prefs.lastMediaPkg)) media.systemPlayKey()
            delay(3_000)
            if (mediaAccess && !media.state.value.isPlaying) launchSlot(1) // nezabralo -> otvor aplikáciu
        }
    }

    // ---------- životný cyklus ----------

    fun onStart() {
        sk.altea.launcher.media.PhoneLink.ensureRunning()
        onUserActivity()
        mediaAccess = media.hasAccess()
        media.start()
        if (!startedOnce) {
            startedOnce = true
            // prvé spustenie launchera krátko po zapnutí rádia = auto práve naštartovalo
            // (nie po aktualizácii launchera ani keď ho systém reštartoval)
            if (android.os.SystemClock.elapsedRealtime() < 5 * 60_000L) scheduleMusicResume()
            // denná záloha na USB: chvíľu po štarte (kým sa pripojí kľúč), potom kontrola každých 10 min
            // (zachytí aj prechod cez polnoc); pripojenie kľúča rieši aj MainActivity (MEDIA_MOUNTED)
            viewModelScope.launch {
                delay(20_000)
                while (true) {
                    maybeBackup()
                    delay(10 * 60_000L)
                }
            }
        } else {
            maybeBackup() // návrat na launcher (napr. z Android Auto) – ak sa medzitým zmenil deň
        }
        onLocationPermissionChanged()
        refreshCanWriteSettings() // po návrate z obrazovky povolení
    }

    /** GPS beží ďalej aj keď je otvorená iná aplikácia (kvôli palubnému počítaču). */
    fun onStop() {
        media.stop()
    }

    fun onLocationPermissionChanged() {
        locationGranted = speed.hasPermission()
        speed.start()
    }

    override fun onCleared() {
        // PhoneLink sa tu NEzastavuje – nový ViewModel (nová aktivita) ho už používa
        media.stop()
        speed.stop()
    }

    // ---------- aplikácie ----------

    fun refreshApps() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { AppRepository.load(ctx) }
            apps = list
            applyDefaultsOnce()
        }
    }

    private fun applyDefaultsOnce() {
        if (prefs.defaultsApplied || apps.isEmpty()) return
        for (i in 0 until DOCK_SIZE) {
            if (dock[i] == null) AppRepository.defaultFor(ctx, i, apps)?.let { setDock(i, it.key) }
        }
        prefs.defaultsApplied = true
    }

    fun appFor(slot: Int): AppInfo? {
        val key = dock.getOrNull(slot) ?: return null
        return apps.firstOrNull { it.key == key }
            ?: apps.firstOrNull { it.packageName == key.substringBefore('/') }
    }

    fun slotName(slot: Int): String = DOCK_FUNCTION_LABELS.getOrNull(slot) ?: "Obľúbená aplikácia"

    fun setDock(slot: Int, key: String?) {
        dock[slot] = key
        prefs.setDock(slot, key)
    }

    fun resetDock() {
        for (i in 0 until DOCK_SIZE) setDock(i, null)
        prefs.defaultsApplied = false
        applyDefaultsOnce()
        toast("Panel obnovený")
    }

    fun launchSlot(slot: Int) {
        val app = appFor(slot)
        if (app == null) {
            pickerSlot = slot
        } else {
            launch(app)
        }
    }

    fun launch(app: AppInfo) {
        if (!AppRepository.launch(ctx, app)) toast("Aplikáciu sa nepodarilo spustiť")
        screen = Screen.HOME
    }

    fun openMusic() {
        // hudba z mobilu -> aplikácia Android Auto (ZLink), ak je vybraná
        if (media.state.value.fromPhone) {
            val aa = aaAppInfo()
            if (aa != null && AppRepository.launch(ctx, aa)) return
        }
        if (!media.openPlayer()) launchSlot(1)
    }

    fun onUserActivity() {
        activityTick++
    }

    fun goSleep() {
        pickerSlot = null
        recenterMap() // po ručnom posune by sa inak spánková mapa neotáčala
        screen = Screen.SLEEP
    }

    fun wake() {
        screen = Screen.HOME
        onUserActivity()
    }

    fun updateSleepMinutes(v: Int) {
        sleepMinutes = v
        prefs.sleepMinutes = v
        onUserActivity()
    }

    fun dismissCrash() {
        CrashLog.clear(ctx)
        lastCrash = null
    }

    fun copyCrash() {
        val text = lastCrash ?: return
        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Polaris chyba", text))
        toast("Skopírované – vlož to do chatu")
    }

    /** Zoznam upozornení z mobilu (zvonček, ťuknutie na okienko). */
    fun openNotifications() {
        pickerSlot = null
        screen = Screen.NOTIFS
        onUserActivity()
    }

    fun goHome() {
        screen = Screen.HOME
        pickerSlot = null
    }

    // ---------- offline mapa ----------

    fun zoomIn() = setZoom(shownZoom + 1)
    fun zoomOut() = setZoom(shownZoom - 1)

    fun onMapUserMove() {
        mapFollow = false
        zoomer.pause(android.os.SystemClock.elapsedRealtime())
        mapTouchCount++
    }

    fun recenterMap() {
        mapFollow = true
        headingTick(speed.state.value)
    }

    /** Zoom zmenený gestom priamo na mape. */
    fun onMapZoomChanged(z: Int) {
        if (z != shownZoom) setZoom(z)
    }

    /** Ručné priblíženie (tlačidlá, gesto) – uloží sa a automatiku na chvíľu pozastaví. */
    private fun setZoom(z: Int) {
        mapZoom = z.coerceIn(MIN_ZOOM, MAX_ZOOM)
        prefs.mapZoom = mapZoom
        shownZoom = mapZoom
        zoomer.pause(android.os.SystemClock.elapsedRealtime())
    }

    /** Každý nový stav GPS: bez signálu alebo bez rýchlosti ostáva priblíženie, aké je. */
    private fun autoZoomTick(s: sk.altea.launcher.location.GpsState) {
        if (s.fixLost || !s.speedKnown) return zoomer.onLost()
        if (s.fixElapsedMs == zoomFixMs) return // zmenili sa iba satelity
        zoomFixMs = s.fixElapsedMs
        zoomer.onSpeed(s.speedKmh, s.fixElapsedMs)
        if (!autoZoom || !mapFollow) return
        val z = zoomer.step(shownZoom, autoZoomLevels, s.fixElapsedMs)
        if (z == shownZoom) return
        android.util.Log.i("PolarisZoom", "${s.speedKmh.roundToInt()} km/h: priblíženie $shownZoom -> $z")
        shownZoom = z
    }

    /** Kým používateľ mapu posúva, alebo auto stojí či nemá signál, otočenie ostáva. */
    private fun headingTick(s: sk.altea.launcher.location.GpsState) {
        if (!rotateMap || !mapFollow || s.fixLost) return
        mapHeading = MapHeading.next(mapHeading, s.bearing ?: return)
    }

    fun updateRotateMap(v: Boolean) {
        rotateMap = v
        prefs.rotateMap = v
        if (v) headingTick(speed.state.value) else mapHeading = 0f
    }

    fun updateAutoZoom(v: Boolean) {
        autoZoom = v
        prefs.autoZoom = v
        zoomer.resume()
        if (!v) shownZoom = mapZoom
    }

    fun updateAutoZoomLevel(range: Int, z: Int) = chooseAutoZoomLevels(
        autoZoomLevels.toMutableList().also { it[range] = z.coerceIn(MIN_ZOOM, MAX_ZOOM) },
    )

    fun chooseAutoZoomLevels(v: List<Int>) {
        autoZoomLevels = v
        prefs.autoZoomLevels = v
    }

    fun updateDarkMap(v: Boolean) {
        darkMap = v
        prefs.darkMap = v
    }

    /** Skopíruje vybrané .map súbory (USB kľúč, Stiahnuté…) do launchera a overí ich. */
    fun importMaps(uris: List<Uri>) {
        if (mapImporting || uris.isEmpty()) return
        viewModelScope.launch {
            mapImporting = true
            val errors = mutableListOf<String>()
            uris.forEachIndexed { i, uri ->
                mapImportStep = if (uris.size > 1) "${i + 1}/${uris.size}" else ""
                mapImportProgress = 0f
                withContext(Dispatchers.IO) { copyMap(uri) }?.let { errors += it }
            }
            mapFiles = mapStore.list()
            mapVersion++
            mapImporting = false
            toast(
                if (errors.isEmpty()) "Nahraté mapy: " + mapFiles.joinToString { MapStore.labelOf(it.name) }
                else errors.joinToString("\n")
            )
        }
    }

    /** @return null pri úspechu, inak text chyby */
    private fun copyMap(uri: Uri): String? {
        val tmp = mapStore.tmpFile()
        var name = "mapa.map"
        var total = -1L
        try {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) name = c.getString(ni) ?: name
                    if (si >= 0 && !c.isNull(si)) total = c.getLong(si)
                }
            }
            val free = tmp.parentFile?.usableSpace ?: Long.MAX_VALUE
            if (total > 0 && free < total + MAP_RESERVE_BYTES) {
                return "$name: málo miesta v rádiu (treba ${total shr 20} MB, voľných ${free shr 20} MB)"
            }
            val input = ctx.contentResolver.openInputStream(uri) ?: return "Súbor sa nedá otvoriť"
            input.use { inp ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    var copied = 0L
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        copied += n
                        if (total > 0) mapImportProgress = (copied.toFloat() / total).coerceIn(0f, 1f)
                    }
                }
            }
            // overenie, že je to platná mapa Mapsforge
            try {
                MapFile(tmp).close()
            } catch (e: Exception) {
                tmp.delete()
                return "$name nie je mapa Mapsforge (.map)"
            }
            if (!mapStore.commit(tmp, name)) {
                tmp.delete()
                return "Mapu sa nepodarilo uložiť"
            }
            return null
        } catch (e: Exception) {
            tmp.delete()
            return "Chyba pri nahrávaní: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun deleteMap(file: File) {
        file.delete()
        mapFiles = mapStore.list()
        mapVersion++
        toast("Mapa odstránená: ${MapStore.labelOf(file.name)}")
    }

    fun resetTrip() {
        speed.resetTrip()
        toast("Nová jazda – palubný počítač vynulovaný")
    }

    fun resetRefuel() {
        speed.resetRefuel()
        toast("Počítadlo od tankovania vynulované")
    }

    fun reset0100() {
        speed.reset0100()
        toast("Časy 0–100 vymazané")
    }

    // ---------- detaily na mape ----------

    /** Zapnuté vrstvy detailov hlavnej mapy (id z [sk.altea.launcher.ui.MAP_LAYERS]). */
    var mapLayers by mutableStateOf(prefs.mapLayers ?: DEFAULT_MAP_LAYERS)
        private set

    fun toggleMapLayer(id: String) = chooseMapLayers(if (id in mapLayers) mapLayers - id else mapLayers + id)

    fun chooseMapLayers(v: Set<String>) {
        mapLayers = v
        prefs.mapLayers = v
    }

    // ---------- jas podľa slnka ----------

    var autoBrightness by mutableStateOf(prefs.autoBrightness)
        private set
    var brightDay by mutableIntStateOf(prefs.brightDay)
        private set
    var brightNight by mutableIntStateOf(prefs.brightNight)
        private set
    /** Smie launcher meniť systémový jas (aj keď je na obrazovke Android Auto / iná aplikácia)? */
    var canWriteSettings by mutableStateOf(Settings.System.canWrite(app))
        private set

    fun updateAutoBrightness(v: Boolean) { autoBrightness = v; prefs.autoBrightness = v }
    fun updateBrightDay(v: Int) { brightDay = v; prefs.brightDay = v }
    fun updateBrightNight(v: Int) { brightNight = v; prefs.brightNight = v }
    fun refreshCanWriteSettings() { canWriteSettings = Settings.System.canWrite(ctx) }

    fun openWriteSettingsPermission() = startSafe(
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}")),
        "Rádio nemá túto obrazovku povolení",
    )

    /** Želaný jas 0.0–1.0 práve teraz (podľa slnka v mieste, kde si; inak stred SR). */
    fun brightnessNow(nowMs: Long = System.currentTimeMillis()): Float {
        val s = speed.state.value
        val f = SunCalc.dayFactor(nowMs, s.lat ?: 48.7, s.lon ?: 19.7)
        val pct = brightNight + (brightDay - brightNight) * f
        return (pct / 100.0).toFloat().coerceIn(0.02f, 1f)
    }

    // ---------- domov ----------

    /** Domovská poloha (lat, lon) alebo null. */
    var home by mutableStateOf(prefs.home)
        private set

    fun setHomeHere() {
        val s = speed.state.value
        if (s.lat == null || s.lon == null) {
            toast("Čakám na GPS polohu – skús to o chvíľu")
            return
        }
        home = s.lat to s.lon
        prefs.home = home
        toast("Domov uložený")
    }

    fun clearHome() {
        home = null
        prefs.home = null
    }

    /** Odhad cesty domov: vzdušná vzdialenosť, odhad po cestách, minúty a smer (° od severu). */
    data class HomeEstimate(val airKm: Double, val roadKm: Double, val minutes: Int, val bearing: Float)

    fun homeEstimate(lat: Double, lon: Double): HomeEstimate? {
        val (hLat, hLon) = home ?: return null
        val res = FloatArray(2)
        android.location.Location.distanceBetween(lat, lon, hLat, hLon, res)
        val airKm = res[0] / 1000.0
        // cesty nejdú vzdušnou čiarou: v meste viac okľúk, na dlhšie trasy menej
        val roadKm = airKm * if (airKm < 5) 1.4 else 1.25
        // priemerná rýchlosť z posledných jázd (bez krátkych presunov), inak 50 km/h
        val recent = car.trips.value.filter { it.distanceM >= 2000 && it.movingMs > 0 }.take(20)
        val avg = if (recent.isEmpty()) 50.0
        else (recent.sumOf { it.distanceM } / 1000.0 / (recent.sumOf { it.movingMs } / 3_600_000.0)).coerceIn(25.0, 90.0)
        val minutes = (roadKm / avg * 60).roundToInt().coerceAtLeast(1)
        return HomeEstimate(airKm, roadKm, minutes, (res[1] + 360f) % 360f)
    }

    /** Spustí navigáciu domov v aplikácii z bočného panela (Google Mapy, Waze…), inak v hocijakej mapovej. */
    fun navigateHome() {
        val (lat, lon) = home ?: return
        val pkg = appFor(0)?.packageName
        val ll = "%.6f,%.6f".format(java.util.Locale.US, lat, lon)
        val uri = when (pkg) {
            "com.google.android.apps.maps" -> "google.navigation:q=$ll"
            "com.waze" -> "https://waze.com/ul?ll=$ll&navigate=yes"
            else -> "geo:$ll?q=$ll(Domov)"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        if (pkg != null && startSafe(Intent(intent).setPackage(pkg), null)) return
        startSafe(intent, "Nenašla sa aplikácia na navigáciu")
    }

    // ---------- deň / noc ----------

    fun updateMapMode(v: Int) {
        mapMode = v
        prefs.mapMode = v
    }

    /** Tmavá mapa? Pri automatike podľa východu/západu slnka v mieste, kde si (inak stred SR). */
    fun isMapDark(nowMs: Long, lat: Double?, lon: Double?): Boolean = when (mapMode) {
        1 -> false
        2 -> true
        else -> SunCalc.isNight(nowMs, lat ?: 48.7, lon ?: 19.7)
    }

    // ---------- tankovanie a pripomienky ----------

    fun addFuel(liters: Double, price: Double, km: Double, full: Boolean) {
        car.addFuel(FuelEntry(System.currentTimeMillis(), System.currentTimeMillis(), liters, price, km, full))
        speed.resetRefuel()
        toast("Tankovanie uložené")
    }

    fun deleteFuel(e: FuelEntry) {
        car.deleteFuel(e.id)
        toast("Tankovanie zmazané")
    }

    fun totalKm(): Double = speed.trip.value.totalM / 1000.0

    fun saveReminder(r: Reminder) {
        car.upsertReminder(r)
        toast("Pripomienka uložená")
    }

    fun completeReminder(r: Reminder) {
        car.completeReminder(r, totalKm())
        toast(if (r.repeatMonths > 0 || r.repeatKm > 0) "Hotovo – ďalší termín nastavený" else "Pripomienka splnená")
    }

    fun deleteReminder(r: Reminder) {
        car.deleteReminder(r.id)
    }

    fun openCar(tab: Int) {
        carTab = tab
        screen = Screen.CAR
    }

    /** Kniha jázd ako CSV (otvoríš v Exceli). Oddeľovač ; kvôli slovenskému Excelu. */
    fun exportTrips(uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openOutputStream(uri)?.use { it.write(tripsCsv().toByteArray(Charsets.UTF_8)) }
                        ?: error("no stream")
                }.isSuccess
            }
            toast(if (ok) "Kniha jázd uložená" else "Export sa nepodaril")
        }
    }

    /** Kniha jázd ako CSV (bodkočiarky, slovenské čísla – otvorí sa priamo v Exceli). */
    private fun tripsCsv(): String {
        val df = java.text.SimpleDateFormat("d.M.yyyy", java.util.Locale.forLanguageTag("sk-SK"))
        val tf = java.text.SimpleDateFormat("HH:mm", java.util.Locale.forLanguageTag("sk-SK"))
        fun n(v: Double, d: Int) = String.format(java.util.Locale.forLanguageTag("sk-SK"), "%.${d}f", v)
        fun gps(lat: Double?, lon: Double?) =
            if (lat != null && lon != null) String.format(java.util.Locale.US, "%.5f %.5f", lat, lon) else ""
        val sb = StringBuilder("﻿")
        sb.append("Dátum;Začiatok;Koniec;Km;Čas jazdy (min);Priemer km/h;Max km/h;Štart GPS;Cieľ GPS\n")
        car.trips.value.reversed().forEach { t ->
            sb.append(df.format(java.util.Date(t.startMs))).append(';')
                .append(tf.format(java.util.Date(t.startMs))).append(';')
                .append(tf.format(java.util.Date(t.endMs))).append(';')
                .append(n(t.distanceM / 1000.0, 1)).append(';')
                .append(t.movingMs / 60_000L).append(';')
                .append(n(t.avgKmh, 0)).append(';')
                .append(n(t.maxKmh.toDouble(), 0)).append(';')
                .append(gps(t.startLat, t.startLon)).append(';')
                .append(gps(t.endLat, t.endLon)).append('\n')
        }
        return sb.toString()
    }

    // ---------- záloha na USB ----------

    private val backup = BackupManager(app)

    /** Rádio nemá systémový výber priečinka → USB kľúč sa hľadá priamo. */
    var backupDirect by mutableStateOf(backup.prefs.direct)
        private set
    /** Priamy režim: kde je posledná záloha („“ = ešte nebola), či je na kľúči a výsledok hľadania. */
    var backupPath by mutableStateOf(backup.prefs.lastPath)
        private set
    var backupPlace by mutableStateOf(backup.prefs.lastPlace)
        private set
    var backupOnUsb by mutableStateOf(backup.prefs.lastOnUsb)
        private set
    var backupAppFolder by mutableStateOf(backup.prefs.lastAppFolder)
        private set
    var backupReport by mutableStateOf(backup.prefs.report)
        private set
    var storageGranted by mutableStateOf(backup.hasStoragePermission())
        private set
    /** Zálohy ponúknuté na obnovu bez systémového výberu súboru; null = zoznam je zavretý. */
    var restoreList by mutableStateOf<List<FoundBackup>?>(null)
        private set
    /** Záloha čakajúca na potvrdenie „prepísať súčasné dáta“. */
    var restorePending by mutableStateOf<RestoreRequest?>(null)

    class RestoreRequest(val label: String, val run: () -> String?)

    /** Existuje v rádiu naozaj systémový výber priečinka? (Niektoré zostavy majú iba prázdnu náhradu.) */
    fun folderPickerAvailable(): Boolean {
        val pkg = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).resolveActivity(ctx.packageManager)?.packageName ?: return false
        return !pkg.contains("stub", ignoreCase = true)
    }

    /** Pri štarte: ak kľúč ešte nie je vybraný a výber v rádiu neexistuje, prejdi na priamy režim. */
    fun detectDirectBackup() {
        if (!backupDirect && backup.prefs.treeUri == null && !folderPickerAvailable()) useDirectBackup()
    }

    fun useDirectBackup() {
        backup.prefs.direct = true
        backup.prefs.lastDay = "" // nové miesto -> zálohuj hneď
        backupDirect = true
        android.util.Log.i(BACKUP_TAG, "priamy režim (bez výberu priečinka)")
    }

    /** Raz si vypýtaj prístup k úložisku samo od seba (potom už iba ťuknutím v Nastaveniach). */
    fun shouldAskStorage(): Boolean {
        if (!backupDirect || !backupEnabled || backup.prefs.askedStorage || backup.hasStoragePermission()) return false
        backup.prefs.askedStorage = true
        return true
    }

    fun openRestoreList() {
        viewModelScope.launch { restoreList = withContext(Dispatchers.IO) { backup.direct().findAll() } }
    }

    fun closeRestoreList() { restoreList = null }

    fun askRestore(b: FoundBackup) {
        restorePending = RestoreRequest("${b.file.name} (${b.place})") { backup.restore(b.file) }
    }

    fun askRestore(uri: Uri) {
        restorePending = RestoreRequest(uri.lastPathSegment?.substringAfterLast('/') ?: "vybraný súbor") { backup.restore(uri) }
    }

    var backupEnabled by mutableStateOf(backup.prefs.enabled)
        private set
    var backupTarget by mutableStateOf(backup.prefs.treeUri?.let { backup.prefs.treeName })
        private set
    var backupLastMs by mutableLongStateOf(backup.prefs.lastMs)
        private set
    var backupError by mutableStateOf(backup.prefs.lastError)
        private set
    var backupRunning by mutableStateOf(false)
        private set
    /** Zálohy na kľúči (najnovšia prvá); null = kľúč nie je pripojený / nevybraný. */
    var backupList by mutableStateOf<List<String>?>(null)
        private set

    fun updateBackupEnabled(v: Boolean) {
        backupEnabled = v
        backup.prefs.enabled = v
        if (v) maybeBackup()
    }

    /** Používateľ vybral priečinok na USB kľúči. */
    fun setBackupTarget(uri: Uri) {
        backupTarget = backup.setTree(uri)
        backupDirect = false
        backupError = ""
        backupNow(manual = true)
    }

    /** Ručné „Zálohovať teraz“ (prepíše dnešnú zálohu). */
    fun backupNow(manual: Boolean = true) {
        if (backupRunning) return
        viewModelScope.launch {
            backupRunning = true
            val err = withContext(Dispatchers.IO) { backup.backupNow(tripsCsv()) }
            backupRunning = false
            backupLastMs = backup.prefs.lastMs
            backupError = err ?: ""
            backupPath = backup.prefs.lastPath
            backupPlace = backup.prefs.lastPlace
            backupOnUsb = backup.prefs.lastOnUsb
            backupAppFolder = backup.prefs.lastAppFolder
            backupReport = backup.prefs.report
            storageGranted = backup.hasStoragePermission()
            refreshBackupList()
            android.util.Log.i(BACKUP_TAG, if (err == null) "záloha hotová" else "záloha zlyhala: $err")
            if (manual) {
                Toast.makeText(
                    ctx, err ?: if (backupDirect) "Záloha uložená: $backupPlace" else "Záloha uložená na USB kľúč", Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    /** Automatická denná záloha – iba ak dnes ešte nebola a kľúč je pripojený. */
    fun maybeBackup() {
        if (backupRunning || !backup.isDue()) return
        viewModelScope.launch {
            val available = withContext(Dispatchers.IO) { backup.canRunNow() }
            if (available) backupNow(manual = false)
        }
    }

    fun refreshBackupList() {
        viewModelScope.launch {
            backupList = withContext(Dispatchers.IO) { backup.list() }
        }
    }

    /** Obnova zo ZIP zálohy – po úspechu sa launcher reštartuje. */
    fun confirmRestore() {
        val request = restorePending ?: return
        restorePending = null
        viewModelScope.launch {
            speed.stop() // nech GPS neprepíše obnovené počítadlá
            val err = withContext(Dispatchers.IO) { request.run() }
            if (err != null) {
                speed.start()
                toast(err)
                return@launch
            }
            toast("Záloha obnovená – launcher sa reštartuje")
            delay(1_200)
            val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            if (i != null) ctx.startActivity(i)
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    fun clearTrips() {
        car.clearTrips()
        toast("História jázd vymazaná")
    }

    // ---------- Android Auto ----------

    fun aaAppInfo(): AppInfo? {
        val key = aaApp ?: return null
        return apps.firstOrNull { it.key == key } ?: apps.firstOrNull { it.packageName == key.substringBefore('/') }
    }

    fun chooseAaApp(key: String?) {
        aaApp = key
        prefs.aaApp = key
        media.projectionPackage = key?.substringBefore('/')
        media.start()
    }

    fun updateAaOnUsb(v: Boolean) {
        aaOnUsb = v
        prefs.aaOnUsb = v
    }

    fun updateAaOnBt(v: Boolean) {
        aaOnBt = v
        prefs.aaOnBt = v
    }

    fun updateAaReturnHome(v: Boolean) {
        aaReturnHome = v
        prefs.aaReturnHome = v
    }

    /** Mobil pripojený -> po 2,5 s spusti Android Auto aplikáciu rádia. */
    fun onPhoneConnected() {
        val app = aaAppInfo() ?: return
        aaJob?.cancel()
        aaJob = viewModelScope.launch {
            delay(2500)
            if (!AppRepository.launch(ctx, app)) toast("Android Auto sa nepodarilo spustiť")
        }
    }

    /** Mobil odpojený -> späť na launcher. */
    fun onPhoneDisconnected() {
        aaJob?.cancel()
        if (!aaReturnHome || aaApp == null) return
        runCatching {
            ctx.startActivity(
                Intent(ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            )
        }
    }

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(ctx)

    fun openOverlayPermission() = startSafe(
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName)),
        "Rádio nemá túto obrazovku",
    )

    // ---------- nastavenia ----------

    fun selectAccent(i: Int) {
        accentIndex = i
        prefs.accentIndex = i
    }

    fun updateUse24h(v: Boolean) {
        use24h = v
        prefs.use24h = v
    }

    fun updateShowSeconds(v: Boolean) {
        showSeconds = v
        prefs.showSeconds = v
    }

    fun updateStatusBarSpace(v: Boolean) {
        statusBarSpace = v
        prefs.statusBarSpace = v
    }

    fun updateStatusBarDp(v: Int) {
        statusBarDp = v
        prefs.statusBarDp = v
    }

    fun copyMediaDiagnostics() {
        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Polaris hudba", media.diagnostics()))
        toast("Skopírované – vlož to do chatu")
    }

    fun updateFullscreen(v: Boolean) {
        fullscreen = v
        prefs.fullscreen = v
    }

    fun updateCarName(v: String) {
        val name = v.take(24)
        carName = name
        prefs.carName = name
    }

    // ---------- systémové obrazovky ----------

    fun openNotificationAccess() =
        startSafe(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), "Rádio nemá túto obrazovku – použi ADB príkaz z README")

    fun openHomeSettings() {
        if (!startSafe(Intent(Settings.ACTION_HOME_SETTINGS), null)) {
            startSafe(Intent(Settings.ACTION_SETTINGS), "Nastavenia sa nepodarilo otvoriť")
        }
    }

    fun openSystemSettings() = startSafe(Intent(Settings.ACTION_SETTINGS), "Nastavenia sa nepodarilo otvoriť")

    fun openLocationSettings() =
        startSafe(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS), "Nastavenia polohy sa nepodarilo otvoriť")

    fun openAppInfo(app: AppInfo) = startSafe(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.packageName, null)),
        "Detail aplikácie sa nepodarilo otvoriť",
    )

    private fun startSafe(intent: Intent, errorMessage: String?): Boolean = try {
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        errorMessage?.let { toast(it) }
        false
    }

    /** Verzia nainštalovaného launchera („3.0“). */
    val versionName: String =
        runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "?"

    fun toast(msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

    companion object {
        const val MUSIC_TAG = "AlteaMusic"
        const val BACKUP_TAG = "AlteaBackup"
        /** Koľko miesta má po nahratí mapy v rádiu ostať. */
        private const val MAP_RESERVE_BYTES = 200L shl 20
        const val MIN_ZOOM = 10
        const val MAX_ZOOM = 19
    }
}
