package sk.altea.launcher.notif

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import sk.altea.launcher.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SoundSettings(
    val enabled: Boolean = true,
    /** 5–100 %, iba hlasitosť tohto zvuku; hlasitosť rádia sa nikdy nemení. */
    val volume: Int = 70,
    val sound: Int = 0,
    /** true = kanál médií (ten, ktorý ovláda gombík rádia), false = kanál upozornení. */
    val mediaChannel: Boolean = true,
    /** Počas zvuku požiadať prehrávač o stíšenie hudby. */
    val duck: Boolean = true,
)

/**
 * Zvuk pri novom upozornení z mobilu. Beží s procesom (nie s aktivitou), takže hrá aj cez Android Auto / ZLink a aj
 * s vypnutými okienkami. Prehrávač a fokus majú vlastné vlákno a po každom zvuku sa uvoľnia.
 */
object NotifSound {
    private const val TAG = "PolarisSound"
    /** Poistka, keby zvukové zariadenie nikdy neohlásilo koniec. */
    private const val MAX_PLAY_MS = 4_000L
    /** Staršie prehrávače typ zvuku neuvádzajú (UNKNOWN). */
    private val MUSIC_USAGES = setOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_UNKNOWN)
    val NAMES = listOf("Cinknutie", "Dva tóny", "Marimba")
    private val FILES = intArrayOf(R.raw.notif_bell, R.raw.notif_two_tones, R.raw.notif_marimba)

    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private val am by lazy { app.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private val handler by lazy { Handler(HandlerThread("PolarisSound").apply { start() }.looper) }

    private val _settings = MutableStateFlow(SoundSettings())
    val settings: StateFlow<SoundSettings> = _settings.asStateFlow()

    /** Výsledok posledného zvuku pre Nastavenia. */
    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status.asStateFlow()

    fun init(context: Context) {
        app = context.applicationContext
        prefs = app.getSharedPreferences("altea_launcher", Context.MODE_PRIVATE) // tento súbor ide aj do zálohy
        _settings.value = SoundSettings(
            enabled = prefs.getBoolean("notifSound", true),
            volume = prefs.getInt("notifSoundVolume", 70).coerceIn(5, 100),
            sound = prefs.getInt("notifSoundType", 0).coerceIn(FILES.indices),
            mediaChannel = prefs.getBoolean("notifSoundMedia", true),
            duck = prefs.getBoolean("notifSoundDuck", true),
        )
    }

    @Synchronized
    fun update(change: (SoundSettings) -> SoundSettings) {
        val s = change(_settings.value)
        _settings.value = s
        prefs.edit().putBoolean("notifSound", s.enabled).putInt("notifSoundVolume", s.volume)
            .putInt("notifSoundType", s.sound).putBoolean("notifSoundMedia", s.mediaChannel)
            .putBoolean("notifSoundDuck", s.duck).apply()
    }

    /** Prišlo [count] naozaj nových upozornení naraz -> najviac jeden zvuk. */
    fun onNew(count: Int) {
        handler.post {
            when (val d = gate.decide(count, _settings.value.enabled, inCall(), SystemClock.elapsedRealtime())) {
                SoundGate.Decision.PLAY -> play()
                SoundGate.Decision.CALL -> report("neprehraný – prebieha hovor")
                else -> Log.i(TAG, "bez zvuku: $d")
            }
        }
    }

    /** Tlačidlo „Vyskúšať zvuk“. */
    fun test() {
        handler.post { if (inCall()) report("neprehraný – prebieha hovor") else play() }
    }

    /** Hlasitosť zvoleného kanála v rádiu (teraz, najviac) – iba na čítanie. */
    fun channelVolume(media: Boolean): Pair<Int, Int> = runCatching {
        val stream = if (media) AudioManager.STREAM_MUSIC else AudioManager.STREAM_NOTIFICATION
        am.getStreamVolume(stream) to am.getStreamMaxVolume(stream)
    }.getOrDefault(0 to 0)

    // ---------------------------------------------------------------- všetko nižšie iba na vlákne [handler]

    private val gate = SoundGate()
    private var player: MediaPlayer? = null
    private var releaseFocus: (() -> Unit)? = null
    private var musicBefore = false
    private val timeout = Runnable { finish("prerušený – zvukové zariadenie neodpovedá") }

    private fun report(text: String) {
        Log.i(TAG, text)
        _status.value = "${SimpleDateFormat("H:mm:ss", Locale.ROOT).format(Date())} – $text"
    }

    private fun inCall(): Boolean = runCatching {
        am.mode != AudioManager.MODE_NORMAL || @Suppress("DEPRECATION") am.isBluetoothScoOn
    }.getOrDefault(false)

    private fun play() {
        release()
        val s = _settings.value
        val attrs = AudioAttributes.Builder()
            .setUsage(if (s.mediaChannel) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        try {
            musicBefore = musicPlaying()
            if (s.duck && !requestFocus(attrs)) {
                // Android 15+ fokus aplikácii na pozadí nedá nikdy; na starších je odmietnutie znak hovoru
                if (Build.VERSION.SDK_INT < 35) return report("neprehraný – zvuk má práve hovor alebo iná aplikácia")
            }
            val p = MediaPlayer.create(app, FILES[s.sound], attrs, am.generateAudioSessionId().coerceAtLeast(0))
                ?: return finish("neprehraný – zvukové zariadenie je obsadené")
            player = p
            val v = (s.volume / 100f).let { it * it } // ucho vníma hlasitosť logaritmicky
            p.setVolume(v, v)
            p.setOnCompletionListener { finish("prehraný") }
            p.setOnErrorListener { _, what, _ ->
                finish("chyba prehrávača ($what)")
                true
            }
            handler.postDelayed(timeout, MAX_PLAY_MS)
            p.start()
        } catch (e: Exception) {
            finish("neprehraný – ${e.javaClass.simpleName}")
        }
    }

    private fun finish(text: String) {
        // hudba pred zvukom hrala a teraz nie = rádio ju namiesto stíšenia zastavilo -> nabudúce bez fokusu
        val stopped = releaseFocus != null && musicBefore && !musicPlaying()
        release()
        if (stopped) update { it.copy(duck = false) }
        report(if (stopped) "$text; rádio pri ňom zastavilo hudbu, stišovanie som preto vypol" else text)
    }

    private fun release() {
        handler.removeCallbacks(timeout)
        player?.let { p ->
            p.setOnCompletionListener(null)
            p.setOnErrorListener(null)
            runCatching { p.release() }
        }
        player = null
        releaseFocus?.let { runCatching(it) }
        releaseFocus = null
    }

    private fun requestFocus(attrs: AudioAttributes): Boolean {
        val gain = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
        val result = if (Build.VERSION.SDK_INT >= 26) {
            val r = AudioFocusRequest.Builder(gain).setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener({ }, handler).build()
            releaseFocus = { am.abandonAudioFocusRequest(r) }
            am.requestAudioFocus(r)
        } else {
            val listener = AudioManager.OnAudioFocusChangeListener { }
            val stream = if (_settings.value.mediaChannel) AudioManager.STREAM_MUSIC else AudioManager.STREAM_NOTIFICATION
            @Suppress("DEPRECATION")
            run {
                releaseFocus = { am.abandonAudioFocus(listener) }
                am.requestAudioFocus(listener, stream, gain)
            }
        }
        if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return true
        releaseFocus?.let { runCatching(it) }
        releaseFocus = null
        return false
    }

    /** Hrá v rádiu hudba? (náš vlastný zvuk má typ SONIFICATION, preto sa nepočíta) */
    private fun musicPlaying(): Boolean = Build.VERSION.SDK_INT >= 26 && runCatching {
        am.activePlaybackConfigurations.any {
            it.audioAttributes.usage in MUSIC_USAGES &&
                it.audioAttributes.contentType != AudioAttributes.CONTENT_TYPE_SONIFICATION
        }
    }.getOrDefault(false)
}
