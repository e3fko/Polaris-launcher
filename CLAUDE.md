# Polaris (pôvodne Altea Launcher) – kontext pre Claude Code

Android launcher **Polaris** (domovská obrazovka) pre čínske Android rádio v aute **Seat Altea**.
Názov a logo od v2.13 (hviezda so šípkou, `res/drawable*/ic_launcher*`); balík ostáva `sk.altea.launcher`
(zmena by rozbila aktualizáciu), priečinok záloh `AlteaZaloha` aj súbory `altea_….zip` zostali kvôli kompatibilite.
Majiteľ komunikuje po **slovensky** – odpovedaj po slovensky, UI texty sú po slovensky.
Chce kompletné, funkčné riešenia (nie útržky) a vždy otestované pred odovzdaním.

> **Addon premenovaný (v3.1.1, 2026-12-22):** „Polaris Addon“ sa volá **Android Addon**, verzia 2.0 je NOVŠIA ako 3.0.
> Protokol (`PolarisAddon` v `/ping`, `"t":"polaris"`, `polaris-notif|`) sa nemení. Nižšie ostáva historický názov.

## Technológie
- Kotlin 2.0.21, Jetpack Compose (BOM 2024.10.01), Material 3, AGP 8.7.3, Gradle 8.9, JDK 17
- minSdk 24, targetSdk 35, balík `sk.altea.launcher`
- Offline mapy: **Mapsforge 0.25.0** (`mapsforge-map-android`, `mapsforge-themes`, `androidsvg 1.4`)
- Žiadne Google Play Services, rádio **nemá SIM ani internet** – všetko musí fungovať offline.
- Cieľové rozlíšenie: na šírku 1024×600 a 1280×720 (testuje sa aj na tablete)

## Build
- `./gradlew :app:assembleDebug` (ak chýba wrapper: `gradle wrapper --gradle-version 8.9`)
- CI: `.github/workflows/build.yml` → `:app:assembleRelease`, testy + APK ako artefakt `Polaris-<verzia>.apk`
- **Podpis (od 3.0):** stály kľúč, SHA-256 certifikátu `823f4fd9…f19e1484` = `~/.android/debug.keystore` na PC `matej`.
  CI ho berie zo Secrets (`POLARIS_KEYSTORE_BASE64`, `POLARIS_KEYSTORE_PASSWORD`, `POLARIS_KEY_ALIAS`,
  `POLARIS_KEY_PASSWORD`; rovnaké v oboch repozitároch), `build.gradle.kts` číta premenné prostredia a workflow odtlačok
  kontroluje. Keystore ani heslá **nikdy** do repozitára. Do v2.19 / addonu 1.4 mal každý beh CI náhodný kľúč – APK
  stiahnuté vtedy z Actions sa aktualizovať nedá (treba odinštalovať = strata dát, najprv sa spýtať majiteľa!).
- Unit testy: `./gradlew :app:testDebugUnitTest` (`MountParserTest`, `NotifStoreTest`, `PairCryptoTest`, `AutoZoomTest`,
  `SoundGateTest`)
- **GitHub Release:** tag `v<verzia>`, názov iba číslo verzie, poznámky po slovensky (hore upozornenie „Starú verziu neodinštaluj“),
  APK `Polaris-<verzia>.apk`. Pred priložením vždy over podpis: `apksigner verify --print-certs` musí dať `823f4fd9…f19e1484`.
  Release 3.2 (2026-12-28) má APK z CI behu tagu `v3.2`, podpis je správny. Horizon Secrets nemá, tam sa APK z CI použiť nedá.

## Štruktúra (`app/src/main/java/sk/altea/launcher/`)
- `MainActivity.kt` – HOME aktivita, povolenia, výber .map súboru (SAF), CSV export, USB/BT prijímače (Android Auto)
- `LauncherViewModel.kt` – celý stav launchera (obrazovky `Screen`: HOME, APPS, SETTINGS, TRIP, SLEEP, CAR, NOTIFS)
- `SystemBars.kt` – držanie skrytých systémových líšt (celá obrazovka) + `KeepBarsHidden()` pre dialógy
- `CrashLog.kt` – zachytí pád do `files/crash.txt`, pri ďalšom štarte sa zobrazí dialóg s kopírovaním
- `data/` – `Prefs` (SharedPreferences), `AppRepository` (zoznam aplikácií, predvolené pre panel),
  `CarData.kt` (tankovanie, pripomienky, história jázd v `files/cardata.json`, `SunCalc` východ/západ slnka)
