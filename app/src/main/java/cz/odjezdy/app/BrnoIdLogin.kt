package cz.odjezdy.app

import androidx.compose.ui.res.stringResource
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

// Šalinkarta – fáze 2: přihlášení na webu Brno iD ve vestavěném prohlížeči a stažení QR kódu.
//
// Heslo se zadává přímo na stránce Brno iD, appka ho nevidí ani neukládá. Přihlášení si pamatuje
// prohlížeč (cookies) jako běžný web. Na stránce „Moje jízdenky“ appka najde řádek se štítkem
// „Platná“, stáhne jeho PDF (jen do paměti / dočasného souboru), přečte z něj QR a PDF smaže.

private const val URL_JIZDENKY = "https://www.brnoid.cz/cs/moje-jizdenky"

private data class Jizdenka(val odkaz: String, val nazev: String, val platnost: String)

private val klientBrnoId by lazy { OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build() }

/** Odhlásí z webu Brno iD (smaže cookies a data prohlížeče). */
fun odhlasitZWebu() {
    CookieManager.getInstance().removeAllCookies(null)
    CookieManager.getInstance().flush()
    WebStorage.getInstance().deleteAllData()
}

// najde na stránce jízdenky (řádky tabulky s odkazem ke stažení) a e-mail účtu
private const val JS_JIZDENKY = """
(function(){
  var vysledek = [];
  document.querySelectorAll('tr').forEach(function(tr){
    var a = tr.querySelector('a[href*="action=download"]');
    if (!a) return;
    var platna = false;
    tr.querySelectorAll('*').forEach(function(e){
      if (e.children.length === 0 && e.textContent.trim() === 'Platná') platna = true;
    });
    var td = tr.querySelectorAll('td');
    var radek = function(i){ return td[i] ? td[i].innerText.split('\n')[0].trim() : ''; };
    vysledek.push({ odkaz: a.href, platna: platna, nazev: radek(0), od: radek(1), do: radek(2) });
  });
  var heslo = document.querySelector('input[type=password]') !== null;
  var m = document.body ? document.body.innerText.match(/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/) : null;
  return JSON.stringify({ jizdenky: vysledek, prihlaseni: heslo, email: m ? m[0] : '' });
})()
"""

