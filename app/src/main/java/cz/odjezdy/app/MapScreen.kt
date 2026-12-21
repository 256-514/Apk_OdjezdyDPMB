package cz.odjezdy.app

import androidx.compose.ui.res.stringResource
import androidx.annotation.StringRes
import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.core.app.ActivityCompat
import androidx.core.location.LocationManagerCompat
import org.maplibre.android.location.LocationComponent
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.engine.LocationEngineRequest
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import androidx.core.content.ContextCompat
import androidx.core.graphics.PathParser
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.storage.FileSource
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import java.util.concurrent.atomic.AtomicBoolean
import androidx.activity.compose.BackHandler
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.geojson.LineString
import java.time.LocalDate
import java.time.ZoneId

// Mapa s polohami všech vozidel IDS JMK (vozidla, filtr, výběr vozu s bublinou a trasou)
//
// Výkon: vozidla kreslí MapLibre přes grafický čip (jedna vrstva symbolů), ne Compose.
// Polohy se mezi zprávami z proudu plynule posouvají. Při přiblížení (zoom ≥ 12) se
// překresluje 20× za sekundu a jen vozidla ve výřezu, při oddálení stačí 1× za sekundu.

// ---------- vzhled mapy (styly OpenFreeMap, zdarma a bez klíče) ----------
// Všechny styly používají stejné dlaždice => mezipaměť je společná, přepnutí nic nestahuje znovu
// (jen malý soubor se stylem). podklad = barva plochy mapy, ukazuje se i během načítání.
private const val ADRESA_STYLU = "https://tiles.openfreemap.org/styles/"

enum class TypMapy(@StringRes val nazev: Int, val styl: String?, val podklad: Int, val svetla: Boolean) {
    AUTOMATICKA(R.string.map_type_auto, null, 0, true),   // podle tmavého režimu telefonu: Světlá / Noční
    SVETLA(R.string.map_type_light, "liberty", 0xFFF2EFE9.toInt(), true),
    STRIBRNA(R.string.map_type_silver, "positron", 0xFFF2F3F0.toInt(), true),
    NOCNI(R.string.map_type_night, "fiord", 0xFF45516E.toInt(), false),
    TMAVA(R.string.map_type_dark, "dark", 0xFF0C0C0C.toInt(), false);

    /** Skutečný styl: u Automatické podle toho, jestli má telefon zapnutý tmavý režim. */
    fun skutecny(tmavyRezim: Boolean): TypMapy = if (this == AUTOMATICKA) (if (tmavyRezim) NOCNI else SVETLA) else this
    val adresa: String get() = ADRESA_STYLU + (styl ?: "liberty")
}

/** Černé (noční) linky: na tmavé mapě by nebyly vidět => šedá výplň; na světlé zůstávají černé. */
private fun barvaNaMape(barva: Int, svetla: Boolean): Int {
    val nocni = android.graphics.Color.red(barva) < 0x30 &&
            android.graphics.Color.green(barva) < 0x30 && android.graphics.Color.blue(barva) < 0x30
    return if (nocni && !svetla) 0xFF4A4A4A.toInt() else barva
}
private val STRED_BRNA = LatLng(49.1951, 16.6080)
private const val ZOOM_BRNO = 12.5
private const val ZOOM_PLYNULE = 12.0           // od tohoto přiblížení plynulý pohyb
private const val ZOOM_VUZ = 15.0               // přiblížení při otevření z odjezdu
private const val ZDROJ_TRASY = "trasa"
private const val VRSTVA_TRASY = "trasa-vrstva"
private const val ZDROJ_ZASTAVEK = "zastavky-trasy"
private const val VRSTVA_ZASTAVEK = "zastavky-trasy-vrstva"
private const val ZDROJ_VSECH_ZASTAVEK = "zastavky-vse"
private const val VRSTVA_VSECH_ZASTAVEK = "zastavky-vse-vrstva"
private const val ZDROJ_BUBLINY_ZASTAVKY = "bublina-zastavky"
private const val VRSTVA_BUBLINY_ZASTAVKY = "bublina-zastavky-vrstva"
private const val IKONA_ZASTAVKY = "ikona-zastavky"
private const val OBRAZEK_BUBLINY_ZASTAVKY = "obrazek-bubliny-zastavky"
private const val ZDROJ_STANIC = "stanice"
private const val VRSTVA_STANIC = "stanice-vrstva"
private const val ZOOM_VSECH_ZASTAVEK = 13f   // od tohoto přiblížení se ukazují všechny zastávky (menší číslo = dřív)
private const val ZOOM_SLOUPKU = 16.5f        // od tohoto přiblížení se zastávka rozpadne na jednotlivé sloupky
private const val VRSTVA_BUBLINY = "bublina-vrstva"
private const val ZDROJ_VOZU = "vozy"
private const val VRSTVA_VOZU = "vozy-vrstva"
private const val MEZIPAMET_MAPY = 8L * 1024 * 1024 // max. 8 MB dlaždic (v mezipaměti appky – systém ji smí uvolnit)

// ---------- druhy vozidel a filtr ----------
enum class DruhVozu { TRAM, TROL, BUS_BRNO, BUS_REG, VLAK }

/** typ z jízdního řádu (GTFS route_type) + název linky => druh vozidla */
fun druhVozu(typ: Int?, linka: String): DruhVozu = when (typ) {
    0 -> DruhVozu.TRAM
    800, 11 -> DruhVozu.TROL
    2 -> DruhVozu.VLAK
    else -> {
        val cislo = linka.toIntOrNull()
        val prvni = linka.firstOrNull()?.uppercaseChar()
        when {
            typ == null && (prvni == 'S' || prvni == 'R') && linka.drop(1).toIntOrNull() != null -> DruhVozu.VLAK
            cislo != null -> if (cislo < 100) DruhVozu.BUS_BRNO else DruhVozu.BUS_REG
            prvni == 'N' || prvni == 'X' || prvni == 'E' -> DruhVozu.BUS_BRNO // noční, náhradní…
            else -> DruhVozu.BUS_REG
        }
    }
}

data class FiltrMapy(
    val tram: Boolean = true,
    val trol: Boolean = true,
    val busBrno: Boolean = true,
    val busReg: Boolean = true,
    val vlak: Boolean = true,
    val vybraneLinky: Boolean = false,
    val linky: String = "",              // "4, 52, N89"
    val jenNizkopodlazni: Boolean = false
) {
    private val seznamLinek: Set<String> =
        linky.split(',', ';', ' ').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

    fun zobrazit(druh: DruhVozu, v: Vuz): Boolean {
        val podleDruhu = when (druh) {
            DruhVozu.TRAM -> tram
            DruhVozu.TROL -> trol
            DruhVozu.BUS_BRNO -> busBrno
            DruhVozu.BUS_REG -> busReg
            DruhVozu.VLAK -> vlak
        }
        if (!podleDruhu) return false
        if (vybraneLinky && seznamLinek.isNotEmpty() && v.linka.lowercase() !in seznamLinek) return false
        if (jenNizkopodlazni && !v.nizkopodlazni) return false
        return true
    }
}

// ---------- plynulý pohyb ----------
/** Vůz se posouvá z poslední zobrazené polohy do nové po dobu mezi dvěma zprávami z GPS. */
private class PohybVozu(var vuz: Vuz, var odLat: Double, var odLon: Double, var start: Long, var trvani: Long) {
    private fun podil(ted: Long): Double =
        if (trvani <= 0) 1.0 else ((ted - start).toDouble() / trvani).coerceIn(0.0, 1.0)

    fun lat(ted: Long) = odLat + (vuz.lat - odLat) * podil(ted)
    fun lon(ted: Long) = odLon + (vuz.lon - odLon) * podil(ted)
    fun animuje(ted: Long) = trvani > 0 && ted < start + trvani
}

/** Převezme nová data z proudu. Vrací true, když se něco změnilo. */
private fun aktualizujVozy(pohyby: HashMap<Int, PohybVozu>, ted: Long): Boolean {
    val vozy = ZivaData.cerstveVozy()
    var zmena = false
    val idcka = HashSet<Int>(vozy.size * 2)
    for (v in vozy) {
        idcka += v.id
        val p = pohyby[v.id]
        if (p == null) {
            pohyby[v.id] = PohybVozu(v, v.lat, v.lon, ted, 0)
            zmena = true
        } else if (p.vuz.casDat != v.casDat || p.vuz.linka != v.linka) {
            val lat = p.lat(ted)
            val lon = p.lon(ted)
            val skok = vzdalenostM(lat, lon, v.lat, v.lon)
            p.odLat = lat
            p.odLon = lon
            p.start = ted
            // velký skok (např. přejezd do vozovny) = bez animace
            p.trvani = if (skok > 1500 || p.vuz.casDat == 0L) 0 else (v.casDat - p.vuz.casDat).coerceIn(1000L, 15000L)
            p.vuz = v
            zmena = true
        } else {
            p.vuz = v
        }
    }
    if (pohyby.keys.retainAll(idcka)) zmena = true
    return zmena
}

