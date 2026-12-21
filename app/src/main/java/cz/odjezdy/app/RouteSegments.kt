package cz.odjezdy.app

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

// Trasy linek po silnicích a kolejích.
//
// Předem je spočítá GitHub Actions ve veřejném repu (pfaedle + OpenStreetMap) a zveřejní je
// jako trasy.txt.gz: úseky mezi sousedními zastávkami. Appka stáhne novou verzi, jakmile se
// na GitHubu objeví (podle nastavení jen přes Wi-Fi), a trasu spoje z ní složí okamžitě a offline.
// Úsek, který v souboru chybí, se nakreslí rovně mezi zastávkami.

object TrasyUseku {
    // soubor z veřejného repa 256-514/DPMB-Routes (vydání "trasy")
    private const val URL_TRAS =
        "https://github.com/256-514/DPMB-Routes/releases/download/trasy/trasy.txt.gz"
    private const val SOUBOR = "trasy.txt.gz"
    private const val KONTROLA_MS = 3600_000L // jak často se ptát, jestli je nová verze

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val klient = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build()

    @Volatile
    private var useky: Map<String, String>? = null   // "U1Z1>U2Z3" -> zakódovaná čára

    @Volatile
    private var posledniPokus = 0L

    @Volatile
    private var bezi = false

    // ---------- aktualizace souboru ----------
    // Při startu appky (nejvýš jednou za hodinu) se zeptáme serveru jen na hlavičku souboru (pár set
    // bajtů). Celý soubor se stáhne jen tehdy, když se na GitHubu změnil (jiný ETag) – nová verze je
    // tak v telefonu hned po nočním výpočtu, a přitom se zbytečně nic nestahuje.

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("odjezdy", Context.MODE_PRIVATE)

    fun zkontrolovat(ctx: Context) {
        val app = ctx.applicationContext
        if (bezi) return
        val ted = System.currentTimeMillis()
        if (ted - prefs(app).getLong("trasy_kontrola", 0L) < KONTROLA_MS) return
        if (ted - posledniPokus < KONTROLA_MS) return
        bezi = true
        posledniPokus = ted
        scope.launch {
            try {
                val soubor = File(app.filesDir, SOUBOR)
                val etag = hlavicka(app)
                val ulozeny = prefs(app).getString("trasy_etag", null)
                if (!soubor.exists() || etag == null || etag != ulozeny) {
                    // nová verze: stáhnout (podle nastavení jen přes Wi-Fi; bez souboru vždy)
                    if (soubor.exists() && Uloziste.jenWifi(app) && !AktualizaceJR.naWifi(app)) return@launch
                    stahni(app)
                    prefs(app).edit().putString("trasy_etag", etag).apply()
                }
                prefs(app).edit().putLong("trasy_kontrola", ted).apply()
            } catch (_: Exception) {
                // nevadí – zůstane dosavadní soubor (nebo rovné čáry), zkusíme to za hodinu
            } finally {
                bezi = false
            }
        }
    }

    /** ETag souboru na serveru (dotaz HEAD, bez stahování obsahu). */
    private fun hlavicka(ctx: Context): String? {
        val pozadavek = Request.Builder().url(URL_TRAS).head()
            .header("User-Agent", "Odjezdy Brno (Android)").build()
        return klient.newCall(pozadavek).execute().use { o ->
            if (!o.isSuccessful) throw IOException("HTTP ${o.code}")
            o.header("ETag") ?: o.header("Last-Modified")
        }
    }

    private fun stahni(ctx: Context) {
        val docasny = File(ctx.filesDir, "$SOUBOR.tmp")
        val pozadavek = Request.Builder().url(URL_TRAS).header("User-Agent", "Odjezdy Brno (Android)").build()
        klient.newCall(pozadavek).execute().use { o ->
            if (!o.isSuccessful) throw IOException("HTTP ${o.code}")
            val telo = o.body ?: throw IOException("prázdná odpověď")
            docasny.outputStream().use { telo.byteStream().copyTo(it) }
        }
        // kontrola: soubor musí jít rozbalit a mít rozumný počet úseků
        val nove = precti(docasny)
        if (nove.size < 1000) {
            docasny.delete()
            throw IOException("neúplný soubor tras")
        }
        val cil = File(ctx.filesDir, SOUBOR)
        if (!docasny.renameTo(cil)) {
            docasny.copyTo(cil, overwrite = true)
            docasny.delete()
        }
        useky = nove
    }

    private fun precti(soubor: File): Map<String, String> {
        val mapa = HashMap<String, String>(16_000)
        GZIPInputStream(soubor.inputStream()).bufferedReader().useLines { radky ->
            for (r in radky) {
                val a = r.indexOf('\t')
                val b = r.indexOf('\t', a + 1)
                if (a <= 0 || b <= a) continue
                mapa[r.substring(0, a) + ">" + r.substring(a + 1, b)] = r.substring(b + 1)
            }
        }
        return mapa
    }

    private fun nacti(ctx: Context): Map<String, String> {
        useky?.let { return it }
        synchronized(this) {
            useky?.let { return it }
            val soubor = File(ctx.applicationContext.filesDir, SOUBOR)
            val m = if (soubor.exists()) runCatching { precti(soubor) }.getOrDefault(emptyMap()) else emptyMap()
            useky = m
            return m
        }
    }

    // ---------- trasa spoje ----------
    /**
     * Trasa spoje jako body (lat, lon) složená z úseků mezi zastávkami.
     * Null, když nemáme ani jeden úsek (soubor ještě není stažený) – pak se kreslí rovné čáry.
     * Volat mimo hlavní vlákno (první volání načte soubor).
     */
    fun trasa(ctx: Context, zastavky: List<ZastavkaSpoje>): List<Pair<Double, Double>>? {
        if (zastavky.size < 2) return null
        val m = nacti(ctx)
        if (m.isEmpty()) return null
        val vysledek = ArrayList<Pair<Double, Double>>()
        var nalezeno = 0
        vysledek += zastavky[0].lat to zastavky[0].lon
        for (i in 0 until zastavky.size - 1) {
            val a = zastavky[i]
            val b = zastavky[i + 1]
            val kod = m[a.stopId + ">" + b.stopId]
            if (kod != null) {
                val body = dekoduj(kod)
                if (body.size >= 2) {
                    vysledek.addAll(body.drop(1)) // první bod = konec předchozího úseku
                    nalezeno++
                    continue
                }
            }
            vysledek += b.lat to b.lon
        }
        return if (nalezeno > 0) vysledek else null
    }

    /** Google Encoded Polyline -> body (lat, lon). */
    private fun dekoduj(s: String): List<Pair<Double, Double>> {
        val body = ArrayList<Pair<Double, Double>>()
        var i = 0
        var lat = 0
        var lon = 0
        while (i < s.length) {
            var vysledek = 0
            var posun = 0
            var b: Int
            do {
                b = s[i++].code - 63
                vysledek = vysledek or ((b and 0x1F) shl posun)
                posun += 5
            } while (b >= 0x20 && i < s.length)
            lat += if (vysledek and 1 != 0) (vysledek shr 1).inv() else vysledek shr 1
            if (i >= s.length) break
            vysledek = 0
            posun = 0
            do {
                b = s[i++].code - 63
                vysledek = vysledek or ((b and 0x1F) shl posun)
                posun += 5
            } while (b >= 0x20 && i < s.length)
            lon += if (vysledek and 1 != 0) (vysledek shr 1).inv() else vysledek shr 1
            body += lat / 1e5 to lon / 1e5
        }
        return body
    }
}