- `location/SpeedRepository.kt` – GPS (LocationManager), palubný počítač, 0–100, satelity, archív jázd;
  `AutoZoom.kt` – priblíženie mapy podľa rýchlosti (bez Androidu)
- `media/` – `MediaRepository` (MediaSession – čo hrá), `MediaListenerService` (NotificationListener,
  zároveň číta pokyny navigácie z notifikácií Google Máp / Mapy.com / Waze → `NavInfo`)
- `notif/` – upozornenia z mobilu (v3.0): `NotifStore` (zoznam, zmazané, rad okienok – bez Androidu), `PhoneNotifs`
  (synchronizácia, párovanie, ukladanie), `NotifPopup` (okienko), `PairCrypto` (rovnaký súbor je v addone),
  `SoundGate` (kedy zaznieť, bez Androidu), `NotifSound` (prehratie)
- `data/Backup.kt` (SAF) + `DirectBackup.kt` + `UsbStorage.kt` (`MountParser`) – záloha
- `ui/` – `HomeScreen` (bočný panel + mapa + hudba + palubný počítač), `OfflineMap` (Mapsforge v AndroidView),
  `SleepScreen` (hodiny + obrysová mapa, téma `assets/outline_theme.xml`), `TripScreen`, `CarScreen`,
  `SettingsScreen`, `AppDrawer` (+ `AppPickerDialog`), `LauncherRoot`, `theme/Theme.kt`

## Dôležité detaily / pasce
- **Mapy krajín (v3.2):** `data/MapStore.kt` – každá krajina je `files/maps/<slovakia|czech-republic|poland|…>.map`, výber viacerých
  naraz (`OpenMultipleDocuments`), starý `current.map` sa pri štarte premenuje podľa Prefs `mapName`. `OfflineMap` ich spája cez
  `MultiMapDataStore(RETURN_ALL)`; poškodený súbor sa preskočí.
- **Otáčanie mapy (v3.2):** `location/MapHeading.kt` (zmeny < 3° sa ignorujú), VM `mapHeading`, Prefs `rotateMap`. Počas ručného
  posunu, státia a bez signálu otočenie ostáva. Pri otáčaní kreslí popisy samostatná `LabelLayer` (inak by boli hore nohami) a
  cache dlaždíc je väčšia. Značky sú „billboard“ – uhol šípky = smer jazdy + otočenie mapy. Otáča sa aj spánková mapa (`goSleep` obnoví sledovanie polohy).
- **Plynulý pohyb mapy (v3.3):** `location/MapGlide.kt` – medzi polohami z GPS (1×/s) sa poloha aj otočenie lineárne dopočítavajú (mapa je
  najviac asi 1 s pozadu, nikdy nepredbieha). `showPosition` v `OfflineMap` kreslí najviac 30×/s a iba pri zmene ≥ 1 px / 0,4°.
  Poloha sa zarovnáva na pixel + 0,25: Mapsforge stred zaokrúhľuje, ale značku odsekáva, inak sa šípka trasie.
- **Priblíženie nad 120 km/h (v3.2):** piate pásmo `AutoZoom`, Prefs `autoZoom_4` (kým nie je uložené: najviac stupeň pod `autoZoom_3`).
- Jazda na skutočnom tablete: poloha s rýchlosťou a smerom sa dá podstrčiť iba testovacou appkou (`addTestProvider`), `cmd location` smer nevie.
  Mapa Slovenska: https://download.mapsforge.org/maps/v5/europe/slovakia.map
- Tmavá mapa = ColorMatrix filter (inverzia jasu + otočenie odtieňa) na hardware vrstve MapView;
  šípka polohy (Mapsforge `Marker`) je preto vopred „od-invertovaná“ (`inversePaint`).
