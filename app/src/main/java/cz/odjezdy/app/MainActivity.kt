package cz.odjezdy.app

import android.content.Context
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

// Vstup do aplikace: aktivita a přepínání obrazovek

// ---------- Aktivita ----------
class MainActivity : ComponentActivity() {
    // Android 8–12: zvolený jazyk appky (na 13+ to dělá systém)
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Jazyk.obal(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) uklidWebView(this) // jen při studeném startu, ne při otočení
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Modra,
                    background = Pozadi,
                    surface = Pozadi
                )
            ) {
                Aplikace()
            }
        }
    }

    // živá data jen když je appka na obrazovce (šetří baterii a data)
    override fun onStart() {
        super.onStart()
        ZivaData.spustit()
        AktualizaceJR.zkontrolovat(this) // jednou denně nový jízdní řád na pozadí
        TrasyUseku.zkontrolovat(this)    // jednou denně trasy linek (pro mapu)
        AktualizaceJR.zkontrolovatParovani(this) // starý jízdní řád? => stáhnout hned
    }

    override fun onStop() {
        super.onStop()
        ZivaData.zastavit()
        AktualizaceJR.zrusitKontrolu()
    }
}

// ---------- Hlavní kostra s menu ----------
@Composable
fun Aplikace() {
    val ctx = LocalContext.current
    var jrPripraven by remember { mutableStateOf(Uloziste.jrImportovan(ctx) > 0L) }

    if (!jrPripraven) {
        ImportObrazovka(onHotovo = { jrPripraven = true })
    } else {
        HlavniObsah()
    }
}

