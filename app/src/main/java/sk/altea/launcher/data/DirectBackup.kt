package sk.altea.launcher.data

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.zip.ZipFile

/**
 * Záloha bez systémového výberu priečinka (od 3.0) – rádio nemá DocumentsUI, preto sa USB kľúč hľadá priamo.
 *
 * Poradie: `<kľúč>/AlteaZaloha` → priečinok aplikácie na kľúči → pamäť rádia. Záloha v pamäti rádia sa NEráta ako
 * splnená denná záloha ([BackupPrefs.lastDay]), takže USB sa pri každej kontrole skúša znova.
 */
class DirectBackup(
    private val ctx: Context,
    private val prefs: BackupPrefs,
    private val writeZip: (OutputStream, Long) -> Unit,
) {
    private val storage = UsbStorage(ctx)

    fun hasPermission(): Boolean = storage.hasPermission()

    /** @return null iba ak je záloha naozaj na kľúči, inak text pre používateľa */
    fun backup(now: Long): String? {
        val log = ArrayList<String>()
        val drives = storage.drives()
        val usb = storage.findUsb(drives, log)
        var usbError: String? = null
        if (usb != null) {
            usbError = writeTo(usb.dir, now)
            log += "${usb.dir.path}: ${usbError ?: "záloha uložená a overená"}"
            if (usbError == null) return done(usb, now, log, null)
        }
        val reason = when {
            drives.isEmpty() -> "USB kľúč nie je pripojený"
            usbError != null -> "zápis na USB zlyhal ($usbError)"
            else -> "na USB kľúč sa nedá zapisovať"
        }
        val inner = storage.findInternal(log)
        val innerError = if (inner == null) "nedá sa zapisovať" else writeTo(inner.dir, now)
        if (inner != null && innerError == null) {
            return done(inner, now, log, "Záloha NIE JE na USB – $reason. Uložená je iba v pamäti rádia.")
        }
        val text = "Záloha sa nepodarila – $reason, pamäť rádia: $innerError"
        prefs.lastError = text
        prefs.report = log.joinToString("\n")
        return text
    }

    private fun done(p: BackupPlace, now: Long, log: List<String>, warning: String?): String? {
        val day = BackupManager.dayOf(now)
        prefs.lastDay = if (p.onUsb) day else "" // náhradná záloha: na USB sa skúša ďalej, aj keď dnes už jedna bola
        if (!p.onUsb) prefs.lastInternalDay = day
        prefs.lastMs = now
        prefs.lastPath = p.dir.path
        prefs.lastPlace = p.label
        prefs.lastOnUsb = p.onUsb
        prefs.lastAppFolder = p.appFolder
        prefs.lastError = warning ?: ""
        prefs.report = log.joinToString("\n")
        return warning
    }

    /** Automatická kontrola: ak je dnes hotová náhradná záloha, skúšaj znova, až keď je pripojený kľúč. */
    fun worthTrying(): Boolean =
        prefs.lastInternalDay != BackupManager.dayOf(System.currentTimeMillis()) || storage.drives().isNotEmpty()

    /** Zápis cez .tmp + premenovanie a kontrola hotového ZIP-u. @return null pri úspechu */
    private fun writeTo(dir: File, now: Long): String? {
        val target = File(dir, "${BackupManager.PREFIX}${BackupManager.dayOf(now)}.zip")
        val tmp = File(dir, "${target.name}.tmp")
        return try {
            tmp.delete()
            FileOutputStream(tmp).use { fos ->
                writeZip(NonClosing(fos), now)
                fos.fd.sync() // kľúč sa môže vytiahnuť hneď
            }
            val size = tmp.length()
            ZipFile(tmp).use { z ->
                for (e in z.entries()) z.getInputStream(e).use { it.readBytes() } // prečíta celý obsah aj s kontrolným súčtom
                check(z.getEntry("info.json") != null) { "ZIP nie je úplný" }
            }
            if (target.exists()) check(target.delete()) { "stará dnešná záloha sa nedá prepísať" }
            check(tmp.renameTo(target)) { "zálohu sa nepodarilo premenovať" }
            check(target.length() == size) { "súbor sa po zápise nenašiel" }
            BackupManager.namesToPrune(dir.list().orEmpty().toList()).forEach { File(dir, it).delete() }
            null
        } catch (e: Exception) {
            tmp.delete()
            e.message ?: e.javaClass.simpleName
        }
    }

    /** ZipOutputStream zatvára aj spodný prúd – ten však treba ešte zosynchronizovať na disk. */
    private class NonClosing(private val os: OutputStream) : OutputStream() {
        override fun write(b: Int) = os.write(b)
        override fun write(b: ByteArray, off: Int, len: Int) = os.write(b, off, len)
        override fun flush() = os.flush()
        override fun close() = os.flush()
    }

    /** Všetky zálohy na kľúčoch aj v pamäti rádia, najnovšie prvé (pri rovnakom dni najprv z USB). */
    fun findAll(): List<FoundBackup> {
        val out = ArrayList<FoundBackup>()
        fun add(dir: File, place: String, usb: Boolean) {
            dir.listFiles().orEmpty().filter { it.isFile && BackupManager.isBackupName(it.name) }
                .forEach { out += FoundBackup(it, place, usb) }
        }
        storage.drives().forEach { d -> storage.dirsOn(d).forEach { (dir, _) -> add(dir, d.label, true) } }
        storage.internalDirs().forEach { add(it, "pamäť rádia", false) }
        return out.sortedWith(compareByDescending<FoundBackup> { it.file.name }.thenByDescending { it.onUsb })
    }

    /** Mená záloh na pripojených kľúčoch (najnovšia prvá); null = žiadny kľúč. */
    fun list(): List<String>? {
        val drives = storage.drives().ifEmpty { return null }
        return drives.flatMap { storage.dirsOn(it) }.flatMap { (dir, _) -> dir.list().orEmpty().toList() }
            .filter(BackupManager::isBackupName).distinct().sortedDescending()
    }
}

/** Záloha ponúknutá na obnovu. */
data class FoundBackup(val file: File, val place: String, val onUsb: Boolean)