/** Stáhne PDF jízdenky s přihlášením z prohlížeče a přečte z něj QR. Volat mimo hlavní vlákno. */
private fun stahniQr(ctx: Context, odkaz: String, userAgent: String): Salinkarta? {
    val cookies = CookieManager.getInstance().getCookie(odkaz) ?: ""
    val pozadavek = Request.Builder().url(odkaz)
        .header("Cookie", cookies)
        .header("User-Agent", userAgent)
        .build()
    val data = klientBrnoId.newCall(pozadavek).execute().use { o ->
        if (!o.isSuccessful) throw IOException("HTTP ${o.code}")
        o.body?.bytes() ?: throw IOException("prázdná odpověď")
    }
    // PdfRenderer potřebuje soubor => dočasný soubor v soukromé mezipaměti, hned se smaže
    val soubor = File.createTempFile("jizdenka", ".pdf", ctx.cacheDir)
    try {
        soubor.writeBytes(data)
        if (!String(data.copyOfRange(0, minOf(5, data.size))).startsWith("%PDF")) {
            // nejde o PDF – zkusíme to jako obrázek
            val bmp = android.graphics.BitmapFactory.decodeByteArray(data, 0, data.size) ?: return null
            return try { prectiQrZBitmapy(bmp) } finally { bmp.recycle() }
        }
        ParcelFileDescriptor.open(soubor, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { pdf ->
                for (i in 0 until minOf(pdf.pageCount, 3)) {
                    pdf.openPage(i).use { strana ->
                        // vykreslení v dostatečném rozlišení (šířka 1600 px), bílé pozadí
                        val sirka = 1600
                        val vyska = (strana.height * sirka.toFloat() / strana.width).toInt()
                        val bmp = Bitmap.createBitmap(sirka, vyska, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(AColor.WHITE)
                        strana.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val qr = try { prectiQrZBitmapy(bmp) } finally { bmp.recycle() }
                        if (qr != null) return qr
                    }
                }
            }
        }
        return null
    } finally {
        soubor.delete()
    }
}

/**
 * Přihlášení přes Brno iD. onHotovo dostane načtenou šalinkartu,
 * onZrusit hlášku pro uživatele (null = zrušil sám).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PrihlaseniBrnoId(zpetAktivni: Boolean = true, onHotovo: (Salinkarta) -> Unit, onZrusit: (String?) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var nacitaSe by remember { mutableStateOf(true) }
    var stav by remember { mutableStateOf(ctx.getString(R.string.brnoid_loading)) }
    var zpracovavam by remember { mutableStateOf(false) }
    var volba by remember { mutableStateOf<Pair<List<Jizdenka>, String>?>(null) }  // víc platných jízdenek
    val drzak = remember { arrayOfNulls<WebView>(1) }     // odkaz na prohlížeč (bez překreslování)
    var presmerovani by remember { mutableStateOf(0) }     // pojistka proti zacyklení

    BackHandler(enabled = zpetAktivni) {
        val w = drzak[0]
        if (!zpracovavam && w != null && w.canGoBack()) w.goBack() else onZrusit(null)
    }

    fun zpracuj(j: Jizdenka, email: String) {
        if (zpracovavam) return
        zpracovavam = true
        stav = ctx.getString(R.string.brnoid_downloading_qr)
        val ua = drzak[0]?.settings?.userAgentString ?: "Odjezdy Brno (Android)"
        scope.launch {
            val qr = withContext(Dispatchers.IO) { runCatching { stahniQr(ctx, j.odkaz, ua) }.getOrNull() }
            zpracovavam = false
            if (qr == null) {
                onZrusit(ctx.getString(R.string.brnoid_qr_failed))
            } else {
                CookieManager.getInstance().flush() // přihlášení zůstane i po restartu appky
                onHotovo(qr.copy(popisek = email))
            }
        }
    }

    // stránka Moje jízdenky je načtená => najít platnou jízdenku
    fun prohledej(w: WebView) {
        if (zpracovavam || volba != null) return
        w.evaluateJavascript(JS_JIZDENKY) { vysledek ->
            val json = runCatching { JSONObject(JSONTokener(vysledek).nextValue() as String) }.getOrNull()
                ?: return@evaluateJavascript
            val pole = json.optJSONArray("jizdenky")
            if (pole == null || pole.length() == 0) {
                // bez jízdenek: buď se teprve přihlašuje, nebo na účtu nic není
                if (!json.optBoolean("prihlaseni")) onZrusit(ctx.getString(R.string.brnoid_no_ticket))
                return@evaluateJavascript
            }
            val platne = (0 until pole.length()).map { pole.getJSONObject(it) }
                .filter { it.optBoolean("platna") }
                .map { Jizdenka(it.optString("odkaz"), it.optString("nazev"), "${it.optString("od")} – ${it.optString("do")}") }
            val email = json.optString("email")
            when (platne.size) {
                0 -> onZrusit(ctx.getString(R.string.brnoid_no_valid_ticket))
                1 -> zpracuj(platne[0], email)
                else -> volba = platne to email
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Pozadi)) {
        // stavový řádek nad webem
        Row(
            Modifier.fillMaxWidth().background(Karta).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stav, color = Bila, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.cancel_short), color = TextSedy, fontSize = 15.sp, modifier = Modifier.clickable { onZrusit(null) })
        }
        if (nacitaSe || zpracovavam) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Modra)

        Box(Modifier.weight(1f)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c ->
                    WebView(c).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                // jen https; přihlášení může jít přes jiné domény (Brno iD, banky…)
                                val url = request.url
                                if (url.scheme != "https") {
                                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, url)) }
                                    return true
                                }
                                return false
                            }

                            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                                nacitaSe = true
                            }

                            override fun onPageFinished(view: WebView, url: String) {
                                nacitaSe = false
                                val u = Uri.parse(url)
                                if (u.host?.endsWith("brnoid.cz") == true && u.path?.contains("moje-jizdenky") == true) {
                                    stav = ctx.getString(R.string.brnoid_searching)
                                    prohledej(view)
                                } else {
                                    stav = ctx.getString(R.string.brnoid_login)
                                    // po přihlášení web občas skončí jinde (např. Můj účet) => přejít na jízdenky
                                    if (u.host?.endsWith("brnoid.cz") == true && presmerovani < 3) {
                                        view.evaluateJavascript("document.querySelector('input[type=password]') !== null") { heslo ->
                                            if (heslo == "false") {
                                                presmerovani++
                                                view.loadUrl(URL_JIZDENKY)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        // klepnutí na stažení QR přímo na stránce = ruční výběr jízdenky
                        setDownloadListener { url, _, _, _, _ ->
                            if (url.contains("action=download")) zpracuj(Jizdenka(url, "", ""), "")
                        }
                        loadUrl(URL_JIZDENKY)
                        drzak[0] = this
                    }
                },
                onRelease = {
                    // mezipaměť webu smazat (šetří místo), přihlášení (cookies) zůstává
                    it.stopLoading()
                    it.clearCache(true)
                    it.destroy()
                }
            )
            if (zpracovavam) {
                Box(Modifier.fillMaxSize().background(Color(0xAA000000)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Bila)
                }
            }
        }
    }

    // víc platných jízdenek => vybrat
    volba?.let { (seznam, email) ->
        AlertDialog(
            onDismissRequest = { volba = null },
            title = { Text(stringResource(R.string.brnoid_which_ticket)) },
            text = {
                Column {
                    seznam.forEach { j ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { volba = null; zpracuj(j, email) }
                                .padding(vertical = 10.dp)
                        ) {
                            Text(j.nazev, fontWeight = FontWeight.Bold)
                            Text(j.platnost, fontSize = 13.sp)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { volba = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

/**
 * Smaže mezipaměť vestavěného prohlížeče (~8 MB): HTTP cache a soubor se statistikami Chromia.
 * Volá se při startu appky, kdy ještě žádný WebView neběží. Přihlášení (cookies v app_webview) zůstává.
 */
fun uklidWebView(ctx: android.content.Context) {
    val app = ctx.applicationContext
    Thread {
        java.io.File(app.cacheDir, "WebView").deleteRecursively()
        java.io.File(app.noBackupFilesDir, ".webview/BrowserMetrics-spare.pma").delete()
    }.start()
}
