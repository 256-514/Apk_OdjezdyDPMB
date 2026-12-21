package cz.odjezdy.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.LruCache
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

// Jeden odjezd podle jízdního řádu
/** Regionální autobusy mají v GTFS světle zelenou (7FFFAA); původní appka je ukazuje sytější zelenou. */
fun upravBarvu(barva: Long): Long = if ((barva and 0xFFFFFF) == 0x7FFFAAL) 0xFF3F9147 else barva

// údaje o zastávce pro bublinu na mapě
data class InfoZastavky(
    val nazev: String,
    val popis: String?,                          // "Tram > Královo Pole, …" (jako v detailu zastávky)
    val zona: String,                            // tarifní zóna (prázdná u staršího jízdního řádu)
    val linky: List<Triple<String, Long, Long>>  // (linka, barva, barva textu)
)

// zastávka na trase spoje (mapa, jízdní řád spoje)
data class ZastavkaSpoje(
    val uzel: Long, val dep: Int, val nazev: String, val lat: Double, val lon: Double,
    val zona: String = "",  // tarifní zóna; prázdná u jízdního řádu staženého před touto verzí
    val zast: Int = 0       // číslo sloupku (stop_id = U<uzel>Z<zast>)
) {
    val stopId: String get() = "U${uzel}Z$zast"
}

data class OdjezdJR(
    val sloupek: String,        // např. U1217Z1
    val linka: String,
    val cil: String,
    val barva: Long,            // ARGB
    val barvaTextu: Long,       // ARGB
    val nizkopodlazni: Boolean,
    val odjezdSec: Int,         // sekundy od dnešní půlnoci
    val tripId: Long,
    val uzel: Long,             // číslo zastávky (U1217 -> 1217)
    val depRaw: Int,            // čas odjezdu tak, jak je v jízdním řádu spoje
    val linkaId: String?,       // pro párování s živými daty
    val spoj: Int?,
    val lat: Double,            // poloha sloupku
    val lon: Double
)

// Jízdní řád v telefonu: hotová databáze, kterou vyrábí GitHub Actions (repo DPMB-Routes,
// skript jizdni_rad.py) a appka ji jen stáhne a otevře pro čtení.
//
// Úsporný formát: místo řádku za každý odjezd (přes milion řádků) jsou v ní VZORY JÍZD –
// posloupnosti zastávek s posunem od výjezdu spoje. Odjezd ze zastávky = výjezd spoje + posun.
//   vzory(vzor, data)  data = pro každou zastávku v pořadí jízdy: uzel, sloupek, posun, nástup
//   uzly(node, data)   data = pro každou zastávku vzoru v uzlu, kde se nastupuje: vzor, pořadí, sloupek, posun
//   (čísla jsou varint, posun v jednotkách meta.jednotka sekund)
class Databaze private constructor(val soubor: String, private val db: SQLiteDatabase) {

