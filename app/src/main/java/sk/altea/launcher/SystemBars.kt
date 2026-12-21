package sk.altea.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import sk.altea.launcher.data.Prefs

/** Čo systém hlási o svojich lištách – diagnostika v Nastaveniach. */
data class BarStatus(
    val visible: Boolean = false,
    /** Výška lišty hore / dole, ktorú systém práve hlási, a výška hore, keď je lišta zobrazená (px). */
    val topPx: Int = 0,
    val bottomPx: Int = 0,
    val fullTopPx: Int = 0,
    /** Posledné skrytie (epoch ms, 0 = ešte nebolo), čo ho vyvolalo a koľkokrát to už bolo. */
    val hiddenAt: Long = 0L,
    val trigger: String = "",
    val count: Int = 0,
    /** Posledná tichá kontrola (epoch ms). */
    val checkedAt: Long = 0L,
)

/**
 * Drží systémové lišty skryté v režime „Celá obrazovka“.
 *
 * Android ≤ 10: keď fokus dostane okno bez príznakov celej obrazovky (dialóg, roleta), systém príznaky FULLSCREEN a
 * HIDE_NAVIGATION z okna launchera natrvalo ZMAŽE a lišta ostane vonku. Preto:
 *  - rovnaké príznaky majú aj dialógy ([KeepBarsHidden]);
 *  - príznaky sa obnovia pri návrate a fokuse, a [HIDE_DELAY_MS] po tom, ako systém ohlási zobrazenú lištu;
 *  - každých [CHECK_MS] na popredí sa skrytie potichu zopakuje – firmvér rádia zmenu nemusí ohlásiť.
 *
 * Nič sa nerobí s otvorenou klávesnicou ani keď je na popredí iná aplikácia. Všetko beží na hlavnom vlákne.
 */
@Suppress("DEPRECATION") // na Androide 10 sú staré príznaky jediné, čo systém naozaj pozná
class SystemBars(private val activity: Activity) {
    private val handler = Handler(Looper.getMainLooper())
    /** Okno aktivity (prvé) a otvorené dialógy. */
    private val windows = LinkedHashSet<Window>()
    private var enabled = false
    private var resumed = false
    private var reportedVisible = false
    private var pending = false
    private var nudge = false

    private val _status = MutableStateFlow(BarStatus())
    val status: StateFlow<BarStatus> = _status.asStateFlow()

    private val delayedHide = Runnable {
        pending = false
        // pri otvorení dialógu systém ohlási zmenu iba na okamih, vtedy netreba nič
        if (active() && isVisible()) hide("systém zobrazil lištu")
    }

    private val check = object : Runnable {
        override fun run() {
            if (!enabled || !resumed) return
            if (!pending && !keyboardOpen()) {
                if (isVisible()) hide("kontrola: lišta bola viditeľná")
                else {
                    windows.forEach { applyHidden(it) }
                    _status.value = _status.value.copy(checkedAt = System.currentTimeMillis())
                }
            }
            publish()
            handler.postDelayed(this, CHECK_MS)
        }
    }

    init {
        attach(activity.window)
    }

    fun setEnabled(on: Boolean) {
        enabled = on
        cancelDelayed()
        if (on) {
            windows.forEach { applyHidden(it) }
            restartCheck()
        } else {
            handler.removeCallbacks(check)
            windows.forEach(::applyShown)
        }
        publish()
    }

    fun onResume() {
        resumed = true
        if (enabled) {
            hide("návrat na Polaris")
            restartCheck()
        }
    }

    /** Iná aplikácia na popredí – jej lišty sú jej vec. */
    fun onPause() {
        resumed = false
        cancelDelayed()
        handler.removeCallbacks(check)
    }

    fun onFocus() {
        if (active()) hide("návrat fokusu do okna")
    }

    fun destroy() {
        onPause()
        windows.toList().forEach(::detach)
    }

    fun attach(w: Window) {
        if (!windows.add(w)) return
        val decor = w.decorView
        decor.setOnSystemUiVisibilityChangeListener { vis ->
            reportedVisible = vis and View.SYSTEM_UI_FLAG_FULLSCREEN == 0
            onReport()
        }
        if (w === activity.window) {
            ViewCompat.setOnApplyWindowInsetsListener(decor) { v, insets ->
                decor.post { onReport() }
                ViewCompat.onApplyWindowInsets(v, insets)
            }
        }
        if (enabled) applyHidden(w)
    }

    fun detach(w: Window) {
        if (!windows.remove(w)) return
        w.decorView.setOnSystemUiVisibilityChangeListener(null)
        if (w === activity.window) ViewCompat.setOnApplyWindowInsetsListener(w.decorView, null)
    }

    // ---------------------------------------------------------------- vnútro

    private fun active() = enabled && resumed && !keyboardOpen()

    private fun onReport() {
        publish()
        if (enabled && resumed && !pending && isVisible()) {
            pending = true
            handler.postDelayed(delayedHide, HIDE_DELAY_MS)
        }
    }

