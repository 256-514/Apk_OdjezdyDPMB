package cz.odjezdy.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.sqrt

// Jeden vůz z živého proudu KORDIS JMK
data class Vuz(
    val id: Int,              // evidenční číslo vozu
    val linkaId: String,      // číslo linky v jízdním řádu (u vlaků jiné než název, S3 = 130)
    val linka: String,        // název linky (4, S3, N89…)
    val spoj: Int,            // číslo spoje (RouteID)
    val kurz: String,
    val lat: Double,
    val lon: Double,
    val smer: Double,         // azimut ve stupních, NaN = neznámý
    val zpozdeniMin: Double,
    val posledniZastavka: Long, // uzel poslední projeté zastávky (U1257 -> 1257)
    val konecna: Long,
    val nizkopodlazni: Boolean,
    val typ: Int,
    val prijato: Long,        // kdy jsme zprávu dostali (ms)
    val casDat: Long,         // TimeUpdated z proudu (ms)
    val posunM: Double?,      // o kolik se vůz posunul od minulé polohy (null = nevíme)
    val predLat: Double? = null, // minulá poloha (kvůli směru jízdy)
    val predLon: Double? = null
) {
    /** Přibližuje se vůz k danému bodu (od minulé polohy aspoň o 20 m)? */
    fun priblizujeSe(lat: Double, lon: Double): Boolean {
        val pl = predLat ?: return false
        val po = predLon ?: return false
        return vzdalenostM(pl, po, lat, lon) - vzdalenostM(this.lat, this.lon, lat, lon) > 20.0
    }
}

// Živé polohy vozidel přes WebSocket (data.brno.cz, © KORDIS JMK, CC BY 4.0)
object ZivaData {
    private const val URL_WS =
        "wss://gis.brno.cz/geoevent/ws/services/Kordis_stream/StreamServer/subscribe"
    private const val ZASTARALE_MS = 3 * 60_000L

    private val klient = OkHttpClient.Builder()
        .pingInterval(25, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var ws: WebSocket? = null
    private var pokusJob: Job? = null

    @Volatile
    private var chciPripojeni = false

    @Volatile
    var posledniZprava = 0L
        private set

    /** Kdy jsme se začali připojovat (kvůli hlášce "Připojuji…" místo varování). */
    @Volatile
    var pripojovaniOd = 0L
        private set

    val podleId = ConcurrentHashMap<Int, Vuz>()
    private val podleSpoje = ConcurrentHashMap<String, Vuz>() // "linkaId/spoj"

    /** Právě se připojujeme a data ještě nepřišla (prvních 30 s)? */
    fun pripojujeSe(): Boolean =
        !maCerstvaData() && System.currentTimeMillis() - pripojovaniOd < 30_000

    /** Máme čerstvá data (zpráva za poslední minutu a půl)? */
    fun maCerstvaData(): Boolean = System.currentTimeMillis() - posledniZprava < 90_000

    /** Všechny vozy s čerstvými daty. */
    fun cerstveVozy(): List<Vuz> {
        val ted = System.currentTimeMillis()
        return podleId.values.filter { ted - it.prijato < ZASTARALE_MS }
    }

    fun vuzProSpoj(linkaId: String, spoj: Int): Vuz? =
        podleSpoje["$linkaId/$spoj"]?.takeIf { System.currentTimeMillis() - it.prijato < ZASTARALE_MS }

    // ---------- připojení ----------
    @Synchronized
    fun spustit() {
        if (chciPripojeni) return
        chciPripojeni = true
        pripojovaniOd = System.currentTimeMillis()
        pripoj()
    }

    @Synchronized
    fun zastavit() {
        chciPripojeni = false
        pokusJob?.cancel()
        ws?.close(1000, null)
        ws = null
    }

    /** Při ručním obnovení: když nejsou čerstvá data, připoj se hned znovu. */
    @Synchronized
    fun obnovit() {
        if (!chciPripojeni || maCerstvaData()) return
        pokusJob?.cancel()
        ws?.cancel()
        pripojovaniOd = System.currentTimeMillis()
        pripoj()
    }

    @Synchronized
    private fun pripoj() {
        val pozadavek = Request.Builder().url(URL_WS).build()
        ws = klient.newWebSocket(pozadavek, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (webSocket === ws) zpracuj(text)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (webSocket === ws) znovuZaChvili()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (webSocket === ws) znovuZaChvili()
            }
        })
    }

    @Synchronized
    private fun znovuZaChvili() {
        if (!chciPripojeni) return
        pokusJob?.cancel()
        pokusJob = scope.launch {
            delay(5_000)
            if (chciPripojeni) pripoj()
        }
    }

    // ---------- zpracování zpráv ----------
    private fun zpracuj(text: String) {
        try {
            val t = text.trim()
            if (t.startsWith("[")) {
                val pole = JSONArray(t)
                for (i in 0 until pole.length()) zpracujVuz(pole.getJSONObject(i))
            } else {
                zpracujVuz(JSONObject(t))
            }
            posledniZprava = System.currentTimeMillis()
        } catch (_: Exception) {
            // neznámá zpráva – ignorujeme
        }
    }

    private fun zpracujVuz(o: JSONObject) {
        val a = o.optJSONObject("attributes") ?: return
        val id = a.optInt("ID", -1)
        if (id < 0) return
        val predchozi = podleId[id]

        if (a.optString("IsInactive") == "true") {
            podleId.remove(id)
            predchozi?.let { podleSpoje.remove("${it.linkaId}/${it.spoj}", it) }
            return
        }

        val zpozdeni = a.optDouble("Delay", 0.0).let { if (it.isNaN()) 0.0 else it }
        val v = Vuz(
            id = id,
            linkaId = a.optInt("LineID", -1).toString(),
            linka = a.optString("LineName"),
            spoj = a.optInt("RouteID", -1),
            kurz = a.optString("Course"),
            lat = a.optDouble("Lat", 0.0),
            lon = a.optDouble("Lng", 0.0),
            smer = a.optDouble("Bearing", Double.NaN), // NaN = směr neznámý (na mapě kolečko)
            zpozdeniMin = zpozdeni,
            posledniZastavka = a.optLong("LastStopID", -1L),
            konecna = a.optLong("FinalStopID", -1L),
            nizkopodlazni = a.optString("LF") == "true",
            typ = a.optInt("VType", -1),
            prijato = System.currentTimeMillis(),
            casDat = a.optLong("TimeUpdated", 0L),
            posunM = null
        ).let { novy ->
            // pohyb počítáme jen při nové poloze (stejná TimeUpdated = opakovaná zpráva)
            when {
                predchozi == null -> novy
                predchozi.casDat == novy.casDat -> novy.copy(
                    posunM = predchozi.posunM, predLat = predchozi.predLat, predLon = predchozi.predLon
                )
                else -> novy.copy(
                    posunM = vzdalenostM(predchozi.lat, predchozi.lon, novy.lat, novy.lon),
                    predLat = predchozi.lat, predLon = predchozi.lon
                )
            }
        }

        // vůz přešel na jiný spoj => starý záznam spoje smažeme
        if (predchozi != null && (predchozi.linkaId != v.linkaId || predchozi.spoj != v.spoj)) {
            podleSpoje.remove("${predchozi.linkaId}/${predchozi.spoj}", predchozi)
        }
        podleId[id] = v
        podleSpoje["${v.linkaId}/${v.spoj}"] = v
    }
}