    companion object {
        /** Sloupky stejného názvu blíž než tato vzdálenost se na oddálené mapě sloučí. */
        private const val VZDALENOST_STANICE_M = 500.0

        /** Formát databáze, kterému appka rozumí (meta.format). */
        const val FORMAT = 1
        val SOUBORY = listOf("jizdni_rad.db", "jizdni_rad_a.db", "jizdni_rad_b.db")

        @Volatile
        private var instance: Databaze? = null

        /** Databáze, ze které appka právě čte odjezdy (výjimka, když ještě není stažená). */
        fun get(ctx: Context): Databaze = instance ?: synchronized(this) {
            instance ?: run {
                val app = ctx.applicationContext
                val soubor = Uloziste.souborJR(app)
                val cesta = app.getDatabasePath(soubor)
                if (!cesta.exists()) throw IllegalStateException("jízdní řád není stažený")
                otevri(cesta).also {
                    instance = it
                    smazatStare(app)
                }
            }
        }

        /** Otevře soubor jen pro čtení a ověří, že je to jízdní řád ve známém formátu. */
        fun otevri(cesta: File): Databaze {
            val db = SQLiteDatabase.openDatabase(
                cesta.path, null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            )
            try {
                val format = db.rawQuery("SELECT v FROM meta WHERE k='format'", null)
                    .use { c -> if (c.moveToFirst()) c.getString(0).toIntOrNull() else null }
                if (format != FORMAT) throw IllegalStateException("neznámý formát jízdního řádu ($format)")
            } catch (e: Exception) {
                db.close()
                throw e
            }
            return Databaze(cesta.name, db)
        }

        /** Soubor, do kterého se stáhne nový jízdní řád (ten, který appka zrovna nepoužívá). */
        fun souborProNovy(ctx: Context): File {
            val app = ctx.applicationContext
            val jmeno = if (Uloziste.souborJR(app) == "jizdni_rad_a.db") "jizdni_rad_b.db" else "jizdni_rad_a.db"
            return app.getDatabasePath(jmeno)
        }

        /** Přepne appku na nový jízdní řád; starý za chvíli zavře a smaže. */
        fun prepnout(ctx: Context, nova: Databaze) {
            val app = ctx.applicationContext
            val stara = synchronized(this) {
                val s = instance
                instance = nova
                s
            }
            Uloziste.nastavSouborJR(app, nova.soubor)
            if (stara == null) {
                smazatStare(app)
            } else if (stara.soubor != nova.soubor) {
                // 15 s počkáme, ať doběhnou případné rozjeté dotazy do staré databáze
                Thread {
                    Thread.sleep(15_000)
                    try { stara.db.close() } catch (_: Exception) { }
                    app.deleteDatabase(stara.soubor)
                }.start()
            }
        }

        /**
         * Smaže soubory jízdního řádu, které appka nepoužívá (starý po přepnutí, starý formát,
         * zbytek nedokončeného stažení). Stahuje se do dočasného souboru, takže nic rozpracovaného nesmaže.
         */
        private fun smazatStare(app: Context) {
            val pouzivany = Uloziste.souborJR(app)
            SOUBORY.filter { it != pouzivany }.forEach { app.deleteDatabase(it) }
        }
    }

    private val readableDatabase get() = db