- Bitmapy šípky sú v cache → pri `marker.bitmap = …` treba `incrementRefCount()`, inak ich Mapsforge recykluje (pád).
- **Nikdy** nevolať `AndroidGraphicFactory.clearResourceMemoryCache()` pri zničení jednej mapy – zdieľa ju druhá mapa.
- **Miešanie dlaždíc (opravené v2.8):** Mapsforge má JEDEN statický pool recyklovaných bitmáp dlaždíc
  (`AndroidTileBitmap`, kľúč = veľkosť + priehľadnosť). Nepriehľadné bitmapy sa pri recyklácii nemažú a obrysová
  téma nekreslí plné pozadie → obrysová mapa kreslila čiary na staré farebné dlaždice. Riešenie:
  1. obrysová vrstva je `isTransparent = true` → vlastný pool (mazaný na priehľadno), hlavná `false`;
  2. `MapOwner` (VM) + `LaunchedEffect` v `LauncherRoot`: stará mapa sa zničí, 500 ms pauza (NONE), až potom
     vznikne nová – nikdy nebežia dve mapy naraz (ani počas fade-outu spánku).
  Tile cache je iba `InMemoryTileCache` (žiadna disková úroveň).
- **Detaily na mape (v2.9):** `ui/MapLayers.kt` – `MAP_LAYERS` (kategórie `cat="…"` témy MOTORIDER) a `AlteaMapTheme`
  (MOTORIDER + `XmlRenderThemeMenuCallback` vracia zapnuté kategórie). Popisy bez kategórie (miestne názvy,
  názvy lesov/vôd) dostanú pri načítaní vlastnú `x_…` kategóriu náhradou reťazcov v XML (téma je pevne 0.25.0;
  pri aktualizácii Mapsforge skontrolovať, že sa náhrady stále nájdu). UI je podstránka Nastavení (`MapLayersPage` v SettingsScreen). Výber v Prefs `mapLayers`, zmena sa
  aplikuje na existujúcej vrstve (`setXmlRenderTheme` + `purge`), mapa sa nevytvára nanovo. Obrysová mapa sa nemení.
- `LocationListener.onStatusChanged` musí byť implementovaný (Android < 11 inak padá).
- Kotlin: funkcia `setX()` koliduje so setterom property `x` (Platform declaration clash) – pomenúvať inak.
- GPS beží aj keď je launcher na pozadí (palubný počítač), MediaSession sa zastaví v onStop.

- **Jas podľa slnka (v2.10):** `SunCalc.dayFactor` (plynulý prechod ±40 min pri súmraku), slučka v `MainActivity`
  (každú minútu, beží aj na pozadí). S povolením WRITE_SETTINGS mení systémový jas, inak iba jas okna launchera.
- **Domov (v2.10):** Prefs `homeLat/homeLon` (Long bity), `vm.homeEstimate` (vzdušne × 1,4/1,25, rýchlosť z jázd),
  `HomeChip` na mape (ťuk = navigácia cez aplikáciu z bočného panela), domček = Marker v `OfflineMap`.
- **Štatistiky (v2.10):** záložka v `CarScreen` – km po mesiacoch z histórie jázd + prebiehajúcej jazdy, palivo z tankovaní.

- **Hudba po naštartovaní (v2.11):** prvý `onStart` do 5 min od bootu alebo rozsvietenie displeja po ≥ 60 s tme
  (ACC) -> po 5 s `media.resume(lastMediaPkg)` (MEDIA_BUTTON priamo prehrávaču), potom `systemPlayKey()`
  (AudioManager.dispatchMediaKeyEvent). Log tag `AlteaMusic`. Posledný prehrávač v Prefs `lastMediaPkg`.
- **Záloha na USB (v2.12):** `data/Backup.kt` (`BackupManager`, nastavenia v samostatných prefs `altea_backup` –
  obnova ich neprepíše). Priečinok na kľúči sa vyberá cez SAF `OpenDocumentTree` (trvalé povolenie); Android 11+
  nedovolí vybrať koreň kľúča → používateľ vytvorí/vyberie priečinok `AlteaZaloha` (ak sa vybraný priečinok tak volá,
  zálohy idú priamo doň, inak do podpriečinka). Raz denne `altea_RRRR-MM-DD.zip` (cardata.json, prefs.json z
  `altea_launcher` + `altea_trip`, kniha_jazd.csv), zapisuje sa cez `.tmp` + premenovanie, ponechá 5 najnovších.
  Spúšťa sa 20 s po štarte + každých 10 min, pri `onStart` a pri `MEDIA_MOUNTED`. Obnova zo ZIP → reštart procesu.
  Log tag `AlteaBackup`. Emulátor: USB kľúč simuluje `adb shell sm set-virtual-disk true` + `sm partition disk:X public`;
  prehliadač dokumentov v emulátore ignoruje ťuknutia na položky → ovládať klávesmi (TAB/šípky/ENTER).
