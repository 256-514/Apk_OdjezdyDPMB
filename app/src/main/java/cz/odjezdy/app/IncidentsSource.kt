package cz.odjezdy.app

import android.content.Context
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

// Mimořádné události z webu DPMB (www.dpmb.cz/zmeny-v-doprave)
object ZdrojMimoradnosti {
    private const val URL_STRANKY = "https://www.dpmb.cz/zmeny-v-doprave"
    private val zona = ZoneId.of("Europe/Prague")
    private val formatCasu = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")

    private val klient = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    /** Poslední stažený seznam – aby se po návratu na obrazovku hned něco ukázalo. */
    @Volatile
    var posledni: List<Mimoradnost>? = null
        private set

    /** Stáhne stránku a vrátí probíhající události + dnes ukončené. */
    suspend fun nacti(ctx: Context): List<Mimoradnost> = withContext(Dispatchers.IO) {
        val pozadavek = Request.Builder()
            .url(URL_STRANKY)
            .header("User-Agent", "Odjezdy Brno (Android)")
            .build()
        val html = klient.newCall(pozadavek).execute().use { odpoved ->
            if (!odpoved.isSuccessful) throw IOException("HTTP ${odpoved.code}")
            odpoved.body?.string() ?: ""
        }
        val doc = Jsoup.parse(html, URL_STRANKY)
        val db = try { Databaze.get(ctx) } catch (_: Exception) { null }

        // 1) sekce "Mimořádné události" = právě probíhající
        val probihajici = doc.select("div.view-display-id-attachment_1 article.node--type-event")
            .map { preved(ctx, it, probiha = true, db = db) }
        val uzZobrazene = probihajici.map { it.odkaz ?: it.nazev }.toSet()

        // 2) archiv: mimořádné události, které skončily dnes
        val dnes = LocalDate.now(zona)
        val dnesUkoncene = doc.select("article.node--type-event")
            .filter { it.selectFirst(".stitek .label")?.ownText()?.trim() == "Mimořádná událost" }
            .filter { cas(it, "platnost-do")?.toLocalDate() == dnes }
            .map { preved(ctx, it, probiha = false, db = db) }
            .filter { (it.odkaz ?: it.nazev) !in uzZobrazene }
            .distinctBy { it.odkaz ?: it.nazev }

        (probihajici + dnesUkoncene).also { posledni = it }
    }

    private fun cas(a: Element, pole: String): ZonedDateTime? =
        a.selectFirst(".field--name-field-$pole time[datetime]")?.attr("datetime")
            ?.let { runCatching { Instant.parse(it).atZone(zona) }.getOrNull() }

    private fun preved(ctx: Context, a: Element, probiha: Boolean, db: Databaze?): Mimoradnost {
        val od = cas(a, "platnost-od")
        val doCasu = cas(a, "platnost-do")
        val obdobi = "${od?.format(formatCasu) ?: "?"} - ${doCasu?.format(formatCasu) ?: "?"}"

        val linky = a.select(".field--name-field-linka .vocabulary-linky").map { t ->
            val cislo = t.text().trim()
            val trakce = t.classNames().firstOrNull { it.startsWith("trakce-") }
            val zJr = db?.let { runCatching { it.barvaLinkyJR(cislo) }.getOrNull() }
            if (zJr != null) {
                LinkaMU(cislo, Color(zJr.first), Color(zJr.second))
            } else {
                LinkaMU(cislo, barvaPodleTrakce(trakce, cislo), Bila)
            }
        }

        val zdrzeni = a.selectFirst(".field--name-field-zdrzeni .field__item")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { ctx.getString(R.string.minutes_text, it.replace("-", "–")) }

        val misto = listOf(
            a.selectFirst(".field--name-field-misto .field__item")?.text(),
            a.selectFirst(".field--name-field-jiny-smer")?.text(),
            a.selectFirst(".field--name-field-smer .field__item")?.text()?.takeIf { it != "jiné" }
        ).firstOrNull { !it.isNullOrBlank() }?.trim()

        return Mimoradnost(
            nazev = a.selectFirst(".field--name-title")?.text()?.trim() ?: ctx.getString(R.string.incident_default_title),
            obdobi = obdobi,
            linky = linky,
            zpozdeni = zdrzeni,
            misto = misto,
            odkaz = a.selectFirst("h3 a[href]")?.absUrl("href")?.takeIf { it.isNotEmpty() },
            probiha = probiha
        )
    }

    // když linku nenajdeme v jízdním řádu: barva podle typu (tramvaj, trolejbus, autobus, noční)
    private fun barvaPodleTrakce(trakce: String?, cislo: String): Color = when (trakce) {
        "trakce-ed" -> Color(0xFFC4261D)
        "trakce-td" -> Color(0xFF2E7D32)
        "trakce-nd" -> Color(0xFF1A1A1A)
        "trakce-ad" -> Color(0xFF4A8AD0)
        else -> barvaLinky(cislo)
    }
}