// ---------- ikony vozidel ----------

// ---------- STÍN ŠIPEK VOZIDEL – uprav podle sebe ----------
// Stín je samostatná vrstva pod šipkami: otáčí se se šipkou, ale vždy padá stejným směrem
// na obrazovce (doprava dolů), ať vůz jede kamkoli. Změna se projeví po novém otevření mapy.
private const val STIN_POSUN_X = 2.5f        // dp doprava (záporné = doleva)
private const val STIN_POSUN_Y = 2.5f          // dp dolů (záporné = nahoru)
private const val STIN_ROZMAZANI = 2.5f      // dp; větší = měkčí a širší stín, 0 = ostrý
private const val STIN_SYTOST = 0.55f        // 0 = žádný stín, 1 = úplně černý
private const val VRSTVA_STINU = "vozy-stin-vrstva"
private const val STIN_SIPKY = "stin-sipky"
private const val STIN_KRUHU = "stin-kruhu"

/** Tvar šipky (široký trojúhelník se zářezem vzadu) ve čtverci o straně s. */
private fun tvarSipky(s: Float, d: Float) = Path().apply {
    val stred = s / 2f
    moveTo(stred, 1.5f * d)
    lineTo(s - 1.5f * d, s - 3f * d)
    lineTo(stred, s - 7.5f * d)
    lineTo(1.5f * d, s - 3f * d)
    close()
}

/** Šipka ve směru jízdy (nebo kolečko, když směr neznáme) v barvě linky. */
private fun ikonaVozu(ctx: Context, kruh: Boolean, barva: Int, svetla: Boolean): Bitmap {
    val d = ctx.resources.displayMetrics.density
    val s = (26 * d).toInt()
    val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val vypln = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = barvaNaMape(barva, svetla)
        style = Paint.Style.FILL
    }
    if (kruh) c.drawCircle(s / 2f, s / 2f, 9.5f * d, vypln)
    else c.drawPath(tvarSipky(s.toFloat(), d), vypln)   // číslo linky se vejde doprostřed
    return bmp
}

/** Stín šipky / kolečka: rozmazaný černý tvar (sytost a posun nastavuje vrstva stínu). */
private fun ikonaStinu(ctx: Context, kruh: Boolean): Bitmap {
    val d = ctx.resources.displayMetrics.density
    val s = (26 * d).toInt()
    val okraj = kotlin.math.ceil(STIN_ROZMAZANI * 2 * d).toInt()   // místo pro rozmazání
    val bmp = Bitmap.createBitmap(s + 2 * okraj, s + 2 * okraj, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.translate(okraj.toFloat(), okraj.toFloat())   // střed zůstává stejný jako u šipky
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.BLACK
        if (STIN_ROZMAZANI > 0f) maskFilter = android.graphics.BlurMaskFilter(STIN_ROZMAZANI * d, android.graphics.BlurMaskFilter.Blur.NORMAL)
    }
    if (kruh) c.drawCircle(s / 2f, s / 2f, 9.5f * d, p)
    else c.drawPath(tvarSipky(s.toFloat(), d), p)
    return bmp
}

private fun vrstvaStinu() = SymbolLayer(VRSTVA_STINU, ZDROJ_VOZU)
    .withFilter(Expression.eq(Expression.get("typ"), Expression.literal("vuz")))
    .withProperties(
        PropertyFactory.iconImage(Expression.get("stin")),
        PropertyFactory.iconRotate(Expression.get("smer")),
        PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
        // posun podle obrazovky, ne podle mapy => stín padá vždy doprava dolů
        PropertyFactory.iconTranslate(arrayOf(STIN_POSUN_X, STIN_POSUN_Y)),
        PropertyFactory.iconTranslateAnchor(Property.ICON_TRANSLATE_ANCHOR_VIEWPORT),
        PropertyFactory.iconOpacity(STIN_SYTOST),
        PropertyFactory.iconAllowOverlap(true),
        PropertyFactory.iconIgnorePlacement(true)
    )

private fun vrstvaVozu() = SymbolLayer(VRSTVA_VOZU, ZDROJ_VOZU)
    .withFilter(Expression.eq(Expression.get("typ"), Expression.literal("vuz")))
    .withProperties(
        PropertyFactory.iconImage(Expression.get("ikona")),
        PropertyFactory.iconRotate(Expression.get("smer")),
        PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
        PropertyFactory.iconAllowOverlap(true),
        PropertyFactory.iconIgnorePlacement(true),
        // číslo linky zůstává vodorovně, i když se šipka točí
        PropertyFactory.textField(Expression.get("linka")),
        PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
        PropertyFactory.textSize(10f),
        PropertyFactory.textColor(Expression.toColor(Expression.get("barvaTextu"))),
        PropertyFactory.textRotationAlignment(Property.TEXT_ROTATION_ALIGNMENT_VIEWPORT),
        PropertyFactory.textAllowOverlap(true),
        PropertyFactory.textIgnorePlacement(true),
        // vybraný vůz se kreslí nad ostatními
        PropertyFactory.symbolSortKey(Expression.get("poradi"))
    )

// čára trasy vybraného spoje (barva se nastaví podle linky)
private fun vrstvaTrasy() = LineLayer(VRSTVA_TRASY, ZDROJ_TRASY).withProperties(
    PropertyFactory.lineWidth(4f),
    PropertyFactory.lineOpacity(0.9f),
    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    PropertyFactory.lineCap(Property.LINE_CAP_ROUND)
)

// Velikost ikony zastávky podle přiblížení (jako v původní appce): oddáleně malá,
// od zoomu 16 plná velikost (18 dp). Počítá grafický čip => nic nestojí.
private fun velikostZastavky(): Expression = Expression.interpolate(
    Expression.linear(), Expression.zoom(),
    Expression.stop(12, 0.45f),
    Expression.stop(13, 0.5f),
    Expression.stop(15, 0.85f),
    Expression.stop(16, 1f)
)

// zastávky na trase vybraného spoje (od přiblížení 12)
private fun vrstvaZastavek() = SymbolLayer(VRSTVA_ZASTAVEK, ZDROJ_ZASTAVEK).withProperties(
    PropertyFactory.iconImage(IKONA_ZASTAVKY),
    PropertyFactory.iconSize(velikostZastavky()),
    PropertyFactory.iconAllowOverlap(true),
    PropertyFactory.iconIgnorePlacement(true)
).apply { minZoom = 12f }

// oddálená mapa: jedna ikona za zastávku (sloupky stejného názvu sloučené)
private fun vrstvaStanic() = SymbolLayer(VRSTVA_STANIC, ZDROJ_STANIC).withProperties(
    PropertyFactory.iconImage(IKONA_ZASTAVKY),
    PropertyFactory.iconSize(velikostZastavky()),
    PropertyFactory.iconAllowOverlap(true),
    PropertyFactory.iconIgnorePlacement(true)
).apply {
    minZoom = ZOOM_VSECH_ZASTAVEK
    maxZoom = ZOOM_SLOUPKU
}

// přiblížená mapa: jednotlivé sloupky
private fun vrstvaVsechZastavek() = SymbolLayer(VRSTVA_VSECH_ZASTAVEK, ZDROJ_VSECH_ZASTAVEK).withProperties(
    PropertyFactory.iconImage(IKONA_ZASTAVKY),
    PropertyFactory.iconSize(velikostZastavky()),
    PropertyFactory.iconAllowOverlap(true),
    PropertyFactory.iconIgnorePlacement(true)
).apply { minZoom = ZOOM_SLOUPKU }

// bublina zastávky: šipka sedí na horním okraji ikony zastávky (posun roste s velikostí ikony)
private fun posunBublinyZastavky(velikost: Float) = Expression.literal(arrayOf(0f, -(9f * velikost + 2f)))