- **v2.14 (podľa skúsenosti z auta):** hore bol prázdny pás – rádio má stavový riadok skrytý, no hlási jeho výšku;
  `LauncherRoot` preto odsadzuje `safeDrawing` **bez** `statusBars` (voľba Prefs `statusBarSpace`, predvolene vyp.).
  Bočný panel bez aplikácií (iba hodiny + Auto); **nastavenia = podržanie hodín** (ťuk = spánok). Aplikácie,
  navigačná (slot 0) a hudobná (slot 1) aplikácia sa vyberajú v Nastaveniach.
- **Hudba cez ZLink (v2.14):** ZLink/Android Auto prijímač nedáva názov skladby do MediaSession („neznámy zdroj“).
  `MediaListenerService` zbiera hudobné upozornenia (`MediaNotifs`: projekčné appky podľa názvu balíka
  `isProjectionApp` alebo zvolená AA appka, EXTRA_MEDIA_SESSION, CATEGORY_TRANSPORT) – názov, text, veľká ikona,
  token relácie. `MediaRepository` vyberá reláciu podľa skóre (hrá + má názov), zástupné názvy („Unknown“, „Neznámy…“)
  ignoruje, chýbajúci názov/obrázok doplní z upozornenia, inak z broadcastu `metachanged`. Pri projekcii
  `MediaState.controllable = false` → `PhoneMediaCard` (obrázok + názov, bez tlačidiel). Nastavenia → „Diagnostika
  hudby“ skopíruje, čo launcher vidí (relácie, metadáta, upozornenia). Log tag `PolarisMedia`.
  Test v emulátore: Prefs `aaApp` = `com.android.shell` a `cmd notification post -S media -t 'Názov' -I file:///data/local/tmp/art.png tag 'Interpret'`.
- **Polaris Addon – skladba z mobilu (v2.15):** ZLink názov skladby nedáva ani cez upozornenia, preto
  samostatná aplikácia do mobilu **Polaris Addon** (priečinok vedľa launchera, `android_auto_addon`,
  GitHub `e3fko/android_auto_addon`, balík `sk.polaris.addon`, vlastný CLAUDE.md) číta reláciu Spotify a posiela ju
  cez Wi-Fi. V launcheri `media/PhoneLink.kt` (singleton, štart vo VM `init`, beží stále, aj na pozadí):
  TCP server 47800 (riadky JSON: `hello`/`state`/`art`/`ping` z mobilu, `cmd` toggle/play/pause/next/prev a `pong`
  z rádia), UDP 47801 odpovedá na `discover` + každé 2 s maják na broadcast adresy, port 47802. Protokol je
  zdokumentovaný v oboch projektoch (`PhoneLink.kt`, addon `Protocol.kt`) – meniť naraz.
  `MediaRepository.publish()`: skladba z mobilu má prednosť, ak na rádiu nehrá vlastný (neprojekčný) prehrávač →
  `MediaState.fromPhone = true`, normálna karta s priebehom a tlačidlami (príkazy idú do mobilu, pozícia
  `PhoneTrack.positionNow()`), ťuk na názov = AA aplikácia. Funguje aj bez prístupu k upozorneniam. Po odpojení
  posledného mobilu sa skladba zmaže. Prefs `phoneLink` (predvolene zap.), stav + IP rádia v Nastaveniach → Hudba.
  Log tag `PolarisLink`. Test v jednom emulátore: addon + jeho debug `DemoPlayerActivity`, launcheru vziať prístup
  k upozorneniam (`cmd notification disallow_listener …`), inak uprednostní lokálnu demo reláciu.