// ---------- Spojení jízdního řádu s živými daty ----------

data class OdjezdZivy(
    val jr: OdjezdJR,
    val odjezdSec: Int,        // očekávaný odjezd (sekundy od dnešní půlnoci)
    val nizkopodlazni: Boolean,
    val naZastavce: Boolean,   // vůz právě stojí v zastávce
    val zivy: Boolean,         // máme pro spoj živá data
    val ladeni: String? = null, // podrobnosti výpočtu pro ladicí režim
    val vuzId: Int? = null      // vůz, který spoj jede (kvůli otevření na mapě)
)

/** Vzdálenost dvou bodů v metrech (na krátké vzdálenosti stačí rovinný přepočet). */
fun vzdalenostM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val dy = (lat2 - lat1) * 111_320.0
    val dx = (lon2 - lon1) * 111_320.0 * cos(Math.toRadians((lat1 + lat2) / 2))
    return sqrt(dx * dx + dy * dy)
}

/** Polovina minuty: proud zpoždění usekává dolů, průměrná skutečnost je o 30 s vyšší. */
private const val STRED_MINUTY_SEC = 30.0

private fun hhmm(sec: Int): String = "%d:%02d".format((sec / 3600) % 24, (sec / 60) % 60)

private fun minSec(sec: Double): String {
    val s = sec.toInt()
    val znak = if (s < 0) "−" else "+"
    return "$znak${kotlin.math.abs(s) / 60}:%02d".format(kotlin.math.abs(s) % 60)
}

/**
 * Projde odjezdy podle jízdního řádu a doplní živá data.
 *
 * Pravidla:
 *  1. Spoj, který vůz už projel, vynechá.
 *  2. Spoj, který ještě nevyjel z výchozí zastávky: zpoždění z předchozí jízdy se ignoruje,
 *     pozdě je jen o tolik, o kolik už měl z výchozí vyjet.
 *  3. Na trase se použije hlášené zpoždění. Náskok (proud ho hlásí jako 0) se odhadne
 *     z času odjezdu z poslední zastávky, nejvýš 3 min a jen když vůz v té zastávce nestojí.
 *  4. "**" = vůz je u naší zastávky a stojí (mezi posledními polohami se skoro nepohnul).
 */