    private fun cancelDelayed() {
        handler.removeCallbacks(delayedHide)
        pending = false
    }

    private fun restartCheck() {
        handler.removeCallbacks(check)
        if (enabled && resumed) handler.postDelayed(check, CHECK_MS)
    }

    private fun hide(trigger: String) {
        cancelDelayed()
        windows.forEach { applyHidden(it) }
        val s = _status.value
        _status.value = s.copy(hiddenAt = System.currentTimeMillis(), trigger = trigger, count = s.count + 1)
        Log.i(TAG, "skrývam lištu: $trigger")
    }

    private fun insets(w: Window = activity.window) = ViewCompat.getRootWindowInsets(w.decorView)

    private fun isVisible(): Boolean {
        val shown = insets()?.isVisible(WindowInsetsCompat.Type.statusBars()) == true
        return if (Build.VERSION.SDK_INT >= 30) shown else reportedVisible || shown
    }

    private fun keyboardOpen() = windows.any { insets(it)?.isVisible(WindowInsetsCompat.Type.ime()) == true }

    private fun applyHidden(w: Window) {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowCompat.getInsetsController(w, w.decorView).run {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
            return
        }
        // Rovnaké príznaky druhýkrát by sa do systému vôbec neposlali. IMMERSIVE popri IMMERSIVE_STICKY nič nemení,
        // ale jeho striedanie prinúti systém stav líšt znova vyhodnotiť – bez prebliknutia.
        val main = w === activity.window
        if (main) nudge = !nudge
        w.decorView.systemUiVisibility = HIDDEN or (if (main) LAYOUT else 0) or
            if (nudge) View.SYSTEM_UI_FLAG_IMMERSIVE else 0
        // Príznak okna systém (na rozdiel od príznakov pohľadu) sám nemaže. Dialógy ho ani príznaky LAYOUT nemajú:
        // prestali by sa posúvať nad klávesnicu a tlačidlo „Uložiť“ by ostalo pod ňou.
        if (main) w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
    }

    private fun applyShown(w: Window) {
        if (w !== activity.window) return
        if (Build.VERSION.SDK_INT >= 30) {
            WindowCompat.getInsetsController(w, w.decorView).show(WindowInsetsCompat.Type.systemBars())
        } else {
            w.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            w.decorView.systemUiVisibility = LAYOUT or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
    }

    private fun publish() {
        val i = insets() ?: return
        val bars = WindowInsetsCompat.Type.systemBars()
        _status.value = _status.value.copy(
            visible = isVisible(),
            topPx = i.getInsets(bars).top,
            bottomPx = i.getInsets(bars).bottom,
            fullTopPx = i.getInsetsIgnoringVisibility(bars).top,
        )
    }

    companion object {
        private const val TAG = "PolarisBars"
        /** Po potiahnutí lišty ostane chvíľa na jej použitie. */
        const val HIDE_DELAY_MS = 2_500L
        const val CHECK_MS = 5_000L

        @Suppress("DEPRECATION")
        private const val LAYOUT = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION

        // Bez LAYOUT_STABLE: s ním systém hlási výšku lišty stále, aj keď je skrytá (prázdny pás hore pred v2.14).
        @Suppress("DEPRECATION")
        private const val HIDDEN = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY

        /** Výška stavového riadka podľa systému (px) – platí aj vtedy, keď je práve skrytý. */
        @SuppressLint("DiscouragedApi", "InternalInsetResource")
        fun statusBarHeight(c: Context): Int {
            val id = c.resources.getIdentifier("status_bar_height", "dimen", "android")
            val px = if (id != 0) c.resources.getDimensionPixelSize(id) else 0
            return maxOf(px, (24 * c.resources.displayMetrics.density).toInt())
        }

        /** Koľko miesta hore nechať voľné (px); 0, ak je „Miesto pre stavový riadok“ vypnuté. */
        fun reservedTop(c: Context, on: Boolean, heightDp: Int): Int = when {
            !on -> 0
            heightDp > 0 -> (heightDp * c.resources.displayMetrics.density).toInt()
            else -> statusBarHeight(c)
        }

        fun reservedTop(c: Context): Int = Prefs(c).let { reservedTop(c, it.statusBarSpace, it.statusBarDp) }
    }
}

val LocalSystemBars = staticCompositionLocalOf<SystemBars?> { null }

/** Patrí do obsahu každého dialógu: jeho okno dostane rovnaké príznaky ako launcher, inak by Android lištu vytiahol. */
@Composable
fun KeepBarsHidden() {
    val bars = LocalSystemBars.current
    val view = LocalView.current
    DisposableEffect(bars, view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null) {
            bars?.attach(window)
            // s rezervovaným miestom hore posuň dialóg do stredu zvyšnej plochy
            val reserved = SystemBars.reservedTop(view.context)
            if (reserved > 0) window.attributes = window.attributes.apply { y = reserved / 2 }
        }
        onDispose { if (window != null) bars?.detach(window) }
    }
}
