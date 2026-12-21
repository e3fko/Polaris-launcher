package sk.altea.launcher

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import sk.altea.launcher.media.PhoneLink
import sk.altea.launcher.notif.PhoneNotifs

/**
 * Štart procesu launchera. PhoneLink (skladba z mobilu) sa spúšťa tu, nie až v aktivite – Android proces
 * launchera na pozadí (ZLink na popredí) občas zabije a znova spustí bez aktivity; predtým potom spojenie
 * nebežalo, kým sa neprepol prepínač v Nastaveniach.
 */
class PolarisApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        PhoneLink.init(this)
        PhoneNotifs.init(this)
    }
}

/** Po zapnutí rádia spusti proces launchera (a s ním PhoneLink), aj keď sa launcher ešte nezobrazil. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        PhoneLink.init(context)
    }
}