fun spojSZivymiDaty(
    db: Databaze,
    odjezdy: List<OdjezdJR>,
    tedSec: Int,
    sLadenim: Boolean = false
): List<OdjezdZivy> {
    val vysledek = ArrayList<OdjezdZivy>()

    for (o in odjezdy) {
        val linkaId = o.linkaId
        val spoj = o.spoj
        val v = if (linkaId != null && spoj != null) ZivaData.vuzProSpoj(linkaId, spoj) else null

        if (v == null) {
            // bez živých dat: čistě jízdní řád
            if (o.odjezdSec >= tedSec - 30) {
                vysledek.add(
                    OdjezdZivy(
                        o, o.odjezdSec, o.nizkopodlazni, naZastavce = false, zivy = false,
                        ladeni = if (sLadenim) "plán ${hhmm(o.depRaw)} · bez živých dat" else null
                    )
                )
            }
            continue
        }

        // "teď" v čase služebního dne spoje (spoje po půlnoci mají časy 24:xx)
        val tedRaw = tedSec + (o.depRaw - o.odjezdSec)
        val start = db.zacatekSpoje(o.tripId)               // (odjezd, uzel) výchozí zastávky
        val nahlaseno = maxOf(0.0, v.zpozdeniMin) * 60       // proud hlásí jen celé minuty a nikdy záporné
        val vzdalenostOdNas = vzdalenostM(v.lat, v.lon, o.lat, o.lon)
        val stoji = v.posunM?.let { it < 20.0 } ?: true      // neznámý pohyb = bereme jako stojící
        val jsmeVychozi = start != null && start.second == o.uzel

        var zpozdeni = 0.0
        var naZastavce = false
        var preskocit = false
        val stav: String

        if (v.posledniZastavka == o.uzel) {
            // vůz je u naší zastávky, nebo z ní právě odjel
            when {
                jsmeVychozi && tedRaw < o.depRaw - 60 -> {
                    stav = "čeká na výchozí"            // čas podle plánu
                }
                vzdalenostOdNas <= 100.0 && stoji -> {
                    naZastavce = true
                    stav = "v zastávce"
                }
                else -> {
                    preskocit = true
                    stav = "odjel"
                }
            }
        } else {
            val depPosledni = db.planovanyOdjezd(o.tripId, v.posledniZastavka)
            val nevyjel = depPosledni == null || (start != null && v.posledniZastavka == start.second)

            if (depPosledni != null && depPosledni > o.depRaw) {
                preskocit = true
                stav = "projel"
            } else if (nevyjel) {
                // spoj ještě nevyjel (nebo vůz dojíždí předchozí jízdu)
                val odjezdZVychozi = start?.first ?: o.depRaw
                zpozdeni = maxOf(0.0, minOf(nahlaseno, (tedRaw - odjezdZVychozi).toDouble()))
                stav = "nevyjel"
            } else {
                // Proud hlásí zpoždění useknuté na celé minuty ("1" = 1:00–1:59),
                // skutečnost je tedy v průměru o půl minuty vyšší.
                // (Odhad z polohy vozu jsme zkoušeli – na delších úsecích byl nepřesný.)
                zpozdeni = nahlaseno + STRED_MINUTY_SEC
                var s = "na trase"
                if (vzdalenostOdNas <= 60.0 && stoji) {
                    naZastavce = true          // už stojí u nás, jen proud nepřepnul poslední zastávku
                    s = "přijel"
                }
                stav = s
            }
        }

        if (preskocit) continue

        val ocekavany = o.odjezdSec + zpozdeni.toInt()
        if (!naZastavce && ocekavany < tedSec - 30) continue

        val ladeni = if (sLadenim) {
            val vekDat = (System.currentTimeMillis() - v.prijato) / 1000
            val pohyb = v.posunM?.let { "${it.toInt()} m" } ?: "?"
            "plán ${hhmm(o.depRaw)} · hlášeno +${v.zpozdeniMin.toInt()} → ${minSec(zpozdeni)} · $stav\n" +
                    "vůz ${v.id} · posl. U${v.posledniZastavka} · od nás ${vzdalenostOdNas.toInt()} m · " +
                    "posun $pohyb · data ${vekDat}s"
        } else null

        vysledek.add(
            OdjezdZivy(
                o,
                if (naZastavce) tedSec else maxOf(ocekavany, tedSec),
                v.nizkopodlazni,
                naZastavce = naZastavce,
                zivy = true,
                ladeni = ladeni,
                vuzId = v.id
            )
        )
    }

    vysledek.addAll(mimoradneSpoje(db, odjezdy, tedSec, sLadenim))
    return vysledek.sortedBy { it.odjezdSec }
}

