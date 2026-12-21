package cz.odjezdy.app

import androidx.compose.ui.res.stringResource
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.ResultMetadataType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.decoder.Decoder
import com.google.zxing.qrcode.detector.Detector
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Šalinkarta – QR kód (fáze 1: načtení ze screenshotu, uložení a zobrazení offline)

private fun ikona(nazev: String, cesta: String) = ImageVector.Builder(
    name = nazev, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f
).addPath(addPathNodes(cesta), fill = SolidColor(Color.Black)).build()

/** Ikona do menu. */
val IKONA_QR: ImageVector = ikona(
    "qr",
    "M3,11h8V3H3V11zM5,5h4v4H5V5zM3,21h8v-8H3V21zM5,15h4v4H5V15zM13,3v8h8V3H13zM19,9h-4V5h4V9z" +
        "M19,19h2v2h-2V19zM13,13h2v2h-2V13zM15,15h2v2h-2V15zM13,17h2v2h-2V17zM15,19h2v2h-2V19z" +
        "M17,17h2v2h-2V17zM17,13h2v2h-2V13zM19,15h2v2h-2V15z"
)

/** Ikona „přidat účet“ do horní lišty. */
val IKONA_PRIDAT_UCET: ImageVector = ikona(
    "pridat_ucet",
    "M15,12c2.21,0 4,-1.79 4,-4s-1.79,-4 -4,-4 -4,1.79 -4,4 1.79,4 4,4zM6,10L6,7L4,7v3L1,10v2h3v3h2v-3h3v-2L6,10z" +
        "M15,14c-2.67,0 -8,1.34 -8,4v2h16v-2c0,-2.66 -5.33,-4 -8,-4z"
)

// ---------- čtení a kreslení QR ----------

/** Přečte QR kód z obrázku. Null, když v něm žádný není. Volat mimo hlavní vlákno. */
private fun prectiQr(ctx: Context, uri: Uri): Salinkarta? {
    // obrázek zmenšený na rozumnou velikost (screenshot má i 1080×2400 – to stačí)
    val meze = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, meze) }
    var zmenseni = 1
    while (maxOf(meze.outWidth, meze.outHeight) / zmenseni > 2400) zmenseni *= 2
    val bmp = ctx.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = zmenseni })
    } ?: return null

    return try { prectiQrZBitmapy(bmp) } finally { bmp.recycle() }
}

/** Přečte QR kód z bitmapy (screenshot, vykreslené PDF). Null, když v ní žádný není. */
fun prectiQrZBitmapy(bmp: Bitmap): Salinkarta? {
    val w = bmp.width
    val h = bmp.height
    val pixely = IntArray(w * h)
    bmp.getPixels(pixely, 0, w, 0, 0, w, h)
    val zdroj = RGBLuminanceSource(w, h, pixely)
    val napovedy = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)
    )
    for (bin in listOf(BinaryBitmap(HybridBinarizer(zdroj)), BinaryBitmap(GlobalHistogramBinarizer(zdroj)))) {
        // 1) najít QR a vzít jeho přesné moduly (matici) => vykreslí se jako originál
        val presne = runCatching {
            val detekce = Detector(bin.blackMatrix).detect(napovedy)
            // dekodér si matici při čtení „odmaskuje“ (změní) => uložit kopii původní
            val puvodni = maticeNaText(detekce.bits)
            val dekod = Decoder().decode(detekce.bits.clone(), napovedy)
            vytvorKartu(dekod.text, dekod.byteSegments, dekod.ecLevel, puvodni)
        }.getOrNull()
        if (presne != null) return presne
        // 2) záloha: běžné čtení (bez matice – QR se pak vykreslí znovu ze stejného obsahu)
        val r = runCatching { QRCodeReader().decode(bin, napovedy) }.getOrNull() ?: continue
        @Suppress("UNCHECKED_CAST")
        val segmenty = r.resultMetadata?.get(ResultMetadataType.BYTE_SEGMENTS) as? List<ByteArray>
        return vytvorKartu(r.text, segmenty, r.resultMetadata?.get(ResultMetadataType.ERROR_CORRECTION_LEVEL) as? String, null)
    }
    return null
}