private fun vrstvaBublinyZastavky() = SymbolLayer(VRSTVA_BUBLINY_ZASTAVKY, ZDROJ_BUBLINY_ZASTAVKY).withProperties(
    PropertyFactory.iconImage(OBRAZEK_BUBLINY_ZASTAVKY),
    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
    PropertyFactory.iconOffset(
        Expression.interpolate(
            Expression.linear(), Expression.zoom(),
            Expression.stop(12, posunBublinyZastavky(0.45f)),
            Expression.stop(13, posunBublinyZastavky(0.5f)),
            Expression.stop(15, posunBublinyZastavky(0.85f)),
            Expression.stop(16, posunBublinyZastavky(1f))
        )
    ),
    PropertyFactory.iconAllowOverlap(true),
    PropertyFactory.iconIgnorePlacement(true)
)

/**
 * Ikona zastávky = ikona appky (modrý čtverec se značkou zastávky).
 * Kreslí se z vektoru res/drawable/ic_launcher_foreground, takže je vždy ostrá.
 */
private fun ikonaZastavky(ctx: Context): Bitmap {
    val d = ctx.resources.displayMetrics.density
    val s = (18 * d).toInt() // velikost ikonky zastávky
    val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    // modré pozadí se zaoblenými rohy a tenkým světlým okrajem (aby bylo vidět i na tmavé mapě)
    val okraj = RectF(0f, 0f, s.toFloat(), s.toFloat())
    c.drawRoundRect(okraj, 5 * d, 5 * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2B458C.toInt() })
    // popředí ikony appky: značka zastávky leží ve vektoru 108×108 v oblasti 29..79
    // => roztáhneme ho tak, aby značka zabrala 70 % ikony a byla uprostřed
    val popredi = ContextCompat.getDrawable(ctx, R.drawable.ic_launcher_foreground)
    if (popredi != null) {
        val jednotka = 0.70f * s / 50f
        val posun = 0.15f * s - 29f * jednotka
        val velikost = 108f * jednotka
        popredi.setBounds(posun.toInt(), posun.toInt(), (posun + velikost).toInt(), (posun + velikost).toInt())
        popredi.draw(c)
    }
    return bmp
}

private object NastaveniMapy {
    @Volatile
    var mezipametNastavena = false
}

// ---------- bublina vybraného vozu ----------
// Bublina je obrázek přímo v mapě (ne Compose nad mapou), takže se při posouvání mapy
// pohybuje přesně s vozem bez zpoždění.

data class ObsahBubliny(
    val vuzId: Int,
    val linka: String,
    val barva: Int,
    val barvaTextu: Int,
    val cil: String,
    val posledni: String,
    val zpozdeniMin: Int
)

// Material ikony (stejné jako v Icons.kt) pro kreslení do bitmapy
private const val CESTA_MISTO =
    "M12,2C8.13,2 5,5.13 5,9c0,5.25 7,13 7,13s7,-7.75 7,-13c0,-3.87 -3.13,-7 -7,-7z" +
            "M12,11.5c-1.38,0 -2.5,-1.12 -2.5,-2.5s1.12,-2.5 2.5,-2.5 2.5,1.12 2.5,2.5 -1.12,2.5 -2.5,2.5z"
private const val CESTA_HODINY =
    "M11.99,2C6.47,2 2,6.48 2,12s4.47,10 9.99,10C17.52,22 22,17.52 22,12S17.52,2 11.99,2z" +
            "M12,20c-4.42,0 -8,-3.58 -8,-8s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8z" +
            "M12.5,7H11v6l5.25,3.15 0.75,-1.23 -4.5,-2.67z"

private fun kresliIkonu(c: Canvas, data: String, x: Float, y: Float, velikost: Float, paint: Paint) {
    val cesta = PathParser.createPathFromPathData(data)
    val m = Matrix()
    m.setScale(velikost / 24f, velikost / 24f)
    m.postTranslate(x, y)
    cesta.transform(m)
    c.drawPath(cesta, paint)
}

/** Tmavý podklad bubliny s šedým rámečkem, který obtáhne i šipku dolů. */
private fun ramecekBubliny(c: Canvas, w: Int, telo: Float, sipka: Float, d: Float) {
    val pozadi = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF2202020.toInt() }
    val ramecek = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF555555.toInt(); style = Paint.Style.STROKE; strokeWidth = d; strokeJoin = Paint.Join.ROUND
    }
    // obdélník a šipka jako jeden tvar => rámeček obtáhne i šipku
    val obdelnik = RectF(d / 2, d / 2, w - d / 2, telo - d / 2)
    val tvar = Path().apply { addRoundRect(obdelnik, 4 * d, 4 * d, Path.Direction.CW) }
    val sipkaCesta = Path().apply {
        moveTo(w / 2f - 7 * d, telo - 3 * d)   // začíná kousek uvnitř obdélníku, aby se tvary spojily
        lineTo(w / 2f + 7 * d, telo - 3 * d)
        lineTo(w / 2f, telo + sipka - d)
        close()
    }
    tvar.op(sipkaCesta, Path.Op.UNION)
    c.drawPath(tvar, pozadi)
    c.drawPath(tvar, ramecek)
}

private fun stredRadku(p: Paint, y: Float, vyska: Float): Float {
    val fm = p.fontMetrics
    return y + vyska / 2f - (fm.ascent + fm.descent) / 2f
}

/** Bublina zastávky: název, popis sloupku (směr), zóna a linky, které tu staví. */
private fun obrazekBublinyZastavky(ctx: Context, info: InfoZastavky): Bitmap {
    val dm = ctx.resources.displayMetrics
    val d = dm.density
    fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, dm)

    val tucny = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE; textSize = sp(19f); typeface = Typeface.DEFAULT_BOLD
    }
    val popisPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE; textSize = sp(16f); typeface = Typeface.DEFAULT_BOLD
    }
    val zonaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFAAAAAA.toInt(); textSize = sp(16f) }
    val znackaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(15f); typeface = Typeface.DEFAULT_BOLD }
    val ikonaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }

    val padH = 10 * d
    val padV = 8 * d
    val maxObsah = 260 * d
    val ikona = 20 * d
    val radek1 = 26 * d
    val radek = 22 * d
    val znackaH = 24 * d
    val mezera = 6 * d

    val nazev = TextUtils.ellipsize(info.nazev, tucny, maxObsah - ikona - 6 * d, TextUtils.TruncateAt.END).toString()
    val popis = info.popis?.let { TextUtils.ellipsize(ctx.getString(R.string.direction, it), popisPaint, maxObsah, TextUtils.TruncateAt.END).toString() }
    val zona = info.zona.takeIf { it.isNotEmpty() }?.let { ctx.getString(R.string.zone, it) }

    // rozložení značek linek do řádků
    data class Znacka(val text: String, val barva: Int, val barvaTextu: Int, val x: Float, val radek: Int, val w: Float)
    val znacky = ArrayList<Znacka>()
    var x = 0f
    var r = 0
    var nejsirsi = 0f
    for ((text, barva, barvaTextu) in info.linky) {
        val w = maxOf(30 * d, znackaPaint.measureText(text) + 10 * d)
        if (x > 0 && x + w > maxObsah) { x = 0f; r++ }
        znacky += Znacka(text, barva.toInt(), barvaTextu.toInt(), x, r, w)
        x += w + mezera
        nejsirsi = maxOf(nejsirsi, x - mezera)
    }
    val radkuZnacek = if (znacky.isEmpty()) 0 else r + 1

    val sirkaObsahu = maxOf(
        ikona + 6 * d + tucny.measureText(nazev),
        popis?.let { popisPaint.measureText(it) } ?: 0f,
        zona?.let { zonaPaint.measureText(it) } ?: 0f,
        nejsirsi
    )
    val w = kotlin.math.ceil(sirkaObsahu + 2 * padH).toInt()
    var telo = padV + radek1
    if (popis != null) telo += radek
    if (zona != null) telo += radek
    if (radkuZnacek > 0) telo += 4 * d + radkuZnacek * znackaH + (radkuZnacek - 1) * mezera
    telo += padV
    val sipka = 7 * d
    val bmp = Bitmap.createBitmap(w, kotlin.math.ceil(telo + sipka).toInt(), Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    ramecekBubliny(c, w, telo, sipka, d)

    var y = padV
    kresliIkonu(c, CESTA_MISTO, padH - 2 * d, y + (radek1 - ikona) / 2f, ikona, ikonaPaint)
    c.drawText(nazev, padH + ikona + 6 * d - 2 * d, stredRadku(tucny, y, radek1), tucny)
    y += radek1
    if (popis != null) {
        c.drawText(popis, padH, stredRadku(popisPaint, y, radek), popisPaint)
        y += radek
    }
    if (zona != null) {
        c.drawText(zona, padH, stredRadku(zonaPaint, y, radek), zonaPaint)
        y += radek
    }
    if (radkuZnacek > 0) {
        y += 4 * d
        val pozadiZnacky = Paint()
        for (z in znacky) {
            val zy = y + z.radek * (znackaH + mezera)
            pozadiZnacky.color = z.barva
            c.drawRect(padH + z.x, zy, padH + z.x + z.w, zy + znackaH, pozadiZnacky)
            znackaPaint.color = z.barvaTextu
            c.drawText(z.text, padH + z.x + (z.w - znackaPaint.measureText(z.text)) / 2f,
                stredRadku(znackaPaint, zy, znackaH), znackaPaint)
        }
    }
    return bmp
}

