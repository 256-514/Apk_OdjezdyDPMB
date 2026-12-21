package cz.odjezdy.app

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.vector.ImageVector

// Barvy, datové třídy a seznam obrazovek

// ---------- Barvy ----------
/**
 * Barva zadaná v prostoru Display P3 (širší gamut displeje).
 * Appka se kreslí s přesnou správou barev, takže obyčejné sRGB barvy na displeji
 * telefonu vypadají vybledle proti původní appce, která barvy nepřevádí. Stejná
 * čísla v P3 dají stejně syté barvy jako v originále.
 */
fun barvaP3(argb: Long): Color = Color(
    red = ((argb shr 16) and 0xFF) / 255f,
    green = ((argb shr 8) and 0xFF) / 255f,
    blue = (argb and 0xFF) / 255f,
    alpha = ((argb shr 24) and 0xFF) / 255f,
    colorSpace = ColorSpaces.DisplayP3
)

val Modra = barvaP3(0xFF235697)          // modrá DPMB (lišta, hlavička menu)
val Pozadi = Color(0xFF2F2F2F)
val Karta = Color(0xFF212121)
val Oddelovac = Color(0xFF444444)
val Hvezda = Color(0xFFF0A830)
val TextSedy = Color(0xFFBBBBBB)
val Bila = Color.White

// ---------- Datové třídy ----------
// @Immutable: data se po vytvoření nemění => Compose může přeskočit překreslení
@Immutable
data class Odjezd(
    val linka: String,
    val cil: String,
    val nizkopodlazni: Boolean,
    val minuty: Int,
    val barva: Color,
    val barvaTextu: Color,
    val naZastavce: Boolean = false, // vůz je právě na zastávce => blikající "**"
    val jenJR: Boolean = false,      // bez živých dat (spoj ještě nevyjel) => "± 23 min"
    val ladeni: String? = null,      // podrobnosti výpočtu (ladicí režim)
    val vuzId: Int? = null           // vůz s živými daty => klepnutím se otevře na mapě
)
// id = stop_id nástupiště ("U1217Z3") – podle něj se pamatuje pořadí oddílů
@Immutable
data class Sloupek(val id: String, val nazev: String, val odjezdy: List<Odjezd>)
// linka u mimořádné události (barvy z jízdního řádu)
data class LinkaMU(val cislo: String, val barva: Color, val barvaTextu: Color)

data class Mimoradnost(
    val nazev: String,
    val obdobi: String,          // "12.12.2026 22:41 - ?"
    val linky: List<LinkaMU>,
    val zpozdeni: String?,       // "5–10 min"
    val misto: String?,          // místo / směr
    val odkaz: String?,          // stránka události na webu DPMB
    val probiha: Boolean         // false = dnes už ukončená
)

// titulek = nápis v horní liště, vMenu = nápis v bočním menu (texty v res/values/strings.xml)
enum class Obrazovka(@StringRes val titulek: Int, @StringRes val vMenu: Int, val ikona: ImageVector) {
    Odjezdy(R.string.screen_departures, R.string.menu_departures, Ikony.Autobus),
    Mapa(R.string.screen_map, R.string.menu_map, Ikony.Mapa),
    Mimoradnosti(R.string.screen_incidents, R.string.menu_incidents, Ikony.Blesk),
    Salinkarta(R.string.screen_ticket, R.string.menu_ticket, IKONA_QR),
    Nastaveni(R.string.screen_settings, R.string.menu_settings, Ikony.Nastaveni)
}
