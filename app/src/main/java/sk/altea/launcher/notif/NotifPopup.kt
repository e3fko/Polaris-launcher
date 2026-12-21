package sk.altea.launcher.notif

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import sk.altea.launcher.MainActivity
import sk.altea.launcher.R
import sk.altea.launcher.SystemBars

/**
 * Krátke okienko s novým upozornením. S povolením „Zobrazovať cez iné aplikácie“ je to systémové okno (vidno ho aj cez
 * Android Auto / ZLink), bez neho ho kreslí iba launcher ([inApp], LauncherRoot). Neberie fokus a dotyky mimo okienka
 * prepúšťa. Všetko beží na hlavnom vlákne.
 */
object NotifPopup {
    const val EXTRA_OPEN = "openNotifs"
    private const val SHOW_MS = 5000L
    /** Krátke počkanie – upozornenia prijaté tesne po sebe sa spoja do jedného súhrnu. */
    private const val GATHER_MS = 300L

    private val main = Handler(Looper.getMainLooper())
    private val queue = PopupQueue()
    private var overlay: View? = null
    private var busy = false
    private var ctx: Context? = null
    private val advance: Runnable = Runnable { next() }

    private val _inApp = MutableStateFlow<Popup?>(null)
    val inApp: StateFlow<Popup?> = _inApp.asStateFlow()

    fun show(context: Context, list: List<PhoneNotif>) {
        main.post {
            ctx = context.applicationContext
            queue.add(list)
            if (!busy) {
                busy = true
                main.postDelayed(advance, GATHER_MS)
            }
        }
    }

    /** Skryje okienko a zahodí čakajúce (otvorená obrazovka upozornení, vypnuté okienka). */
    fun clear() {
        main.post {
            queue.clear()
            main.removeCallbacks(advance)
            hide()
            busy = false
        }
    }

    private fun next() {
        hide()
        val p = queue.next()
        val c = ctx
        if (p == null || c == null) {
            busy = false
            return
        }
        if (!Settings.canDrawOverlays(c) || !addOverlay(c, p)) _inApp.value = p
        main.postDelayed(advance, SHOW_MS)
    }

    private fun hide() {
        _inApp.value = null
        overlay?.let { v -> runCatching { wm(v.context).removeViewImmediate(v) } }
        overlay = null
    }

    private fun wm(c: Context) = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private fun addOverlay(c: Context, p: Popup): Boolean = try {
        val dm = c.resources.displayMetrics
        val view = buildView(c, p)
        @Suppress("DEPRECATION")
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE
        val lp = WindowManager.LayoutParams(
            minOf((560 * dm.density).toInt(), (dm.widthPixels * 0.8f).toInt()), WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (14 * dm.density).toInt() + SystemBars.reservedTop(c)
            windowAnimations = android.R.style.Animation_Toast
            title = "PolarisPopup"
        }
        wm(c).addView(view, lp)
        overlay = view
        true
    } catch (e: Exception) {
        Log.w("PolarisNotif", "okienko cez iné aplikácie: ${e.javaClass.simpleName}")
        false
    }

    private fun open(c: Context) {
        clear()
        runCatching {
            c.startActivity(
                Intent(c, MainActivity::class.java).putExtra(EXTRA_OPEN, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
        }
    }

    private fun buildView(c: Context, p: Popup): View {
        fun dp(v: Int) = (v * c.resources.displayMetrics.density).toInt()
        fun label(s: String, size: Float, color: Int, lines: Int, bold: Boolean = false) = TextView(c).apply {
            text = s
            textSize = size
            setTextColor(color)
            maxLines = lines
            ellipsize = TextUtils.TruncateAt.END
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val (app, title, body) = popupTexts(p)
        val icon = ImageView(c).apply {
            val b = (p as? Popup.Single)?.let { PhoneNotifs.iconBitmap(it.notif) }
            if (b != null) setImageBitmap(b) else setImageResource(R.drawable.ic_launcher)
        }
        val column = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(app, 14f, 0xFF9AA3B2.toInt(), 1))
            if (title.isNotEmpty()) addView(label(title, 19f, Color.WHITE, 1, bold = true))
            if (body.isNotEmpty()) addView(label(body, 16f, 0xFFD5DAE2.toInt(), 2))
        }
        return LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(0xF5141922.toInt())
                setStroke(dp(1), 0x33FFFFFF)
            }
            addView(icon, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(
                column,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(16) },
            )
            setOnClickListener { open(c) }
        }
    }

    /** (aplikácia, nadpis, začiatok správy) */
    fun popupTexts(p: Popup): Triple<String, String, String> = when (p) {
        is Popup.Single -> Triple(p.notif.app, p.notif.title, p.notif.text)
        is Popup.Summary -> Triple("Polaris", newNotifsText(p.count), p.apps)
    }
}