private fun vytvorKartu(text: String, segmenty: List<ByteArray>?, oprava: String?, matice: String?): Salinkarta {
    // QR může kombinovat režimy (např. „eocjmk://“ v bajtech + zbytek v alfanumerickém režimu),
    // proto se jako binární data bere obsah jen tehdy, když bajtové segmenty tvoří celý obsah 1:1
    val bajty = segmenty?.takeIf { it.isNotEmpty() }?.reduce { a, b -> a + b }
    val binarni = bajty != null &&
        String(bajty, Charsets.UTF_8) != text &&
        String(bajty, Charsets.ISO_8859_1) == text
    val obsah = if (binarni) bajty!! else text.toByteArray(Charsets.UTF_8)
    return Salinkarta(obsah, !binarni, oprava, popisek = "", ulozeno = System.currentTimeMillis(), matice = matice)
}

/** Matice modulů QR jako text "n:base64" (1 bit = 1 modul). */
private fun maticeNaText(m: BitMatrix): String {
    val n = m.width
    val bajty = ByteArray((n * n + 7) / 8)
    for (y in 0 until n) for (x in 0 until n) {
        if (m.get(x, y)) {
            val i = y * n + x
            bajty[i / 8] = (bajty[i / 8].toInt() or (1 shl (i % 8))).toByte()
        }
    }
    return "$n:" + android.util.Base64.encodeToString(bajty, android.util.Base64.NO_WRAP)
}

private fun textNaMatici(t: String): Pair<Int, ByteArray>? = runCatching {
    val n = t.substringBefore(':').toInt()
    n to android.util.Base64.decode(t.substringAfter(':'), android.util.Base64.NO_WRAP)
}.getOrNull()

