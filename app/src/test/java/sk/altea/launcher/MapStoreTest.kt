package sk.altea.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import sk.altea.launcher.data.MapStore
import java.io.File

class MapStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun sameCountrySameFile() {
        for (n in listOf("slovakia.map", "Slovakia (1).map", "Slovensko.MAP")) assertEquals("slovakia.map", MapStore.fileNameFor(n))
        for (n in listOf("czech-republic.map", "Czech Republic.map", "česko.map")) assertEquals("czech-republic.map", MapStore.fileNameFor(n))
        assertEquals("poland.map", MapStore.fileNameFor("poland.map"))
        assertEquals("slovenia.map", MapStore.fileNameFor("slovenia.map"))
    }

    @Test fun unsafeNames() {
        assertEquals("_.._x.map", MapStore.fileNameFor("/../x.map"))
        assertEquals("mapa.map", MapStore.fileNameFor(".map"))
    }

    @Test fun oldSingleMapSurvivesUpdate() {
        File(tmp.root, "current.map").writeText("sk")
        File(tmp.root, "import.tmp").writeText("zvyšok")
        val s = MapStore(tmp.root)
        s.migrate("slovakia.map")
        assertEquals(listOf("slovakia.map"), s.list().map { it.name })
        assertEquals("sk", s.list()[0].readText())
        assertFalse(File(tmp.root, "import.tmp").exists())
    }

    @Test fun oldMapWithoutNameAndEmptyDir() {
        File(tmp.root, "current.map").writeText("x")
        MapStore(tmp.root).run { migrate(""); assertEquals(listOf("mapa.map"), list().map { it.name }) }
        MapStore(File(tmp.root, "nie je")).run { migrate(""); assertTrue(list().isEmpty()) }
    }

    @Test fun threeCountriesSideBySide() {
        val s = MapStore(tmp.root)
        for (n in listOf("poland.map", "slovakia.map", "czech-republic.map", "slovakia.map")) {
            assertTrue(s.commit(s.tmpFile().apply { writeText(n) }, n))
        }
        assertEquals(listOf("Poľsko", "Slovensko", "Česko"), s.list().map { MapStore.labelOf(it.name) })
        assertTrue(MapStore.missing(s.list()).isEmpty())
        s.list()[0].delete()
        assertEquals(listOf("Poľsko"), MapStore.missing(s.list()))
    }
}
