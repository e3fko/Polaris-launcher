package sk.altea.launcher.notif

import org.json.JSONArray
import org.json.JSONObject

/** Upozornenie z mobilu, ako ho drží rádio. */
data class PhoneNotif(
    /** Stály identifikátor upozornenia v mobile (rovnaký pri každej zmene toho istého upozornenia). */
    val id: String,
    /** Verzia obsahu – zmení sa pri novej správe v tom istom upozornení. */
    val rev: String,
    val pkg: String,
    val app: String,
    val iconId: String,
    val title: String,
    val text: String,
    /** Čas v mobile (epoch ms) a posun jeho časového pásma – hodiny rádia nemusia ísť správne. */
    val ts: Long,
    val tz: Int,
    val unread: Boolean = true,
)

/** Prijaté upozornenie a údaj, či má upozorniť (tichá zmena textu nerozsvieti bodku ani neukáže okienko). */
data class Incoming(val notif: PhoneNotif, val alert: Boolean = true)

/**
 * Zoznam upozornení v rádiu – čistá logika bez Androidu (testuje ju NotifStoreTest).
 *
 * - to isté `id` je v zozname najviac raz, nová verzia nahradí starú;
 * - zmazané sa pamätajú ([deleted]: id → verzia), takže po synchronizácii, výpadku ani reštarte sa nevrátia.
 *   Vráti sa iba NOVÝ obsah (nová správa v tom istom rozhovore);
 * - zrušenie v mobile zoznam nemení, najviac [MAX] položiek.
 */
class NotifStore {
    private val list = ArrayList<PhoneNotif>()
    private val deleted = LinkedHashMap<String, String>()

    val items: List<PhoneNotif> get() = list.toList()
    val unread: Int get() = list.count { it.unread }

    /** Zlúči prijaté upozornenia; vracia tie, na ktoré treba upozorniť (nové alebo s novým obsahom). */
    fun merge(incoming: List<Incoming>): List<PhoneNotif> {
        val fresh = ArrayList<PhoneNotif>()
        for ((n, alert) in incoming) {
            if (deleted[n.id] == n.rev) continue
            val i = list.indexOfFirst { it.id == n.id }
            if (i >= 0 && list[i].rev == n.rev) continue
            val wasUnread = i >= 0 && list[i].unread
            if (i >= 0) list.removeAt(i)
            deleted.remove(n.id)
            // nové upozornenie je vždy neprečítané; tichá zmena už prečítaného ho neprečítaným nespraví
            list += n.copy(unread = alert || i < 0 || wasUnread)
            if (alert) fresh += n
        }
        list.sortByDescending { it.ts }
        while (list.size > MAX) list.removeAt(list.lastIndex)
        return fresh.filter { f -> list.any { it.id == f.id && it.rev == f.rev } }
    }

    fun delete(id: String) {
        val i = list.indexOfFirst { it.id == id }
        if (i >= 0) remember(list.removeAt(i))
    }

    fun deleteAll() {
        list.asReversed().forEach(::remember)
        list.clear()
    }

    private fun remember(n: PhoneNotif) {
        deleted.remove(n.id) // na koniec poradia
        deleted[n.id] = n.rev
        while (deleted.size > MAX_DELETED) deleted.remove(deleted.keys.first())
    }

    /** @return true, ak sa niečo zmenilo */
    fun markRead(): Boolean {
        if (unread == 0) return false
        for (i in list.indices) list[i] = list[i].copy(unread = false)
        return true
    }

    fun toJson(): String {
        val a = JSONArray()
        list.forEach {
            a.put(
                JSONObject().put("id", it.id).put("rev", it.rev).put("pkg", it.pkg).put("app", it.app)
                    .put("icon", it.iconId).put("title", it.title).put("text", it.text)
                    .put("ts", it.ts).put("tz", it.tz).put("unread", it.unread),
            )
        }
        val d = JSONArray()
        deleted.forEach { (id, rev) -> d.put(JSONArray().put(id).put(rev)) }
        return JSONObject().put("items", a).put("deleted", d).toString()
    }

    fun load(json: String) {
        val o = JSONObject(json)
        val a = o.getJSONArray("items")
        val items = (0 until a.length()).map { i ->
            val j = a.getJSONObject(i)
            PhoneNotif(
                j.getString("id"), j.getString("rev"), j.getString("pkg"), j.getString("app"), j.getString("icon"),
                j.getString("title"), j.getString("text"), j.getLong("ts"), j.getInt("tz"), j.getBoolean("unread"),
            )
        }
        val d = o.getJSONArray("deleted")
        list.clear()
        list += items
        deleted.clear()
        for (i in 0 until d.length()) d.getJSONArray(i).let { deleted[it.getString(0)] = it.getString(1) }
    }

    companion object {
        const val MAX = 100
        const val MAX_DELETED = 1000
    }
}

/** Okienko: jedno upozornenie alebo súhrn viacerých. */
sealed interface Popup {
    data class Single(val notif: PhoneNotif) : Popup
    data class Summary(val count: Int, val apps: String) : Popup
}

/** Rad okienok: kým sa jedno ukazuje, ďalšie čakajú a potom sa ukážu naraz ako súhrn. */
class PopupQueue {
    private val waiting = ArrayList<PhoneNotif>()

    fun add(list: List<PhoneNotif>) {
        for (n in list) {
            waiting.removeAll { it.id == n.id }
            waiting += n
        }
    }

    fun next(): Popup? {
        val all = waiting.toList()
        waiting.clear()
        return when (all.size) {
            0 -> null
            1 -> Popup.Single(all[0])
            else -> Popup.Summary(all.size, all.map { it.app }.distinct().joinToString(", "))
        }
    }

    fun clear() = waiting.clear()
}

/** „3 nové upozornenia“ / „7 nových upozornení“. */
fun newNotifsText(n: Int): String = when (n) {
    1 -> "1 nové upozornenie"
    in 2..4 -> "$n nové upozornenia"
    else -> "$n nových upozornení"
}
