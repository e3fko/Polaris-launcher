package sk.altea.launcher.data

import java.io.File

/**
 * Nahraté mapy: každá krajina je samostatný súbor `files/maps/<názov>.map`, mapa ich kreslí všetky naraz
 * (pozri OfflineMap). Bez Androidu – testuje ju MapStoreTest.
 */
class MapStore(private val dir: File) {

    fun list(): List<File> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(EXT) }.orEmpty().sortedBy { labelOf(it.name).lowercase() }

    /** Uprace nedokončený import a mapu zo starších verzií (jediný `current.map`) pomenuje podľa pôvodného súboru. */
    fun migrate(oldName: String) {
        File(dir, TMP).delete()
        val old = File(dir, "current$EXT")
        if (!old.exists()) return
        val target = File(dir, fileNameFor(oldName.ifBlank { "mapa$EXT" }))
        if (!target.exists()) old.renameTo(target)
    }

    fun tmpFile(): File {
        dir.mkdirs()
        return File(dir, TMP)
    }

    /** Dokončí import; mapa tej istej krajiny sa nahradí novšou. */
    fun commit(tmp: File, name: String): Boolean {
        val target = File(dir, fileNameFor(name))
        return tmp.renameTo(target) || (target.delete() && tmp.renameTo(target))
    }

    companion object {
        private const val EXT = ".map"
        private const val TMP = "import.tmp"

        /** Súbor z download.mapsforge.org → názov v launcheri. */
        val COUNTRIES = linkedMapOf(
            "slovakia" to "Slovensko",
            "czech-republic" to "Česko",
            "poland" to "Poľsko",
        )
        private val ALIASES = mapOf(
            "slovensko" to "slovakia", "czech" to "czech-republic", "czechia" to "czech-republic",
            "cesko" to "czech-republic", "česko" to "czech-republic", "polsko" to "poland", "poľsko" to "poland",
        )

        /** Bezpečný názov súboru; „Slovakia (1).map“ je stále tá istá krajina. */
        fun fileNameFor(name: String): String {
            val base = name.trim().replace(Regex("\\.map$", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s*\\(\\d+\\)$"), "").trim()
            val key = base.lowercase().replace(Regex("[ _]"), "-")
            val country = if (key in COUNTRIES) key else ALIASES[key]
            if (country != null) return country + EXT
            return base.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").trimStart('.').take(60).ifBlank { "mapa" } + EXT
        }

        fun labelOf(fileName: String): String {
            val base = fileName.removeSuffix(EXT)
            return COUNTRIES[base] ?: base.replaceFirstChar { it.uppercase() }
        }

        /** Krajiny, ktoré ešte nie sú nahraté (iba ako nápoveda). */
        fun missing(files: List<File>): List<String> =
            COUNTRIES.filterKeys { k -> files.none { it.name == k + EXT } }.values.toList()
    }
}