/** Nakreslí bublinu: značka linky + cíl, poslední zastávka + zpoždění, číslo vozu. */
private fun obrazekBubliny(ctx: Context, o: ObsahBubliny): Bitmap {
    val dm = ctx.resources.displayMetrics
    val d = dm.density
    fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, dm)

    val tucny = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE; textSize = sp(19f); typeface = Typeface.DEFAULT_BOLD
    }
    val normal = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = sp(16f) }
    val normalTucny = TextPaint(normal).apply { typeface = Typeface.DEFAULT_BOLD }
    val znackaText = TextPaint(normalTucny).apply { color = o.barvaTextu }
    val vcas = o.zpozdeniMin < 1
    val zpozdeniText = if (vcas) ctx.getString(R.string.on_time) else ctx.getString(R.string.minutes, o.zpozdeniMin)
    val zpozdeniPaint = TextPaint(normal).apply { color = if (vcas) 0xFF4CAF50.toInt() else 0xFFFF8A3D.toInt() }
    val ikonaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }

    val padH = 10 * d
    val padV = 8 * d
    val mezera = 4 * d
    val maxObsah = 280 * d
    val ikona = 18 * d
    val radekH = 22 * d

    // 1. řádek: značka + cíl
    val znackaW = maxOf(30 * d, znackaText.measureText(o.linka) + 10 * d)
    val znackaH = 26 * d
    val cil = TextUtils.ellipsize(o.cil, tucny, maxObsah - znackaW - 8 * d, TextUtils.TruncateAt.END).toString()
    val r1 = znackaW + 8 * d + tucny.measureText(cil)
    // 2. řádek: 📍 poslední zastávka  ⏱ zpoždění
    val zpW = zpozdeniPaint.measureText(zpozdeniText)
    val pevne2 = ikona + 4 * d + 8 * d + ikona + 4 * d + zpW
    val posledni = TextUtils.ellipsize(o.posledni, normal, maxObsah - pevne2, TextUtils.TruncateAt.END).toString()
    val r2 = pevne2 + normal.measureText(posledni)
    // 3. řádek: # číslo vozu
    val r3 = normalTucny.measureText("#") + 6 * d + normal.measureText("${o.vuzId}")

    val w = kotlin.math.ceil(maxOf(r1, r2, r3) + 2 * padH).toInt()
    val telo = padV + znackaH + mezera + radekH + mezera + radekH + padV
    val sipka = 7 * d
    val h = kotlin.math.ceil(telo + sipka).toInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)

    ramecekBubliny(c, w, telo, sipka, d)

    // 1. řádek
    var y = padV
    c.drawRect(padH, y, padH + znackaW, y + znackaH, Paint().apply { color = o.barva })
    c.drawText(o.linka, padH + (znackaW - znackaText.measureText(o.linka)) / 2f, stredRadku(znackaText, y, znackaH), znackaText)
    c.drawText(cil, padH + znackaW + 8 * d, stredRadku(tucny, y, znackaH), tucny)

    // 2. řádek
    y += znackaH + mezera
    var x = padH
    kresliIkonu(c, CESTA_MISTO, x, y + (radekH - ikona) / 2f, ikona, ikonaPaint)
    x += ikona + 4 * d
    c.drawText(posledni, x, stredRadku(normal, y, radekH), normal)
    x += normal.measureText(posledni) + 8 * d
    kresliIkonu(c, CESTA_HODINY, x, y + (radekH - ikona) / 2f, ikona, ikonaPaint)
    x += ikona + 4 * d
    c.drawText(zpozdeniText, x, stredRadku(zpozdeniPaint, y, radekH), zpozdeniPaint)

    // 3. řádek
    y += radekH + mezera
    c.drawText("#", padH, stredRadku(normalTucny, y, radekH), normalTucny)
    c.drawText("${o.vuzId}", padH + normalTucny.measureText("#") + 6 * d, stredRadku(normal, y, radekH), normal)
    return bmp
}

// bublina: spodní šipka sedí na horním okraji ikony vozu
private fun vrstvaBubliny() = SymbolLayer(VRSTVA_BUBLINY, ZDROJ_VOZU)
    .withFilter(Expression.eq(Expression.get("typ"), Expression.literal("bublina")))
    .withProperties(
        PropertyFactory.iconImage(Expression.get("ikona")),
        PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
        PropertyFactory.iconOffset(arrayOf(0f, -9f)),
        PropertyFactory.iconAllowOverlap(true),
        PropertyFactory.iconIgnorePlacement(true)
    )

// ---------- moje poloha ----------
// Poloha se zjišťuje až po klepnutí na tlačítko (nebo při otevření mapy, pokud ji uživatel už
// dřív zapnul). Tečku kreslí MapLibre (vestavěná vrstva polohy), poloha jde ze systémové služby
// Androidu (bez Google Play služeb), úsporně, nejvýš jednou za 5 s. Po odchodu z mapy nebo
// zhasnutí displeje se zjišťování zastaví samo.

private const val ZOOM_POLOHA = 16.0
private const val CERSTVA_POLOHA_MS = 2 * 60_000L   // poslední známá poloha mladší než tohle stačí
private const val HLEDANI_MS = 20_000L

private enum class HlaskaPolohy(@StringRes val text: Int, @StringRes val akce: Int?) {
    VYPNUTA(R.string.location_off, R.string.action_turn_on),
    ZAMITNUTO(R.string.location_no_permission, R.string.action_allow),
    ZAMITNUTO_TRVALE(R.string.location_no_permission, R.string.action_settings),
    HLEDAM(R.string.location_searching, null),
    NENALEZENA(R.string.location_not_found, R.string.try_again),
    MIMO(R.string.location_outside, null)
}

private val IKONA_POLOHY: ImageVector = ImageVector.Builder(
    name = "moje_poloha", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f
).addPath(
    addPathNodes(
        "M12,8c-2.21,0 -4,1.79 -4,4s1.79,4 4,4 4,-1.79 4,-4 -1.79,-4 -4,-4z" +
                "M20.94,11c-0.46,-4.17 -3.77,-7.48 -7.94,-7.94L13,1h-2v2.06C6.83,3.52 3.52,6.83 3.06,11L1,11v2h2.06" +
                "c0.46,4.17 3.77,7.48 7.94,7.94L11,23h2v-2.06c4.17,-0.46 7.48,-3.77 7.94,-7.94L23,13v-2h-2.06z" +
                "M12,19c-3.87,0 -7,-3.13 -7,-7s3.13,-7 7,-7 7,3.13 7,7 -3.13,7 -7,7z"
    ),
    fill = SolidColor(Color.Black)
).build()

private fun maPravoPolohy(ctx: Context) =
    listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        .any { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }

private fun polohaZapnuta(ctx: Context): Boolean =
    (ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager)
        ?.let { LocationManagerCompat.isLocationEnabled(it) } ?: false

private fun vOblastiIds(lat: Double, lon: Double) = lat in 48.55..49.8 && lon in 15.3..17.9

private fun prefsMapy(ctx: Context) = ctx.getSharedPreferences("odjezdy", Context.MODE_PRIVATE)