    // ---------- meta ----------
    private val meta: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        db.rawQuery("SELECT k, v FROM meta", null).use { c -> while (c.moveToNext()) m[c.getString(0)] = c.getString(1) }
        m
    }
    private val jednotka: Int by lazy { meta["jednotka"]?.toIntOrNull() ?: 1 }

    private fun datum(hodnota: String?): LocalDate? = hodnota?.let {
        runCatching { LocalDate.parse(it, DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull()
    }

    /** Poslední den, pro který jízdní řád obsahuje spoje (nebo null). */
    fun platiDo(): LocalDate? = datum(meta["plati_do"])

    /** Den, kdy server jízdní řád vyrobil. */
    fun vydano(): LocalDate? = datum(meta["den"])

    // ---------- vzory jízd (dekódování) ----------
    // varint: 7 bitů na bajt, nejvyšší bit = číslo pokračuje
    private fun dekoduj(data: ByteArray): IntArray {
        val out = IntArray(data.size)
        var n = 0
        var x = 0
        var posun = 0
        for (b in data) {
            x = x or ((b.toInt() and 0x7F) shl posun)
            if (b.toInt() and 0x80 == 0) {
                out[n++] = x
                x = 0
                posun = 0
            } else {
                posun += 7
            }
        }
        return out.copyOf(n)
    }

    private val cacheVzoru = LruCache<Int, IntArray>(400)
    private val cacheUzlu = LruCache<Long, IntArray>(200)

    /** Zastávky vzoru po čtveřicích: uzel, sloupek, posun (s), nástup (0/1). */
    private fun vzor(vzor: Int): IntArray {
        cacheVzoru.get(vzor)?.let { return it }
        val v = db.rawQuery("SELECT data FROM vzory WHERE vzor=?", arrayOf(vzor.toString()))
            .use { c -> if (c.moveToFirst()) dekoduj(c.getBlob(0)) else IntArray(0) }
        for (i in 2 until v.size step 4) v[i] *= jednotka
        cacheVzoru.put(vzor, v)
        return v
    }

    /** Nástupní místa uzlu po čtveřicích: vzor, pořadí, sloupek, posun (s). */
    private fun uzel(uzel: Long): IntArray {
        cacheUzlu.get(uzel)?.let { return it }
        val v = db.rawQuery("SELECT data FROM uzly WHERE node=?", arrayOf(uzel.toString()))
            .use { c -> if (c.moveToFirst()) dekoduj(c.getBlob(0)) else IntArray(0) }
        for (i in 3 until v.size step 4) v[i] *= jednotka
        cacheUzlu.put(uzel, v)
        return v
    }

    /** Vzor a výjezd spoje. */
    private fun vzorSpoje(tripId: Long): Pair<Int, Int>? = db.rawQuery(
        "SELECT vzor, start FROM trips WHERE trip_id=?", arrayOf(tripId.toString())
    ).use { c -> if (c.moveToFirst()) c.getInt(0) to c.getInt(1) else null }

    /** Tabulka (node, vzor, zast, posun) pro SQL: nástupní místa daných uzlů. */
    private fun tabulkaUzlu(nody: List<Long>): String? {
        val sb = StringBuilder()
        for (n in nody) {
            val u = uzel(n)
            for (i in u.indices step 4) {
                if (sb.isNotEmpty()) sb.append(',')
                sb.append('(').append(n).append(',').append(u[i]).append(',')
                    .append(u[i + 2]).append(',').append(u[i + 3]).append(')')
            }
        }
        return if (sb.isEmpty()) null else "WITH u(node, vzor, zast, posun) AS (VALUES $sb) "
    }

    // ---------- Vyhledávání zastávek ----------
    fun hledej(dotazBezDiakritiky: String): List<String> {
        val q = dotazBezDiakritiky.replace("%", "").replace("_", "")
        val vysledek = mutableListOf<String>()
        readableDatabase.rawQuery(
            "SELECT name FROM stops WHERE norm LIKE ? GROUP BY name " +
                "ORDER BY (norm LIKE ?) DESC, name LIMIT 60",
            arrayOf("%$q%", "$q%")
        ).use { c -> while (c.moveToNext()) vysledek.add(c.getString(0)) }
        return vysledek
    }

    private fun uzly(nazev: String): List<Long> {
        val l = mutableListOf<Long>()
        readableDatabase.rawQuery("SELECT DISTINCT node FROM stops WHERE name=?", arrayOf(nazev))
            .use { c -> while (c.moveToNext()) l.add(c.getLong(0)) }
        return l
    }

    // ---------- Které spoje jedou v daný den ----------
    private fun aktivniSluzby(datum: LocalDate): Set<Int> {
        val d = datum.format(DateTimeFormatter.BASIC_ISO_DATE)
        val denVTydnu = datum.dayOfWeek.value - 1 // 0 = pondělí
        val sluzby = mutableSetOf<Int>()
        readableDatabase.rawQuery(
            "SELECT service, dny FROM calendar WHERE od_d<=? AND do_d>=?", arrayOf(d, d)
        ).use { c ->
            while (c.moveToNext()) {
                if (c.getString(1).getOrNull(denVTydnu) == '1') sluzby.add(c.getInt(0))
            }
        }
        readableDatabase.rawQuery(
            "SELECT service, typ FROM calendar_dates WHERE d=?", arrayOf(d)
        ).use { c ->
            while (c.moveToNext()) {
                if (c.getInt(1) == 1) sluzby.add(c.getInt(0)) else sluzby.remove(c.getInt(0))
            }
        }
        return sluzby
    }

    // ---------- Odjezdy ze zastávky (všechny sloupky) ----------
    fun odjezdy(nazev: String, ted: LocalDateTime, oknoSec: Int = 2 * 3600): List<OdjezdJR> {
        val nody = uzly(nazev)
        if (nody.isEmpty()) return emptyList()
        val tabulka = tabulkaUzlu(nody) ?: return emptyList()
        val tedSec = ted.toLocalTime().toSecondOfDay()
        val vysledek = mutableListOf<OdjezdJR>()

        // posun = 0 pro dnešní spoje, 86400 pro včerejší spoje jedoucí po půlnoci (čas 24:xx, 25:xx)
        fun dotaz(datum: LocalDate, posun: Int) {
            val sluzby = aktivniSluzby(datum)
            if (sluzby.isEmpty()) return
            // i spoje až 90 min staré – můžou mít velké zpoždění (živá data je pak posunou)
            val od = tedSec + posun - 90 * 60
            val doCasu = tedSec + posun + oknoSec
            // spoje vzorů, které v uzlech staví, s odjezdem (výjezd + posun) v daném okně
            val sql = tabulka + """
                SELECT 'U' || u.node || 'Z' || u.zast, r.short, ci.text, r.color, r.text_color,
                       t.wheelchair, t.start + u.posun, t.trip_id, u.node, t.linka, t.spoj, s.lat, s.lon
                FROM u
                JOIN trips t ON t.vzor = u.vzor AND t.start BETWEEN $od - u.posun AND $doCasu - u.posun
                JOIN routes r ON r.id = t.route
                JOIN cile ci ON ci.id = t.cil
                LEFT JOIN stops s ON s.stop_id = 'U' || u.node || 'Z' || u.zast
                WHERE t.service IN (${sluzby.joinToString(",")})
            """.trimIndent()
            readableDatabase.rawQuery(sql, null).use { c ->
                while (c.moveToNext()) {
                    vysledek.add(
                        OdjezdJR(
                            sloupek = c.getString(0),
                            linka = c.getString(1),
                            cil = c.getString(2),
                            barva = upravBarvu(c.getLong(3)),
                            barvaTextu = c.getLong(4),
                            nizkopodlazni = c.getInt(5) == 1,
                            odjezdSec = c.getInt(6) - posun,
                            tripId = c.getLong(7),
                            uzel = c.getLong(8),
                            depRaw = c.getInt(6),
                            linkaId = if (c.isNull(9)) null else c.getString(9),
                            spoj = if (c.isNull(10)) null else c.getInt(10),
                            lat = if (c.isNull(11)) 0.0 else c.getDouble(11),
                            lon = if (c.isNull(12)) 0.0 else c.getDouble(12)
                        )
                    )
                }
            }
        }

        dotaz(ted.toLocalDate(), 0)
        dotaz(ted.toLocalDate().minusDays(1), 86400)
        return vysledek.sortedBy { it.odjezdSec }
    }

    private val cacheSouradnic = java.util.concurrent.ConcurrentHashMap<Long, List<Pair<Double, Double>>>()

    /** Souřadnice všech sloupků zastávky (uzlu). */
    fun souradniceUzlu(uzel: Long): List<Pair<Double, Double>> = cacheSouradnic.getOrPut(uzel) {
        val l = mutableListOf<Pair<Double, Double>>()
        readableDatabase.rawQuery("SELECT lat, lon FROM stops WHERE node=?", arrayOf(uzel.toString()))
            .use { c -> while (c.moveToNext()) l.add(c.getDouble(0) to c.getDouble(1)) }
        l
    }

    private val cacheZacatku = java.util.concurrent.ConcurrentHashMap<Long, Pair<Int, Long>>()

    /** Výchozí zastávka spoje: (plánovaný odjezd, uzel), nebo null. */
    fun zacatekSpoje(tripId: Long): Pair<Int, Long>? {
        cacheZacatku[tripId]?.let { return it }
        val (vz, start) = vzorSpoje(tripId) ?: return null
        val v = vzor(vz)
        for (i in v.indices step 4) {
            if (v[i + 3] == 1) {
                val z = (start + v[i + 2]) to v[i].toLong()
                cacheZacatku[tripId] = z
                return z
            }
        }
        return null
    }

    private val cacheNazvu = java.util.concurrent.ConcurrentHashMap<Long, String>()
    private val cacheSpoju = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** Název zastávky podle čísla uzlu (U1343 -> "ARENA BRNO"). */
    fun nazevUzlu(uzel: Long): String? {
        cacheNazvu[uzel]?.let { return it }
        val n = readableDatabase.rawQuery("SELECT name FROM stops WHERE node=? LIMIT 1", arrayOf(uzel.toString()))
            .use { c -> if (c.moveToFirst()) c.getString(0) else null }
        if (n != null) cacheNazvu[uzel] = n
        return n
    }

    /** Je spoj (linka/číslo) v jízdním řádu? Mimořádné spoje (zátahy, akce) v něm nejsou. */
    fun spojExistuje(linkaId: String, spoj: Int): Boolean = cacheSpoju.getOrPut("$linkaId/$spoj") {
        readableDatabase.rawQuery(
            "SELECT 1 FROM trips WHERE linka=? AND spoj=? LIMIT 1", arrayOf(linkaId, spoj.toString())
        ).use { it.moveToFirst() }
    }

    /** Všechny sloupky zastávek s polohou (pro mapu): (stop_id, lat, lon). */
    fun vsechnySloupky(): List<Triple<String, Double, Double>> {
        val l = ArrayList<Triple<String, Double, Double>>(12_000)
        readableDatabase.rawQuery(
            "SELECT stop_id, lat, lon FROM stops WHERE stop_id LIKE 'U%Z%' AND lat <> 0", null
        ).use { c -> while (c.moveToNext()) l += Triple(c.getString(0), c.getDouble(1), c.getDouble(2)) }
        return l
    }

    /** Údaje o sloupku pro bublinu na mapě: název, popis směru, zóna a linky, které tu staví. */
    fun infoZastavky(ctx: Context, stopId: String): InfoZastavky? {
        val uzel = stopId.substringAfter('U').substringBefore('Z').toLongOrNull() ?: return null
        val zast = stopId.substringAfter('Z').toIntOrNull() ?: return null
        val (nazev, zona) = readableDatabase.rawQuery(
            "SELECT name, zona FROM stops WHERE stop_id=?", arrayOf(stopId)
        ).use { c -> if (c.moveToFirst()) (c.getString(0) ?: "") to (c.getString(1) ?: "") else null } ?: return null

        val popis = runCatching { popisySloupku(ctx, nazev)[stopId] }.getOrNull()
        return InfoZastavky(nazev, popis, zona, linkySloupku(listOf(uzel to zast)))
    }

    /** Linky, které staví na daných sloupcích (uzel, sloupek), seřazené jako v původní appce. */
    private fun linkySloupku(sloupky: Collection<Pair<Long, Int>>): List<Triple<String, Long, Long>> {
        val vzory = HashSet<Int>()
        for ((n, z) in sloupky) {
            val u = uzel(n)
            for (i in u.indices step 4) if (u[i + 2] == z) vzory += u[i]
        }
        if (vzory.isEmpty()) return emptyList()
        val linky = ArrayList<Triple<String, Long, Long>>()
        readableDatabase.rawQuery(
            """
            SELECT DISTINCT r.short, r.color, r.text_color
            FROM trips t JOIN routes r ON r.id = t.route
            WHERE t.vzor IN (${vzory.joinToString(",")})
            """.trimIndent(), null
        ).use { c ->
            while (c.moveToNext()) linky += Triple(c.getString(0), upravBarvu(c.getLong(1)), c.getLong(2))
        }
        // řazení jako v původní appce: čísla vzestupně, pak písmena (N92, S3…)
        return linky.distinctBy { it.first }.sortedWith(
            compareBy<Triple<String, Long, Long>> { if (it.first.toIntOrNull() != null) 0 else 1 }
                .thenBy { it.first.toIntOrNull() ?: 0 }
                .thenBy { it.first.takeWhile { ch -> !ch.isDigit() } }
                .thenBy { it.first.filter { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        )
    }

    // ---------- Sloučené zastávky (stanice) pro oddálenou mapu ----------
    // Sloupky se stejným názvem se při oddálení ukážou jako jedna ikona uprostřed.
    // Sloupky stejného názvu, které jsou od sebe daleko, se nesloučí (ikona by byla uprostřed ničeho).

    /** Stanice pro mapu: (název, lat, lon) – jedna za každou skupinu blízkých sloupků se stejným názvem. */
    fun vsechnyStanice(): List<Triple<String, Double, Double>> {
        class Skupina(var lat: Double, var lon: Double, var n: Int)
        val vysledek = ArrayList<Triple<String, Double, Double>>(6_000)
        var nazev: String? = null
        val skupiny = ArrayList<Skupina>()
        fun uzavri() {
            val jm = nazev ?: return
            skupiny.forEach { vysledek += Triple(jm, it.lat, it.lon) }
            skupiny.clear()
        }
        readableDatabase.rawQuery(
            "SELECT name, lat, lon FROM stops WHERE stop_id LIKE 'U%Z%' AND lat <> 0 ORDER BY name", null
        ).use { c ->
            while (c.moveToNext()) {
                val jm = c.getString(0) ?: continue
                if (jm != nazev) { uzavri(); nazev = jm }
                val lat = c.getDouble(1)
                val lon = c.getDouble(2)
                // přidá se ke skupině, jejíž střed je blízko; jinak založí novou
                val sk = skupiny.firstOrNull { vzdalenostM(it.lat, it.lon, lat, lon) < VZDALENOST_STANICE_M }
                if (sk == null) {
                    skupiny += Skupina(lat, lon, 1)
                } else {
                    sk.lat = (sk.lat * sk.n + lat) / (sk.n + 1)
                    sk.lon = (sk.lon * sk.n + lon) / (sk.n + 1)
                    sk.n++
                }
            }
        }
        uzavri()
        return vysledek
    }

    /** Bublina sloučené zastávky: název, zóna a linky ze všech jejích sloupků (bez směru). */
    fun infoStanice(nazev: String, lat: Double, lon: Double): InfoZastavky? {
        val sloupky = ArrayList<Pair<Long, Int>>()
        val zony = LinkedHashSet<String>()
        readableDatabase.rawQuery(
            "SELECT stop_id, lat, lon, zona FROM stops WHERE name=? AND stop_id LIKE 'U%Z%'", arrayOf(nazev)
        ).use { c ->
            while (c.moveToNext()) {
                // jen sloupky této skupiny (stejně pojmenovaná zastávka jinde se nepočítá)
                if (vzdalenostM(lat, lon, c.getDouble(1), c.getDouble(2)) > VZDALENOST_STANICE_M) continue
                val id = c.getString(0)
                val u = id.substringAfter('U').substringBefore('Z').toLongOrNull() ?: continue
                val z = id.substringAfter('Z').toIntOrNull() ?: continue
                sloupky += u to z
                c.getString(3)?.takeIf { it.isNotEmpty() }?.let { zony += it }
            }
        }
        if (sloupky.isEmpty()) return null
        return InfoZastavky(nazev, null, zony.joinToString(", "), linkySloupku(sloupky))
    }

    private fun vzdalenostM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = (lat2 - lat1) * 111_320.0
        val dLon = (lon2 - lon1) * 111_320.0 * kotlin.math.cos(Math.toRadians(lat1))
        return kotlin.math.sqrt(dLat * dLat + dLon * dLon)
    }

    /** Cílová zastávka spoje tak, jak je v jízdním řádu ("Soběšice, Klarisky"). */
    fun cilSpoje(tripId: Long): String? = readableDatabase.rawQuery(
        "SELECT ci.text FROM trips t JOIN cile ci ON ci.id = t.cil WHERE t.trip_id=?", arrayOf(tripId.toString())
    ).use { c -> if (c.moveToFirst()) c.getString(0) else null }

    /** Spoj (linka z živých dat + číslo spoje) -> trip_id platný v daný den. */
    fun tripProSpoj(linkaId: String, spoj: Int, datum: LocalDate): Long? {
        val kandidati = mutableListOf<Long>()
        val sluzbyKandidatu = mutableListOf<Int>()
        readableDatabase.rawQuery(
            "SELECT trip_id, service FROM trips WHERE linka=? AND spoj=?", arrayOf(linkaId, spoj.toString())
        ).use { c ->
            while (c.moveToNext()) {
                kandidati.add(c.getLong(0))
                sluzbyKandidatu.add(c.getInt(1))
            }
        }
        if (kandidati.size <= 1) return kandidati.firstOrNull()
        val sluzby = aktivniSluzby(datum)
        kandidati.indices.firstOrNull { sluzbyKandidatu[it] in sluzby }?.let { return kandidati[it] }
        return kandidati.first()
    }

    /** Všechny zastávky spoje v pořadí jízdy (s polohou a plánovaným časem), včetně konečné. */
    fun zastavkySpoje(tripId: Long): List<ZastavkaSpoje> {
        val (vz, start) = vzorSpoje(tripId) ?: return emptyList()
        val v = vzor(vz)
        if (v.isEmpty()) return emptyList()
        // názvy a polohy sloupků jedním dotazem
        val idcka = (v.indices step 4).map { "'U${v[it]}Z${v[it + 1]}'" }.distinct()
        data class Sloupek(val nazev: String, val lat: Double, val lon: Double, val zona: String)
        val sloupky = HashMap<String, Sloupek>()
        readableDatabase.rawQuery(
            "SELECT stop_id, name, lat, lon, zona FROM stops WHERE stop_id IN (${idcka.joinToString(",")})", null
        ).use { c ->
            while (c.moveToNext()) {
                sloupky[c.getString(0)] = Sloupek(c.getString(1) ?: "", c.getDouble(2), c.getDouble(3), c.getString(4) ?: "")
            }
        }
        val l = ArrayList<ZastavkaSpoje>(v.size / 4)
        for (i in v.indices step 4) {
            val s = sloupky["U${v[i]}Z${v[i + 1]}"] ?: continue
            l.add(ZastavkaSpoje(v[i].toLong(), start + v[i + 2], s.nazev, s.lat, s.lon, s.zona, v[i + 1]))
        }
        return l
    }

    /** Linky pro mapu: číslo linky z živých dat (LineID) -> (typ, barva, barva textu). */
    fun linkyProMapu(): Map<String, Triple<Int, Long, Long>> {
        val vysledek = HashMap<String, Triple<Int, Long, Long>>()
        readableDatabase.rawQuery("SELECT route_id, typ, color, text_color FROM routes", null).use { c ->
            while (c.moveToNext()) {
                // route_id "L104D99" -> LineID "104"
                val id = c.getString(0).removePrefix("L").substringBefore('D')
                vysledek.putIfAbsent(id, Triple(c.getInt(1), upravBarvu(c.getLong(2)), c.getLong(3)))
            }
        }
        return vysledek
    }

    private val cacheBarev = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Long>>()

    /** Barva linky z jízdního řádu (pozadí, text), nebo null. */
    fun barvaLinkyJR(linka: String): Pair<Long, Long>? {
        cacheBarev[linka]?.let { return it }
        val b = readableDatabase.rawQuery(
            "SELECT color, text_color FROM routes WHERE short=? LIMIT 1", arrayOf(linka)
        ).use { c -> if (c.moveToFirst()) upravBarvu(c.getLong(0)) to c.getLong(1) else null }
        if (b != null) cacheBarev[linka] = b
        return b
    }

    /** Plánovaný čas spoje v dané zastávce (uzlu), nebo null když tam nestaví. */
    fun planovanyOdjezd(tripId: Long, uzel: Long): Int? {
        val (vz, start) = vzorSpoje(tripId) ?: return null
        val v = vzor(vz)
        for (i in v.indices step 4) {
            if (v[i].toLong() == uzel && v[i + 3] == 1) return start + v[i + 2]
        }
        return null
    }

    // ---------- Popisky sloupků, např. "Tram › Ečerova, Rakovecká" ----------
    fun popisySloupku(ctx: Context, nazev: String): Map<String, String> {
        val nody = uzly(nazev)
        if (nody.isEmpty()) return emptyMap()
        val tabulka = tabulkaUzlu(nody) ?: return emptyMap()
        data class Radek(val typ: Int, val cil: String, val pocet: Int)

        val podleSloupku = mutableMapOf<String, MutableList<Radek>>()
        readableDatabase.rawQuery(
            tabulka + """
            SELECT 'U' || u.node || 'Z' || u.zast, r.typ, ci.text, COUNT(*)
            FROM u
            JOIN trips t ON t.vzor = u.vzor
            JOIN routes r ON r.id = t.route
            JOIN cile ci ON ci.id = t.cil
            GROUP BY u.node, u.zast, r.typ, t.cil
            """.trimIndent(), null
        ).use { c ->
            while (c.moveToNext()) {
                podleSloupku.getOrPut(c.getString(0)) { mutableListOf() }
                    .add(Radek(c.getInt(1), c.getString(2), c.getInt(3)))
            }
        }

        return podleSloupku.mapValues { (_, radky) ->
            val typ = radky.groupBy { it.typ }
                .maxByOrNull { (_, l) -> l.sumOf { it.pocet } }?.key ?: 3
            val nazevTypu = ctx.getString(
                when (typ) {
                    0 -> R.string.kind_tram
                    800, 11 -> R.string.kind_trolleybus
                    2 -> R.string.kind_train
                    else -> R.string.kind_bus
                }
            )
            val cile = radky.groupBy { it.cil }
                .map { (cil, l) -> cil to l.sumOf { it.pocet } }
                .sortedByDescending { it.second }
                .take(2)
                .joinToString(", ") { it.first }
            "$nazevTypu › $cile"
        }
    }
}
