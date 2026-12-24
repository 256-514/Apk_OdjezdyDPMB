Už jsi o tom slyšel??!!🗣️📣 😳👂🖐 Teta Marta má novou ... 
# **APLIKACI DPMB!!** 🎉🥳👯‍♀️🚌🚊
 
Neoficiální **Android** aplikace s aktuálními odjezdy, polohou vozidel a QR kódem šalinkarty pro MHD Brno a celý Integrovaný dopravní systém Jihomoravského kraje. Vznikla jako náhrada za aplikaci DPMBinfo – je malá, rychlá, šetrná k baterii a jízdní řád funguje i bez internetu.
 
**[⬇ Stáhnout nejnovější verzi (APK)](https://github.com/256-514/Apk_OdjezdyDPMB/releases/latest)** · [všechny verze](https://github.com/256-514/Apk_OdjezdyDPMB/releases)
 
> [!IMPORTANT]
> Aplikace není produktem Dopravního podniku města Brna ani společnosti KORDIS JMK. Používá jejich veřejně dostupná data.
 
> [!NOTE]
> Aplikace je zatím jen pro Android. Verze pro iPhone není k dispozici.

## Srovnání s původní aplikaci DPMBinfo

| | DPMBinfo | **Odjezdy** |
| --- | --- | --- |
| Celková velikost | 53,47 MB (2027 verze: **80+ MB!**) | **26,68 MB** |
| Aplikace | 44,79 MB | **18,09 MB** |
| Data | 9,14 MB | 11,96 MB (vč. mezipaměti 3,36 MB) |
| Snadno dostupné aktuální odjezdy | ❌ | ✅ |
| Oblíbené zastávky | ❌ | ✅ |
| Refresh odjezdů | ❌ | ✅ |
| Offline jízdní řád | ❌ | ✅ |
| Šalinkarta offline | ❌ | ✅ šifrovaně uložená |
| Polohy vozidel | ✅ živě | ✅ živě, plynulý pohyb |
| Jízdní řád spoje | ✅ dle aktuálního zpoždění | ✅ dle aktuálního zpoždění |
| Sledování Googlem | ✅ | ❌ |
| Sběr dat – analytika | ✅ | ❌ |
| Jazyky | CZ, EN | CZ, SK, EN, UA |
| Podpora | ❌ končí v lednu 2027 | ✅ aktivní vývoj |

DPMBinfo navíc nabízí vyhledání spojení, seznam vozidel, změny v dopravě, novinky, informace o tarifu, jízdenky, schémata linek, parkoviště P+R a výluky a události na mapě. 
Aplikace Odjezdy se soustředí jen na to, co uživatel používá denně.

# Instalace

1. Stáhni [Odjezdy.apk](https://github.com/256-514/Apk_OdjezdyDPMB/releases/latest) v telefonu.
2. Otevři stažený soubor a povol instalaci z tohoto zdroje.
3. Při prvním spuštění se stáhne jízdní řád (asi 3 MB).

> [!NOTE]
> Aplikace není z Google Play, proto Android nebo Google Play Protect může při instalaci zobrazit upozornění na neznámou aplikaci. Instalaci potvrď (např. volbou **Přesto nainstalovat** nebo **Další podrobnosti → Nainstalovat**).
 
> [!TIP]
> Nové verze nabídne aplikace sama (kontrola jednou týdně při spuštění) a nainstaluje je přes stávající – nastavení, oblíbené zastávky i šalinkarta zůstanou. Upozornění lze vypnout v Nastavení, kde jde novou verzi zkontrolovat i ručně klepnutím na **Verze**.
 
**Požadavky:** Android 8.0 nebo novější, 64bitový procesor ARM (prakticky všechny telefony od roku 2017).
 
**Velikost v telefonu:** celkem asi 27 MB (aplikace 18 MB, data 12 MB včetně mezipaměti mapy).

# Funkce

- **Aktuální odjezdy** z oblíbených zastávek podle nástupišť, se zpožděním a nízkopodlažností z živých dat. Bez internetu se ukážou časy podle jízdního řádu.
- **Poloha vozidel** na mapě v reálném čase – plynulý pohyb, filtr podle druhu dopravy a linek, trasa vybraného spoje, jízdní řád spoje přepočtený podle zpoždění, zastávky a moje poloha.
- **Mimořádné události** z webu DPMB.
- **Šalinkarta – QR kód**: přihlášení přes Brno iD, QR kód se uloží šifrovaně v aplikaci a zobrazí se i bez internetu.
- **Typy mapy**: Světlá, Stříbrná, Noční, Tmavá a Automatická (podle tmavého režimu telefonu).
- **Jazyky**: čeština, slovenština, angličtina, ukrajinština; automaticky podle telefonu, jinak angličtina.

# Co aplikace ukládá
 
Vše zůstává jen v telefonu, v soukromém úložišti aplikace, ke kterému ostatní aplikace nemají přístup. Nic se neodesílá autorovi ani třetím stranám.
 
- **Nastavení a oblíbené zastávky** – jazyk, typ mapy, filtr vozidel, pořadí nástupišť.
- **Jízdní řád** – databáze odjezdů (asi 7 MB) a trasy linek pro mapu.
- **QR kód šalinkarty** – jen obsah kódu a popisek účtu, **zašifrované** klíčem v Android Keystore (AES-256-GCM). Klíč nejde z telefonu vyjmout a QR kód je vyřazený ze záloh do cloudu i z přenosu na nový telefon.
- **Přihlášení k Brno iD** – heslo se zadává jen na oficiální stránce Brno iD a aplikace ho **nikdy neuloží ani nevidí**. Prohlížeč v aplikaci si pamatuje jen přihlášení (cookies), aby šlo QR kód obnovit bez nového zadání hesla. Odhlášením se smaže.
- **Mezipaměť mapy** – naposledy zobrazené dlaždice mapy s omezenou velikostí; nejstarší se mažou samy.
- **Instalační soubor aktualizace** – jen do dokončení instalace, pak se sám smaže.
 
Aplikace nemá přístup ke kontaktům, fotkám, souborům ani jiným osobním údajům. Poloha se zjišťuje jen po klepnutí na tlačítko polohy na mapě a nikam se neodesílá. Aplikace neobsahuje reklamy ani analytiku.
 
# Co aplikace stahuje
 
- **Jízdní řád** (asi 3 MB) – z GitHubu, jakmile vyjde nový; ve výchozím nastavení jen přes Wi-Fi.
- **Trasy linek pro mapu** – z GitHubu, jen když se změní.
- **Polohy a zpoždění vozidel** – živě od KORDIS JMK, **jen když je aplikace otevřená**.
- **Mimořádné události** – z webu DPMB při otevření obrazovky Mimořádnosti.
- **Mapové podklady** – z OpenFreeMap při prohlížení mapy.
- **Šalinkarta** – stránka Brno iD, jen když QR kód přidáváš nebo obnovuješ.
- **Kontrola nové verze** – jednou týdně malý dotaz na GitHub (pár set bajtů); instalační soubor jen po stisku Stáhnout.

# Data a licence dat

- Jízdní řády a polohy vozidel: © KORDIS JMK, a.s., [data.brno.cz](https://data.brno.cz/datasets/379d2e9a7907460c8ca7fda1f3e84328/about) (CC BY 4.0)
- Mimořádné události: © Dopravní podnik města Brna, a.s., [dpmb.cz](https://www.dpmb.cz)
- Mapa: © [OpenFreeMap](https://openfreemap.org), © [OpenMapTiles](https://openmaptiles.org), data © [přispěvatelé OpenStreetMap](https://www.openstreetmap.org/copyright)