@Composable
fun HlavniObsah() {
    val ctx = LocalContext.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    // rememberSaveable: po změně jazyka (znovuotevření aktivity) zůstane otevřená stejná obrazovka
    var obrazovka by rememberSaveable { mutableStateOf(Uloziste.obrazovkaPoSpusteni(ctx)) }
    var otevrenaZastavka by remember { mutableStateOf<String?>(null) }
    var filtrMapyOtevren by remember { mutableStateOf(false) }
    var pridatSalinkartu by remember { mutableStateOf(0) } // klepnutí na „přidat účet“ u šalinkarty
    var prihlasovaniBrnoId by remember { mutableStateOf(false) } // otevřený web Brno iD
    var vuzZOdjezdu by remember { mutableStateOf<Int?>(null) } // mapa otevřená klepnutím na odjezd
    var jizdniRadVozu by remember { mutableStateOf<Int?>(null) } // jízdní řád spoje (nad mapou)
    val oblibene = remember { mutableStateListOf(*Uloziste.oblibene(ctx).toTypedArray()) }

    fun prepniOblibenou(z: String) {
        if (z in oblibene) oblibene.remove(z) else oblibene.add(z)
        Uloziste.ulozOblibene(ctx, oblibene.toList())
    }

    // Tlačítko Zpět: nejdřív zavře menu, pak detail zastávky
    BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }
    BackHandler(enabled = drawerState.isClosed && otevrenaZastavka != null) { otevrenaZastavka = null }
    BackHandler(enabled = drawerState.isClosed && vuzZOdjezdu != null) { vuzZOdjezdu = null }
    BackHandler(enabled = drawerState.isClosed && jizdniRadVozu != null) { jizdniRadVozu = null }

    ModalNavigationDrawer(
        drawerState = drawerState,
        scrimColor = ZatemneniMenu,
        // na mapě by tažení prstem otevíralo menu místo posunu mapy
        // otevřené menu jde vždy zavřít tažením i klepnutím vedle
        gesturesEnabled = drawerState.isOpen ||
            (otevrenaZastavka == null && obrazovka != Obrazovka.Mapa && jizdniRadVozu == null && !prihlasovaniBrnoId),
        drawerContent = {
            Menu(aktivni = obrazovka) { nova ->
                obrazovka = nova
                otevrenaZastavka = null
                vuzZOdjezdu = null
                jizdniRadVozu = null
                scope.launch { drawerState.close() }
            }
        }
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Pozadi)
                .navigationBarsPadding()
        ) {
            val zastavka = otevrenaZastavka
            val vuzNaMape = vuzZOdjezdu
            val jizdniRad = jizdniRadVozu

            // horní lišta
            when {
                jizdniRad != null ->
                    HorniLista(nazev = stringResource(R.string.trip_timetable), ikona = Ikony.Zpet, onIkona = { jizdniRadVozu = null })
                vuzNaMape != null ->
                    // mapa z odjezdu: šipka zpět vede do detailu zastávky
                    HorniLista(nazev = stringResource(R.string.screen_map), ikona = Ikony.Zpet, onIkona = { vuzZOdjezdu = null }) {
                        TlacitkoFiltru { filtrMapyOtevren = true }
                    }
                zastavka != null ->
                    HorniLista(nazev = zastavka, ikona = Ikony.Zpet, onIkona = { otevrenaZastavka = null }) {
                        Box(
                            Modifier
                                .size(56.dp)
                                .clickable { prepniOblibenou(zastavka) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (zastavka in oblibene) Ikony.Hvezda else Ikony.HvezdaPrazdna,
                                contentDescription = stringResource(R.string.cd_favorite),
                                tint = Bila,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                else ->
                    HorniLista(
                        nazev = stringResource(obrazovka.titulek),
                        ikona = Ikony.Menu,
                        onIkona = { scope.launch { drawerState.open() } }
                    ) {
                        if (obrazovka == Obrazovka.Mapa) TlacitkoFiltru { filtrMapyOtevren = true }
                        if (obrazovka == Obrazovka.Salinkarta) {
                            Box(
                                Modifier
                                    .size(56.dp)
                                    .clickable { pridatSalinkartu++ },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(IKONA_PRIDAT_UCET, contentDescription = stringResource(R.string.cd_add_account), tint = Bila, modifier = Modifier.size(30.dp))
                            }
                        }
                    }
            }

            // obsah; jízdní řád spoje leží nad mapou, takže mapa po návratu zůstane, jak byla
            Box(Modifier.weight(1f)) {
                when {
                    vuzNaMape != null -> key(vuzNaMape) {
                        MapaVozidel(
                            filtrOtevren = filtrMapyOtevren,
                            onZavritFiltr = { filtrMapyOtevren = false },
                            pocatecniVuz = vuzNaMape,
                            onJizdniRad = { jizdniRadVozu = it },
                            prekryto = jizdniRad != null
                        )
                    }
                    zastavka != null -> DetailZastavky(zastavka, onOtevritVuz = { vuzZOdjezdu = it })
                    else -> when (obrazovka) {
                        Obrazovka.Odjezdy -> SeznamZastavek(
                            oblibene = oblibene,
                            onOtevrit = { otevrenaZastavka = it },
                            onHvezda = { prepniOblibenou(it) }
                        )
                        Obrazovka.Mapa -> MapaVozidel(
                            filtrOtevren = filtrMapyOtevren,
                            onZavritFiltr = { filtrMapyOtevren = false },
                            onJizdniRad = { jizdniRadVozu = it },
                            prekryto = jizdniRad != null
                        )
                        Obrazovka.Mimoradnosti -> SeznamMimoradnosti()
                        Obrazovka.Salinkarta -> ObrazovkaSalinkarty(
                            pridatSalinkartu,
                            onPrihlasovani = { prihlasovaniBrnoId = it },
                            menuOtevrene = drawerState.isOpen
                        )
                        Obrazovka.Nastaveni -> Nastaveni()
                    }
                }
                if (jizdniRad != null) {
                    key(jizdniRad) { JizdniRadSpoje(jizdniRad, Modifier.fillMaxSize()) }
                }
            }
        }
    }
}

// trychtýř v horní liště mapy
@Composable
fun TlacitkoFiltru(onKlik: () -> Unit) {
    Box(
        Modifier
            .size(56.dp)
            .clickable { onKlik() },
        contentAlignment = Alignment.Center
    ) {
        Icon(Ikony.Filtr, contentDescription = stringResource(R.string.cd_filter), tint = Bila, modifier = Modifier.size(28.dp))
    }
}
