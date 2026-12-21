package cz.odjezdy.app

import androidx.annotation.StringRes
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/** Srozumitelná chyba při stahování jízdního řádu (text z res/values/strings.xml se ukáže uživateli). */
class ChybaJR(@StringRes val text: Int, vararg val argumenty: Any) : IOException()

// Stažení jízdního řádu do telefonu.
//
// Hotovou malou databázi vyrábí 2× denně GitHub Actions ve veřejném repu 256-514/DPMB-Routes
// (skript jizdni_rad.py z GTFS IDS JMK). Appka ji jen stáhne (asi 3 MB), rozbalí, ověří
// a přepne se na ni. Telefon tak nic nepřepočítává – rychlé a šetrné k baterii.
// Když se něco nepovede, appka dál používá dosavadní jízdní řád.
object ImportJR {

    const val URL_JR = "https://github.com/256-514/DPMB-Routes/releases/download/jizdni-rad/jizdni_rad.db.gz"

    /** Odhad velikosti staženého souboru, když ji server neřekne (pro průběh). */
    private const val ODHAD_VELIKOSTI = 3_000_000L

    private val klient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("odjezdy", Context.MODE_PRIVATE)

    /** Verze (ETag) jízdního řádu, který je v telefonu. */
    fun ulozenaVerze(ctx: Context): String? = prefs(ctx).getString("jr_verze", null)

    /** Verze (ETag) souboru na serveru – jen hlavička, bez stahování obsahu. */
    fun verzeNaServeru(): String? {
        val pozadavek = Request.Builder().url(URL_JR).head()
            .header("User-Agent", "Odjezdy Brno (Android)").build()
        return klient.newCall(pozadavek).execute().use { o ->
            if (!o.isSuccessful) throw ChybaJR(R.string.error_server_code, o.code)
            o.header("ETag") ?: o.header("Last-Modified")
        }
    }

    // prubeh(text, podíl 0..1)
    suspend fun importuj(ctx: Context, prubeh: (String, Float) -> Unit) = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        val cil = Databaze.souborProNovy(app)
        cil.parentFile?.mkdirs()
        // stahuje se do dočasného souboru; teprve ověřený se přejmenuje na databázi
        val docasny = File(cil.parentFile, cil.name + ".stahuji")
        try {
            val textStahuji = app.getString(R.string.import_downloading)
            prubeh(textStahuji, 0f)
            val pozadavek = Request.Builder().url(URL_JR)
                .header("User-Agent", "Odjezdy Brno (Android)").build()
            val verze = klient.newCall(pozadavek).execute().use { o ->
                if (!o.isSuccessful) throw ChybaJR(R.string.error_server_code, o.code)
                val telo = o.body ?: throw ChybaJR(R.string.error_empty_response)
                val celkem = telo.contentLength().takeIf { it > 0 } ?: ODHAD_VELIKOSTI
                // počítadlo stažených bajtů (před rozbalením) kvůli průběhu
                var stazeno = 0L
                var posledniProcento = -1
                val vstup = object : java.io.FilterInputStream(telo.byteStream()) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        val n = super.read(b, off, len)
                        if (n > 0) {
                            stazeno += n
                            val p = (stazeno * 100 / celkem).toInt().coerceAtMost(100)
                            if (p != posledniProcento) {
                                posledniProcento = p
                                prubeh(textStahuji, p / 100f * 0.95f)
                            }
                        }
                        return n
                    }
                }
                GZIPInputStream(vstup, 64 * 1024).use { rozbaleny ->
                    docasny.outputStream().use { rozbaleny.copyTo(it, 64 * 1024) }
                }
                o.header("ETag") ?: o.header("Last-Modified")
            }

            // kontrola: databáze musí jít otevřít, mít známý formát, nebýt poškozená a mít spoje
            prubeh(app.getString(R.string.import_checking), 0.97f)
            kontrola(docasny)

            // hotovo => přepnout appku na nový jízdní řád, starý se smaže
            // (pod zámkem databáze, ať ji mezitím nikdo neotevírá ani neuklízí)
            synchronized(Databaze.Companion) {
                app.deleteDatabase(cil.name)
                if (!docasny.renameTo(cil)) throw ChybaJR(R.string.error_cannot_save)
                Databaze.prepnout(app, Databaze.otevri(cil))
            }
            prefs(app).edit().putString("jr_verze", verze).apply()
            Uloziste.nastavJrImportovan(app, System.currentTimeMillis())
            prubeh(app.getString(R.string.import_done), 1f)
        } finally {
            docasny.delete()
            File(docasny.path + "-journal").delete()
        }
    }

    private fun kontrola(soubor: File) {
        val db = android.database.sqlite.SQLiteDatabase.openDatabase(
            soubor.path, null,
            android.database.sqlite.SQLiteDatabase.OPEN_READONLY or
                android.database.sqlite.SQLiteDatabase.NO_LOCALIZED_COLLATORS
        )
        try {
            val ok = db.rawQuery("PRAGMA quick_check", null).use { c -> c.moveToFirst() && c.getString(0) == "ok" }
            if (!ok) throw ChybaJR(R.string.error_corrupted)
            val meta = HashMap<String, String>()
            db.rawQuery("SELECT k, v FROM meta", null).use { c -> while (c.moveToNext()) meta[c.getString(0)] = c.getString(1) }
            if (meta["format"]?.toIntOrNull() != Databaze.FORMAT) throw ChybaJR(R.string.error_unknown_format)
            if ((meta["spoju"]?.toIntOrNull() ?: 0) < 1000) throw ChybaJR(R.string.error_incomplete)
        } finally {
            db.close()
        }
    }
}