- **Mobil cez HTTP – otočený smer (v2.16, 2026-12-11):** v aute sa ukázalo, že sieť ZLinku (AndroidAP_*) si v mobile
  vyžiada Android Auto cez `WifiNetworkSpecifier` – addon ju nevidí a jeho spojenia idú mobilnými dátami. Preto sa
  pýta rádio: `media/PhoneHttp.kt` (singleton, štart/stop spolu s `PhoneLink`, korutiny na IO). Hľadanie: uložená IP
  (prefs `polaris_phone`, kľúč `ip`) → sken /24 všetkých IPv4 rozhraní rádia (wlan/ap prvé, vlastná IP nakoniec –
  kvôli testu v jednom emulátore), 32 súbežne `GET /ping` (connect 300 ms), každých 10 s. Potom `GET /now` každú
  1 s (800 ms), pri zmene artId `GET /art`; 3 chyby po sebe = stratený. Vlastný mini HTTP/1.0 klient na sokete.
  Skladba ide do `PhoneLink._track` (`PhoneTrack.viaHttp`), platí iba čerstvá (`PhoneHttp.isFresh()` < 4 s); keď je
  HTTP čerstvé, TCP `state` sa ignoruje; príkazy idú najprv cez HTTP (`toggle` → `play_pause`).
  `MediaRepository.publish()`: mobil sa zobrazí, ak na rádiu nehrá vlastná (neprojekčná) relácia **s názvom**.
  **Podržanie karty hudby** = dialóg „Spojenie s mobilom“ (IP rádia/mobilu, posledná odpoveď, čas, chyby, kopírovať).
  Manifest: ACCESS_NETWORK_STATE, ACCESS_WIFI_STATE, `usesCleartextTraffic`.
- **v2.17 – spojenie s mobilom sa „po chvíli vyplo“ (2026-12-11):** príčina: `onCleared()` starého ViewModelu volal
  `PhoneLink.stop()` po tom, čo nová aktivita (singleTask) už PhoneLink používala; a po zabití procesu na pozadí
  ho nikto nespustil (štart bol iba vo VM). Teraz:
  - `PhoneLink` je **jediný zdroj pravdy**: `enabled` / `manualIp` StateFlow, prefs `altea_launcher` kľúče `phoneLink`,
    `phoneManualIp`; `setEnabled()` hneď spustí/zastaví; `start/stop` sú private. VM ho nezastavuje.
  - `PolarisApp` (Application, v manifeste `android:name`) → `CrashLog.install` + `PhoneLink.init`; `BootReceiver`
    (BOOT_COMPLETED, LOCKED_BOOT_COMPLETED, MY_PACKAGE_REPLACED); `vm.onStart` → `ensureRunning()`.
  - Strážca (vlákno, každé 3 s): ak je zapnuté a nebeží TCP/UDP vlákno (príznaky s číslom generácie) alebo HTTP slučka,
    reštartuje (`PhoneLink.restarts`). HTTP slučka chytá výnimky a pokračuje.
  - Kandidáti `PhoneHttp.candidates()`: ručná IP → posledná + `ips` z `/ping` (prefs `polaris_phone`) → /proc/net/arp
    (0x2, wlan…/ap…) → podsiete rádia (prefix < 24 alebo ≥ 31 → /24 – /16 by sa skenovala minúty) → vždy
    192.168.43.2–254 a 192.168.49.2–254; bez vlastných IP rádia (**debug** zostava ich pridá nakoniec kvôli testu
    v jednom emulátore). Stav „Hľadám mobil (N adries, skúšam X)“.
  - Nastavenia → Hudba: `PhoneLinkSettings()` – prepínač, stav, pole „IP mobilu (nepovinné)“ (súkromné rozsahy).
  - Dialóg na karte: prepínač, PhoneLink beží/nebeží + reštarty, kandidáti a zdroje, skeny, posledná chyba, štart
    launchera, posledný pád (`CrashLog.readLast` – po zavretí dialógu pádu sa crash.txt presunie do crash_last.txt).
  - Názov appky z mobilu: `PhoneLink.appLabel()` (ak príde názov balíka → PackageManager rádia → známe → „Spotify“).
  Test v emulátore: „Neuchovávať aktivity“, zabitie procesu + `am broadcast -a android.intent.action.BOOT_COMPLETED
  -n sk.altea.launcher/.BootReceiver` → mobil nájdený bez otvorenia launchera.
