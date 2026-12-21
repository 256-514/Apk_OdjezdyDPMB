package cz.odjezdy.app

import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

// Detail zastávky: odjezdy podle sloupků, obnovení stažením dolů,
// přesouvání oddílů podržením (0,75 s) a tažením
//
// Šetření výkonu:
//  - když appka není na obrazovce, nic se nepočítá ani nebliká
//  - jízdní řád se z databáze čte jen jednou za minutu, každých 5 s se jen dopočítají živá data
//  - během přesouvání oddílů se odjezdy neobnovují
//  - blikání "**" a animace sbalení mění jen vykreslení / rozměry, nic se znovu nesestavuje
//  - oddíl je samostatná komponenta – překreslí se jen ten, který se opravdu změnil

private const val DRZENI_MS = 750L   // jak dlouho podržet, než jde oddíl přesouvat
private const val SBALENI_MS = 250   // délka animace sbalení / rozbalení
private const val JR_PLATNOST_MS = 60_000L // jak dlouho platí odjezdy načtené z databáze

// ---------- Detail zastávky s odjezdy ----------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailZastavky(zastavka: String, onOtevritVuz: (Int) -> Unit = {}) {
    val ctx = LocalContext.current
    val zivotniCyklus = LocalLifecycleOwner.current.lifecycle
    var sloupky by remember(zastavka) { mutableStateOf<List<Sloupek>?>(null) }
    var popisy by remember(zastavka) { mutableStateOf<Map<String, String>?>(null) }
    var zive by remember { mutableStateOf(true) }
    var pripojujeSe by remember { mutableStateOf(false) }

    // stažení prstem dolů = obnovení
    var obnovuji by remember { mutableStateOf(false) }
    var pozadavekObnovy by remember(zastavka) { mutableStateOf(0) }
    val stavTazeni = rememberPullToRefreshState()

    // ---------- přesouvání oddílů ----------
    val stavSeznamu = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var poradi by remember(zastavka) { mutableStateOf(Uloziste.poradiSloupku(ctx, zastavka)) }
    var tazeny by remember { mutableStateOf<String?>(null) }    // oddíl pod prstem
    var pusteny by remember { mutableStateOf<String?>(null) }   // oddíl, který se po puštění vrací na místo
    var muzeProhazovat by remember { mutableStateOf(false) }    // až po dokončení sbalení
    var vrchTazeneho by remember { mutableFloatStateOf(0f) }    // kde má být horní okraj taženého oddílu
    val navrat = remember { Animatable(0f) }
    // jedna společná animace pro všechny oddíly: 0 = rozbaleno, 1 = sbaleno
    val sbaleni = remember { Animatable(0f) }
    val sbaleniHodnota = remember { { sbaleni.value } }
    val obsahSkryty by remember { derivedStateOf { sbaleni.value >= 1f } }

    fun info(id: String?) = stavSeznamu.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }

    fun zacniTazeni(id: String) {
        val ja = info(id) ?: return
        poradi = seraditSloupky(sloupky.orEmpty(), poradi).map { it.id }
        vrchTazeneho = ja.offset.toFloat()
        tazeny = id
        muzeProhazovat = false
        scope.launch {
            sbaleni.animateTo(1f, tween(SBALENI_MS))
            // když prst pustíš dřív, rozbalení tuto animaci zruší a sem se nedojde
            if (tazeny == id) muzeProhazovat = true
        }
    }

    fun tahni(dy: Float) {
        val id = tazeny ?: return
        vrchTazeneho += dy
        if (!muzeProhazovat) return
        val ja = info(id) ?: return
        val pos = poradi.indexOf(id)
        if (pos < 0) return
        val stred = vrchTazeneho + ja.size / 2f
        val dalsi = poradi.getOrNull(pos + 1)?.let { info(it) }
        val predchozi = poradi.getOrNull(pos - 1)?.let { info(it) }
        // kontrola indexu = rozložení už odpovídá poslednímu prohození (jinak počkáme na další snímek)
        if (dalsi != null && dalsi.index == ja.index + 1 && stred > dalsi.offset + dalsi.size / 2f) {
            poradi = poradi.toMutableList().apply { add(pos + 1, removeAt(pos)) }
        } else if (predchozi != null && predchozi.index == ja.index - 1 &&
            stred < predchozi.offset + predchozi.size / 2f
        ) {
            poradi = poradi.toMutableList().apply { add(pos - 1, removeAt(pos)) }
        }
    }

    fun pust() {
        val id = tazeny ?: return
        val zbytek = info(id)?.let { vrchTazeneho - it.offset } ?: 0f
        tazeny = null
        pusteny = id
        muzeProhazovat = false
        Uloziste.ulozPoradiSloupku(ctx, zastavka, sloucitPoradi(poradi, Uloziste.poradiSloupku(ctx, zastavka)))
        scope.launch { sbaleni.animateTo(0f, tween(SBALENI_MS)) }
        scope.launch {
            navrat.snapTo(zbytek)
            navrat.animateTo(0f, tween(200))
            if (pusteny == id) pusteny = null
        }
    }

    // blikání "**" – všechny řádky blikají společně, přepnutí každých 0,5 s.
    // Čte se až při vykreslení, takže se kvůli němu nic znovu nesestavuje.
    val blik = remember { mutableStateOf(true) }
    val cteniBliku = remember { { blik.value } }
    LaunchedEffect(Unit) {
        zivotniCyklus.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(500)
                blik.value = !blik.value
            }
        }
    }

    // Načtení odjezdů: hned po otevření, pak každých 5 s a po stažení dolů.
    // Změna pozadavekObnovy smyčku zruší a spustí znovu => okamžité načtení.
    // Běží jen když je appka vidět (po návratu do appky se hned obnoví).
    LaunchedEffect(zastavka, pozadavekObnovy) {
        val db = Databaze.get(ctx)
        val nazvySloupku = popisy ?: withContext(Dispatchers.IO) { db.popisySloupku(ctx, zastavka) }
            .also { popisy = it }
        val zona = ZoneId.of("Europe/Prague")
        var jr: List<OdjezdJR> = emptyList()
        var jrNacteno = 0L
        var jrDen: LocalDate? = null

        zivotniCyklus.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                // během přesouvání oddílů nic nepřepočítáváme – po puštění se hned obnoví
                snapshotFlow { tazeny }.first { it == null }

                val zacatek = System.currentTimeMillis()
                val ted = LocalDateTime.now(zona)
                val tedSec = ted.toLocalTime().toSecondOfDay()
                val odjezdy = withContext(Dispatchers.IO) {
                    // jízdní řád z databáze jen jednou za minutu (a hned po půlnoci)
                    if (zacatek - jrNacteno > JR_PLATNOST_MS || jrDen != ted.toLocalDate()) {
                        jr = db.odjezdy(zastavka, ted)
                        jrNacteno = zacatek
                        jrDen = ted.toLocalDate()
                    }
                    spojSZivymiDaty(db, jr, tedSec, sLadenim = Uloziste.ladeni(ctx))
                }
                val nove = odjezdy
                    .groupBy { it.jr.sloupek }
                    .toSortedMap(compareBy<String> { cisloSloupku(it) }.thenBy { it })
                    .map { (id, seznam) ->
                        Sloupek(
                            id = id,
                            nazev = nazvySloupku[id] ?: id,
                            odjezdy = seznam.take(5).map {
                                Odjezd(
                                    linka = it.jr.linka,
                                    cil = it.jr.cil,
                                    nizkopodlazni = it.nizkopodlazni,
                                    // celé zbývající minuty (zaokrouhleno dolů) – se zpožděním na sekundy sedí na DPMB
                                    minuty = maxOf(0, Math.floorDiv(it.odjezdSec - tedSec, 60)),
                                    barva = Color(it.jr.barva),
                                    barvaTextu = Color(it.jr.barvaTextu),
                                    naZastavce = it.naZastavce,
                                    jenJR = !it.zivy,
                                    ladeni = it.ladeni,
                                    vuzId = it.vuzId
                                )
                            }
                        )
                    }
                if (obnovuji) {
                    // načtení z telefonu je bleskové – kolečko necháme chvíli točit, ať je obnovení vidět
                    val zbyva = 700 - (System.currentTimeMillis() - zacatek)
                    if (zbyva > 0) delay(zbyva)
                }
                // stejná data = žádné překreslení (stav porovnává obsah)
                sloupky = nove
                zive = ZivaData.maCerstvaData()
                pripojujeSe = ZivaData.pripojujeSe()
                obnovuji = false
                delay(5_000) // obnovení každých 5 s (živá data chodí průběžně)
            }
        }
    }

    PullToRefreshBox(
        isRefreshing = obnovuji,
        onRefresh = {
            obnovuji = true
            ZivaData.obnovit()
            pozadavekObnovy++
        },
        state = stavTazeni,
        modifier = Modifier.fillMaxSize(),
        indicator = {
            // bílé kolečko s černou šipkou / točícím se kroužkem jako v původní appce
            PullToRefreshDefaults.Indicator(
                state = stavTazeni,
                isRefreshing = obnovuji,
                containerColor = Bila,
                color = Color.Black,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    ) {
        val data = sloupky
        if (data == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Bila)
            }
        } else {
            val serazene = remember(data, poradi) { seraditSloupky(data, poradi) }
            // i prázdný seznam je LazyColumn, aby šel stáhnout dolů
            LazyColumn(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                state = stavSeznamu,
                userScrollEnabled = tazeny == null,
                contentPadding = PaddingValues(vertical = 16.dp)
            ) {
                if (!zive) {
                    item(key = "_stav") {
                        Text(
                            if (pripojujeSe) stringResource(R.string.live_connecting)
                            else stringResource(R.string.live_unavailable),
                            color = TextSedy,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(start = 4.dp, bottom = 12.dp)
                        )
                    }
                }
                if (data.isEmpty()) {
                    item(key = "_prazdne") {
                        Text(
                            stringResource(R.string.no_departures),
                            color = TextSedy,
                            fontSize = 18.sp,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }
                items(serazene, key = { it.id }) { s ->
                    val jeTazeny = s.id == tazeny
                    // obal: poloha, tažení a animace odsouvání; obsah oddílu se kvůli nim nepřekresluje
                    Box(
                        Modifier
                            .zIndex(if (jeTazeny || s.id == pusteny) 1f else 0f)
                            .graphicsLayer {
                                translationY = when (s.id) {
                                    tazeny -> vrchTazeneho - (info(s.id)?.offset ?: 0)
                                    pusteny -> navrat.value
                                    else -> 0f
                                }
                            }
                            .animateItem(
                                fadeInSpec = null,
                                fadeOutSpec = null,
                                // ostatní oddíly se při tažení plynule odsouvají
                                placementSpec = if (muzeProhazovat && !jeTazeny) spring(
                                    stiffness = Spring.StiffnessMediumLow,
                                    visibilityThreshold = IntOffset.VisibilityThreshold
                                ) else null
                            )
                            .fillMaxWidth()
                            .padding(bottom = 16.dp) // mezera mezi oddíly – stejná sbalené i rozbalené
                            .podrzetATahnout(
                                klic = s.id,
                                naZacatek = { zacniTazeni(s.id) },
                                priTahu = { tahni(it) },
                                naKonci = { pust() }
                            )
                    ) {
                        OddilZastavky(s, obsahSkryty, sbaleniHodnota, cteniBliku, onOtevritVuz)
                    }
                }
            }
        }
    }
}

// Jeden oddíl (nástupiště): modrá lišta + odjezdy.
// Překreslí se jen když se změní jeho data – ne při tažení jiných oddílů ani při bliknutí.
@Composable
private fun OddilZastavky(
    s: Sloupek,
    obsahSkryty: Boolean,       // úplně sbaleno => odjezdy se vůbec nesestavují
    sbaleni: () -> Float,       // průběh sbalení 0..1 (čte se až v layoutu)
    blik: () -> Boolean,
    onVuz: (Int) -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Karta)
    ) {
        Text(
            stringResource(R.string.direction, s.nazev),
            color = Bila,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .background(Modra)
                .padding(horizontal = 14.dp, vertical = 7.dp)
        )
        if (!obsahSkryty) {
            // obsah se při sbalení zasouvá nahoru pod lištu (posun + ořez), jen změnou rozměrů
            Column(
                Modifier
                    .clipToBounds()
                    .layout { measurable, constraints ->
                        val p = measurable.measure(constraints)
                        val vyska = (p.height * (1f - sbaleni())).roundToInt().coerceAtLeast(0)
                        layout(p.width, vyska) { p.placeRelative(0, vyska - p.height) }
                    }
            ) {
                s.odjezdy.forEach { o -> RadekOdjezdu(o, blik, onVuz) }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

// Podržení (DRZENI_MS) bez pohybu => tažení. Pohne-li se prst dřív, je to obyčejné posouvání seznamu.
private fun Modifier.podrzetATahnout(
    klic: Any,
    naZacatek: () -> Unit,
    priTahu: (Float) -> Unit,
    naKonci: () -> Unit
): Modifier = pointerInput(klic) {
    awaitEachGesture {
        val dotek = awaitFirstDown(requireUnconsumed = false)
        val skoncilDriv = withTimeoutOrNull(DRZENI_MS) {
            var konec = false
            while (!konec) {
                val zmena = awaitPointerEvent().changes.firstOrNull { it.id == dotek.id }
                konec = zmena == null || !zmena.pressed || zmena.isConsumed ||
                        (zmena.position - dotek.position).getDistance() > viewConfiguration.touchSlop
            }
            true
        }
        if (skoncilDriv != null) return@awaitEachGesture
        naZacatek()
        try {
            drag(dotek.id) { zmena ->
                priTahu(zmena.positionChange().y)
                zmena.consume()
            }
        } finally {
            naKonci()
        }
    }
}

// Seřadí oddíly podle uloženého pořadí; nové (neuložené) jdou na konec ve výchozím pořadí.
fun seraditSloupky(data: List<Sloupek>, poradi: List<String>): List<Sloupek> {
    val pozice = poradi.withIndex().associate { it.value to it.index }
    return data.sortedBy { pozice[it.id] ?: Int.MAX_VALUE }
}

// Nové pořadí viditelných oddílů + dříve uložené, které teď nejsou vidět (např. noční linky),
// zůstanou za oddílem, za kterým byly.
fun sloucitPoradi(viditelne: List<String>, ulozene: List<String>): List<String> {
    val vysledek = viditelne.toMutableList()
    ulozene.forEachIndexed { i, id ->
        if (id !in vysledek) {
            val pred = ulozene.subList(0, i).lastOrNull { it in vysledek }
            vysledek.add(if (pred == null) 0 else vysledek.indexOf(pred) + 1, id)
        }
    }
    return vysledek
}

// "U1217Z3" -> 3 (pořadí sloupků)
fun cisloSloupku(stopId: String): Int =
    stopId.substringAfterLast('Z', "").toIntOrNull() ?: 999

@Composable
fun RadekOdjezdu(o: Odjezd, blik: () -> Boolean = { true }, onVuz: (Int) -> Unit = {}) {
    // spoj s živými daty jde klepnutím otevřít na mapě
    val klik = o.vuzId?.let { id -> Modifier.clickable { onVuz(id) } } ?: Modifier
    Column(klik) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ZnackaLinky(o.linka, o.barva, o.barvaTextu, Modifier.width(50.dp).height(26.dp))
            Text(
                o.cil,
                color = Bila,
                fontSize = 17.sp,
                lineHeight = 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp, end = 8.dp)
            )
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                if (o.nizkopodlazni) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color(0xFF3D7DD8)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Ikony.Vozicek, contentDescription = stringResource(R.string.cd_low_floor), tint = Bila, modifier = Modifier.size(18.dp))
                    }
                }
            }
            Text(
                when {
                    o.naZastavce -> "**"
                    o.jenJR -> stringResource(R.string.minutes_approx, o.minuty) // čas jen podle jízdního řádu
                    else -> stringResource(R.string.minutes, o.minuty)
                },
                color = Bila,
                fontSize = 17.sp,
                lineHeight = 20.sp,
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier
                    .width(84.dp)
                    // blikání jen průhledností při vykreslení – bez přepočítávání řádku
                    .then(
                        if (o.naZastavce) Modifier.graphicsLayer { alpha = if (blik()) 1f else 0f }
                        else Modifier
                    )
            )
        }
        // ladicí režim: jak byl čas spočítán
        o.ladeni?.let {
            Text(
                it,
                color = TextSedy,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                modifier = Modifier.padding(start = 12.dp, end = 10.dp, bottom = 4.dp)
            )
        }
    }
}
