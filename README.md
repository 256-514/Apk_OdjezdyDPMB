# Odjezdy – MHD Brno a IDS JMK

Neoficiální Android aplikace s aktuálními odjezdy, polohou vozidel a QR kódem šalinkarty pro MHD Brno a celý Integrovaný dopravní systém Jihomoravského kraje. Vznikla jako náhrada za aplikaci DPMBinfo – je malá, rychlá, šetrná k baterii a jízdní řád funguje i bez internetu.

**[⬇ Stáhnout instalační soubor (APK)](https://github.com/256-514/Apk_OdjezdyDPMB/releases/latest/download/Odjezdy.apk)** · [všechny verze](https://github.com/256-514/Apk_OdjezdyDPMB/releases)

> Aplikace není produktem Dopravního podniku města Brna ani společnosti KORDIS JMK. Používá jejich veřejně dostupná data.

## Funkce

- **Aktuální odjezdy** z oblíbených zastávek podle nástupišť, se zpožděním a nízkopodlažností z živých dat. Bez internetu se ukážou časy podle jízdního řádu.
- **Poloha vozidel** na mapě v reálném čase – plynulý pohyb, filtr podle druhu dopravy a linek, trasa vybraného spoje, jízdní řád spoje přepočtený podle zpoždění, zastávky a moje poloha.
- **Mimořádné události** z webu DPMB.
- **Šalinkarta – QR kód**: přihlášení přes Brno iD, QR kód se uloží šifrovaně v aplikaci a zobrazí se i bez internetu.
- **Typy mapy**: Světlá, Stříbrná, Noční, Tmavá a Automatická (podle tmavého režimu telefonu).
- **Jazyky**: čeština, slovenština, angličtina, ukrajinština; automaticky podle telefonu, jinak angličtina.

## Instalace

1. Stáhni [Odjezdy.apk](https://github.com/256-514/Apk_OdjezdyDPMB/releases/latest/download/Odjezdy.apk) v telefonu.
2. Otevři stažený soubor a povol instalaci z tohoto zdroje.
3. Při prvním spuštění se stáhne jízdní řád (asi 3 MB).

Aktualizace se instaluje stejně – přes stávající aplikaci, data zůstanou.

**Požadavky:** Android 8.0 nebo novější, 64bitový procesor ARM (prakticky všechny telefony od roku 2017).

**Velikost v telefonu:** aplikace asi 23 MB, data asi 9 MB, mezipaměť mapy nejvýš asi 10 MB.

## Jak to funguje

| Část | Odkud | Jak často |
| --- | --- | --- |
| Jízdní řád | malá databáze (~3 MB), kterou z GTFS IDS JMK vyrábí [DPMB-Routes](https://github.com/256-514/DPMB-Routes) přes GitHub Actions | aplikace se ptá nejvýš 1× za 3 hodiny, stahuje jen novou verzi |
| Trasy linek | předpočítané úseky mezi zastávkami z [DPMB-Routes](https://github.com/256-514/DPMB-Routes) | kontrola 1× za hodinu |
| Polohy a zpoždění vozidel | živá data KORDIS JMK (WebSocket) | jen když je aplikace otevřená |
| Mimořádné události | web dpmb.cz | při otevření obrazovky |
| Mapa | [OpenFreeMap](https://openfreemap.org) (MapLibre) | dlaždice se ukládají do mezipaměti |

Když server nový jízdní řád nevydá, aplikace dál používá poslední stažený (platí zhruba měsíc dopředu). Po 3 dnech bez aktualizace na to upozorní v Nastavení.

## Soukromí

- Heslo k Brno iD se zadává jen na oficiální stránce Brno iD v aplikaci a aplikace ho neukládá.
- QR kód šalinkarty je uložený šifrovaně (Android Keystore) a vyřazený ze záloh telefonu.
- Poloha se zjišťuje jen po klepnutí na tlačítko polohy na mapě a nikam se neodesílá.
- Aplikace neobsahuje reklamy ani analytiku.

## Sestavení ze zdrojového kódu

Kotlin + Jetpack Compose, Android Studio, minSdk 26.

1. Naklonuj repozitář a otevři ho v Android Studiu.
2. Pro release verzi vytvoř v kořenové složce soubor `keystore.properties` (je v `.gitignore`, na GitHub nepatří):

   ```
   storeFile=D:/cesta/ke/klici.jks
   storePassword=…
   keyAlias=…
   keyPassword=…
   ```

3. **Build → Generate App Bundles or APKs → Generate APKs** (varianta *release*). Výsledek: `app/build/outputs/apk/release/app-release.apk`.

Před vydáním zvyš v `app/build.gradle.kts` hodnoty `versionCode` a `versionName`. APK nahraj do vydání (Release) pod názvem **`Odjezdy.apk`** – na ten vede odkaz ke stažení.

> **Změna formátu databáze jízdního řádu:** nejdřív vydat novou verzi aplikace, až potom změnit server (`jizdni_rad.py` v DPMB-Routes). Jinak aplikace nový jízdní řád odmítne.

## Použité knihovny

[MapLibre Android](https://github.com/maplibre/maplibre-native) · [OkHttp](https://square.github.io/okhttp/) · [Jsoup](https://jsoup.org) · [ZXing](https://github.com/zxing/zxing) · Jetpack Compose

## Data a licence dat

- Jízdní řády a polohy vozidel: © KORDIS JMK, a.s., [data.brno.cz](https://data.brno.cz/datasets/379d2e9a7907460c8ca7fda1f3e84328/about) (CC BY 4.0)
- Mimořádné události: © Dopravní podnik města Brna, a.s., [dpmb.cz](https://www.dpmb.cz)
- Mapa: © [OpenFreeMap](https://openfreemap.org), © [OpenMapTiles](https://openmaptiles.org), data © [přispěvatelé OpenStreetMap](https://www.openstreetmap.org/copyright)
