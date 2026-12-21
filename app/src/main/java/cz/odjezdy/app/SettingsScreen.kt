package cz.odjezdy.app

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Obrazovka Nastavení – vzhled podle původní appky: oddíly s nadpisem, řádky s ikonou vlevo,
// názvem a malým popiskem pod ním, oddíly oddělené čarou.

private val SedaPopisek = Color(0xFFB0B0B0)
private val CaraOddilu = Color(0xFF4A4A4A)

// ---------- Nastavení ----------
@Composable
fun Nastaveni() {
    val ctx = LocalContext.current
    val format = DateTimeFormatter.ofPattern("d. M. yyyy H:mm")
    val bezi by AktualizaceJR.bezi
    val stav by AktualizaceJR.stav

    // po dokončení aktualizace se údaje načtou znovu
    val cas = remember(bezi) { Uloziste.jrImportovan(ctx) }
    var platiDo by remember { mutableStateOf<String?>(null) }
    var zastaraly by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(bezi) {
        withContext(Dispatchers.IO) {
            try {
                val db = Databaze.get(ctx)
                platiDo = db.platiDo()?.format(DateTimeFormatter.ofPattern("d. M. yyyy"))
                // pojistka: server víc než 3 dny nevydal nový jízdní řád => appka jede z posledního
                val vydano = db.vydano()
                zastaraly = if (vydano != null && vydano.isBefore(LocalDate.now(ZoneId.of("Europe/Prague")).minusDays(3))) {
                    ctx.getString(R.string.settings_outdated, vydano.format(DateTimeFormatter.ofPattern("d. M.")))
                } else null
            } catch (_: Exception) {
                platiDo = null
                zastaraly = null
            }
        }
    }

    val aktivita = ctx as? android.app.Activity
    var jazyk by remember { mutableStateOf(Jazyk.aktualni(ctx)) }
    var vyberJazyka by remember { mutableStateOf(false) }
    var poSpusteni by remember { mutableStateOf(Uloziste.obrazovkaPoSpusteni(ctx)) }
    var vyberPoSpusteni by remember { mutableStateOf(false) }
    var typMapy by remember { mutableStateOf(Uloziste.typMapy(ctx)) }
    var vyberMapy by remember { mutableStateOf(false) }
    var jenWifi by remember { mutableStateOf(Uloziste.jenWifi(ctx)) }
    var ladeni by remember { mutableStateOf(Uloziste.ladeni(ctx)) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())   // víc položek se nemusí vejít na displej
            .padding(bottom = 16.dp)
    ) {
        // ----- Všeobecné -----
        NadpisOddilu(stringResource(R.string.settings_general))
        RadekNastaveni(IKONA_JAZYK, stringResource(R.string.settings_language), nazevJazyka(jazyk)) { vyberJazyka = true }
        RadekNastaveni(IKONA_START, stringResource(R.string.settings_start_screen), stringResource(poSpusteni.vMenu)) { vyberPoSpusteni = true }

        CaraMeziOddily()

        // ----- Mapa -----
        NadpisOddilu(stringResource(R.string.settings_map))
        RadekNastaveni(IKONA_PALETA, stringResource(R.string.settings_map_type), stringResource(typMapy.nazev)) { vyberMapy = true }

        CaraMeziOddily()

        // ----- Jízdní řád -----
        NadpisOddilu(stringResource(R.string.settings_timetable))
        RadekNastaveni(
            IKONA_KALENDAR,
            stringResource(R.string.settings_valid_until, platiDo ?: "…"),
            stringResource(R.string.settings_downloaded, format.format(Instant.ofEpochMilli(cas).atZone(ZoneId.of("Europe/Prague")))),
            upozorneni = zastaraly
        )
        RadekNastaveni(
            IKONA_OBNOVIT,
            stringResource(if (bezi) R.string.settings_updating else R.string.settings_update_now),
            stav ?: stringResource(R.string.settings_update_auto),
            povoleno = !bezi
        ) { AktualizaceJR.spustit(ctx) }
        RadekNastaveni(
            IKONA_WIFI,
            stringResource(R.string.settings_wifi_only),
            stringResource(R.string.settings_wifi_only_desc),
            prepinac = jenWifi
        ) {
            jenWifi = !jenWifi
            Uloziste.nastavJenWifi(ctx, jenWifi)
        }

        CaraMeziOddily()

        // ----- Ladění (úplně dole) -----
        RadekNastaveni(IKONA_LADENI, stringResource(R.string.settings_debug), null, prepinac = ladeni) {
            ladeni = !ladeni
            Uloziste.nastavLadeni(ctx, ladeni)
        }

        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.settings_credits),
            color = SedaPopisek,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
    }

    if (vyberJazyka) {
        VyberMoznosti(
            nadpis = stringResource(R.string.settings_language),
            moznosti = Jazyk.JAZYKY.map { it.first },
            aktualni = jazyk,
            text = { nazevJazyka(it) },
            onVyber = {
                vyberJazyka = false
                jazyk = it
                if (aktivita != null) Jazyk.nastav(aktivita, it)   // texty se přepnou na místě, bez probliknutí
            },
            onZrusit = { vyberJazyka = false }
        )
    }
    if (vyberPoSpusteni) {
        VyberMoznosti(
            nadpis = stringResource(R.string.settings_start_screen),
            moznosti = listOf(Obrazovka.Odjezdy, Obrazovka.Mapa),   // Aktuální odjezdy vždy první
            aktualni = poSpusteni,
            text = { stringResource(it.vMenu) },
            onVyber = {
                poSpusteni = it
                Uloziste.nastavObrazovkuPoSpusteni(ctx, it)
                vyberPoSpusteni = false
            },
            onZrusit = { vyberPoSpusteni = false }
        )
    }
    if (vyberMapy) {
        VyberMoznosti(
            nadpis = stringResource(R.string.settings_map_type),
            moznosti = TypMapy.entries,
            aktualni = typMapy,
            text = { stringResource(it.nazev) },
            onVyber = {
                typMapy = it
                Uloziste.nastavTypMapy(ctx, it)
                vyberMapy = false
            },
            onZrusit = { vyberMapy = false }
        )
    }
}

