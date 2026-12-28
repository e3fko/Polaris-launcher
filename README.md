# Polaris – launcher pre auto

Moderný tmavý launcher pre Android rádio (9" čínske rádiá FYT / MTCD / Android 7–14).
Optimalizovaný na šírku – 1024×600 aj 1280×720.

## Čo vie

| Časť | Funkcia |
|---|---|
| Bočný panel | hodiny (ťuk = spánok, **podržanie = Nastavenia**), zvonček s upozorneniami, Auto |
| Offline mapa | Mapsforge mapa s polohou z GPS, tmavý režim, zoom – **bez internetu a bez SIM**; ťuknutie otvorí navigáciu |
| Pokyny navigácie | „↱ 300 m Hlavná“ prečítané z upozornení Google Máp / Mapy.com / Waze / OsmAnd |
| Hudba | čo práve hrá (Spotify, YouTube Music, rádio, BT audio…), obal albumu, priebeh, ◀◀ ▶/❚❚ ▶▶ |
| Hudba z mobilu | cez ZLink / Android Auto názov skladby nechodí – pošle ho aplikácia **[Android Addon](https://github.com/e3fko/android_auto_addon)** v mobile cez Wi-Fi (názov, interpret, obal, minúta, ovládanie) |
| Priblíženie podľa rýchlosti | mapa sa sama priblíži v meste a oddiali na diaľnici, stupeň pre každé pásmo sa dá nastaviť |
| Upozornenia z mobilu | zvonček v bočnom paneli, zoznam všetkých upozornení, krátke okienko aj cez Android Auto – so zvukom z rádia – cez Android Addon 2.0, šifrovane a iba po spárovaní |
| Záloha | raz denne na USB kľúč (5 posledných dní), aj v rádiu bez správcu súborov; obnova zo zoznamu v aplikácii |
| Auto → Tankovanie | kniha tankovania, reálna spotreba l/100 km (plná–plná), cena za km, náklady za mesiac |
| Auto → Pripomienky | STK, EK, PZP, diaľničná známka (dátum), olej, rozvody (km) – upozornenie na domovskej obrazovke |
| Auto → História jázd | každá jazda sa uloží, export knihy jázd do CSV (Excel) |
| Deň / noc | mapa sa sama prepne na tmavú po západe slnka (výpočet z GPS, offline) |
| Android Auto | po pripojení mobilu (USB / Bluetooth) sa sama spustí AA aplikácia rádia, po odpojení späť na launcher |
| Palubný počítač | trasa, čas jazdy, priemer, max, nadmorská výška, smer – z GPS; podržaním vynuluješ |
| Aplikácie | mriežka všetkých aplikácií s vyhľadávaním, podržanie = detail aplikácie |
| Nastavenia | 6 farieb zvýraznenia, názov auta, celá obrazovka, povolenia |

Tlačidlo **Späť** launcher nikdy nezavrie, tlačidlo **Domov** zavrie zásuvku / nastavenia.

## 1. Zostavenie APK

### Možnosť A – Android Studio (odporúčané)
1. Nainštaluj Android Studio (Ladybug 2024.2 alebo novšie).
2. **File → Open** → vyber priečinok `AlteaLauncher`.
3. Počkaj na Gradle Sync (prvýkrát stiahne závislosti, chvíľu to trvá).
4. **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.
5. APK nájdeš v `app/build/outputs/apk/debug/app-debug.apk`.

### Možnosť B – GitHub (bez inštalácie čohokoľvek)
Hotové APK: **Releases** → najnovšia verzia → `Polaris-….apk`. (Zostavenie z každého commitu: **Actions** → *Build APK*.)

APK sú od verzie 3.0 podpísané stálym kľúčom, ďalšie verzie sa teda inštalujú ako aktualizácia bez straty dát.
**Ak inštalácia hlási, že balík je v konflikte alebo „Aplikácia nebola nainštalovaná“, launcher neodinštaluj** –
odinštalovanie zmaže jazdy a tankovania.

## 2. Inštalácia do rádia
1. Skopíruj APK na USB kľúč → v rádiu otvor cez správcu súborov → Inštalovať
   (povoľ inštaláciu z neznámych zdrojov).
2. Stlač **Domov** → vyber **Polaris** → **Vždy**.
   Na FYT rádiách: *Nastavenia → Továrenské/Systém → Predvolený launcher* (heslo býva `3368`, `8888` alebo `1617`).
   Alebo v launcheri: Nastavenia → *Predvolený launcher*.
3. Pri prvom spustení povoľ **polohu** (rýchlomer).
4. V karte hudby klepni **Povoliť** → zapni *Polaris* v *Prístupe k upozorneniam*.

### Ak rádio nemá obrazovku „Prístup k upozorneniam“
Pripoj rádio k PC cez USB/ADB (alebo cez Wi-Fi ADB) a spusti:

```
adb shell cmd notification allow_listener sk.altea.launcher/sk.altea.launcher.media.MediaListenerService
```

Na Android 7–8:
```
adb shell settings put secure enabled_notification_listeners sk.altea.launcher/sk.altea.launcher.media.MediaListenerService
```

## Záloha na USB kľúč
Nastavenia → **Záloha na USB kľúč**. Ak rádio nemá systémový výber priečinka, Polaris kľúč nájde sám: skúsi
`AlteaZaloha` v koreni kľúča, potom priečinok aplikácie na kľúči. Ak sa na kľúč zapisovať nedá, záloha ide do pamäte
rádia a Nastavenia jasne ukážu, že **nie je na USB**. Vidno tam aj presnú cestu a poslednú chybu.
Obnova: **Obnoviť zo zálohy** → výber zo zoznamu → potvrdenie.

## Upozornenia z mobilu
1. V mobile Android Addon 2.0 → *3. Upozornenia* → **Spárovať rádio** (mobil musí byť pripojený k rádiu).
2. V rádiu zvonček → **Spárovať s mobilom** → opíš 6-miestny kód. Stačí raz.
3. Okienko cez Android Auto: Nastavenia → **Zobrazovať cez iné aplikácie** → povoliť.

Mazanie v rádiu upozornenia v mobile nechá; vymazané sa nevrátia. Vypnúť sa dajú v Nastaveniach (zvlášť aj okienka).

**Zvuk:** Nastavenia → *Zvuk upozornenia* – hlasitosť, 3 zvuky, **Vyskúšať zvuk**. Ak ho nepočuť, prepni *Zvukový kanál*. Ak rádio
hudbu namiesto stíšenia zastaví, vypni *Stíšiť hudbu počas zvuku*. Hlasitosť rádia sa nikdy nemení.

## Lišta rádia hore
Nastavenia → **Celá obrazovka** systémovú lištu skryje; po potiahnutí od okraja sa po chvíli schová sama. Ak ostáva hore, pozri
*Diagnostika lišty*: „skrytá“, hoci ju vidíš = kreslí ju samo rádio a Android ju skryť nevie. Vtedy zapni **Miesto pre stavový riadok**
(prípadne väčšiu výšku) a celý Polaris sa posunie pod ňu.

## Priblíženie mapy podľa rýchlosti
Nastavenia → **Automatické priblíženie podľa rýchlosti**, pre každé pásmo tlačidlá *ďalej* / *bližšie*. Po ručnom priblížení alebo
posunutí mapy automatika 15 sekúnd počká.

## Offline mapa (bez SIM karty)
1. Na PC / mobile stiahni mapy, ktoré chceš (stačí aj jedna):
   - Slovensko (237 MB): **https://download.mapsforge.org/maps/v5/europe/slovakia.map**
   - Česko (606 MB): **https://download.mapsforge.org/maps/v5/europe/czech-republic.map**
   - Poľsko (1,6 GB): **https://download.mapsforge.org/maps/v5/europe/poland.map**
2. Súbory `.map` nahraj na USB kľúč a pripoj k rádiu. V rádiu treba voľné miesto (všetky tri spolu asi 2,5 GB).
3. V launcheri ťukni na **Vybrať mapové súbory** (alebo Nastavenia → Offline mapa) a vyber ich – aj viac naraz (podržaním).
4. Launcher si mapy skopíruje k sebe (USB potom môžeš vytiahnuť) a kreslí ich ako jednu. Novšia mapa tej istej krajiny
   nahradí starú, každá sa dá v Nastaveniach odstrániť zvlášť.

Mapa sa otáča podľa smeru jazdy; vypneš to v Nastaveniach → **Otáčať mapu podľa smeru jazdy** (potom je hore sever).

Na samotnú navigáciu si doma cez Wi-Fi stiahni offline mapy v Google Mapách
(Profil → Offline mapy) alebo v Mapy.com / OsmAnd – navigujú potom aj bez dát.

## Štruktúra projektu

```
app/src/main/java/sk/altea/launcher/
├── MainActivity.kt          – HOME aktivita, povolenia, celá obrazovka
├── SystemBars.kt            – skrývanie systémovej lišty
├── LauncherViewModel.kt     – stav launchera, dock, nastavenia
├── data/AppRepository.kt    – zoznam aplikácií, predvolené aplikácie pre dock
├── data/Prefs.kt            – uložené nastavenia
├── media/MediaRepository.kt – čo hrá + ovládanie (MediaSession)
├── media/MediaListenerService.kt
├── media/PhoneHttp.kt       – Android Addon: rádio sa pýta mobilu cez HTTP :47802 (hlavná cesta)
├── media/PhoneLink.kt       – Android Addon záloha (TCP 47800, UDP 47801/47802)
├── notif/                   – upozornenia z mobilu (zoznam, synchronizácia, okienko, párovanie)
├── data/Backup.kt, DirectBackup.kt, UsbStorage.kt – záloha na USB kľúč
├── location/SpeedRepository.kt – GPS rýchlosť a smer
└── ui/                      – Compose obrazovky (domov, aplikácie, nastavenia, téma)
```

## Úpravy
- **Farby** – `ui/theme/Theme.kt` → zoznam `Accents`.
- **Maximum rýchlomera** – `ui/HomeScreen.kt` → `MAX_SPEED`.
- **Predvolené aplikácie docku** – `data/AppRepository.kt` → `DEFAULT_CANDIDATES`.
- **Výška docku / rozloženie kariet** – `HomeScreen()` (váhy 1f / 0.85f / 1.35f).
