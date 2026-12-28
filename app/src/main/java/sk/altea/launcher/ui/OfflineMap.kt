package sk.altea.launcher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.Rotation
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.android.util.AndroidUtil
import org.mapsforge.map.android.view.MapView
import org.mapsforge.map.datastore.MapDataStore
import org.mapsforge.map.datastore.MultiMapDataStore
import org.mapsforge.map.layer.cache.InMemoryTileCache
import org.mapsforge.map.layer.cache.TileCache
import org.mapsforge.map.layer.labels.LabelLayer
import org.mapsforge.map.layer.overlay.Marker
import org.mapsforge.map.layer.renderer.TileRendererLayer
import org.mapsforge.map.model.common.Observer
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.rendertheme.ExternalRenderTheme
import sk.altea.launcher.location.MapGlide
import sk.altea.launcher.location.MapHeading
import sk.altea.launcher.ui.theme.Palette
import java.io.File
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

private class MapHolder(
    val view: MapView,
    val cache: TileCache,
    val store: MapDataStore,
    val marker: Marker,
    val markerBitmaps: HashMap<Int, org.mapsforge.core.graphics.Bitmap>,
    val layer: TileRendererLayer,
    /** Aktuálne vykreslené vrstvy detailov (iba hlavná mapa; null = obrysová mapa). */
    var layers: Set<String>?,
    /** Značka domova (pod šípkou polohy). */
    val homeMarker: Marker,
    val zoom: ZoomTracker,
    /** O koľko stupňov je mapa otočená (−smer jazdy); po zmene veľkosti sa použije znova. */
    var degrees: Float = 0f,
    /** Plynulý presun medzi polohami z GPS. */
    val glide: MapGlide = MapGlide(),
    var follow: Boolean = true,
    var hasFix: Boolean = false,
    var dark: Boolean = false,
)

/** Naposledy známe priblíženie – odlíši gesto používateľa od zmeny, ktorú si vyžiadal launcher. Iba hlavné vlákno. */
private class ZoomTracker(var known: Int)

/**
 * Offline mapa Mapsforge.
 * - posúvanie prstom, priblíženie dvoma prstami / dvojklikom
 * - [follow] = true -> stred mapy sleduje polohu z GPS
 * - šípka polohy je vrstva priamo v mape
 * - [files] = mapy krajín, kreslia sa ako jedna
 * - [heading] = smer, ktorý má byť hore (mapa sa otáča); null = hore je stále sever
 */
