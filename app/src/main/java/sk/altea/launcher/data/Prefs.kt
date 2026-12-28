package sk.altea.launcher.data

import android.content.Context
import sk.altea.launcher.location.AutoZoom

/** Jednoduché ukladanie nastavení launchera. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("altea_launcher", Context.MODE_PRIVATE)

    var accentIndex: Int
        get() = sp.getInt("accent", 0)
        set(v) = sp.edit().putInt("accent", v).apply()

    var use24h: Boolean
        get() = sp.getBoolean("use24h", true)
        set(v) = sp.edit().putBoolean("use24h", v).apply()

    var showSeconds: Boolean
        get() = sp.getBoolean("seconds", false)
        set(v) = sp.edit().putBoolean("seconds", v).apply()

    var fullscreen: Boolean
        get() = sp.getBoolean("fullscreen", false)
        set(v) = sp.edit().putBoolean("fullscreen", v).apply()

    /** Odsadenie zhora pre stavový riadok (na rádiu býva skrytý, no hlási miesto -> prázdny pás hore). */
    var statusBarSpace: Boolean
        get() = sp.getBoolean("statusBarSpace", false)
        set(v) = sp.edit().putBoolean("statusBarSpace", v).apply()

    /** Výška tohto miesta v dp; 0 = podľa systému. */
    var statusBarDp: Int
        get() = sp.getInt("statusBarDp", 0)
        set(v) = sp.edit().putInt("statusBarDp", v).apply()

    var carName: String
        get() = sp.getString("carName", "Seat Altea") ?: "Seat Altea"
        set(v) = sp.edit().putString("carName", v).apply()

    var defaultsApplied: Boolean
        get() = sp.getBoolean("defaultsApplied", false)
        set(v) = sp.edit().putBoolean("defaultsApplied", v).apply()

    /** Názov jedinej mapy zo starších verzií – už iba na jej premenovanie (MapStore.migrate). */
    var mapName: String
        get() = sp.getString("mapName", "") ?: ""
        set(v) = sp.edit().putString("mapName", v).apply()

    var mapZoom: Int
        get() = sp.getInt("mapZoom", 16)
        set(v) = sp.edit().putInt("mapZoom", v).apply()

    /** Priblíženie mapy podľa rýchlosti a stupeň pre každé pásmo (AutoZoom.LABELS). */
    var autoZoom: Boolean
        get() = sp.getBoolean("autoZoom", true)
        set(v) = sp.edit().putBoolean("autoZoom", v).apply()

    var autoZoomLevels: List<Int>
        get() {
            val v = AutoZoom.DEFAULTS.mapIndexed { i, d -> sp.getInt("autoZoom_$i", d) }
            // pásmo nad 120 km/h pribudlo neskôr – nesmie byť bližšie, než čo má používateľ nastavené pod ním
            return if (sp.contains("autoZoom_4")) v else v.dropLast(1) + minOf(v[4], v[3] - 1)
        }
        set(v) = sp.edit().apply { v.forEachIndexed { i, z -> putInt("autoZoom_$i", z) } }.apply()

    /** Mapa sa otáča podľa smeru jazdy (inak je hore sever). */
    var rotateMap: Boolean
        get() = sp.getBoolean("rotateMap", true)
        set(v) = sp.edit().putBoolean("rotateMap", v).apply()

    var darkMap: Boolean
        get() = sp.getBoolean("darkMap", true)
        set(v) = sp.edit().putBoolean("darkMap", v).apply()

    /** Spánková obrazovka po X minútach nečinnosti, 0 = vypnuté. */
    var sleepMinutes: Int
        get() = sp.getInt("sleepMin", 5)
        set(v) = sp.edit().putInt("sleepMin", v).apply()

    /** Mapa: 0 = automaticky podľa slnka, 1 = svetlá, 2 = tmavá. */
    var mapMode: Int
        get() = sp.getInt("mapMode", 0)
        set(v) = sp.edit().putInt("mapMode", v).apply()

    /** Zapnuté vrstvy detailov mapy (id z MAP_LAYERS); null = ešte nenastavené -> predvolené. */
    var mapLayers: Set<String>?
        get() = sp.getStringSet("mapLayers", null)?.toSet()
        set(v) = sp.edit().putStringSet("mapLayers", v).apply()

    // ---------- jas podľa slnka ----------
    var autoBrightness: Boolean
        get() = sp.getBoolean("autoBright", false)
        set(v) = sp.edit().putBoolean("autoBright", v).apply()

    /** Jas cez deň / v noci v percentách. */
    var brightDay: Int
        get() = sp.getInt("brightDay", 100)
        set(v) = sp.edit().putInt("brightDay", v).apply()

    var brightNight: Int
        get() = sp.getInt("brightNight", 25)
        set(v) = sp.edit().putInt("brightNight", v).apply()

    // ---------- hudba ----------
    /** Po naštartovaní (zapnutí rádia) pokračovať v hudbe. */
    var resumeMusic: Boolean
        get() = sp.getBoolean("resumeMusic", true)
        set(v) = sp.edit().putBoolean("resumeMusic", v).apply()

    /** Balík prehrávača, ktorý hral naposledy. */
    var lastMediaPkg: String?
        get() = sp.getString("lastMediaPkg", null)
        set(v) = sp.edit().putString("lastMediaPkg", v).apply()

    // ---------- domov ----------
    /** Uložená domovská poloha (lat, lon) alebo null. */
    var home: Pair<Double, Double>?
        get() = if (sp.contains("homeLat") && sp.contains("homeLon")) {
            java.lang.Double.longBitsToDouble(sp.getLong("homeLat", 0)) to
                java.lang.Double.longBitsToDouble(sp.getLong("homeLon", 0))
        } else null
        set(v) {
            val e = sp.edit()
            if (v == null) e.remove("homeLat").remove("homeLon")
            else e.putLong("homeLat", java.lang.Double.doubleToRawLongBits(v.first))
                .putLong("homeLon", java.lang.Double.doubleToRawLongBits(v.second))
            e.apply()
        }

    /** Prijímať skladbu z mobilu (doplnok Android Addon cez Wi-Fi). */
    var phoneLink: Boolean
        get() = sp.getBoolean("phoneLink", true)
        set(v) = sp.edit().putBoolean("phoneLink", v).apply()

    // ---------- Android Auto ----------
    var aaApp: String?
        get() = sp.getString("aaApp", null)
        set(v) = sp.edit().apply { if (v == null) remove("aaApp") else putString("aaApp", v) }.apply()

    var aaOnUsb: Boolean
        get() = sp.getBoolean("aaUsb", true)
        set(v) = sp.edit().putBoolean("aaUsb", v).apply()

    var aaOnBt: Boolean
        get() = sp.getBoolean("aaBt", false)
        set(v) = sp.edit().putBoolean("aaBt", v).apply()

    var aaReturnHome: Boolean
        get() = sp.getBoolean("aaReturn", true)
        set(v) = sp.edit().putBoolean("aaReturn", v).apply()

    /** Dock slot: kľúč aplikácie "balík/aktivita" alebo null. */
    fun getDock(slot: Int): String? = sp.getString("dock_$slot", null)

    fun setDock(slot: Int, key: String?) {
        sp.edit().apply { if (key == null) remove("dock_$slot") else putString("dock_$slot", key) }.apply()
    }
}
