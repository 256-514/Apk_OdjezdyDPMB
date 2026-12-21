# Odjezdy – MHD Brno a IDS JMK

Neoficiální Android aplikace s aktuálními odjezdy, polohou vozidel a QR kódem šalinkarty pro MHD Brno a celý Integrovaný dopravní systém Jihomoravského kraje. Vznikla jako náhrada za aplikaci DPMBinfo – je malá, rychlá, šetrná k baterii a jízdní řád funguje i bez internetu.

**[⬇ Stáhnout instalační soubor (APK)](https://github.com/256-514/Apk_OdjezdyDPMB/releases/latest/download/v1.0.0/Apk_Odjezdy-v1.0.0.apk)** · [všechny verze](https://github.com/256-514/Apk_OdjezdyDPMB/releases)

> Aplikace není produktem Dopravního podniku města Brna ani společnosti KORDIS JMK. Používá jejich veřejně dostupná data.

## Funkce

- **Aktuální odjezdy** z oblíbených zastávek podle nástupišť, se zpožděním a nízkopodlažností z živých dat. Bez internetu se ukážou časy podle jízdního řádu.
- **Poloha vozidel** na mapě v reálném čase – plynulý pohyb, filtr podle druhu dopravy a linek, trasa vybraného spoje, jízdní řád spoje přepočtený podle zpoždění, zastávky a moje poloha.
- **Mimořádné události** z webu DPMB.
- **Šalinkarta – QR kód**: přihlášení přes Brno iD, QR kód se uloží šifrovaně v aplikaci a zobrazí se i bez internetu.
- **Typy mapy**: Světlá, Stříbrná, Noční, Tmavá a Automatická (podle tmavého režimu telefonu).
- **Jazyky**: čeština, slovenština, angličtina, ukrajinština; automaticky podle telefonu, jinak angličtina.

## Instalace

1. Stáhni [Odjezdy.apk](https://github.com/256-514/Apk_OdjezdyDPMB/releases/latest/download/v1.0.0/Apk_Odjezdy-v1.0.0.apk) v telefonu.
2. Otevři stažený soubor a povol instalaci z tohoto zdroje.
3. Při prvním spuštění se stáhne jízdní řád (asi 3 MB).

Aktualizace se instaluje stejně – přes stávající aplikaci, data zůstanou.

**Požadavky:** Android 8.0 nebo novější, 64bitový procesor ARM (prakticky všechny telefony od roku 2017).

**Velikost v telefonu:** aplikace asi 23 MB, data asi 9 MB, mezipaměť mapy nejvýš asi 10 MB.

## Jízdní řád a data

Jízdní řád je uložený v telefonu, takže odjezdy fungují i bez internetu. Aplikace si sama stahuje jeho nové verze (asi 3 MB, ve výchozím nastavení jen přes Wi-Fi). Polohy a zpoždění vozidel se načítají jen tehdy, když je aplikace otevřená.

## Soukromí

- Heslo k Brno iD se zadává jen na oficiální stránce Brno iD v aplikaci a aplikace ho neukládá.
- QR kód šalinkarty je uložený šifrovaně (Android Keystore) a vyřazený ze záloh telefonu.
- „Moje poloha" se zjišťuje jen po klepnutí na tlačítko polohy na mapě a nikam se neodesílá.
- Aplikace neobsahuje reklamy ani analytiku.

## Data a licence dat

- Jízdní řády a polohy vozidel: © KORDIS JMK, a.s., [data.brno.cz](https://data.brno.cz/datasets/379d2e9a7907460c8ca7fda1f3e84328/about) (CC BY 4.0)
- Mimořádné události: © Dopravní podnik města Brna, a.s., [dpmb.cz](https://www.dpmb.cz)
- Mapa: © [OpenFreeMap](https://openfreemap.org), © [OpenMapTiles](https://openmaptiles.org), data © [přispěvatelé OpenStreetMap](https://www.openstreetmap.org/copyright)
