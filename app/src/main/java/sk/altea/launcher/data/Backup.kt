package sk.altea.launcher.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Nastavenia zálohy – vlastný súbor, aby ich obnova zo zálohy neprepísala. */
class BackupPrefs(context: Context) {
    private val sp = context.getSharedPreferences("altea_backup", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean("enabled", true)
        set(v) = sp.edit().putBoolean("enabled", v).apply()

    /** Priečinok na USB kľúči vybraný cez systémový prehliadač (SAF strom). */
    var treeUri: String?
        get() = sp.getString("tree", null)
        set(v) = sp.edit().apply { if (v == null) remove("tree") else putString("tree", v) }.apply()

    var treeName: String
        get() = sp.getString("treeName", "") ?: ""
        set(v) = sp.edit().putString("treeName", v).apply()

    /** Deň poslednej úspešnej zálohy "yyyy-MM-dd". */
    var lastDay: String
        get() = sp.getString("lastDay", "") ?: ""
        set(v) = sp.edit().putString("lastDay", v).apply()

    var lastMs: Long
        get() = sp.getLong("lastMs", 0L)
        set(v) = sp.edit().putLong("lastMs", v).apply()

    /** Text poslednej chyby ("" = bez chyby). */
    var lastError: String
        get() = sp.getString("lastError", "") ?: ""
        set(v) = sp.edit().putString("lastError", v).apply()
}

/**
 * Denná záloha dát launchera na USB kľúč.
 *
 * Na kľúči vznikne priečinok [DIR_NAME] a v ňom `altea_RRRR-MM-DD.zip` (jeden súbor za deň).
 * Ponechá sa iba [KEEP] najnovších záloh – pri ďalšej sa najstaršia zmaže.
 * V ZIP-e: cardata.json (tankovanie, pripomienky, jazdy), nastavenia + počítadlá (prefs.json)
 * a pre čitateľnosť aj kniha_jazd.csv.
 */
class BackupManager(private val ctx: Context) {

    val prefs = BackupPrefs(ctx)

    /** Mená SharedPreferences, ktoré sa zálohujú (altea_backup zámerne nie). */
    private val prefFiles = listOf("altea_launcher", "altea_trip")

    fun today(now: Long = System.currentTimeMillis()): String = DAY.format(Date(now))