@Composable
fun OfflineMap(
    files: List<File>,
    lat: Double?,
    lon: Double?,
    bearing: Float?,
    hasFix: Boolean,
    follow: Boolean,
    zoom: Int,
    dark: Boolean,
    onUserMove: () -> Unit,
    onZoomChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
    outline: Boolean = false,
    layers: Set<String> = DEFAULT_MAP_LAYERS,
    home: Pair<Double, Double>? = null,
    heading: Float? = null,
) {
    val context = LocalContext.current
    val currentOnUserMove by rememberUpdatedState(onUserMove)
    val currentOnZoom by rememberUpdatedState(onZoomChanged)

    val rotating = heading != null
    val result = remember(files, outline, rotating) {
        runCatching {
            createHolder(
                context, files, outline, rotating, layers,
                onUserMove = { currentOnUserMove() },
                onZoom = { currentOnZoom(it) },
            )
        }
    }
    val holder = result.getOrNull()

    if (holder == null) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(
                "Mapu sa nepodarilo otvoriť: ${result.exceptionOrNull()?.message ?: "neznáma chyba"}",
                color = Palette.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(24.dp),
            )
        }
        return
    }

    DisposableEffect(holder) {
        onDispose {
            runCatching { holder.view.destroyAll() }
            runCatching { holder.cache.destroy() }
            runCatching { holder.store.close() }
            // spoločnú cache obrázkov nemažeme – používa ju aj druhá mapa (hlavná vs. spánok)
        }
    }

    // nová poloha: mapa sa k nej plynulo presunie (krátka slučka, po dobehnutí nič nebeží)
    LaunchedEffect(holder, lat, lon, bearing, heading) {
        if (lat == null || lon == null) return@LaunchedEffect
        val glide = holder.glide
        glide.target(lat, lon, heading ?: 0f, bearing ?: 0f, SystemClock.elapsedRealtime())
        while (true) {
            val moving = glide.step(SystemClock.elapsedRealtime())
            showPosition(holder)
            if (!moving) break
            delay(GLIDE_FRAME_MS)
        }
    }

    // nová mapa = nový View; bez key by AndroidView ďalej ukazoval starý, už zničený (prázdna mapa po prepnutí otáčania)
    key(holder) {
        AndroidView(
            factory = { holder.view },
            modifier = modifier.clipToBounds(), // mapa kreslí s presahom – orež na svoju plochu
            update = { v ->
                // domček na mieste domova (pri tmavej mape vopred „od-invertovaný“ ako šípka)
                if (home != null) {
                    val hb = holder.markerBitmaps.getOrPut(HOME_KEY + if (dark) 1 else 0) { homeBitmap(v.context, dark) }
                    if (holder.homeMarker.bitmap !== hb) {
                        hb.incrementRefCount()
                        holder.homeMarker.bitmap = hb
                    }
                    holder.homeMarker.latLong = LatLong(home.first, home.second)
                }
                if (holder.homeMarker.isVisible != (home != null)) {
                    holder.homeMarker.isVisible = home != null
                    holder.homeMarker.requestRedraw()
                }
                if (v.model.mapViewPosition.zoomLevel.toInt() != zoom) {
                    holder.zoom.known = zoom
                    v.setZoomLevel(zoom.toByte()) // Mapsforge ho animuje 250 ms okolo stredu
                }
                holder.follow = follow
                holder.hasFix = hasFix
                holder.dark = dark
                showPosition(holder)
                // zmena „Čo zobrazovať na mape“ -> nová téma na tej istej vrstve, staré dlaždice preč
                if (holder.layers != null && holder.layers != layers) {
                    holder.layers = layers
                    holder.layer.renderThemeFuture?.decrementRefCount()
                    holder.layer.setXmlRenderTheme(AlteaMapTheme(layers))
                    holder.cache.purge()
                    holder.layer.requestRedraw()
                }
                applyDarkFilter(v, dark)
            },
        )
    }
}

