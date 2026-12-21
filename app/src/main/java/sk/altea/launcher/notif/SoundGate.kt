package sk.altea.launcher.notif

/**
 * Kedy má rádio pri upozornení zaznieť – čistá logika bez Androidu (testuje ju SoundGateTest).
 * Čo je naozaj nové, rozhoduje [NotifStore.merge] (nie duplicity, tiché zmeny a zmazané) a [isJustArrived].
 */
class SoundGate {
    enum class Decision { PLAY, NOTHING_NEW, OFF, CALL, TOO_SOON }

    private var lastAt = Long.MIN_VALUE

    fun decide(newCount: Int, enabled: Boolean, inCall: Boolean, now: Long): Decision = when {
        newCount <= 0 -> Decision.NOTHING_NEW
        !enabled -> Decision.OFF
        inCall -> Decision.CALL
        lastAt != Long.MIN_VALUE && now - lastAt < MIN_GAP_MS -> Decision.TOO_SOON
        else -> {
            lastAt = now
            Decision.PLAY
        }
    }

    companion object {
        const val MIN_GAP_MS = 3_000L
        /** Staršie upozornenia (z výpadku spojenia) idú do zoznamu potichu. */
        const val MAX_AGE_MS = 30_000L

        /**
         * Prišlo práve teraz? [q] je poradie zmeny v mobile, [silentUntil] posledné poradie pri prvom kontakte
         * (všetko do neho je staré – po pripojení alebo reštarte), [ageMs] vek upozornenia.
         */
        fun isJustArrived(q: Long, silentUntil: Long, ageMs: Long) = q > silentUntil && ageMs < MAX_AGE_MS
    }
}