// název jazyka: každý ve svém jazyce (ať ho cizinec najde), „Automaticky“ v jazyce appky
@Composable
private fun nazevJazyka(kod: String): String =
    Jazyk.JAZYKY.firstOrNull { it.first == kod }?.second ?: stringResource(R.string.language_auto)

// nadpis oddílu: malý tučný text jako v původní appce
@Composable
private fun NadpisOddilu(text: String) {
    Text(
        text,
        color = Bila,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun CaraMeziOddily() {
    HorizontalDivider(color = CaraOddilu, modifier = Modifier.padding(top = 8.dp))
}

/**
 * Řádek nastavení: ikona vlevo, název, pod ním malý popisek (aktuální volba / vysvětlení),
 * vpravo případně přepínač. Klepnutí kamkoli na řádek = akce.
 */
@Composable
private fun RadekNastaveni(
    ikona: ImageVector,
    nazev: String,
    popisek: String?,
    prepinac: Boolean? = null,
    upozorneni: String? = null,
    povoleno: Boolean = true,
    onKlik: (() -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onKlik != null && povoleno) Modifier.clickable { onKlik() } else Modifier)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(ikona, contentDescription = null, tint = Bila, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(32.dp))
        Column(Modifier.weight(1f)) {
            Text(nazev, color = if (povoleno) Bila else SedaPopisek, fontSize = 16.sp)
            popisek?.let { Text(it, color = SedaPopisek, fontSize = 14.sp, lineHeight = 18.sp) }
            upozorneni?.let { Text(it, color = Hvezda, fontSize = 14.sp, lineHeight = 18.sp) }
        }
        if (prepinac != null) {
            Spacer(Modifier.width(12.dp))
            Switch(checked = prepinac, onCheckedChange = { onKlik?.invoke() })
        }
    }
}

// dialog s výběrem jako v původní appce: seznam s přepínači a tlačítko ZRUŠIT
@Composable
private fun <T> VyberMoznosti(
    nadpis: String,
    moznosti: List<T>,
    aktualni: T,
    text: @Composable (T) -> String,
    onVyber: (T) -> Unit,
    onZrusit: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onZrusit,
        containerColor = Color(0xFF424242),
        title = { Text(nadpis, color = Bila) },
        text = {
            Column {
                moznosti.forEach { t ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onVyber(t) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = t == aktualni,
                            onClick = { onVyber(t) },
                            colors = RadioButtonDefaults.colors(selectedColor = Bila, unselectedColor = TextSedy)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(text(t), color = Bila, fontSize = 17.sp)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onZrusit) { Text(stringResource(R.string.cancel), color = Bila, fontWeight = FontWeight.Bold) }
        }
    )
}

// ---------- ikony nastavení (Material) ----------
private fun ikonaNastaveni(nazev: String, cesta: String): ImageVector = ImageVector.Builder(
    name = nazev, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f
).addPath(addPathNodes(cesta), fill = SolidColor(Color.White)).build()