@SuppressLint("ClickableViewAccessibility")
private fun createHolder(
    context: Context,
    files: List<File>,
    outline: Boolean,
    rotating: Boolean,
    layers: Set<String>,
    onUserMove: () -> Unit,
    onZoom: (Int) -> Unit,
): MapHolder {
    val view = MapView(context)
    view.isClickable = !outline // obrysová mapa (spánok) nie je dotyková
    // farba mimo mapového súboru (inak svetlosivá) – čierna pre spánok, pri tmavej mape ju invertuje filter
    view.model.displayModel.setBackgroundColor(if (outline) 0xFF000000.toInt() else 0xFFEEEEEE.toInt())
    view.mapScaleBar.isVisible = false
    view.setBuiltInZoomControls(false)

    // staré diskové cache dlaždíc z verzií ≤ 2.7 už nepoužívame – uprac ich
    context.externalCacheDir?.let { dir ->
        runCatching { File(dir, "altea_map").deleteRecursively(); File(dir, "altea_map_outline").deleteRecursively() }
    }
    // Cache dlaždíc iba v pamäti (AndroidUtil.createTileCache by pridal aj diskovú úroveň).
    val tileSize = view.model.displayModel.tileSize
    val overdraw = view.model.frameBufferModel.overdrawFactor
    var cacheSize = AndroidUtil.getMinimumCacheSize(context, tileSize, overdraw, 1f)
    if (rotating) {
        // otočená mapa zaberá viac dlaždíc (najviac štvorec so stranou = uhlopriečka); s malou cache by sa kreslili dokola
        val dm = context.resources.displayMetrics
        val diagonal = hypot(dm.widthPixels.toFloat(), dm.heightPixels.toFloat()).toInt()
        cacheSize = maxOf(cacheSize, AndroidUtil.getMinimumCacheSize(tileSize, overdraw, diagonal, diagonal))
    }
    val cache = InMemoryTileCache(cacheSize)
    val store = openMaps(files)
    // Mapsforge recykluje bitmapy dlaždíc cez JEDEN statický pool (podľa veľkosti dlaždice a priehľadnosti).
    // Obrysová mapa má priehľadné dlaždice (ARGB), hlavná nepriehľadné (RGB 565) -> každá mapa má vlastný pool
    // a dlaždica jednej mapy sa nikdy nemôže objaviť v druhej (pôvodná príčina miešania farebných a obrysových dlaždíc).
    val layer = TileRendererLayer(
        cache, store, view.model.mapViewPosition,
        /* isTransparent = */ outline,
        // na otáčanej mape kreslí popisy samostatná LabelLayer, inak by sa názvy otočili hore nohami spolu s dlaždicou
        /* renderLabels = */ !rotating,
        /* cacheLabels = */ rotating,
        AndroidGraphicFactory.INSTANCE,
    )
    if (outline) {
        // vlastná téma: iba obrysy ciest na čiernom (app/src/main/assets/outline_theme.xml)
        val themeFile = File(context.filesDir, "outline_theme.xml")
        context.assets.open("outline_theme.xml").use { input -> themeFile.outputStream().use { input.copyTo(it) } }
        layer.setXmlRenderTheme(ExternalRenderTheme(themeFile))
    } else {
        layer.setXmlRenderTheme(AlteaMapTheme(layers)) // téma pre jazdu autom (MOTORIDER) so zvolenými detailmi
    }
    view.layerManager.layers.add(layer)
    if (rotating) view.layerManager.layers.add(LabelLayer(AndroidGraphicFactory.INSTANCE, layer.labelStore))

    val bitmaps = HashMap<Int, org.mapsforge.core.graphics.Bitmap>()

    // domov (vrstva pod šípkou polohy, zobrazí sa až keď je domov nastavený)
    val homeFirst = homeBitmap(context, false)
    homeFirst.incrementRefCount()
    bitmaps[HOME_KEY] = homeFirst
    val homeMarker = Marker(store.boundingBox().centerPoint, homeFirst, 0, 0)
    homeMarker.isVisible = false
    view.layerManager.layers.add(homeMarker)

    // šípka polohy
    val first = markerBitmap(context, 0f, false, false)
    first.incrementRefCount()
    bitmaps[0] = first
    val center = store.boundingBox().centerPoint
    val marker = Marker(center, first, 0, 0)
    marker.isVisible = false
    view.layerManager.layers.add(marker)

    // kým nie je GPS, ukáž stred mapového súboru
    view.setCenter(center)
    view.setZoomLevel(9.toByte())
    val tracker = ZoomTracker(9)

    // posun prstom -> prestaň sledovať polohu
    view.setOnTouchListener { _, ev ->
        if (ev.actionMasked == MotionEvent.ACTION_MOVE || ev.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            onUserMove()
        }
        false // MapView udalosť spracuje ďalej (posun, zoom)
    }

    // zoom gestom -> zapíš do nastavení, nech tlačidlá +/- sedia
    view.model.mapViewPosition.addObserver(object : Observer {
        override fun onChange() {
            // počas animácie volá vlákno Mapsforge – porovnáva sa až na hlavnom vlákne
            view.post {
                val z = view.model.mapViewPosition.zoomLevel.toInt()
                if (z != tracker.known) {
                    tracker.known = z
                    onZoom(z)
                }
            }
        }
    })

    val holder = MapHolder(view, cache, store, marker, bitmaps, layer, if (outline) null else layers, homeMarker, tracker)
    // stred otáčania závisí od veľkosti mapy
    view.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
        if (r - l != or - ol || b - t != ob - ot) rotateMap(holder)
    }
    return holder
}

/** Všetky nahraté krajiny ako jedna mapa. Poškodený súbor sa preskočí, chyba je až keď sa neotvorí žiadny. */
private fun openMaps(files: List<File>): MapDataStore {
    val opened = files.map { f -> runCatching { MapFile(f) } }
    val maps = opened.mapNotNull { it.getOrNull() }
    if (maps.isEmpty()) throw opened.firstNotNullOfOrNull { it.exceptionOrNull() } ?: IllegalStateException("žiadna mapa")
    if (maps.size == 1) return maps[0]
    return MultiMapDataStore(MultiMapDataStore.DataPolicy.RETURN_ALL).apply {
        maps.forEach { addMapDataStore(it, false, false) }
    }
}