/** Vykreslí QR kód (černé moduly na bílém): přesně podle původní matice, nebo znovu ze stejného obsahu. */
private fun nakresliQr(s: Salinkarta): ImageBitmap? {
    s.matice?.let(::textNaMatici)?.let { (n, bity) ->
        val pixely = IntArray(n * n) { i ->
            if ((bity[i / 8].toInt() shr (i % 8)) and 1 == 1) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
        return Bitmap.createBitmap(pixely, n, n, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    return zakodujQr(s)
}

private fun zakodujQr(s: Salinkarta): ImageBitmap? = runCatching {
    val napovedy = HashMap<EncodeHintType, Any>()
    napovedy[EncodeHintType.MARGIN] = 0 // bílý okraj dělá rámeček na obrazovce
    s.urovenOpravy?.let { u -> runCatching { ErrorCorrectionLevel.valueOf(u) }.getOrNull() }
        ?.let { napovedy[EncodeHintType.ERROR_CORRECTION] = it }
    val text = if (s.jeText) {
        val t = String(s.obsah, Charsets.UTF_8)
        if (t.any { it.code > 127 }) napovedy[EncodeHintType.CHARACTER_SET] = "UTF-8"
        t
    } else {
        napovedy[EncodeHintType.CHARACTER_SET] = "ISO-8859-1" // bajty 1:1
        String(s.obsah, Charsets.ISO_8859_1)
    }
    // nejmenší možná matice (1 modul = 1 pixel), zvětší se při zobrazení bez rozmazání
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, napovedy)
    val pixely = IntArray(m.width * m.height) { i ->
        if (m.get(i % m.width, i / m.width)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    Bitmap.createBitmap(pixely, m.width, m.height, Bitmap.Config.ARGB_8888).asImageBitmap()
}.getOrNull()

// ---------- obrazovka ----------

/**
 * @param pozadavekPridat zvýší se po klepnutí na „přidat účet“ v horní liště => načíst nový QR
 */
@Composable
fun ObrazovkaSalinkarty(
    pozadavekPridat: Int,
    onPrihlasovani: (Boolean) -> Unit = {},  // je otevřený web Brno iD (kvůli vypnutí gesta menu)
    menuOtevrene: Boolean = false            // otevřené boční menu => Zpět zavírá menu, ne web
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var karta by remember { mutableStateOf<Salinkarta?>(null) }
    var nacteno by remember { mutableStateOf(false) }
    var chyba by remember { mutableStateOf<String?>(null) }
    var nacitam by remember { mutableStateOf(false) }
    var novaKarta by remember { mutableStateOf<Salinkarta?>(null) }  // čeká na popisek
    var potvrditOdhlaseni by remember { mutableStateOf(false) }
    var prihlasovani by remember { mutableStateOf(false) }       // otevřený web Brno iD

    LaunchedEffect(Unit) {
        karta = withContext(Dispatchers.IO) { UlozisteSalinkarty.nacti(ctx) }
        nacteno = true
    }

    // výběr obrázku přes systémový výběr fotek (bez povolení)
    val vyberObrazku = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        nacitam = true
        chyba = null
        scope.launch {
            val nova = withContext(Dispatchers.Default) { runCatching { prectiQr(ctx, uri) }.getOrNull() }
            nacitam = false
            if (nova == null) chyba = ctx.getString(R.string.ticket_qr_not_found)
            else novaKarta = nova
        }
    }
    fun vybrat() = vyberObrazku.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    // „přidat účet“: odhlásit z webu (ať jde přihlásit jiný účet) a otevřít přihlášení
    // reaguje jen na nové klepnutí (ne na hodnotu z minulé návštěvy obrazovky)
    val pocatecni = remember { pozadavekPridat }
    LaunchedEffect(pozadavekPridat) {
        if (pozadavekPridat != pocatecni) {
            odhlasitZWebu()
            chyba = null
            prihlasovani = true
        }
    }

    // dát vědět, kdy je otevřené přihlášení (a po odchodu z obrazovky vždy „ne“)
    val hlasit by rememberUpdatedState(onPrihlasovani)
    LaunchedEffect(prihlasovani) { hlasit(prihlasovani) }
    DisposableEffect(Unit) { onDispose { hlasit(false) } }

    if (!nacteno) return

    if (prihlasovani) {
        PrihlaseniBrnoId(
            zpetAktivni = !menuOtevrene,
            onHotovo = { nova ->
                scope.launch {
                    withContext(Dispatchers.IO) { UlozisteSalinkarty.uloz(ctx, nova) }
                    karta = nova
                    chyba = null
                    prihlasovani = false
                }
            },
            onZrusit = { zprava ->
                chyba = zprava
                prihlasovani = false
            }
        )
        return
    }

    val k = karta
    if (k == null) {
        PrazdnaSalinkarta(
            nacitam = nacitam,
            chyba = chyba,
            onPrihlasit = { chyba = null; prihlasovani = true },
            onNacist = { vybrat() }
        )
    } else {
        QrSalinkarty(
            k,
            chyba = chyba,
            onObnovit = { chyba = null; prihlasovani = true },
            onOdhlasit = { potvrditOdhlaseni = true }
        )
    }

    // popisek k nově načtenému QR (např. e-mail účtu)
    novaKarta?.let { nova ->
        var popisek by remember(nova) { mutableStateOf(karta?.popisek ?: "") }
        AlertDialog(
            onDismissRequest = { novaKarta = null },
            title = { Text(stringResource(R.string.ticket_loaded)) },
            text = {
                Column {
                    Text(stringResource(R.string.ticket_label_hint))
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(value = popisek, onValueChange = { popisek = it }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val ulozena = nova.copy(popisek = popisek.trim())
                    scope.launch {
                        withContext(Dispatchers.IO) { UlozisteSalinkarty.uloz(ctx, ulozena) }
                        karta = ulozena
                        novaKarta = null
                    }
                }) { Text(stringResource(R.string.ticket_save)) }
            },
            dismissButton = { TextButton(onClick = { novaKarta = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    if (potvrditOdhlaseni) {
        AlertDialog(
            onDismissRequest = { potvrditOdhlaseni = false },
            title = { Text(stringResource(R.string.ticket_logout_question)) },
            text = { Text(stringResource(R.string.ticket_logout_text)) },
            confirmButton = {
                TextButton(onClick = {
                    potvrditOdhlaseni = false
                    scope.launch {
                        withContext(Dispatchers.IO) { UlozisteSalinkarty.smaz(ctx) }
                        odhlasitZWebu()
                        karta = null
                    }
                }) { Text(stringResource(R.string.ticket_logout)) }
            },
            dismissButton = { TextButton(onClick = { potvrditOdhlaseni = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
private fun PrazdnaSalinkarta(nacitam: Boolean, chyba: String?, onPrihlasit: () -> Unit, onNacist: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Text(
            stringResource(R.string.ticket_brno_id),
            color = Bila,
            fontSize = 44.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
        )
        Text(
            stringResource(R.string.ticket_intro),
            color = Bila,
            fontSize = 17.sp
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.ticket_login_info),
            color = TextSedy,
            fontSize = 15.sp
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onPrihlasit,
            enabled = !nacitam,
            shape = RoundedCornerShape(4.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Modra, contentColor = Bila),
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            Text(stringResource(R.string.ticket_login_button), fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        // záloha: QR ze screenshotu (např. kdyby se web Brno iD změnil)
        TextButton(onClick = onNacist, enabled = !nacitam, modifier = Modifier.fillMaxWidth()) {
            if (nacitam) CircularProgressIndicator(color = Bila, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            else Text(stringResource(R.string.ticket_from_screenshot), color = TextSedy, fontSize = 15.sp)
        }
        chyba?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, color = Hvezda, fontSize = 15.sp)
        }
        Spacer(Modifier.height(24.dp))
        Text(stringResource(R.string.ticket_combination), color = Bila, fontSize = 15.sp, fontStyle = FontStyle.Italic)
    }
}

@Composable
private fun QrSalinkarty(k: Salinkarta, chyba: String?, onObnovit: () -> Unit, onOdhlasit: () -> Unit) {
    val ctx = LocalContext.current
    val obrazek = remember(k) { nakresliQr(k) }

    // jas na maximum, dokud je QR na obrazovce (čtečky ho přečtou spolehlivěji)
    DisposableEffect(Unit) {
        val okno = (ctx as? Activity)?.window
        val puvodni = okno?.attributes?.screenBrightness
        if (okno != null) {
            val a = okno.attributes
            a.screenBrightness = 1f
            okno.attributes = a
        }
        onDispose {
            if (okno != null && puvodni != null) {
                val a = okno.attributes
                a.screenBrightness = puvodni
                okno.attributes = a
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            stringResource(R.string.ticket_valid_note),
            color = Bila,
            fontSize = 17.sp,
            modifier = Modifier.fillMaxWidth()
        )
        if (k.popisek.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text(k.popisek, color = Bila, fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(Color.White)
                .padding(36.dp),
            contentAlignment = Alignment.Center
        ) {
            if (obrazek != null) {
                // ostré moduly bez rozmazání
                Image(obrazek, contentDescription = stringResource(R.string.cd_ticket_qr), filterQuality = FilterQuality.None,
                    modifier = Modifier.fillMaxSize())
            } else {
                Text(stringResource(R.string.ticket_cannot_show), color = Color.Black, textAlign = TextAlign.Center)
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.ticket_saved_on, SimpleDateFormat("d. M. yyyy", Locale.forLanguageTag("cs")).format(Date(k.ulozeno))),
                color = TextSedy,
                fontSize = 13.sp
            )
            // znovu stáhnout z Brno iD (většinou bez nového přihlášení)
            TextButton(onClick = onObnovit) { Text(stringResource(R.string.ticket_refresh), color = TextSedy, fontSize = 13.sp) }
        }
        chyba?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = Hvezda, fontSize = 15.sp)
        }
        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = onOdhlasit,
            shape = RoundedCornerShape(4.dp),
            border = BorderStroke(1.dp, Bila),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Bila),
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) { Text(stringResource(R.string.ticket_logout), fontSize = 16.sp) }
        Spacer(Modifier.height(24.dp))
        Text(stringResource(R.string.ticket_combination), color = Bila, fontSize = 15.sp, fontStyle = FontStyle.Italic)
    }
}
