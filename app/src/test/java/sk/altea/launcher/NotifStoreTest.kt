package sk.altea.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sk.altea.launcher.notif.Incoming
import sk.altea.launcher.notif.NotifStore
import sk.altea.launcher.notif.PhoneNotif
import sk.altea.launcher.notif.Popup
import sk.altea.launcher.notif.PopupQueue

class NotifStoreTest {
    private fun n(id: String, rev: String = "1", ts: Long = 1) =
        PhoneNotif(id, rev, "p.$id", "App $id", "", "T$id", "text $rev", ts, 3_600_000)

    private fun NotifStore.add(vararg x: PhoneNotif, alert: Boolean = true) = merge(x.map { Incoming(it, alert) })
    private fun NotifStore.restarted() = NotifStore().also { it.load(toJson()) }

    @Test fun sameNotificationIsNotDuplicated() {
        val s = NotifStore()
        assertEquals(1, s.add(n("a")).size)
        assertEquals(0, s.add(n("a")).size)
        assertEquals(1, s.items.size)
    }

    @Test fun updateReplacesAndMovesUp() {
        val s = NotifStore()
        s.add(n("a", ts = 1), n("b", ts = 2))
        s.markRead()
        assertEquals(listOf("a"), s.add(n("a", "2", ts = 3)).map { it.id })
        assertEquals(listOf("a" to "2", "b" to "1"), s.items.map { it.id to it.rev })
        assertEquals(1, s.unread)
    }

    @Test fun silentUpdateStaysRead() {
        val s = NotifStore()
        s.add(n("a"))
        s.markRead()
        assertTrue(s.add(n("a", "2"), alert = false).isEmpty())
        assertEquals(0, s.unread)
        assertEquals("2", s.items[0].rev)
    }

    @Test fun deletedStaysDeletedAfterSyncAndRestart() {
        var s = NotifStore()
        s.add(n("a"), n("b"))
        s.delete("a")
        s.add(n("a"), n("b"))
        assertEquals(listOf("b"), s.items.map { it.id })
        s = s.restarted()
        s.add(n("a"), n("b"))
        assertEquals(listOf("b"), s.items.map { it.id })
        s.deleteAll()
        s = s.restarted()
        assertTrue(s.add(n("a"), n("b")).isEmpty())
        assertTrue(s.items.isEmpty())
    }

    @Test fun newMessageAfterDeleteComesBack() {
        val s = NotifStore()
        s.add(n("a"))
        s.delete("a")
        assertEquals(1, s.add(n("a", "2")).size)
        assertEquals(1, s.items.size)
    }

    @Test fun restartKeepsListAndUnread() {
        val s = NotifStore()
        s.add(n("a", ts = 1))
        s.markRead()
        s.add(n("b", ts = 2))
        val r = s.restarted()
        assertEquals(s.items, r.items)
        assertEquals(1, r.unread)
    }

    @Test fun atMostHundredNewestFirst() {
        val s = NotifStore()
        s.merge((1..130).map { Incoming(n("$it", ts = it.toLong())) })
        assertEquals(100, s.items.size)
        assertEquals("130", s.items.first().id)
        assertEquals("31", s.items.last().id)
        assertTrue("vytlačené staré nie je nové", s.add(n("5", ts = 5)).isEmpty())
    }

    @Test fun markReadReportsChange() {
        val s = NotifStore()
        s.add(n("a"))
        assertTrue(s.markRead())
        assertFalse(s.markRead())
    }

    @Test fun popupsAreSummarised() {
        val q = PopupQueue()
        q.add(listOf(n("a")))
        assertEquals("a", (q.next() as Popup.Single).notif.id)
        q.add(listOf(n("a"), n("b")))
        q.add(listOf(n("a", "2")))
        assertEquals(2, (q.next() as Popup.Summary).count)
        assertEquals(null, q.next())
    }
}