/** Mapsforge skladá mapu najviac raz za 30 ms, častejšie to nemá zmysel. */
private const val GLIDE_FRAME_MS = 33L

/** Menšie pootočenie nevidno, ale celá mapa by sa kvôli nemu skladala znova. */
private const val MIN_TURN = 0.4f

/** Ukáže polohu z [MapHolder.glide]: stred mapy, otočenie a šípku. Keď sa nič viditeľné nezmenilo, nekreslí sa. */
private fun showPosition(h: MapHolder) {
    val g = h.glide
    if (!g.ready) return
    val v = h.view
    var changed = false

    // Dlaždice sa kreslia na celé pixely, menší posun nevidno. Mapsforge stred mapy zaokrúhľuje, ale značku odsekáva;
    // štvrť pixela navyše dá obom ten istý pixel, inak by sa šípka počas pohybu triasla.
    val size = MercatorProjection.getMapSize(v.model.mapViewPosition.zoomLevel, v.model.displayModel.tileSize)
    val x = floor(MercatorProjection.longitudeToPixelX(g.lon, size))
    val y = floor(MercatorProjection.latitudeToPixelY(g.lat, size))
    fun shows(p: LatLong) = floor(MercatorProjection.longitudeToPixelX(p.longitude, size)) == x &&
        floor(MercatorProjection.latitudeToPixelY(p.latitude, size)) == y
    val pos = LatLong(
        MercatorProjection.pixelYToLatitude(y + 0.25, size),
        MercatorProjection.pixelXToLongitude(x + 0.25, size),
    )
    if (!h.marker.isVisible || !shows(h.marker.latLong)) {
        h.marker.latLong = pos
        changed = true
    }
    if (h.follow && !shows(v.model.mapViewPosition.center)) v.setCenter(pos)
    if (abs(MapHeading.diff(h.degrees, -g.heading)) >= MIN_TURN) {
        h.degrees = -g.heading
        rotateMap(h)
    }

    // šípka polohy (bitmapy sú v cache podľa smeru na displeji po 10°; značky ostávajú vzpriamené aj na otočenej mape)
    val bucket = (((g.bearing + h.degrees) % 360f + 360f) % 360f / 10f).roundToInt() % 36
    val key = bucket * 4 + (if (h.hasFix) 1 else 0) + (if (h.dark) 2 else 0)
    val bmp = h.markerBitmaps.getOrPut(key) { markerBitmap(v.context, bucket * 10f, h.hasFix, h.dark) }
    if (h.marker.bitmap !== bmp) {
        // Marker.setBitmap uvoľní (recykluje) predchádzajúci obrázok – obrázky si držíme
        // v cache, preto im navyšujeme počítadlo referencií, aby sa nikdy nezmazali.
        bmp.incrementRefCount()
        h.marker.bitmap = bmp
        changed = true
    }
    if (changed) {
        h.marker.isVisible = true
        h.marker.requestRedraw()
    }
}

private fun rotateMap(h: MapHolder) {
    val v = h.view
    if (v.width == 0 || v.height == 0) return // otočí sa po rozložení
    v.rotate(Rotation(h.degrees, v.width * 0.5f, v.height * 0.5f))
}