- **v2.18 – rýchle zotavenie po výpadku mobilu (2026-12-12, s Addon 1.3):** po výpadku trvalo ~10 s, kým sa mobil
  našiel (IP sa zabudla, čakalo sa na sken). Teraz `PhoneHttp`:
  - intervaly sú konštanty na jednom mieste (`POLL_NOW_MS` 1000, `RETRY_LAST_IP_MS` 500, `/now` timeout 1000/2000 ms,
    `LOST_AFTER_MS` 8000, `SCAN_AFTER_MS` 8000, `SCAN_INTERVAL_MS` 5000, `KEEP_TRACK_MS` 30000), zobrazuje ich dialóg;
  - IP mobilu (`currentIp`) sa po chybe **nezabúda** – `/now` na ňu ide každých 500 ms; stratený až po 8 s bez úspechu
    (nie po N chybách); potom **paralelne** sken (kolá po 5 s), posledná IP sa skúša ďalej, kto odpovie prvý vyhráva;
    IP zmení iba ručná IP (`searchNow`) alebo sken, ktorý nájde inú;
  - skladba ostáva na karte 30 s (`PhoneHttp.trackValid()` v `MediaRepository.publish`, pozícia sa dopočítava),
    `isFresh()` = 8 s (príkazy cez HTTP, ignorovanie TCP `state`);
  - `fetch()` vracia typ chyby (timeout spojenie/čítanie, refused, EOF, nedostupná sieť, reset, HTTP kód, zlý JSON);
    stav `outages`, `longestOutageMs/At`, `outageSince`, `events` (posledných 40: čas, typ, trvanie výpadku, obnovenie);
  - pasca: workery skenu čítajú z kanála s prvkami bez suspendovania → zrušenie treba kontrolovať (`!isActive`).
  Overené v emulátore: výpadok 13 s → obnovené 0,4 s po návrate servera; 38 s → skladba do 30 s s bežiacim priebehom,
  potom prázdna karta (v emulátore nie je ZLink, preto nie „Hudba z mobilu“). V aute neoverené.
- **v2.19 – skladba z mobilu na chvíľu mizla (2026-12-16, s Addon 1.4):** `PhoneLink.setHttpTrack` pri prázdnom názve
  (Spotify medzi skladbami / obnova relácie) kartu nemaže hneď, ale až po `PhoneHttp.EMPTY_GRACE_MS` (15 s) v kuse
  (`emptySince`, log „názov skladby späť po …“ / „mobil nehrá nič“). Dlhé výpadky (Doze v mobile) rieši addon 1.4
  službou na popredí. Overené v emulátore (6 s → karta ostala, 22 s → zmizla po 15,9 s); v aute neoverené.
- **v3.0 – záloha bez DocumentsUI (2026-12-21):** rádio nemá systémový výber priečinka → `OpenDocumentTree` hádže
  výnimku. `BackupPrefs.direct` = priamy režim: zapne sa sám (výber neexistuje pri štarte, výnimka, alebo sa „výber“ zavrie
  do 700 ms) a zapamätá sa; úspešný SAF výber ho vypne. `UsbStorage.drives()` = `getExternalFilesDirs()` +
  `/proc/self/mounts`; na každom kľúči `<koreň>/AlteaZaloha`, potom `Android/data/<balík>/files/AlteaZaloha`, vždy so
  skúšobným zápisom. Android 10 bežnej aplikácii do koreňa kľúča zvyčajne zapisovať nedovolí (ani s povolením) – vtedy
  platí priečinok aplikácie, ktorý Android **pri odinštalovaní zmaže aj z kľúča** (Nastavenia na to upozornia).
  Bez kľúča ide záloha do pamäte rádia, `lastDay` sa vtedy nenastaví → USB sa skúša ďalej (10 min, zasunutie kľúča).
  ZIP sa pred premenovaním prečíta späť. Obnova = zoznam v aplikácii (`RestorePage`) + potvrdenie, aj pri SAF.
  Diagnostika v Nastaveniach: cesta, posledná chyba, výsledok každého pokusu.
- **v3.0 – upozornenia z mobilu (2026-12-21, s Addon 3.0):** `PhoneNotifs` (singleton, štart v `PolarisApp`) sa každé 2 s
  pýta `/notif` cez `PhoneHttp.request` (IP drží PhoneHttp; pri vypnutej „Skladbe z mobilu“ nejde ani toto). Protokol je
  v hlavičke `PhoneNotifs.kt` a v `Protocol.kt` addonu – meniť naraz. Párovanie: 6-miestny kód z mobilu, ECDH + HMAC,
  odpovede AES-GCM. Kľúč a zoznam sú v `noBackupFilesDir` (`phone_pair.json`, `phone_notifs.json`) – nejdú do zálohy.
  `id` = to isté upozornenie, `rev` = verzia obsahu; zmazané sa pamätajú (`id → rev`, max 1000), vráti sa iba nový obsah.
  Okienko iba pre `alert` upozornenia mladšie ako 30 s, ktoré prišli po prvej synchronizácii s daným behom addonu;
  viac naraz = súhrn. S „Zobrazovať cez iné aplikácie“ je to systémové okno, inak iba v launcheri.
  **Obsah upozornení nikdy nelogovať** (ani `e.message` – JSONException cituje dáta). Log tag `PolarisNotif` = iba počty.
