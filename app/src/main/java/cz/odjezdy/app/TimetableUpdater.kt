package cz.odjezdy.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** Srozumitelný popis (v jazyce appky), proč se stažení nepovedlo. */
fun popisChyby(ctx: Context, e: Throwable): String = when (e) {
    is java.net.UnknownHostException,
    is java.net.ConnectException,
    is java.net.NoRouteToHostException -> ctx.getString(R.string.error_no_internet)
    is java.net.SocketTimeoutException -> ctx.getString(R.string.error_timeout)
    is java.util.zip.ZipException -> ctx.getString(R.string.error_corrupted)
    is ChybaJR -> ctx.getString(e.text, *e.argumenty)
    is java.io.IOException -> ctx.getString(R.string.error_download)
    is android.database.sqlite.SQLiteFullException -> ctx.getString(R.string.error_no_space)
    else -> ctx.getString(R.string.error_unknown)
}

// Automatická aktualizace jízdního řádu na pozadí (appka mezitím normálně funguje).
// Server (GitHub Actions) vydává nový jízdní řád 2× denně. Appka se při otevření nejvýš
// jednou za 3 hodiny zeptá jen na hlavičku souboru (pár set bajtů) a stáhne ho (asi 3 MB),
// jen když se na serveru změnil. Když server nový nevydá, appka dál používá poslední stažený.
object AktualizaceJR {
    private const val KONTROLA_MS = 3 * 3600 * 1000L // jak často se ptát serveru

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Běží právě aktualizace? */
    val bezi = mutableStateOf(false)

    /** Text pro Nastavení (průběh nebo chyba), null = nic se neděje. */
    val stav = mutableStateOf<String?>(null)

    /** Zavolá se při každém otevření appky: když je potřeba, spustí aktualizaci. */
    fun zkontrolovat(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch {
            if (bezi.value) return@launch
            if (Uloziste.jrImportovan(app) == 0L) return@launch // první stažení řeší úvodní obrazovka
            val ted = System.currentTimeMillis()
            if (ted - prefs(app).getLong("jr_kontrola", 0L) < KONTROLA_MS) return@launch

            // je na serveru jiná verze, než máme? (bez databáze v telefonu stahujeme vždy)
            val mameDb = runCatching { Databaze.get(app) }.isSuccess
            val verze = runCatching { ImportJR.verzeNaServeru() }.getOrNull() ?: return@launch
            if (mameDb && verze == ImportJR.ulozenaVerze(app)) {
                prefs(app).edit().putLong("jr_kontrola", ted).apply()
                return@launch
            }

            // přes mobilní data jen když to uživatel povolil, nebo když jízdní řád propadá
            if (mameDb && Uloziste.jenWifi(app) && !naWifi(app) && !brzyPropadne(app)) return@launch
            spustit(app) { prefs(app).edit().putLong("jr_kontrola", ted).apply() }
        }
    }

    // ---------- samoopravná kontrola ----------
    // Když v telefonu zůstane starý jízdní řád (např. po změně jízdních řádů, než se nová verze
    // objeví na serveru), nesedí čísla spojů s živými daty: odjezdy nejdou otevřít na mapě.
    // Appka proto jednou po spuštění porovná vozy z živých dat s jízdním řádem. Normálně se
    // spáruje kolem 98 % vozů; pod 80 % se zkusí stáhnout nový jízdní řád hned, ne až za den.
    // Nejvýš jednou za 6 hodin a jen když se soubor na serveru opravdu změnil (dotaz na hlavičku).

    private const val CEKANI_NA_DATA_MS = 120_000L      // po spuštění chvíli sbíráme živá data
    private const val MIN_VOZU = 50                     // v noci je vozů málo => nerozhodujeme
    private const val MIN_PODIL = 0.8                   // pod tímto podílem je jízdní řád zastaralý
    private const val INTERVAL_OPRAVY_MS = 6 * 3600 * 1000L

    private var kontrola: Job? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("odjezdy", Context.MODE_PRIVATE)

    /** Při startu appky (onStart). Při odchodu z appky se kontrola zruší (zrusitKontrolu). */
    fun zkontrolovatParovani(ctx: Context) {
        val app = ctx.applicationContext
        if (System.currentTimeMillis() - prefs(app).getLong("jr_oprava", 0L) < INTERVAL_OPRAVY_MS) return
        kontrola?.cancel()
        kontrola = scope.launch {
            delay(CEKANI_NA_DATA_MS)
            if (bezi.value || !ZivaData.maCerstvaData()) return@launch
            val vozy = ZivaData.cerstveVozy()
            if (vozy.size < MIN_VOZU) return@launch

            val db = runCatching { Databaze.get(app) }.getOrNull() ?: return@launch
            // spojExistuje si výsledky pamatuje => opakované dotazy nic nestojí
            val sparovano = vozy.count { v -> runCatching { db.spojExistuje(v.linkaId, v.spoj) }.getOrDefault(true) }
            if (sparovano >= vozy.size * MIN_PODIL) return@launch

            // jízdní řád nesedí: další pokus nejdřív za 6 hodin, ať se nic nestahuje dokola
            prefs(app).edit().putLong("jr_oprava", System.currentTimeMillis()).apply()
            if (Uloziste.jenWifi(app) && !naWifi(app)) return@launch

            // stahovat má smysl jen nový soubor – stejný by nic nespravil
            val verze = runCatching { ImportJR.verzeNaServeru() }.getOrNull() ?: return@launch
            if (verze == ImportJR.ulozenaVerze(app)) return@launch
            spustit(app)
        }
    }

    fun zrusitKontrolu() {
        kontrola?.cancel()
        kontrola = null
    }

    /** Spustí aktualizaci hned (tlačítko v Nastavení). */
    fun spustit(ctx: Context, poUspechu: (() -> Unit)? = null) {
        val app = ctx.applicationContext
        synchronized(this) {
            if (bezi.value) return
            bezi.value = true
        }
        stav.value = app.getString(R.string.import_downloading)
        scope.launch {
            try {
                ImportJR.importuj(app) { text, podil -> stav.value = app.getString(R.string.progress, text, (podil * 100).toInt()) }
                stav.value = null
                poUspechu?.invoke()
            } catch (e: Exception) {
                stav.value = app.getString(R.string.update_failed, popisChyby(app, e))
            } finally {
                bezi.value = false
            }
        }
    }

    /** Jízdní řád končí zítra nebo dřív => aktualizovat i přes mobilní data. */
    private fun brzyPropadne(ctx: Context): Boolean = try {
        val doKdy = Databaze.get(ctx).platiDo()
        doKdy != null && !LocalDate.now(ZoneId.of("Europe/Prague")).plusDays(1).isBefore(doKdy)
    } catch (_: Exception) {
        false
    }

    /** Je telefon na neměřené síti (Wi-Fi)? */
    fun naWifi(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val vlastnosti = cm?.getNetworkCapabilities(cm.activeNetwork)
        vlastnosti?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    } catch (_: Exception) {
        false // chybí oprávnění ACCESS_NETWORK_STATE apod.
    }
}
