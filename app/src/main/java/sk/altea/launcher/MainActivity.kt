package sk.altea.launcher

import android.Manifest
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import sk.altea.launcher.notif.NotifPopup
import sk.altea.launcher.ui.LauncherRoot
import sk.altea.launcher.ui.theme.AlteaTheme

class MainActivity : ComponentActivity() {

    private val vm: LauncherViewModel by viewModels()
    private lateinit var bars: SystemBars

    private val locationRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            vm.onLocationPermissionChanged()
        }

    /** Výber .map súboru – systémový prehliadač súborov (USB, Stiahnuté…). */
    private val mapPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.importMap(it) } }

    /** Záloha pre rádiá bez systémového prehliadača dokumentov. */
    private val mapPickerFallback =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let { vm.importMap(it) } }

    /** Uloženie knihy jázd ako CSV. */
    private val tripExport =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> uri?.let { vm.exportTrips(it) } }

    /** Výber priečinka na USB kľúči pre dennú zálohu (trvalé povolenie zápisu). */
    private val backupTreePicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            // skutočný výber človek nestihne zavrieť za zlomok sekundy – to je iba prázdna náhrada bez DocumentsUI
            if (uri != null) vm.setBackupTarget(uri)
            else if (SystemClock.elapsedRealtime() - pickerOpenedAt < 700) startDirectBackup()
        }
    private var pickerOpenedAt = 0L

    /** Priamy režim zálohy: aj po odmietnutí sa skúsi aspoň priečinok aplikácie na kľúči. */
    private val storagePermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { vm.backupNow(manual = storageByUser) }
    private var storageByUser = false

    /** Výber ZIP zálohy na obnovu. */
    private val restorePicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) vm.askRestore(uri)
            else if (SystemClock.elapsedRealtime() - pickerOpenedAt < 700) vm.openRestoreList()
        }

    /** Zasunutý USB kľúč -> denná záloha (ak dnes ešte nebola). */
    private val mediaReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_MEDIA_MOUNTED) {
                window.decorView.postDelayed({ vm.maybeBackup(); vm.refreshBackupList() }, 3_000)
            } else {
                vm.refreshBackupList()
            }
        }
    }

    /** Android 12+: povolenie čítať, aké Bluetooth zariadenie sa pripojilo. */
    private val btPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) vm.updateAaOnBt(true) else vm.toast("Bez povolenia Bluetooth to nepôjde")
        }

    /** Pripojenie / odpojenie mobilu cez USB alebo Bluetooth -> Android Auto. */
    private val phoneReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED ->
                    if (vm.aaOnUsb && isPhoneUsb(intent)) vm.onPhoneConnected()
                UsbManager.ACTION_USB_DEVICE_DETACHED ->
                    if (vm.aaOnUsb && isPhoneUsb(intent)) vm.onPhoneDisconnected()
                BluetoothDevice.ACTION_ACL_CONNECTED ->
                    if (vm.aaOnBt && isPhoneBt(intent)) vm.onPhoneConnected()
                BluetoothDevice.ACTION_ACL_DISCONNECTED ->
                    if (vm.aaOnBt && isPhoneBt(intent)) vm.onPhoneDisconnected()
            }
        }
    }

    /** Zhasnutie / rozsvietenie displeja (ACC) -> pokračovanie hudby po naštartovaní. */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> vm.onScreenOff()
                Intent.ACTION_SCREEN_ON -> vm.onScreenOn()
            }
        }
    }

    /** Po inštalácii / odinštalácii aplikácie obnoví zoznam. */
    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = vm.refreshApps()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        CrashLog.install(this)
        super.onCreate(savedInstanceState)
        AndroidGraphicFactory.createInstance(application)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        bars = SystemBars(this)
        bars.setEnabled(vm.fullscreen) // hneď, nie až po prvom vykreslení

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, packageReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        val phoneFilter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        ContextCompat.registerReceiver(this, phoneReceiver, phoneFilter, ContextCompat.RECEIVER_EXPORTED)

        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(this, screenReceiver, screenFilter, ContextCompat.RECEIVER_NOT_EXPORTED)

        val mediaFilter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addDataScheme("file")
        }
        ContextCompat.registerReceiver(this, mediaReceiver, mediaFilter, ContextCompat.RECEIVER_EXPORTED)

        if (!vm.speed.hasPermission()) requestLocation()
        vm.detectDirectBackup()
        if (savedInstanceState == null) handleOpenNotifs(intent)

        setContent {
            LaunchedEffect(vm.fullscreen) { bars.setEnabled(vm.fullscreen) }
            // jas podľa slnka – prepočet každú minútu (beží, aj keď je launcher na pozadí)
            LaunchedEffect(vm.autoBrightness, vm.brightDay, vm.brightNight, vm.canWriteSettings) {
                if (!vm.autoBrightness) {
                    setWindowBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
                    return@LaunchedEffect
                }
                while (true) {
                    applyBrightness(vm.brightnessNow())
                    delay(60_000)
                }
            }
            CompositionLocalProvider(LocalSystemBars provides bars) {
                AlteaTheme(accent = vm.accentColor) {
                    LauncherRoot(
                        vm = vm,
                        onRequestLocation = ::requestLocation,
                        onImportMap = ::pickMap,
                        onExportTrips = ::exportTrips,
                        onEnableBt = ::enableBt,
                        onPickBackupDir = ::pickBackupDir,
                        onRestoreBackup = ::pickRestore,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.onStart()
        // naraz sa dá pýtať iba jedno povolenie – najprv poloha, úložisko pri ďalšom štarte
        if (Build.VERSION.SDK_INT <= 29 && vm.speed.hasPermission() && vm.shouldAskStorage()) {
            storageByUser = false
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    override fun onResume() {
        super.onResume()
        bars.onResume()
    }

    override fun onPause() {
        bars.onPause()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) bars.onFocus()
    }

    override fun onStop() {
        vm.onStop()
        super.onStop()
    }

    /** Stlačenie HOME, keď je launcher už otvorený -> zavrie zásuvku / nastavenia. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!handleOpenNotifs(intent)) vm.goHome()
    }

    /** Ťuknutie na okienko s upozornením (aj cez Android Auto). */
    private fun handleOpenNotifs(intent: Intent?): Boolean {
        if (intent?.getBooleanExtra(NotifPopup.EXTRA_OPEN, false) != true) return false
        vm.openNotifications()
        return true
    }

    override fun onDestroy() {
        bars.destroy()
        runCatching { unregisterReceiver(packageReceiver) }
        runCatching { unregisterReceiver(phoneReceiver) }
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { unregisterReceiver(mediaReceiver) }
        super.onDestroy()
    }

    private fun requestLocation() {
        locationRequest.launch(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        )
    }

    private fun pickMap() {
        try {
            mapPicker.launch(arrayOf("*/*"))
        } catch (_: Exception) {
            try {
                mapPickerFallback.launch("*/*")
            } catch (_: Exception) {
                vm.toast("Rádio nemá prehliadač súborov")
            }
        }
    }

    private fun exportTrips() {
        try {
            tripExport.launch("kniha_jazd.csv")
        } catch (_: Exception) {
            vm.toast("Rádio nemá prehliadač súborov")
        }
    }

    /** @param choose true = používateľ chce systémový výber, aj keď je zapamätaný priamy režim */
    private fun pickBackupDir(choose: Boolean) {
        if (vm.backupDirect && !choose) return startDirectBackup()
        try {
            pickerOpenedAt = SystemClock.elapsedRealtime()
            backupTreePicker.launch(null)
        } catch (_: Exception) {
            startDirectBackup() // rádio nemá DocumentsUI
        }
    }

    private fun startDirectBackup() {
        if (!vm.backupDirect) vm.useDirectBackup()
        if (Build.VERSION.SDK_INT <= 29 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            storageByUser = true
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            vm.backupNow()
        }
    }

    private fun pickRestore() {
        if (vm.backupDirect) return vm.openRestoreList()
        try {
            pickerOpenedAt = SystemClock.elapsedRealtime()
            restorePicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        } catch (_: Exception) {
            vm.openRestoreList()
        }
    }

    private fun enableBt() {
        if (Build.VERSION.SDK_INT >= 31 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            btPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            vm.updateAaOnBt(true)
        }
    }

    /** USB kľúč, klávesnica, hub… nie sú mobil. */
    @Suppress("DEPRECATION")
    private fun isPhoneUsb(intent: Intent): Boolean {
        val dev: UsbDevice = (if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
        }) ?: return false
        val ignored = setOf(
            UsbConstants.USB_CLASS_MASS_STORAGE,
            UsbConstants.USB_CLASS_HID,
            UsbConstants.USB_CLASS_HUB,
            UsbConstants.USB_CLASS_AUDIO,
            UsbConstants.USB_CLASS_VIDEO,
            UsbConstants.USB_CLASS_PRINTER,
        )
        if (dev.interfaceCount == 0) return true
        for (i in 0 until dev.interfaceCount) {
            if (dev.getInterface(i).interfaceClass in ignored) return false
        }
        return true
    }

    /** Iba telefóny (nie BT adaptér OBD, slúchadlá…). Bez povolenia berieme každé zariadenie. */
    @Suppress("DEPRECATION")
    private fun isPhoneBt(intent: Intent): Boolean {
        val dev: BluetoothDevice = (if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
        }) ?: return false
        return try {
            dev.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.PHONE
        } catch (_: SecurityException) {
            true
        }
    }

    /**
     * S povolením „Zmena systémových nastavení“ nastaví systémový jas (platí aj pre Android Auto a iné
     * aplikácie), inak aspoň jas okna launchera.
     */
    private fun applyBrightness(level: Float) {
        if (Settings.System.canWrite(this)) {
            runCatching {
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, (level * 255).roundToInt().coerceIn(1, 255))
            }
            setWindowBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        } else {
            setWindowBrightness(level)
        }
    }

    private fun setWindowBrightness(level: Float) {
        val lp = window.attributes
        if (lp.screenBrightness != level) {
            lp.screenBrightness = level
            window.attributes = lp
        }
    }
}