- **v3.1 – lišta hore ostávala vysunutá (2026-12-21):** reprodukované na 3.0 v emulátore Android 10: keď fokus dostane okno bez
  príznakov celej obrazovky (každý dialóg), systém príznaky FULLSCREEN + HIDE_NAVIGATION z okna launchera natrvalo **zmaže**
  (`mLastSystemUiFlags` 0x970e → 0x9708) a obnovoval ich iba `onStart`. `SystemBars`: obnova v onResume, pri fokuse, 2,5 s po
  ohlásenej lište a tichá kontrola každých 5 s na popredí (strieda neškodný IMMERSIVE – rovnaké príznaky by sa do systému neposlali).
  Pravidlá: **každý nový dialóg musí mať v obsahu `KeepBarsHidden()`**; dialógom nedávať `LAYOUT_*` ani `FLAG_FULLSCREEN` (prestali by
  sa posúvať nad klávesnicu); bez `LAYOUT_STABLE` (s ním systém hlási výšku aj skrytej lišty); s klávesnicou nič neskrývať.
  „Miesto pre stavový riadok“ = pevná výška (`SystemBars.reservedTop`, Prefs `statusBarDp`, 0 = podľa systému), platí aj pre okienko
  a dialógy. Dočasne potiahnutú lištu Android 10 nehlási (diagnostika ukáže „skrytá“). Log tag `PolarisBars`.
- **v3.1 – priblíženie podľa rýchlosti:** `AutoZoom` (vyhladenie, ±2 km/h okolo hraníc 30,5/60,5/100,5, výdrž 2,5 s, po jednom stupni
  á 1,5 s, pauza 15 s po ručnom zásahu). VM: `mapZoom` = uložené ručné, `shownZoom` = čo mapa ukazuje. `ZoomTracker` v `OfflineMap`
  odlišuje gesto od vlastnej zmeny – animácia Mapsforge volá pozorovateľa z iného vlákna, porovnáva sa až na hlavnom.
  Bez signálu alebo bez rýchlosti v polohe (`GpsState.speedKnown`) sa zoom nemení. Prefs `autoZoom`, `autoZoom_0..3`. Log `PolarisZoom`.
- **v3.1 – zvuk upozornenia:** `NotifSound.onNew` volá `PhoneNotifs` pre tie isté upozornenia ako okienko (nezávisle od neho).
  Nová správa v existujúcom rozhovore zvuk má, tichá zmena (`alert=false` z addonu) nie. Predvolene kanál médií, fokus MAY_DUCK;
  ak hudba počas zvuku prestala hrať, `duck` sa vypne sám. Zvuky v `res/raw` generuje `tools/GenSounds.java`. Log `PolarisSound`.
  Hlasitosť rádia sa nikdy nemení. Prefs `notifSound*` (idú do zálohy).
- **Strata GPS:** `SpeedRepository` po 5,5 s bez polohy nastaví `fixLost` + rýchlosť 0 (každá obrazovka sa prekreslí).
- Emulátor: GNSS HAL opakuje posledný `geo fix` každú sekundu – stratu signálu simuluj
  `adb shell cmd location set-location-enabled false` (API 30+). Rýchlosť: `geo fix lon lat alt sats m/s`.

## Overené / otvorené
- v3.3 (2026-12-28): plynulý pohyb mapy, otáčanie v spánku – jazda overená iba v Horizone 2.2 (rovnaký kód mapy), Polaris na tablete iba spustený. **V aute neoverené.**
- v3.2 (2026-12-28): overené na tablete Lenovo TB336FU (Android 16) so simulovanou jazdou – 3 mapy naraz (trojmedzie pri Čiernom), hranica na D2,
  otáčanie, posun, prepínač, 110/130 km/h, spánok. **V aute neoverené** (výkon rádia pri otáčaní).
