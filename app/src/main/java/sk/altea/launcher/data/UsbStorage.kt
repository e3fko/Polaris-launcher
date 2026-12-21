package sk.altea.launcher.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Environment
import android.os.storage.StorageManager
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream

/** Čisté funkcie na hľadanie USB kľúčov (bez Androidu – testuje ich MountParserTest). */
object MountParser {
    data class Mount(val device: String, val path: String, val type: String)

    private val TYPES = setOf(
        "vfat", "msdos", "exfat", "texfat", "sdfat", "ntfs", "ntfs3", "tntfs", "ufsd", "fuse", "fuseblk", "sdcardfs",
        "ext4", "f2fs", "hfsplus",
    )

    /** Vnútorné úložisko a systémové prípojné body pod /storage a /mnt – nikdy nie sú USB kľúč. */
    private val EXCLUDED = listOf(
        "/storage/emulated", "/storage/self", "/storage/sdcard0", "/mnt/sdcard", "/mnt/runtime", "/mnt/user",
        "/mnt/installer", "/mnt/androidwritable", "/mnt/pass_through", "/mnt/expand", "/mnt/vendor", "/mnt/product",
        "/mnt/secure", "/mnt/asec", "/mnt/obb", "/mnt/appfuse", "/mnt/scratch", "/mnt/shell", "/mnt/media_rw/emulated",
    )

    /** Riadky /proc/self/mounts → prípojné body, ktoré môžu byť USB kľúč (bez duplikátov). */
    fun parse(text: String): List<Mount> = text.lineSequence().mapNotNull { line ->
        val p = line.trim().split(' ', '\t').filter { it.isNotEmpty() }
        if (p.size < 3) return@mapNotNull null
        Mount(p[0], unescape(p[1]).trimEnd('/'), p[2].lowercase()).takeIf(::isCandidate)
    }.distinctBy { it.path }.toList()

    private fun isCandidate(m: Mount): Boolean {
        if (m.type !in TYPES) return false
        if (!m.path.startsWith("/storage/") && !m.path.startsWith("/mnt/")) return false
        return !isInternal(m.path)
    }

    fun isInternal(path: String): Boolean = EXCLUDED.any { path == it || path.startsWith("$it/") }

    /** Kernel píše medzeru, tabulátor… v ceste ako osmičkový kód (\040). */
    private fun unescape(s: String): String =
        Regex("""\\([0-7]{3})""").replace(s) { it.groupValues[1].toInt(8).toChar().toString() }

    /** Koreň úložiska z cesty getExternalFilesDirs() („/storage/1A2B-3C4D/Android/data/…“). */
    fun rootOf(appDir: String): String? = appDir.substringBefore("/Android/data/", "").ifEmpty { null }

    /**
     * Spojí korene z oboch zdrojov. Ten istý kľúč býva pripojený dvakrát (/mnt/media_rw/1A2B-3C4D aj
     * /storage/1A2B-3C4D) – podľa posledného mena cesty ostane iba prvý, /storage má prednosť.
     */
    fun mergeRoots(fromApi: List<String>, fromMounts: List<String>): List<String> =
        (fromApi + fromMounts.sortedBy { if (it.startsWith("/storage/")) 0 else 1 })
            .distinctBy { it.substringAfterLast('/').lowercase() }
}

/** Pripojený kľúč (alebo SD karta). */
data class Drive(val root: String, val label: String, val isSd: Boolean)

/** Miesto, kam sa naozaj dá zapisovať (overené skúšobným súborom). */
data class BackupPlace(val dir: File, val label: String, val onUsb: Boolean, val appFolder: Boolean)

/** Úložisko bez systémového prehliadača súborov: USB kľúče a vnútorná pamäť rádia priamo cez súbory. */
class UsbStorage(private val ctx: Context) {

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun drives(): List<Drive> {
        val internal = Environment.getExternalStorageDirectory()
        // volanie zároveň vytvorí priečinky aplikácie na všetkých pripojených úložiskách
        val api = ctx.getExternalFilesDirs(null).filterNotNull()
            .filterNot { it.path.startsWith(internal.path + "/") || MountParser.isInternal(it.path) }
            .mapNotNull { MountParser.rootOf(it.path) }
        val mounts = runCatching { File("/proc/self/mounts").readText() }.getOrDefault("")
            .let(MountParser::parse).map { it.path }.filter { it != internal.path }
        val sm = ctx.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        return MountParser.mergeRoots(api, mounts).map { root ->
            val label = runCatching { sm.getStorageVolume(File(root))?.getDescription(ctx) }.getOrNull()
                ?: root.substringAfterLast('/')
            Drive(root, label, isSd = Regex("""\bSD\b""").containsMatchIn(label))
        }.sortedBy { it.isSd } // USB kľúč pred SD kartou
    }

    /** Priečinky na zálohy na jednom kľúči: najprv koreň, potom priečinok aplikácie. */
    fun dirsOn(d: Drive): List<Pair<File, Boolean>> = listOf(
        File(d.root, BackupManager.DIR_NAME) to false,
        File(d.root, "Android/data/${ctx.packageName}/files/${BackupManager.DIR_NAME}") to true,
    )

    /** Priečinky vo vnútornej pamäti: spoločná pamäť, priečinok aplikácie, súkromné dáta (vždy zapisovateľné). */
    fun internalDirs(): List<File> = listOfNotNull(
        File(Environment.getExternalStorageDirectory(), BackupManager.DIR_NAME),
        ctx.getExternalFilesDir(null)?.let { File(it, BackupManager.DIR_NAME) },
        File(ctx.filesDir, BackupManager.DIR_NAME),
    )

    /** Prvé zapisovateľné miesto na USB (null = žiadne); [log] dostane výsledok každého pokusu. */
    fun findUsb(drives: List<Drive>, log: MutableList<String>): BackupPlace? {
        if (drives.isEmpty()) log += "USB kľúč sa nenašiel"
        for (d in drives) for ((dir, app) in dirsOn(d)) {
            val err = tryWrite(dir)
            log += "${dir.path}: ${err ?: "zápis OK"}"
            if (err == null) return BackupPlace(dir, d.label, onUsb = true, appFolder = app)
        }
        return null
    }

    fun findInternal(log: MutableList<String>): BackupPlace? {
        for (dir in internalDirs()) {
            val err = tryWrite(dir)
            log += "${dir.path}: ${err ?: "zápis OK"}"
            if (err == null) return BackupPlace(dir, "pamäť rádia", onUsb = false, appFolder = true)
        }
        return null
    }

    companion object {
        /**
         * Skutočná skúška: vytvorí súbor, zapíše, prečíta späť a zmaže. File.canWrite() na Androide klame.
         * @return null = dá sa zapisovať, inak dôvod
         */
        fun tryWrite(dir: File): String? = try {
            if (!dir.isDirectory && !dir.mkdirs()) {
                "priečinok sa nedá vytvoriť"
            } else {
                val f = File(dir, ".polaris_test_${System.nanoTime()}")
                try {
                    val data = "polaris".toByteArray()
                    FileOutputStream(f).use { it.write(data); it.fd.sync() }
                    if (f.readBytes().contentEquals(data)) null else "zapísané dáta sa nezhodujú"
                } finally {
                    f.delete()
                }
            }
        } catch (e: Exception) {
            e.message?.substringAfterLast(": ") ?: e.javaClass.simpleName
        }
    }
}