/** Zapne vrstvu polohy (modrá tečka). Volat jen s povolením k poloze. */
@SuppressLint("MissingPermission")
private fun zapniVrstvuPolohy(ctx: Context, m: MapLibreMap, s: Style): LocationComponent {
    val lc = m.locationComponent
    if (!lc.isLocationComponentActivated) {
        val pozadavek = LocationEngineRequest.Builder(5_000L)
            .setPriority(LocationEngineRequest.PRIORITY_BALANCED_POWER_ACCURACY)
            .setFastestInterval(2_000L)
            .build()
        lc.activateLocationComponent(
            LocationComponentActivationOptions.builder(ctx, s)
                .useDefaultLocationEngine(true)
                .locationEngineRequest(pozadavek)
                .build()
        )
        lc.cameraMode = CameraMode.NONE   // mapa polohu nesleduje, jen ji ukazuje
        lc.renderMode = RenderMode.NORMAL
    }
    lc.isLocationComponentEnabled = true
    return lc
}

// ---------- obrazovka ----------
@Composable
fun MapaVozidel(
    filtrOtevren: Boolean,
    onZavritFiltr: () -> Unit,
    pocatecniVuz: Int? = null,       // otevřeno z odjezdu: tento vůz vybrat a ukázat
    onJizdniRad: (Int) -> Unit = {}, // klepnutí na bublinu
    prekryto: Boolean = false        // nad mapou je jízdní řád spoje => mapa nic nepřekresluje
) {
    val ctx = LocalContext.current
    val zivotniCyklus = LocalLifecycleOwner.current.lifecycle
    // vzhled mapy z Nastavení (Automatická podle tmavého režimu telefonu)
    val tmavyRezim = isSystemInDarkTheme()
    val typMapy = remember { Uloziste.typMapy(ctx).skutecny(tmavyRezim) }
    val hustota = ctx.resources.displayMetrics.density
    // dokud se mapa poprvé nevykreslí, zakrývá ji tmavá plocha (žádné bílé/černé bliknutí)
    var mapaVykreslena by remember { mutableStateOf(false) }

    val mapView = remember {
        MapLibre.getInstance(ctx.applicationContext)
        if (!NastaveniMapy.mezipametNastavena) {
            NastaveniMapy.mezipametNastavena = true
            val app = ctx.applicationContext
            // mezipaměť dlaždic do cache appky (ne do dat) – jednou přesunout a starý soubor smazat
            if (!prefsMapy(app).getBoolean("mapa_cache_v_cache", false)) {
                FileSource.setResourcesCachePath(app, app.cacheDir.absolutePath,
                    object : FileSource.ResourcesCachePathChangeCallback {
                        override fun onSuccess(path: String) {
                            listOf("mbgl-offline.db", "mbgl-offline.db-journal", "mbgl-offline.db-wal", "mbgl-offline.db-shm")
                                .forEach { java.io.File(app.filesDir, it).delete() }
                            prefsMapy(app).edit().putBoolean("mapa_cache_v_cache", true).apply()
                        }
                        override fun onError(message: String) {}
                    })
            }
            OfflineManager.getInstance(app)
                .setMaximumAmbientCacheSize(MEZIPAMET_MAPY, object : OfflineManager.FileSourceCallback {
                    override fun onSuccess() {}
                    override fun onError(message: String) {}
                })
        }

        val volby = MapLibreMapOptions.createFromAttributes(ctx).foregroundLoadColor(typMapy.podklad)
        MapView(ctx, volby).apply {
            onCreate(null)
            addOnDidFinishRenderingMapListener { mapaVykreslena = true }
        }
    }
    var mapa by remember { mutableStateOf<MapLibreMap?>(null) }
    var styl by remember { mutableStateOf<Style?>(null) }
    var zdroj by remember { mutableStateOf<GeoJsonSource?>(null) }
    val kameraSePohnula = remember { AtomicBoolean(true) }
    var filtr by remember { mutableStateOf(Uloziste.filtrMapy(ctx)) }
    val aktualniFiltr by rememberUpdatedState(filtr)
    var bezDat by remember { mutableStateOf(false) }
    var linky by remember { mutableStateOf<Map<String, Triple<Int, Long, Long>>?>(null) }

    // moje poloha
    var polohaAktivni by remember { mutableStateOf(false) }
    var hledamPolohu by remember { mutableStateOf(false) }
    var hlaska by remember { mutableStateOf<HlaskaPolohy?>(null) }
    var pozadavekNaPolohu by remember { mutableStateOf(0) }
    val zadostOPravo = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vysledek ->
        if (vysledek.values.any { it }) {
            pozadavekNaPolohu++
        } else {
            val aktivita = ctx as? Activity
            // „Už se neptat“ => systém už dialog neukáže, zbývá nastavení appky
            val trvale = aktivita != null &&
                    !ActivityCompat.shouldShowRequestPermissionRationale(aktivita, Manifest.permission.ACCESS_FINE_LOCATION) &&
                    !ActivityCompat.shouldShowRequestPermissionRationale(aktivita, Manifest.permission.ACCESS_COARSE_LOCATION)
            hlaska = if (trvale) HlaskaPolohy.ZAMITNUTO_TRVALE else HlaskaPolohy.ZAMITNUTO
        }
    }
    fun klikNaPolohu() {
        hlaska = null
        if (!maPravoPolohy(ctx)) {
            zadostOPravo.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        } else {
            pozadavekNaPolohu++
        }
    }
    fun akceHlasky(h: HlaskaPolohy) {
        hlaska = null
        when (h) {
            HlaskaPolohy.VYPNUTA -> runCatching { ctx.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
            HlaskaPolohy.ZAMITNUTO, HlaskaPolohy.NENALEZENA -> klikNaPolohu()
            HlaskaPolohy.ZAMITNUTO_TRVALE -> runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
                )
            }
            else -> {}
        }
    }

    // vybraný vůz
    var vybrany by remember { mutableStateOf(pocatecniVuz) }
    val aktualneVybrany by rememberUpdatedState(vybrany)
    val otevritJizdniRad by rememberUpdatedState(onJizdniRad)
    val jePrekryto by rememberUpdatedState(prekryto)
    var vybranyVuz by remember { mutableStateOf<Vuz?>(null) }
    var obsahBubliny by remember { mutableStateOf<ObsahBubliny?>(null) }
    val aktualniObsah by rememberUpdatedState(obsahBubliny)

    // z menu: Zpět nejdřív zruší výběr vozu
    BackHandler(enabled = vybrany != null && pocatecniVuz == null && !prekryto) { vybrany = null }

    // vybraná zastávka (stop_id + poloha) – její bublina na chvíli nahradí bublinu vozu
    var vybranaZastavka by remember { mutableStateOf<Pair<String, LatLng>?>(null) }
    val aktualniZastavka by rememberUpdatedState(vybranaZastavka)
    BackHandler(enabled = vybranaZastavka != null && !prekryto) { vybranaZastavka = null }

    // životní cyklus mapy podle aktivity
    DisposableEffect(zivotniCyklus) {
        val pozorovatel = LifecycleEventObserver { _, udalost ->
            when (udalost) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> {}
            }
        }
        zivotniCyklus.addObserver(pozorovatel)
        onDispose {
            zivotniCyklus.removeObserver(pozorovatel)
            val stav = zivotniCyklus.currentState
            if (stav.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
            if (stav.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
            mapView.onDestroy()
        }
    }

    // pojistka: při pomalém internetu zakrytí zmizí nejpozději po 1,5 s
    LaunchedEffect(Unit) {
        delay(1500)
        mapaVykreslena = true
    }
    val zakryti by animateFloatAsState(if (mapaVykreslena) 0f else 1f, tween(200), label = "zakryti")

    // barvy a druhy linek z jízdního řádu (jednou)
    LaunchedEffect(Unit) {
        linky = withContext(Dispatchers.IO) {
            runCatching { Databaze.get(ctx).linkyProMapu() }.getOrDefault(emptyMap())
        }
    }

    // příprava mapy: podklad, vrstvy, výchozí pohled
    LaunchedEffect(mapView) {
        mapView.getMapAsync { m ->
            m.uiSettings.isLogoEnabled = false
            m.uiSettings.isCompassEnabled = false
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false

            // z odjezdu: rovnou na poloze vozu, jinak střed Brna
            val vuz = pocatecniVuz?.let { ZivaData.podleId[it] }
            m.cameraPosition = if (vuz != null) {
                CameraPosition.Builder().target(LatLng(vuz.lat, vuz.lon)).zoom(ZOOM_VUZ).build()
            } else {
                CameraPosition.Builder().target(STRED_BRNA).zoom(ZOOM_BRNO).build()
            }
            m.addOnCameraMoveListener { kameraSePohnula.set(true) }
            // klepnutí na vůz = výběr, klepnutí jinam = zrušení výběru, klepnutí na bublinu nic neruší
            m.addOnMapClickListener { bod ->
                val p = m.projection.toScreenLocation(bod)
                if (m.queryRenderedFeatures(p, VRSTVA_BUBLINY).isNotEmpty()) {
                    aktualneVybrany?.let { otevritJizdniRad(it) }
                    return@addOnMapClickListener true
                }
                if (m.queryRenderedFeatures(p, VRSTVA_BUBLINY_ZASTAVKY).isNotEmpty()) return@addOnMapClickListener true
                val r = 16 * hustota
                val nalezene = m.queryRenderedFeatures(RectF(p.x - r, p.y - r, p.x + r, p.y + r), VRSTVA_VOZU)
                val nejblizsi = nalezene.minByOrNull { f ->
                    val g = f.geometry() as? Point ?: return@minByOrNull Double.MAX_VALUE
                    val s = m.projection.toScreenLocation(LatLng(g.latitude(), g.longitude()))
                    ((s.x - p.x) * (s.x - p.x) + (s.y - p.y) * (s.y - p.y)).toDouble()
                }
                if (nejblizsi != null) {
                    vybrany = nejblizsi.getNumberProperty("id")?.toInt()
                    vybranaZastavka = null
                    return@addOnMapClickListener true
                }
                // zastávka (ikona na trase nebo kterákoli při přiblížení)
                val rz = 12 * hustota
                val zastavka = m.queryRenderedFeatures(
                    RectF(p.x - rz, p.y - rz, p.x + rz, p.y + rz), VRSTVA_ZASTAVEK, VRSTVA_VSECH_ZASTAVEK, VRSTVA_STANIC
                ).firstOrNull()
                val g = zastavka?.geometry() as? Point
                val id = zastavka?.getStringProperty("id")
                if (g != null && id != null) {
                    vybranaZastavka = id to LatLng(g.latitude(), g.longitude())
                    return@addOnMapClickListener true
                }
                // prázdné místo: zrušit vše
                if (vybranaZastavka != null) vybranaZastavka = null else vybrany = null
                true
            }
            // styl mapy; kdyby se nenačetl (adresa nefunguje), náhradou Tmavá
            fun nactiStyl(adresa: String) = m.setStyle(Style.Builder().fromUri(adresa)) { s ->
                s.addSource(GeoJsonSource(ZDROJ_TRASY))
                s.addSource(GeoJsonSource(ZDROJ_ZASTAVEK))
                s.addSource(GeoJsonSource(ZDROJ_VSECH_ZASTAVEK))
                s.addSource(GeoJsonSource(ZDROJ_STANIC))
                s.addSource(GeoJsonSource(ZDROJ_BUBLINY_ZASTAVKY))
                s.addImage(IKONA_ZASTAVKY, ikonaZastavky(ctx))
                s.addImage(STIN_SIPKY, ikonaStinu(ctx, kruh = false))
                s.addImage(STIN_KRUHU, ikonaStinu(ctx, kruh = true))
                val z = GeoJsonSource(ZDROJ_VOZU)
                s.addSource(z)
                s.addLayer(vrstvaVozu())
                s.addLayer(vrstvaBubliny())
                s.addLayer(vrstvaBublinyZastavky())
                // pořadí odspodu: všechny zastávky, trasa, zastávky trasy, vozy, bubliny
                s.addLayerBelow(vrstvaStinu(), VRSTVA_VOZU)        // stín těsně pod šipkami
                s.addLayerBelow(vrstvaZastavek(), VRSTVA_STINU)
                s.addLayerBelow(vrstvaTrasy(), VRSTVA_ZASTAVEK)
                s.addLayerBelow(vrstvaVsechZastavek(), VRSTVA_TRASY)
                s.addLayerBelow(vrstvaStanic(), VRSTVA_TRASY)
                styl = s
                zdroj = z
                mapa = m
            }
            var nahradniStyl = false
            mapView.addOnDidFailLoadingMapListener {
                if (!nahradniStyl && typMapy != TypMapy.TMAVA) {
                    nahradniStyl = true
                    nactiStyl(TypMapy.TMAVA.adresa)
                }
            }
            nactiStyl(typMapy.adresa)
        }
    }

    // obsah bubliny: názvy zastávek z jízdního řádu
    val v0 = vybranyVuz
    LaunchedEffect(v0?.id, v0?.linka, v0?.konecna, v0?.posledniZastavka, v0?.zpozdeniMin, linky) {
        val v = vybranyVuz
        if (v == null) {
            obsahBubliny = null
            return@LaunchedEffect
        }
        val (cil, posledni) = withContext(Dispatchers.IO) {
            val db = runCatching { Databaze.get(ctx) }.getOrNull()
            (db?.nazevUzlu(v.konecna) ?: "") to (db?.nazevUzlu(v.posledniZastavka) ?: "")
        }
        val info = linky?.get(v.linkaId)
        obsahBubliny = ObsahBubliny(
            vuzId = v.id,
            linka = v.linka,
            barva = info?.second?.toInt() ?: barvaLinky(v.linka).toArgb(),
            barvaTextu = info?.third?.toInt() ?: android.graphics.Color.WHITE,
            cil = cil,
            posledni = posledni,
            zpozdeniMin = v.zpozdeniMin.toInt()
        )
    }

    // vykreslování vozidel (a bubliny) – jen když je appka vidět
    LaunchedEffect(mapa, zdroj, styl, linky) {
        val m = mapa ?: return@LaunchedEffect
        val z = zdroj ?: return@LaunchedEffect
        val s = styl ?: return@LaunchedEffect
        val l = linky ?: return@LaunchedEffect
        val pridaneIkony = HashSet<String>()
        var jmenoBubliny: String? = null
        var citacBublin = 0

        zivotniCyklus.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val pohyby = HashMap<Int, PohybVozu>()
            var posledniData = 0L
            var posledniSnimek = 0L
            var prekreslit = true
            var minulyFiltr = aktualniFiltr
            var minulyVyber = aktualneVybrany
            var minulyObsah: ObsahBubliny? = null
            var minulaZastavka: Pair<String, LatLng>? = null
            jmenoBubliny?.let { s.removeImage(it) }
            jmenoBubliny = null

            while (true) {
                // přiblíženo: čekáme na další snímek obrazovky; oddáleno: stačí se probudit 5× za sekundu
                if (jePrekryto) {
                    delay(500)
                    continue
                }
                if (m.cameraPosition.zoom >= ZOOM_PLYNULE) withFrameMillis { } else delay(200)
                val ted = System.currentTimeMillis()
                val vyber = aktualneVybrany

                if (ted - posledniData >= 1000) {
                    if (aktualizujVozy(pohyby, ted)) prekreslit = true
                    bezDat = !ZivaData.maCerstvaData() && !ZivaData.pripojujeSe()
                    val v = vyber?.let { pohyby[it]?.vuz }
                    if (v != vybranyVuz) vybranyVuz = v
                    posledniData = ted
                }
                val f = aktualniFiltr
                val zastavkaVyber = aktualniZastavka
                if (f != minulyFiltr || vyber != minulyVyber || zastavkaVyber != minulaZastavka) {
                    minulyFiltr = f
                    minulyVyber = vyber
                    minulaZastavka = zastavkaVyber
                    vybranyVuz = vyber?.let { pohyby[it]?.vuz }
                    prekreslit = true
                }
                // nový obsah bubliny => nový obrázek (starý se z mapy odebere)
                val obsah = aktualniObsah
                if (obsah != minulyObsah) {
                    minulyObsah = obsah
                    jmenoBubliny?.let { s.removeImage(it) }
                    jmenoBubliny = obsah?.let {
                        val jmeno = "bublina-${citacBublin++}"
                        s.addImage(jmeno, obrazekBubliny(ctx, it))
                        jmeno
                    }
                    prekreslit = true
                }

                val zoom = m.cameraPosition.zoom
                val plynule = zoom >= ZOOM_PLYNULE
                if (kameraSePohnula.getAndSet(false) && plynule) prekreslit = true
                val interval = if (plynule) 50L else 1000L
                val animuje = plynule && pohyby.values.any { it.animuje(ted) }
                if (!(prekreslit || animuje) || ted - posledniSnimek < interval) continue

                // při přiblížení stačí vozidla ve výřezu (vybraný vůz vždy)
                val vyrez = if (plynule) m.projection.visibleRegion.latLngBounds else null
                val prvky = ArrayList<Feature>(pohyby.size + 1)
                var bublina: Feature? = null
                for (p in pohyby.values) {
                    val v = p.vuz
                    val jeVybrany = v.id == vyber
                    val info = l[v.linkaId]
                    if (!jeVybrany && !f.zobrazit(druhVozu(info?.first, v.linka), v)) continue
                    val lat = p.lat(ted)
                    val lon = p.lon(ted)
                    if (!jeVybrany && vyrez != null && !vyrez.contains(LatLng(lat, lon))) continue

                    val barva = info?.second?.toInt() ?: barvaLinky(v.linka).toArgb()
                    val barvaTextu = info?.third?.toInt() ?: android.graphics.Color.WHITE
                    val kruh = v.smer.isNaN()
                    val ikona = (if (kruh) "k" else "s") + Integer.toHexString(barva)
                    if (pridaneIkony.add(ikona)) s.addImage(ikona, ikonaVozu(ctx, kruh, barva, typMapy.svetla))

                    val prvek = Feature.fromGeometry(Point.fromLngLat(lon, lat))
                    prvek.addStringProperty("typ", "vuz")
                    prvek.addNumberProperty("id", v.id)
                    prvek.addStringProperty("ikona", ikona)
                    prvek.addStringProperty("stin", if (kruh) STIN_KRUHU else STIN_SIPKY)
                    prvek.addNumberProperty("smer", if (kruh) 0.0 else v.smer)
                    prvek.addStringProperty("linka", v.linka)
                    prvek.addStringProperty("barvaTextu", "#%06X".format(barvaTextu and 0xFFFFFF))
                    prvek.addNumberProperty("poradi", if (jeVybrany) 1 else 0)
                    prvky += prvek

                    // bublina ve stejném zdroji jako vozy => vždy přesně na stejném místě
                    val jmeno = jmenoBubliny
                    if (jeVybrany && jmeno != null && minulyObsah?.vuzId == v.id && aktualniZastavka == null) {
                        bublina = Feature.fromGeometry(Point.fromLngLat(lon, lat)).apply {
                            addStringProperty("typ", "bublina")
                            addStringProperty("ikona", jmeno)
                        }
                    }
                }
                bublina?.let { prvky += it }
                z.setGeoJson(FeatureCollection.fromFeatures(prvky))
                posledniSnimek = ted
                prekreslit = false
            }
        }
    }

    // poloha už byla dřív zapnutá a povolená => tečku ukázat hned (mapa se nepřesouvá)
    LaunchedEffect(mapa, styl) {
        val m = mapa ?: return@LaunchedEffect
        val s = styl ?: return@LaunchedEffect
        if (prefsMapy(ctx).getBoolean("poloha_pouzita", false) && maPravoPolohy(ctx) && polohaZapnuta(ctx)) {
            runCatching { zapniVrstvuPolohy(ctx, m, s) }.onSuccess { polohaAktivni = true }
        }
    }

    // klepnutí na tlačítko polohy: zapnout tečku a přesunout mapu na polohu
    LaunchedEffect(pozadavekNaPolohu) {
        if (pozadavekNaPolohu == 0) return@LaunchedEffect
        val m = mapa ?: return@LaunchedEffect
        val s = styl ?: return@LaunchedEffect
        if (!polohaZapnuta(ctx)) {
            hlaska = HlaskaPolohy.VYPNUTA
            return@LaunchedEffect
        }
        val lc = runCatching { zapniVrstvuPolohy(ctx, m, s) }.getOrNull() ?: return@LaunchedEffect
        polohaAktivni = true
        prefsMapy(ctx).edit().putBoolean("poloha_pouzita", true).apply()

        // nejdřív čerstvá poslední známá poloha (okamžitě), jinak počkat na novou
        hledamPolohu = true
        var poloha: Location? = null
        var stara: Location? = null
        val zacatek = System.currentTimeMillis()
        try {
            while (System.currentTimeMillis() - zacatek < HLEDANI_MS) {
                val p = lc.lastKnownLocation
                if (p != null) {
                    if (System.currentTimeMillis() - p.time < CERSTVA_POLOHA_MS) { poloha = p; break }
                    stara = p
                }
                if (System.currentTimeMillis() - zacatek > 2_000 && hlaska == null) hlaska = HlaskaPolohy.HLEDAM
                delay(300)
            }
        } finally {
            hledamPolohu = false
            if (hlaska == HlaskaPolohy.HLEDAM) hlaska = null
        }
        val cil = poloha ?: stara
        when {
            cil == null -> hlaska = HlaskaPolohy.NENALEZENA
            !vOblastiIds(cil.latitude, cil.longitude) -> hlaska = HlaskaPolohy.MIMO
            else -> m.animateCamera(
                CameraUpdateFactory.newLatLngZoom(LatLng(cil.latitude, cil.longitude), maxOf(m.cameraPosition.zoom, ZOOM_POLOHA))
            )
        }
    }

    // upozornění zmizí samo po 5 s (kromě „Hledám polohu…“, to zmizí po nalezení)
    LaunchedEffect(hlaska) {
        val h = hlaska ?: return@LaunchedEffect
        if (h == HlaskaPolohy.HLEDAM) return@LaunchedEffect
        delay(5_000)
        if (hlaska == h) hlaska = null
    }

    // všechny zastávky (jednou po načtení mapy): sloupky a sloučené zastávky (stanice)
    LaunchedEffect(styl) {
        val s = styl ?: return@LaunchedEffect
        val (sloupky, stanice) = withContext(Dispatchers.IO) {
            val db = runCatching { Databaze.get(ctx) }.getOrNull()
            val sl = db?.let { runCatching { it.vsechnySloupky() }.getOrNull() } ?: emptyList()
            val st = db?.let { runCatching { it.vsechnyStanice() }.getOrNull() } ?: emptyList()
            FeatureCollection.fromFeatures(sl.map { (id, lat, lon) ->
                Feature.fromGeometry(Point.fromLngLat(lon, lat)).apply { addStringProperty("id", id) }
            }) to FeatureCollection.fromFeatures(st.map { (nazev, lat, lon) ->
                // "S:" = sloučená zastávka (bublina ukáže linky všech jejích sloupků)
                Feature.fromGeometry(Point.fromLngLat(lon, lat)).apply { addStringProperty("id", "S:$nazev") }
            })
        }
        s.getSourceAs<GeoJsonSource>(ZDROJ_VSECH_ZASTAVEK)?.setGeoJson(sloupky)
        s.getSourceAs<GeoJsonSource>(ZDROJ_STANIC)?.setGeoJson(stanice)
    }

    // bublina vybrané zastávky: údaje z jízdního řádu, obrázek přímo v mapě
    LaunchedEffect(vybranaZastavka, styl) {
        val s = styl ?: return@LaunchedEffect
        val zdrojBubliny = s.getSourceAs<GeoJsonSource>(ZDROJ_BUBLINY_ZASTAVKY) ?: return@LaunchedEffect
        val vyber = vybranaZastavka
        if (vyber == null) {
            zdrojBubliny.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            return@LaunchedEffect
        }
        val info = withContext(Dispatchers.IO) {
            runCatching {
                val db = Databaze.get(ctx)
                if (vyber.first.startsWith("S:")) {
                    db.infoStanice(vyber.first.removePrefix("S:"), vyber.second.latitude, vyber.second.longitude)
                } else {
                    db.infoZastavky(ctx, vyber.first)
                }
            }.getOrNull()
        } ?: return@LaunchedEffect
        val obrazek = withContext(Dispatchers.Default) { obrazekBublinyZastavky(ctx, info) }
        s.addImage(OBRAZEK_BUBLINY_ZASTAVKY, obrazek)
        zdrojBubliny.setGeoJson(Feature.fromGeometry(Point.fromLngLat(vyber.second.longitude, vyber.second.latitude)))
    }

    // trasa vybraného spoje: předem spočítané úseky po silnicích/kolejích (TrasyUseku),
    // kde úsek chybí, rovná čára mezi zastávkami
    val klicTrasy = vybranyVuz?.let { "${it.linkaId}/${it.spoj}" }
    LaunchedEffect(klicTrasy, styl) {
        val s = styl ?: return@LaunchedEffect
        val v = vybranyVuz
        val (zastavky, tvar) = if (v == null) emptyList<ZastavkaSpoje>() to null else withContext(Dispatchers.IO) {
            val z = runCatching {
                val db = Databaze.get(ctx)
                db.tripProSpoj(v.linkaId, v.spoj, LocalDate.now(ZoneId.of("Europe/Prague")))
                    ?.let { db.zastavkySpoje(it) }
            }.getOrNull() ?: emptyList()
            z to runCatching { TrasyUseku.trasa(ctx, z) }.getOrNull()
        }
        val cara = tvar?.map { Point.fromLngLat(it.second, it.first) }
            ?: zastavky.map { Point.fromLngLat(it.lon, it.lat) }
        s.getSourceAs<GeoJsonSource>(ZDROJ_TRASY)?.setGeoJson(
            if (cara.size >= 2) FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(cara)))
            else FeatureCollection.fromFeatures(emptyList())
        )
        s.getSourceAs<GeoJsonSource>(ZDROJ_ZASTAVEK)?.setGeoJson(
            FeatureCollection.fromFeatures(zastavky.map { z ->
                Feature.fromGeometry(Point.fromLngLat(z.lon, z.lat)).apply { addStringProperty("id", z.stopId) }
            })
        )
        if (v != null) {
            val zakladni = linky?.get(v.linkaId)?.second?.toInt() ?: barvaLinky(v.linka).toArgb()
            // noční linky (černé) mají trasu stejně barevnou jako jejich ikony
            val barva = barvaNaMape(zakladni, typMapy.svetla)
            s.getLayer(VRSTVA_TRASY)?.setProperties(PropertyFactory.lineColor(barva))
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
        if (zakryti > 0f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = zakryti }
                    .background(Color(typMapy.podklad))
            )
        }

        if (bezDat) {
            Text(
                stringResource(R.string.map_no_live_data),
                color = Bila,
                fontSize = 14.sp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color(0xDD000000))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }

        // moje poloha (šedé tlačítko vpravo nahoře jako v původní appce)
        TlacitkoPolohy(
            aktivni = polohaAktivni,
            hledam = hledamPolohu,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 12.dp, end = 12.dp)
        ) { klikNaPolohu() }

        // upozornění k poloze (vypnutá, bez povolení, mimo oblast…)
        hlaska?.let { h ->
            HlaskaPolohyBublina(
                h = h,
                onAkce = { akceHlasky(h) },
                onZavrit = { hlaska = null },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp, end = 64.dp, bottom = 28.dp)
            )
        }

        // přiblížit / oddálit (jako v původní appce: šedá tlačítka vpravo dole)
        Column(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 12.dp, bottom = 28.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color(0xE6D6D6D6))
        ) {
            TlacitkoMapy(Ikony.Plus) { mapa?.animateCamera(CameraUpdateFactory.zoomIn()) }
            Box(Modifier.width(40.dp).height(1.dp).background(Color(0x33000000)))
            TlacitkoMapy(Ikony.Minus) { mapa?.animateCamera(CameraUpdateFactory.zoomOut()) }
        }
    }

    if (filtrOtevren) {
        FiltrMapyDialog(
            puvodni = filtr,
            onZavrit = onZavritFiltr,
            onPotvrdit = { novy ->
                filtr = novy
                Uloziste.ulozFiltrMapy(ctx, novy)
                onZavritFiltr()
            }
        )
    }
}