private val IKONA_JAZYK = ikonaNastaveni(
    "jazyk",
    "M12.87,15.07l-2.54,-2.51 0.03,-0.03c1.74,-1.94 2.98,-4.17 3.71,-6.53L17,6L17,4h-7L10,2L8,2v2L1,4v1.99h11.17" +
        "C11.5,7.92 10.44,9.75 9,11.35 8.07,10.32 7.3,9.19 6.69,8h-2c0.73,1.63 1.73,3.17 2.98,4.56l-5.09,5.02L4,19l5,-5 3.11,3.11 0.76,-2.04z" +
        "M18.5,10h-2L12,22h2l1.12,-3h4.75L21,22h2l-4.5,-12zM15.88,17l1.62,-4.33L19.12,17h-3.24z"
)
private val IKONA_START = ikonaNastaveni(
    "start",
    "M20.5,11H19V7c0,-1.1 -0.9,-2 -2,-2h-4V3.5C13,2.12 11.88,1 10.5,1S8,2.12 8,3.5V5H4c-1.1,0 -1.99,0.9 -1.99,2v3.8H3.5" +
        "c1.49,0 2.7,1.21 2.7,2.7s-1.21,2.7 -2.7,2.7H2V20c0,1.1 0.9,2 2,2h3.8v-1.5c0,-1.49 1.21,-2.7 2.7,-2.7 1.49,0 2.7,1.21 2.7,2.7" +
        "V22H17c1.1,0 2,-0.9 2,-2v-4h1.5c1.38,0 2.5,-1.12 2.5,-2.5S21.88,11 20.5,11z"
)
private val IKONA_PALETA = ikonaNastaveni(
    "paleta",
    "M12,3c-4.97,0 -9,4.03 -9,9s4.03,9 9,9c0.83,0 1.5,-0.67 1.5,-1.5 0,-0.39 -0.15,-0.74 -0.39,-1.01 -0.23,-0.26 -0.38,-0.61 -0.38,-0.99" +
        " 0,-0.83 0.67,-1.5 1.5,-1.5L16,16c2.76,0 5,-2.24 5,-5 0,-4.42 -4.03,-8 -9,-8z" +
        "M6.5,12c-0.83,0 -1.5,-0.67 -1.5,-1.5S5.67,9 6.5,9 8,9.67 8,10.5 7.33,12 6.5,12z" +
        "M9.5,8C8.67,8 8,7.33 8,6.5S8.67,5 9.5,5s1.5,0.67 1.5,1.5S10.33,8 9.5,8z" +
        "M14.5,8c-0.83,0 -1.5,-0.67 -1.5,-1.5S13.67,5 14.5,5s1.5,0.67 1.5,1.5S15.33,8 14.5,8z" +
        "M17.5,12c-0.83,0 -1.5,-0.67 -1.5,-1.5S16.67,9 17.5,9s1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5z"
)
private val IKONA_KALENDAR = ikonaNastaveni(
    "kalendar",
    "M17,12h-5v5h5v-5zM16,1v2L8,3L8,1L6,1v2L5,3c-1.11,0 -1.99,0.9 -1.99,2L3,19c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2" +
        "L21,5c0,-1.1 -0.9,-2 -2,-2h-1L18,1h-2zM19,19L5,19L5,8h14v11z"
)
private val IKONA_OBNOVIT = ikonaNastaveni(
    "obnovit",
    "M17.65,6.35C16.2,4.9 14.21,4 12,4c-4.42,0 -7.99,3.58 -7.99,8s3.57,8 7.99,8c3.73,0 6.84,-2.55 7.73,-6h-2.08" +
        "c-0.82,2.33 -3.04,4 -5.65,4 -3.31,0 -6,-2.69 -6,-6s2.69,-6 6,-6c1.66,0 3.14,0.69 4.22,1.78L13,11h7V4l-2.35,2.35z"
)
private val IKONA_WIFI = ikonaNastaveni(
    "wifi",
    "M1,9l2,2c4.97,-4.97 13.03,-4.97 18,0l2,-2C16.93,2.93 7.08,2.93 1,9zM9,17l3,3 3,-3c-1.65,-1.66 -4.34,-1.66 -6,0z" +
        "M5,13l2,2c2.76,-2.76 7.24,-2.76 10,0l2,-2C15.14,9.14 8.87,9.14 5,13z"
)
private val IKONA_LADENI = ikonaNastaveni(
    "ladeni",
    "M20,8h-2.81c-0.45,-0.78 -1.07,-1.45 -1.82,-1.96L17,4.41 15.59,3l-2.17,2.17C12.96,5.06 12.49,5 12,5c-0.49,0 -0.96,0.06 -1.41,0.17" +
        "L8.41,3 7,4.41l1.62,1.63C7.88,6.55 7.26,7.22 6.81,8L4,8v2h2.09c-0.05,0.33 -0.09,0.66 -0.09,1v1L4,12v2h2v1c0,0.34 0.04,0.67 0.09,1" +
        "L4,16v2h2.81c1.04,1.79 2.97,3 5.19,3s4.15,-1.21 5.19,-3L20,18v-2h-2.09c0.05,-0.33 0.09,-0.66 0.09,-1v-1h2v-2h-2v-1" +
        "c0,-0.34 -0.04,-0.67 -0.09,-1L20,10L20,8zM14,16h-4v-2h4v2zM14,12h-4v-2h4v2z"
)
