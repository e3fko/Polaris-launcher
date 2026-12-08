package sk.altea.launcher.ui

import org.mapsforge.map.rendertheme.XmlRenderTheme
import org.mapsforge.map.rendertheme.XmlRenderThemeMenuCallback
import org.mapsforge.map.rendertheme.XmlThemeResourceProvider
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import java.io.ByteArrayInputStream
import java.io.InputStream

/** Jedna zapínateľná vrstva detailov hlavnej mapy (kategória v téme Mapsforge MOTORIDER). */
data class MapLayer(val id: String, val label: String, val hint: String, val default: Boolean)

/**
 * Čo sa dá na mape zapnúť/vypnúť (Nastavenia → Offline mapa → Čo zobrazovať na mape).
 * Id sú kategórie (`cat="…"`) témy MOTORIDER; `x_…` sú naše vlastné, doplnené v [AlteaMapTheme].
 * Cesty, obce, mestá a názvy ulíc sa zobrazujú vždy.
 */
val MAP_LAYERS = listOf(
    MapLayer("fuel", "Čerpacie stanice", "benzínky", true),
    MapLayer("parking", "Parkoviská", "symbol P", true),
    MapLayer("emergency", "Pohotovosť", "nemocnice, polícia, hasiči", true),
    MapLayer("charging_station", "Nabíjačky áut", "elektromobily", false),
    MapLayer("nature", "Zeleň", "lesy, lúky, parky (farebné plochy)", true),
    MapLayer("off_road", "Poľné a lesné cesty", "chodníky, poľné cesty", true),
    MapLayer("road_detail", "Čísla ciest", "pri menšom priblížení", true),
    MapLayer("food", "Reštaurácie a kaviarne", "aj bary, rýchle občerstvenie", false),
    MapLayer("accommodation", "Ubytovanie", "hotely, penzióny, kempy", false),
    MapLayer("shop", "Obchody", "", false),
    MapLayer("money", "Banky a bankomaty", "", false),
    MapLayer("attraction", "Pamiatky a kostoly", "hrady, múzeá, pomníky, informácie", false),
    MapLayer("entertainment", "Zábava", "kiná, divadlá", false),
    MapLayer("misc", "Šport a ostatné", "ihriská, kúpaliská, pošty…", false),
    MapLayer("public_transport", "Zastávky", "autobusy, vlaky", false),
    MapLayer("mountain_peak", "Vrcholy kopcov", "názov a nadmorská výška", false),
    MapLayer("mountain_pass", "Horské sedlá", "", false),
    MapLayer("view", "Vyhliadky", "", false),
    MapLayer("x_locality", "Názvy lokalít", "chotáre, hory, samoty (napr. „Staré hory“)", false),
    MapLayer("x_nature_names", "Názvy lesov a vôd", "", false),
    MapLayer("housenumber", "Čísla domov", "", false),
)

val DEFAULT_MAP_LAYERS: Set<String> = MAP_LAYERS.filter { it.default }.map { it.id }.toSet()

/**
 * Téma MOTORIDER, v ktorej sa vykreslia iba zvolené kategórie.
 * Niektoré popisy v pôvodnej téme kategóriu nemajú (miestne názvy, názvy lesov a vôd) –
 * pri načítaní im ju doplníme, aby sa dali vypnúť.
 */
class AlteaMapTheme(private val enabled: Set<String>) : XmlRenderTheme {
    private val base = MapsforgeThemes.MOTORIDER
    private var callback: XmlRenderThemeMenuCallback? =
        XmlRenderThemeMenuCallback { enabled.toSet() }

    override fun getMenuCallback(): XmlRenderThemeMenuCallback? = callback
    override fun setMenuCallback(menuCallback: XmlRenderThemeMenuCallback?) { callback = menuCallback }
    override fun getRelativePathPrefix(): String = base.relativePathPrefix
    override fun getResourceProvider(): XmlThemeResourceProvider? = base.resourceProvider
    override fun setResourceProvider(resourceProvider: XmlThemeResourceProvider?) {}

    override fun getRenderThemeAsStream(): InputStream = ByteArrayInputStream(patchedXml.toByteArray(Charsets.UTF_8))

    // téma sa líši iba výberom kategórií → equals/hashCode podľa neho (Mapsforge ich používa v kľúčoch dlaždíc)
    override fun equals(other: Any?) = other is AlteaMapTheme && other.enabled == enabled
    override fun hashCode() = enabled.hashCode()

    companion object {
        private val PATCHES = listOf(
            """<rule e="any" k="place" v="locality" zoom-min="15">""" to
                """<rule cat="x_locality" e="any" k="place" v="locality" zoom-min="15">""",
            """<rule e="node" k="place" v="isolated_dwelling|neighbourhood" zoom-min="15">""" to
                """<rule cat="x_locality" e="node" k="place" v="isolated_dwelling|neighbourhood" zoom-min="15">""",
            """<rule e="way" k="natural" v="water" zoom-min="15">""" to
                """<rule cat="x_nature_names" e="way" k="natural" v="water" zoom-min="15">""",
            """<rule e="way" k="natural" v="wood" zoom-min="16">""" to
                """<rule cat="x_nature_names" e="way" k="natural" v="wood" zoom-min="16">""",
        )

        /** Pôvodná téma s doplnenými kategóriami (načíta sa raz). Ak sa niečo nenájde, ostane bez zmeny. */
        private val patchedXml: String by lazy {
            var xml = MapsforgeThemes.MOTORIDER.renderThemeAsStream.use { it.readBytes().toString(Charsets.UTF_8) }
            for ((from, to) in PATCHES) xml = xml.replace(from, to)
            xml
        }
    }
}