/** Modrý kruh s bielou šípkou otočenou podľa smeru jazdy. */
private fun markerBitmap(context: Context, bearing: Float, active: Boolean, dark: Boolean): org.mapsforge.core.graphics.Bitmap {
    val d = context.resources.displayMetrics.density
    val size = (56 * d).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val cx = size / 2f
    val color = if (active) 0xFF2F7BF5.toInt() else 0xFF5E6776.toInt()
    val p = Paint(Paint.ANTI_ALIAS_FLAG)

    p.color = color
    p.alpha = 70
    c.drawCircle(cx, cx, cx, p)
    p.color = android.graphics.Color.WHITE
    c.drawCircle(cx, cx, 16 * d, p)
    p.color = color
    c.drawCircle(cx, cx, 13 * d, p)

    c.rotate(bearing, cx, cx)
    val arrow = Path().apply {
        moveTo(cx, cx - 8 * d)
        lineTo(cx + 6.5f * d, cx + 7 * d)
        lineTo(cx, cx + 3.5f * d)
        lineTo(cx - 6.5f * d, cx + 7 * d)
        close()
    }
    p.color = android.graphics.Color.WHITE
    c.drawPath(arrow, p)

    // tmavá mapa invertuje celé zobrazenie -> šípku vopred "od-invertujeme", aby ostala modro-biela
    val out = if (dark) {
        val inv = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(inv).drawBitmap(bmp, 0f, 0f, inversePaint)
        inv
    } else bmp
    return AndroidGraphicFactory.convertToBitmap(BitmapDrawable(context.resources, out))
}

private const val HOME_KEY = 10_000

/** Zelený kruh s bielym domčekom – značka domova. */
private fun homeBitmap(context: Context, dark: Boolean): org.mapsforge.core.graphics.Bitmap {
    val d = context.resources.displayMetrics.density
    val size = (40 * d).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val cx = size / 2f
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = android.graphics.Color.WHITE
    c.drawCircle(cx, cx, cx, p)
    p.color = 0xFF2E9E5B.toInt()
    c.drawCircle(cx, cx, cx - 3 * d, p)
    p.color = android.graphics.Color.WHITE
    val house = Path().apply {
        moveTo(cx, cx - 9 * d)          // štít strechy
        lineTo(cx + 9 * d, cx - 1 * d)
        lineTo(cx + 6.5f * d, cx - 1 * d)
        lineTo(cx + 6.5f * d, cx + 8 * d)
        lineTo(cx + 2 * d, cx + 8 * d)
        lineTo(cx + 2 * d, cx + 2.5f * d) // dvere
        lineTo(cx - 2 * d, cx + 2.5f * d)
        lineTo(cx - 2 * d, cx + 8 * d)
        lineTo(cx - 6.5f * d, cx + 8 * d)
        lineTo(cx - 6.5f * d, cx - 1 * d)
        lineTo(cx - 9 * d, cx - 1 * d)
        close()
    }
    c.drawPath(house, p)
    val out = if (dark) {
        val inv = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(inv).drawBitmap(bmp, 0f, 0f, inversePaint)
        inv
    } else bmp
    return AndroidGraphicFactory.convertToBitmap(BitmapDrawable(context.resources, out))
}

/** Inverzia k [darkPaint]: x = 255 - H·y / k (H = otočenie odtieňa o 180°). */
private val inversePaint = Paint().apply {
    val k = 0.9f
    colorFilter = ColorMatrixColorFilter(
        ColorMatrix(
            floatArrayOf(
                0.574f / k, -1.430f / k, -0.144f / k, 0f, 255f,
                -0.426f / k, -0.430f / k, -0.144f / k, 0f, 255f,
                -0.426f / k, -1.430f / k, 0.856f / k, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            )
        )
    )
}

/** Tmavý režim mapy: invertovanie jasu so zachovaním farieb (cesty, voda, les). */
private val darkPaint = Paint().apply {
    val k = 0.9f
    colorFilter = ColorMatrixColorFilter(
        ColorMatrix(
            floatArrayOf(
                0.574f * k, -1.430f * k, -0.144f * k, 0f, 255f * k,
                -0.426f * k, -0.430f * k, -0.144f * k, 0f, 255f * k,
                -0.426f * k, -1.430f * k, 0.856f * k, 0f, 255f * k,
                0f, 0f, 0f, 1f, 0f,
            )
        )
    )
}

private fun applyDarkFilter(v: View, dark: Boolean) {
    if (dark) {
        if (v.layerType != View.LAYER_TYPE_HARDWARE) v.setLayerType(View.LAYER_TYPE_HARDWARE, darkPaint)
    } else {
        if (v.layerType != View.LAYER_TYPE_NONE) v.setLayerType(View.LAYER_TYPE_NONE, null)
    }
}