@Composable
private fun TlacitkoPolohy(aktivni: Boolean, hledam: Boolean, modifier: Modifier, onKlik: () -> Unit) {
    // při hledání polohy ikona mírně pulzuje
    val pruhlednost = if (hledam) {
        val pulz = rememberInfiniteTransition(label = "pulz")
        pulz.animateFloat(
            initialValue = 1f, targetValue = 0.35f,
            animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "pulz"
        ).value
    } else 1f
    Box(
        modifier
            .size(40.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color(0xE6D6D6D6))
            .clickable { onKlik() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            IKONA_POLOHY,
            contentDescription = stringResource(R.string.cd_my_location),
            tint = if (aktivni) Color(0xFF2B6FD6) else Color(0xFF555555),
            modifier = Modifier
                .size(26.dp)
                .graphicsLayer { alpha = pruhlednost }
        )
    }
}

@Composable
private fun HlaskaPolohyBublina(h: HlaskaPolohy, onAkce: () -> Unit, onZavrit: () -> Unit, modifier: Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xF2202020))
            .border(1.dp, Color(0xFF555555), RoundedCornerShape(4.dp))
            .clickable { onZavrit() }
            .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            .heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(h.text), color = Bila, fontSize = 15.sp, modifier = Modifier.weight(1f, fill = false))
        h.akce?.let { akce ->
            TextButton(onClick = onAkce) {
                Text(stringResource(akce).uppercase(), color = Color(0xFF6EA8FF), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        } ?: Spacer(Modifier.width(10.dp))
    }
}

