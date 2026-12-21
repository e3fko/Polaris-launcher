package sk.altea.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sk.altea.launcher.notif.Incoming
import sk.altea.launcher.notif.NotifStore
import sk.altea.launcher.notif.PhoneNotif
import sk.altea.launcher.notif.SoundGate
import sk.altea.launcher.notif.SoundGate.Decision

class SoundGateTest {
    private val gate = SoundGate()
    private fun decide(count: Int = 1, now: Long, enabled: Boolean = true, call: Boolean = false) =
        gate.decide(count, enabled, call, now)

    private fun n(id: String, rev: String = "1") = PhoneNotif(id, rev, "p", "App", "", "T", "text", 1, 0)
    private fun NotifStore.newCount(vararg x: PhoneNotif, alert: Boolean = true) = merge(x.map { Incoming(it, alert) }).size

    @Test fun newNotificationPlays() = assertEquals(Decision.PLAY, decide(now = 10))

    @Test fun severalAtOncePlayOnce() {
        assertEquals(Decision.PLAY, decide(count = 5, now = 10))
        assertEquals(Decision.TOO_SOON, decide(now = 2_000))
        assertEquals(Decision.TOO_SOON, decide(now = 3_009))
        assertEquals("tichý pokus odstup nepredlžuje", Decision.PLAY, decide(now = 3_010))
    }

    @Test fun offAndCallAreSilentAndDoNotBlockNext() {
        assertEquals(Decision.OFF, decide(now = 10, enabled = false))
        assertEquals(Decision.CALL, decide(now = 20, call = true))
        assertEquals(Decision.PLAY, decide(now = 30))
    }

    @Test fun oldOnesFromFirstSyncAndOutageAreSilent() {
        assertFalse("prišlo pred pripojením", SoundGate.isJustArrived(q = 7, silentUntil = 7, ageMs = 100))
        assertFalse("staré z výpadku", SoundGate.isJustArrived(q = 8, silentUntil = 7, ageMs = 30_000))
        assertTrue(SoundGate.isJustArrived(q = 8, silentUntil = 7, ageMs = 2_000))
    }

    @Test fun duplicatesQuietUpdatesAndDeletedAreNotNew() {
        val s = NotifStore()
        assertEquals(1, s.newCount(n("a")))
        assertEquals("to isté znova", 0, s.newCount(n("a")))
        assertEquals("tichá zmena", 0, s.newCount(n("a", "2"), alert = false))
        assertEquals("nová správa v rozhovore", 1, s.newCount(n("a", "3")))
        s.delete("a")
        assertEquals("zmazané v rádiu", 0, s.newCount(n("a", "3")))
        assertEquals(Decision.NOTHING_NEW, decide(count = 0, now = 10))
    }
}
