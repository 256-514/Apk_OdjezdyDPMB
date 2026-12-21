package cz.odjezdy.app

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

// Obrazovka Mimořádné události (data z webu DPMB)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeznamMimoradnosti() {
    val ctx = LocalContext.current
    val odkazy = LocalUriHandler.current
    var seznam by remember { mutableStateOf(ZdrojMimoradnosti.posledni) }
    var chyba by remember { mutableStateOf<String?>(null) }
    var obnovuji by remember { mutableStateOf(false) }
    var pozadavek by remember { mutableStateOf(0) }
    val stavTazeni = rememberPullToRefreshState()

    // načtení po otevření, po stažení dolů a pak každou minutu – jen když je appka vidět
    val zivotniCyklus = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(pozadavek) {
        zivotniCyklus.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                try {
                    seznam = ZdrojMimoradnosti.nacti(ctx)
                    chyba = null
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    chyba = ctx.getString(R.string.incidents_error, popisChyby(ctx, e))
                }
                obnovuji = false
                delay(60_000)
            }
        }
    }

    PullToRefreshBox(
        isRefreshing = obnovuji,
        onRefresh = {
            obnovuji = true
            pozadavek++
        },
        state = stavTazeni,
        modifier = Modifier.fillMaxSize(),
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = stavTazeni,
                isRefreshing = obnovuji,
                containerColor = Bila,
                color = Color.Black,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    ) {
        val data = seznam
        if (data == null && chyba == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Bila)
            }
            return@PullToRefreshBox
        }

        val probihajici = data.orEmpty().filter { it.probiha }
        val ukoncene = data.orEmpty().filter { !it.probiha }

        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(vertical = 16.dp)
        ) {
            chyba?.let {
                item { Text(it, color = Hvezda, fontSize = 15.sp, modifier = Modifier.padding(bottom = 12.dp)) }
            }
            if (data != null && probihajici.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.incidents_none),
                        color = TextSedy,
                        fontSize = 17.sp,
                        modifier = Modifier.padding(4.dp, bottom = 16.dp)
                    )
                }
            }
            items(probihajici) { m -> KartaMimoradnosti(m) { m.odkaz?.let { odkazy.openUri(it) } } }
            if (ukoncene.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.incidents_ended_today),
                        color = TextSedy,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 10.dp)
                    )
                }
                items(ukoncene) { m -> KartaMimoradnosti(m) { m.odkaz?.let { odkazy.openUri(it) } } }
            }
            item {
                Text(
                    stringResource(R.string.incidents_source),
                    color = TextSedy,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KartaMimoradnosti(m: Mimoradnost, onKlik: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Karta)
            .clickable(enabled = m.odkaz != null) { onKlik() }
    ) {
        Text(
            m.nazev,
            color = Bila,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .fillMaxWidth()
                .background(if (m.probiha) Modra else Color(0xFF555555))
                .padding(horizontal = 14.dp, vertical = 7.dp)
        )
        Column(Modifier.padding(16.dp)) {
            Text(m.obdobi, color = Bila, fontSize = 16.sp, fontStyle = FontStyle.Italic)
            if (m.linky.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                // linek může být hodně => zalamují se do dalších řádků
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    m.linky.forEach { l ->
                        ZnackaLinky(
                            linka = l.cislo,
                            barva = l.barva,
                            barvaTextu = l.barvaTextu,
                            modifier = Modifier
                                .width(48.dp)
                                .height(28.dp)
                        )
                    }
                }
            }
            m.zpozdeni?.let {
                Spacer(Modifier.height(12.dp))
                RadekSIkonou(Ikony.Hodiny, it)
            }
            m.misto?.let {
                Spacer(Modifier.height(8.dp))
                RadekSIkonou(Ikony.Misto, it)
            }
        }
    }
}

@Composable
fun RadekSIkonou(ikona: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(ikona, contentDescription = null, tint = Bila, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(14.dp))
        Text(text, color = Bila, fontSize = 17.sp)
    }
}