    /** Uloží vybraný priečinok (trvalé povolenie, prežije reštart rádia). */
    fun setTree(uri: Uri): String {
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        // staré povolenie uvoľníme
        prefs.treeUri?.takeIf { it != uri.toString() }?.let { old ->
            runCatching {
                ctx.contentResolver.releasePersistableUriPermission(
                    Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        val name = DocumentFile.fromTreeUri(ctx, uri)?.name ?: uri.lastPathSegment ?: "USB"
        prefs.treeUri = uri.toString()
        prefs.treeName = name
        prefs.lastDay = "" // nový kľúč -> zálohuj hneď
        prefs.lastError = ""
        return name
    }

    /** Je vybraný priečinok práve dostupný (kľúč zasunutý)? */
    fun isAvailable(): Boolean = root() != null

    private fun root(): DocumentFile? {
        val s = prefs.treeUri ?: return null
        return runCatching {
            DocumentFile.fromTreeUri(ctx, Uri.parse(s))?.takeIf { it.exists() && it.isDirectory && it.canWrite() }
        }.getOrNull()
    }

    /**
     * Priečinok so zálohami. Android 11+ nedovolí vybrať koreň USB kľúča, takže používateľ zvyčajne
     * vytvorí a vyberie priamo priečinok „AlteaZaloha“ – vtedy zálohy idú doň, inak do podpriečinka.
     */
    private fun backupDir(root: DocumentFile, create: Boolean): DocumentFile? {
        if (root.name.equals(DIR_NAME, ignoreCase = true)) return root
        return root.findFile(DIR_NAME)?.takeIf { it.isDirectory }
            ?: if (create) root.createDirectory(DIR_NAME) else null
    }

    /** Treba dnes zálohovať? */
    fun isDue(now: Long = System.currentTimeMillis()): Boolean =
        prefs.enabled && prefs.treeUri != null && prefs.lastDay != today(now)

    /**
     * Vytvorí dnešnú zálohu (existujúcu dnešnú prepíše) a zmaže staré nad [KEEP].
     * @return null pri úspechu, inak text chyby
     */
    fun backupNow(csv: String, now: Long = System.currentTimeMillis()): String? {
        if (prefs.treeUri == null) return "Nie je vybraný USB kľúč"
        val result = runCatching {
            val root = root() ?: return@runCatching "USB kľúč nie je pripojený"
            val dir = backupDir(root, create = true) ?: return@runCatching "Na USB kľúč sa nedá zapisovať"
            val name = "$PREFIX${today(now)}.zip"
            // najprv do dočasného súboru, aby sa pri vytiahnutí kľúča nepoškodila celá záloha
            dir.findFile("$name.tmp")?.delete()
            val tmp = dir.createFile("application/octet-stream", "$name.tmp")
                ?: return@runCatching "Na USB kľúč sa nedá zapisovať"
            val out = ctx.contentResolver.openOutputStream(tmp.uri, "w")
                ?: return@runCatching "Na USB kľúč sa nedá zapisovať"
            out.use { writeZip(it, csv, now) }
            dir.findFile(name)?.delete()
            if (!tmp.renameTo(name)) {
                tmp.delete()
                return@runCatching "Zálohu sa nepodarilo premenovať"
            }
            prune(dir)
            null
        }.getOrElse { e -> "Chyba zálohy: ${e.message ?: e.javaClass.simpleName}" }
        if (result == null) {
            prefs.lastDay = today(now)
            prefs.lastMs = now
            prefs.lastError = ""
        } else {
            prefs.lastError = result
        }
        return result
    }

    /** Ponechá [KEEP] najnovších záloh (podľa dátumu v názve), staršie a zabudnuté .tmp zmaže. */
    private fun prune(dir: DocumentFile) {
        val files = dir.listFiles()
        files.filter { it.name?.let { n -> n.startsWith(PREFIX) && n.endsWith(".zip.tmp") } == true }
            .forEach { runCatching { it.delete() } }
        files.filter { it.name?.let { n -> NAME_RE.matches(n) } == true }
            .sortedByDescending { it.name }
            .drop(KEEP)
            .forEach { runCatching { it.delete() } }
    }

    /** Zoznam záloh na kľúči (najnovšia prvá) – pre zobrazenie v nastaveniach. */
    fun list(): List<String> = runCatching {
        root()?.let { backupDir(it, create = false) }?.listFiles()
            ?.mapNotNull { it.name }?.filter { NAME_RE.matches(it) }?.sortedDescending()
    }.getOrNull() ?: emptyList()

    private fun writeZip(os: java.io.OutputStream, csv: String, now: Long) {
        ZipOutputStream(os.buffered()).use { zip ->
            fun put(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            val info = JSONObject()
                .put("app", APP_NAME)
                .put("version", runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull())
                .put("created", now)
            put("info.json", info.toString(2).toByteArray())
            val car = File(ctx.filesDir, "cardata.json")
            if (car.exists()) put("cardata.json", car.readBytes())
            put("prefs.json", prefsToJson().toString(2).toByteArray())
            put("kniha_jazd.csv", csv.toByteArray(Charsets.UTF_8))
        }
    }

    private fun prefsToJson(): JSONObject {
        val root = JSONObject()
        for (file in prefFiles) {
            val o = JSONObject()
            ctx.getSharedPreferences(file, Context.MODE_PRIVATE).all.forEach { (k, v) ->
                val e = when (v) {
                    is Boolean -> JSONObject().put("t", "b").put("v", v)
                    is Int -> JSONObject().put("t", "i").put("v", v)
                    is Long -> JSONObject().put("t", "l").put("v", v)
                    is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                    is String -> JSONObject().put("t", "s").put("v", v)
                    is Set<*> -> JSONObject().put("t", "set").put("v", JSONArray(v.map { it.toString() }))
                    else -> null
                }
                if (e != null) o.put(k, e)
            }
            root.put(file, o)
        }
        return root
    }

    /**
     * Obnoví dáta zo ZIP zálohy. Po úspechu treba aplikáciu reštartovať (repozitáre majú dáta v pamäti).
     * @return null pri úspechu, inak text chyby
     */
    fun restore(uri: Uri): String? = runCatching {
        var car: ByteArray? = null
        var prefsJson: String? = null
        var isOurs = false
        val input = ctx.contentResolver.openInputStream(uri) ?: return@runCatching "Súbor sa nedá otvoriť"
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                when (e.name) {
                    "info.json" -> isOurs = JSONObject(zip.readBytes().toString(Charsets.UTF_8)).optString("app") in KNOWN_APPS
                    "cardata.json" -> car = zip.readBytes()
                    "prefs.json" -> prefsJson = zip.readBytes().toString(Charsets.UTF_8)
                }
            }
        }
        if (!isOurs || (car == null && prefsJson == null)) return@runCatching "Toto nie je záloha Polarisu"
        car?.let { bytes ->
            JSONObject(bytes.toString(Charsets.UTF_8)) // overenie, že je to platný JSON
            val f = File(ctx.filesDir, "cardata.json")
            val tmp = File(ctx.filesDir, "cardata.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(f)) { f.writeBytes(bytes); tmp.delete() }
        }
        prefsJson?.let { s ->
            val root = JSONObject(s)
            for (file in prefFiles) {
                val o = root.optJSONObject(file) ?: continue
                val ed = ctx.getSharedPreferences(file, Context.MODE_PRIVATE).edit().clear()
                o.keys().forEach { k ->
                    val e = o.getJSONObject(k)
                    when (e.getString("t")) {
                        "b" -> ed.putBoolean(k, e.getBoolean("v"))
                        "i" -> ed.putInt(k, e.getInt("v"))
                        "l" -> ed.putLong(k, e.getLong("v"))
                        "f" -> ed.putFloat(k, e.getDouble("v").toFloat())
                        "s" -> ed.putString(k, e.getString("v"))
                        "set" -> {
                            val a = e.getJSONArray("v")
                            ed.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet())
                        }
                    }
                }
                ed.commit()
            }
        }
        null
    }.getOrElse { e -> "Obnova sa nepodarila: ${e.message ?: e.javaClass.simpleName}" }

    companion object {
        const val APP_NAME = "Polaris"
        /** Aj zálohy zo starších verzií (pred premenovaním na Polaris). */
        private val KNOWN_APPS = setOf(APP_NAME, "Altea Launcher")
        const val DIR_NAME = "AlteaZaloha"
        const val PREFIX = "altea_"
        const val KEEP = 5
        private val NAME_RE = Regex("""altea_\d{4}-\d{2}-\d{2}\.zip""")
        private val DAY get() = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    }
}
