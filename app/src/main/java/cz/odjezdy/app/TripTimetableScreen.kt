package cz.odjezdy.app

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

// Jízdní řád vybraného spoje (z bubliny na mapě): zastávky, kterými ještě projede,
// s časy přepočtenými podle aktuálního zpoždění.

private val Oranzova = Color(0xFFFF8A3D)
private val SedaProjeta = Color(0xFF9A9A9A)
private val BarvaOsy = Color(0xFFDDDDDD)

private fun cas(sec: Int): String {
    val s = ((sec % 86400) + 86400) % 86400
    return "%d:%02d".format(s / 3600, (s / 60) % 60)
}

@Composable
fun JizdniRadSpoje(vuzId: Int, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val zivotniCyklus = LocalLifecycleOwner.current.lifecycle
    var vuz by remember { mutableStateOf(ZivaData.podleId[vuzId]) }
    var zastavky by remember { mutableStateOf<List<ZastavkaSpoje>?>(null) }
    var cil by remember { mutableStateOf("") }
    var barvy by remember { mutableStateOf<Pair<Color, Color>?>(null) }

    // živá data vozu (zpoždění, poslední zastávka) – každých 5 s, jen když je appka vidět
    LaunchedEffect(vuzId) {
        zivotniCyklus.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                ZivaData.podleId[vuzId]?.let { if (it != vuz) vuz = it }
                delay(5_000)
            }
        }
    }

    // zastávky spoje z jízdního řádu
    val v = vuz
    LaunchedEffect(v?.linkaId, v?.spoj, v?.konecna) {
        val x = vuz ?: run { zastavky = emptyList(); return@LaunchedEffect }
        withContext(Dispatchers.IO) {
            val db = runCatching { Databaze.get(ctx) }.getOrNull() ?: return@withContext
            val trip = db.tripProSpoj(x.linkaId, x.spoj, LocalDate.now(ZoneId.of("Europe/Prague")))
            zastavky = trip?.let { db.zastavkySpoje(it) } ?: emptyList()
            cil = trip?.let { db.cilSpoje(it) } ?: db.nazevUzlu(x.konecna) ?: zastavky?.lastOrNull()?.nazev ?: ""
            barvy = db.linkyProMapu()[x.linkaId]?.let { Color(it.second) to Color(it.third) }
        }
    }

    // pointerInput: klepnutí neprojdou na mapu pod jízdním řádem
    Column(modifier.background(Pozadi).pointerInput(Unit) { detectTapGestures { } }) {
        val seznam = zastavky
        if (v == null || seznam == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (v == null) Text(stringResource(R.string.vehicle_gone), color = TextSedy, fontSize = 17.sp)
                else CircularProgressIndicator(color = Bila)
            }
            return@Column
        }

        val zpozdeniSec = maxOf(0, v.zpozdeniMin.toInt()) * 60
        // poslední projetá zastávka: shoda uzlu; u okružních linek ta, jejíž čas nejlíp sedí na „teď“
        val tedSec = LocalTime.now(ZoneId.of("Europe/Prague")).toSecondOfDay()
        val shoda = seznam.indices
            .filter { seznam[it].uzel == v.posledniZastavka }
            .minByOrNull { i ->
                val d = seznam[i].dep + zpozdeniSec - tedSec
                minOf(Math.floorMod(d, 86400), Math.floorMod(-d, 86400))
            }
        // zobrazujeme od poslední projeté zastávky dál (vůz ještě není na trase => celý spoj)
        val zbyva = if (shoda != null) seznam.drop(shoda) else seznam

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 16.dp)) {
            item {
                Row(
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val (b, t) = barvy ?: (barvaLinky(v.linka) to Bila)
                    Box(
                        Modifier
                            .height(28.dp)
                            .widthIn(min = 32.dp)
                            .background(b)
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(v.linka, color = t, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(cil, color = Bila, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (zbyva.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.trip_not_available),
                        color = TextSedy,
                        fontSize = 17.sp,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
            itemsIndexed(zbyva) { i, z ->
                RadekZastavkySpoje(
                    z = z,
                    cas = cas(z.dep + zpozdeniSec),
                    zpozdeny = zpozdeniSec > 0,
                    projeta = shoda != null && i == 0 && zbyva.size > 1,
                    dalsi = if (shoda != null) i == 1 else i == 0,
                    prvni = i == 0,
                    posledni = i == zbyva.lastIndex
                )
            }
            if (zbyva.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.trip_delay_note),
                        color = Bila,
                        fontSize = 13.sp,
                        fontStyle = FontStyle.Italic,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RadekZastavkySpoje(
    z: ZastavkaSpoje,
    cas: String,
    zpozdeny: Boolean,  // se zpožděním oranžové časy, jinak bílé (jako v původní appce)
    projeta: Boolean,   // poslední projetá zastávka (šedě, prázdné kolečko)
    dalsi: Boolean,     // zastávka, ke které vůz právě jede (tučně)
    prvni: Boolean,
    posledni: Boolean
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(30.dp)
            .padding(start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // časová osa: čára + kolečko; mezi projetou a další zastávkou čárkovaně (vůz je mezi nimi)
        Canvas(Modifier.width(20.dp).fillMaxHeight()) {
            val x = size.width / 2f
            val y = size.height / 2f
            val tloustka = 3.dp.toPx()
            val carkovane = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
            if (!prvni) {
                drawLine(BarvaOsy, Offset(x, 0f), Offset(x, y), tloustka,
                    pathEffect = if (dalsi) carkovane else null)
            }
            if (!posledni) {
                drawLine(BarvaOsy, Offset(x, y), Offset(x, size.height), tloustka,
                    pathEffect = if (projeta) carkovane else null)
            }
            val r = 5.5.dp.toPx()
            if (projeta) {
                drawCircle(Pozadi, r, Offset(x, y))
                drawCircle(BarvaOsy, r, Offset(x, y), style = Stroke(2.dp.toPx()))
            } else {
                drawCircle(BarvaOsy, r, Offset(x, y))
            }
        }
        Spacer(Modifier.width(12.dp))
        // název + zóna zabírají zbytek řádku, čas má pevný sloupec vpravo => časy jsou pod sebou
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                z.nazev,
                color = if (projeta) SedaProjeta else Bila,
                fontSize = 15.sp,
                fontWeight = if (dalsi || projeta) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (z.zona.isNotEmpty()) {
                Spacer(Modifier.width(4.dp))
                Text("(${z.zona})", color = if (projeta) SedaProjeta else Bila, fontSize = 13.sp)
            }
        }
        Text(
            cas,
            color = when {
                projeta -> SedaProjeta
                zpozdeny -> Oranzova
                else -> Bila
            },
            fontSize = 15.sp,
            fontWeight = if (dalsi || projeta) FontWeight.Bold else FontWeight.Normal,
            textAlign = TextAlign.End,
            modifier = Modifier.width(56.dp)
        )
    }
}