- v3.1 (2026-12-21, Addon netreba meniť): overené v emulátore Android 10 – lišta (potiahnutie, dialóg, klávesnica, roleta, okienko, iná
  aplikácia), jazda 0→45→80→130→0, ručná pauza, strata GPS, zvuk (popredie, pozadie, hudba, hovor, oba kanály), reštart, záloha/obnova.
  **V aute neoverené** (lišta firmvéru, počuteľnosť kanála, stíšenie cez ZLink).
- v3.0 + Addon 3.0 (2026-12-21): overené v emulátore Android 10 – aktualizácia z 2.19 (na Android 11), záloha/obnova bez DocumentsUI
  aj cez SAF, bez kľúča, stará záloha, párovanie, okienko, bodka, mazanie, výpadok, reštart. **V aute neoverené** (skutočný USB, ZLink, Doze).
- Funguje: základný launcher, mapa, palubný počítač, spánok, tankovanie, pripomienky, história jázd (na tablete).
- v2.17 + Addon 1.2: overené v emulátore (štart cez BOOT bez aktivity, prepínač zap/vyp, ručná IP + validácia,
  dialóg). Strážca nebol testovaný vyvolaním chyby. V aute neoverené.
- v2.16 + Polaris Addon 1.1 (HTTP): overené v emulátore (sken, /now, obal, ⏭, strata a opätovné nájdenie, dialóg
  diagnostiky); **v aute zatiaľ neoverené**.
- v2.15 + Polaris Addon 1.0: overené iba v emulátore (addon aj launcher na jednom zariadení – maják, spojenie,
  obrázok, minúta, príkazy, odpojenie). **Na skutočnom rádiu + mobile cez Wi-Fi ZLinku zatiaľ neoverené** – ak sa
  nespoja, nechať si poslať „Diagnostika“ z addonu (siete, majáky, kandidáti) a „Diagnostika hudby“ z launchera.
- Hlásené: občasné pády (v2.5) – opravy v2.6–2.7 (refcount šípky, cache), treba overiť cez `adb logcat`.
- Nápady na ďalej: „kde som zaparkoval“, upozornenie na rýchlosť,
  rýchle prepínače (jas/hlasitosť/Wi-Fi/BT), OBD-II cez ELM327 (spotreba, teplota, napätie, chybové kódy),
  napätie batérie z MCU rádia (FYT/SYU – závisí od modelu).

## Testovanie
- Lokálne prostredie (Windows): JDK 17 v `~/.jdks/jdk-17.*` (JBR Android Studia je Java 25 – Gradle 8.9 na nej nebeží),
  SDK v `%LOCALAPPDATA%\Android\Sdk`, `local.properties` (negitovaný) so `sdk.dir`.
- Emulátor: AVD `Altea_Tablet_1280x720` (API 30 google_apis, na šírku). Obraz API 37 na tomto PC padá (system_server).
- Mapu do aplikácie bez importu: `adb push slovakia.map /data/local/tmp/` +
  `adb shell run-as sk.altea.launcher sh -c 'mkdir -p files/maps && cp /data/local/tmp/slovakia.map files/maps/current.map'`.
- AVD `Altea_Radio_Android10` (API 29, 1024×600) je najbližšie k rádiu. Rádio bez DocumentsUI: `adb shell pm disable-user --user 0 com.android.documentsui`
  (na iných obrazoch `com.google.android.documentsui`), kľúč von/dnu: `sm unmount` / `sm mount public:7,1`.
  `cmd notification post` pod `adb root` na API 29 nič nevytvorí – najprv `adb unroot`.
- Dva v jednom emulátore (addon + launcher) vyžadujú **debug** zostavu launchera; jedna appka smie mať iba 25 upozornení – ďalšie posielaj
  s už použitou značkou a novým textom. Launcher je HOME, po `force-stop` hneď naštartuje (prefs meniť `sed` + `kill -9` naraz).
- `adb emu geo fix lon lat alt sats rýchlosť` – rýchlosť je v **m/s**. Strata GPS na API 29: `settings put secure location_mode 0` / `3`.
- Emulátor: tablet na šírku 1280×800 alebo vlastný 1024×600, API 30+.
- Poloha / jazda: `adb emu geo fix <lon> <lat>` alebo GPX trasa v Extended controls emulátora.
- Screenshot: `adb exec-out screencap -p > screen.png`, pády: `adb logcat -b crash`.