/**
 * Mimořádné spoje (zátahy do vozovny, posily k akcím – např. "ARENA BRNO"), které v jízdním
 * řádu nejsou, ale vozy jsou v živém proudu. K vozu najdeme běžný spoj stejné linky, který
 * projíždí jeho poslední zastávkou a PAK naší zastávkou – podle něj určíme sloupek a dobu jízdy.
 */
private fun mimoradneSpoje(
    db: Databaze,
    odjezdy: List<OdjezdJR>,
    tedSec: Int,
    sLadenim: Boolean
): List<OdjezdZivy> {
    val linkyZde = odjezdy.map { it.linka }.toSet()
    val vysledek = ArrayList<OdjezdZivy>()

    for (v in ZivaData.cerstveVozy()) {
        if (v.linka !in linkyZde) continue
        if (db.spojExistuje(v.linkaId, v.spoj)) continue      // běžný spoj – ten už je v odjezdech

        // vzorový spoj: (spoj, doba jízdy z poslední zastávky vozu k nám, je cíl vozu na jeho trase?)
        var vzor: OdjezdJR? = null
        var jizdaSec = Int.MAX_VALUE
        var cilNaTrase = false
        var stojiUNas = false
        for (o in odjezdy) {
            if (o.linka != v.linka || v.konecna == o.uzel) continue
            val depCil = db.planovanyOdjezd(o.tripId, v.konecna)
            if (depCil != null && depCil <= o.depRaw) continue    // vůz končí dřív, než dojede k nám

            if (v.posledniZastavka == o.uzel) {
                // vůz je u naší zastávky – zobrazíme ho jen když u našeho sloupku opravdu stojí
                val stoji = v.posunM?.let { it < 20.0 } ?: true
                if (stoji && vzdalenostM(v.lat, v.lon, o.lat, o.lon) <= 100.0) {
                    vzor = o; jizdaSec = 0; cilNaTrase = depCil != null; stojiUNas = true
                    break
                }
                continue
            }

            val depPosledni = db.planovanyOdjezd(o.tripId, v.posledniZastavka) ?: continue
            if (depPosledni >= o.depRaw) continue                 // naše zastávka není před vozem
            val jizda = o.depRaw - depPosledni
            if (jizda < jizdaSec) {
                vzor = o
                jizdaSec = jizda
                cilNaTrase = depCil != null
            }
        }
        val o = vzor ?: continue

        // Cíl mimo běžnou trasu (např. vozovna) => směr z jízdního řádu nepoznáme.
        // Pak musí vůz k nám jet a naše zastávka musí ležet blíž k jeho cíli než vůz sám.
        if (!cilNaTrase && !stojiUNas) {
            val cil = db.souradniceUzlu(v.konecna).firstOrNull() ?: continue
            val nasKCili = vzdalenostM(o.lat, o.lon, cil.first, cil.second)
            val vuzKCili = vzdalenostM(v.lat, v.lon, cil.first, cil.second)
            if (jizdaSec > 20 * 60 || !v.priblizujeSe(o.lat, o.lon) || nasKCili >= vuzKCili) continue
        }

        // Část cesty od poslední zastávky už vůz ujel => zbývající čas podle ujeté vzdálenosti
        var zbyvaSec = jizdaSec.toDouble()
        if (!stojiUNas) {
            val posledni = db.souradniceUzlu(v.posledniZastavka)
                .minByOrNull { (la, lo) -> vzdalenostM(v.lat, v.lon, la, lo) }
            if (posledni != null) {
                val ujeto = vzdalenostM(posledni.first, posledni.second, v.lat, v.lon)
                val zbyva = vzdalenostM(v.lat, v.lon, o.lat, o.lon)
                zbyvaSec = jizdaSec * zbyva / maxOf(1.0, ujeto + zbyva)
            }
            // poloha je pár sekund stará
            val stariDat = (System.currentTimeMillis() - v.prijato) / 1000.0
            zbyvaSec = maxOf(0.0, zbyvaSec - stariDat)
        }

        val nazevCile = db.nazevUzlu(v.konecna) ?: o.cil
        val ladeni = if (sLadenim) {
            "mimořádný spoj ${v.linka}/${v.spoj} → $nazevCile · jízda ${jizdaSec / 60} min, zbývá ${minSec(zbyvaSec)}\n" +
                    "vůz ${v.id} · posl. U${v.posledniZastavka} · cíl ${if (cilNaTrase) "na trase" else "mimo trasu"}" +
                    if (stojiUNas) " · stojí u nás" else ""
        } else null

        vysledek.add(
            OdjezdZivy(
                jr = o.copy(cil = nazevCile),
                odjezdSec = tedSec + zbyvaSec.toInt(),
                nizkopodlazni = v.nizkopodlazni,
                naZastavce = stojiUNas,
                zivy = true,
                ladeni = ladeni,
                vuzId = v.id
            )
        )
    }
    return vysledek
}