@Composable
private fun TlacitkoMapy(ikona: ImageVector, onKlik: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clickable { onKlik() },
        contentAlignment = Alignment.Center
    ) {
        Icon(ikona, contentDescription = null, tint = Color(0xFF555555), modifier = Modifier.size(26.dp))
    }
}

// ---------- dialog „Vozidla k zobrazení“ ----------
@Composable
fun FiltrMapyDialog(puvodni: FiltrMapy, onZavrit: () -> Unit, onPotvrdit: (FiltrMapy) -> Unit) {
    var f by remember { mutableStateOf(puvodni) }
    Dialog(onDismissRequest = onZavrit) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xFF424242))
                .padding(top = 22.dp, bottom = 8.dp)
        ) {
            Text(
                stringResource(R.string.filter_title),
                color = Bila,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 14.dp)
            )
            RadekFiltru({ IkonaFiltru(Ikony.Tramvaj, Color(0xFFE53935)) }, stringResource(R.string.filter_trams), f.tram) { f = f.copy(tram = it) }
            RadekFiltru({ IkonaFiltru(Ikony.Autobus, Color(0xFF43A047)) }, stringResource(R.string.filter_trolleybuses), f.trol) { f = f.copy(trol = it) }
            RadekFiltru({ IkonaFiltru(Ikony.Autobus, Color(0xFF1E88E5)) }, stringResource(R.string.filter_buses_city), f.busBrno) { f = f.copy(busBrno = it) }
            RadekFiltru({ IkonaFiltru(Ikony.Autobus, Color(0xFF2E9E4F)) }, stringResource(R.string.filter_buses_regional), f.busReg) { f = f.copy(busReg = it) }
            RadekFiltru({ IkonaFiltru(Ikony.Vlak, Color(0xFF8D6E63)) }, stringResource(R.string.filter_trains), f.vlak) { f = f.copy(vlak = it) }
            OddelovacFiltru()
            RadekFiltru({ ZnackaFiltru() }, stringResource(R.string.filter_selected_lines), f.vybraneLinky) { f = f.copy(vybraneLinky = it) }
            if (f.vybraneLinky) {
                OutlinedTextField(
                    value = f.linky,
                    onValueChange = { f = f.copy(linky = it) },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.filter_lines_hint), color = TextSedy) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 4.dp)
                )
            }
            OddelovacFiltru()
            RadekFiltru({ IkonaFiltru(Ikony.Vozicek, Color(0xFF3D7DD8)) }, stringResource(R.string.filter_low_floor), f.jenNizkopodlazni) {
                f = f.copy(jenNizkopodlazni = it)
            }
            Row(Modifier.fillMaxWidth().padding(end = 12.dp, top = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { onPotvrdit(f) }) {
                    Text(stringResource(R.string.filter_apply), color = Bila, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun RadekFiltru(ikona: @Composable () -> Unit, text: String, zapnuto: Boolean, onZmena: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onZmena(!zapnuto) }
            .padding(horizontal = 24.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) { ikona() }
        Spacer(Modifier.width(18.dp))
        Text(text, color = Bila, fontSize = 17.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = zapnuto,
            onCheckedChange = onZmena,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Bila,
                checkedTrackColor = Color(0xFF8A8A8A),
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = Color(0xFFBDBDBD),
                uncheckedTrackColor = Color(0xFF5A5A5A),
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}

@Composable
private fun IkonaFiltru(ikona: ImageVector, barva: Color) {
    Icon(ikona, contentDescription = null, tint = barva, modifier = Modifier.size(26.dp))
}

// fialový čtvereček s číslem jako v původní appce
@Composable
private fun ZnackaFiltru() {
    Box(
        Modifier
            .size(22.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color(0xFF8E44AD)),
        contentAlignment = Alignment.Center
    ) {
        Text("9", color = Bila, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun OddelovacFiltru() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 6.dp)
            .height(1.dp)
            .background(Color(0xFF5A5A5A))
    )
}