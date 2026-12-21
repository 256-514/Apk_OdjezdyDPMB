package cz.odjezdy.app

import android.content.Context

// Trvalé uložení nastavení a oblíbených zastávek v telefonu
object Uloziste {
    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("odjezdy", Context.MODE_PRIVATE)

    private val vychoziOblibene = listOf(
        "Čápkova", "Kolejní", "Konečného náměstí", "Žebětín, hřbitov",
        "Vozovna Komín", "Záhřebská", "Anthropos", "Laštůvkova",
        "Skácelova", "Svratecká", "Rosického náměstí"
    )

    fun oblibene(ctx: Context): List<String> =
        prefs(ctx).getString("oblibene", null)
            ?.split("\n")
            ?.filter { it.isNotBlank() }
            ?: vychoziOblibene

    fun ulozOblibene(ctx: Context, seznam: List<String>) {
        prefs(ctx).edit().putString("oblibene", seznam.joinToString("\n")).apply()
    }

    // pořadí oddílů (nástupišť) v detailu zastávky, zvlášť pro každou zastávku
    fun poradiSloupku(ctx: Context, zastavka: String): List<String> =
        prefs(ctx).getString("poradi_$zastavka", null)
            ?.split(",")
            ?.filter { it.isNotBlank() }
            ?: emptyList()

    fun ulozPoradiSloupku(ctx: Context, zastavka: String, poradi: List<String>) {
        prefs(ctx).edit().putString("poradi_$zastavka", poradi.joinToString(",")).apply()
    }

    // filtr vozidel na mapě
    fun filtrMapy(ctx: Context): FiltrMapy {
        val p = prefs(ctx)
        return FiltrMapy(
            tram = p.getBoolean("mapa_tram", true),
            trol = p.getBoolean("mapa_trol", true),
            busBrno = p.getBoolean("mapa_bus_brno", true),
            busReg = p.getBoolean("mapa_bus_reg", true),
            vlak = p.getBoolean("mapa_vlak", true),
            vybraneLinky = p.getBoolean("mapa_vybrane", false),
            linky = p.getString("mapa_linky", "") ?: "",
            jenNizkopodlazni = p.getBoolean("mapa_nizko", false)
        )
    }

    fun ulozFiltrMapy(ctx: Context, f: FiltrMapy) {
        prefs(ctx).edit()
            .putBoolean("mapa_tram", f.tram)
            .putBoolean("mapa_trol", f.trol)
            .putBoolean("mapa_bus_brno", f.busBrno)
            .putBoolean("mapa_bus_reg", f.busReg)
            .putBoolean("mapa_vlak", f.vlak)
            .putBoolean("mapa_vybrane", f.vybraneLinky)
            .putString("mapa_linky", f.linky)
            .putBoolean("mapa_nizko", f.jenNizkopodlazni)
            .apply()
    }

    // obrazovka po spuštění appky: Aktuální odjezdy (výchozí) nebo Poloha vozidel
    fun obrazovkaPoSpusteni(ctx: Context): Obrazovka =
        if (prefs(ctx).getString("po_spusteni", null) == "MAPA") Obrazovka.Mapa else Obrazovka.Odjezdy

    fun nastavObrazovkuPoSpusteni(ctx: Context, o: Obrazovka) {
        prefs(ctx).edit().putString("po_spusteni", if (o == Obrazovka.Mapa) "MAPA" else "ODJEZDY").apply()
    }

    // vzhled mapy (výchozí Světlá)
    fun typMapy(ctx: Context): TypMapy =
        runCatching { TypMapy.valueOf(prefs(ctx).getString("typ_mapy", null) ?: "SVETLA") }
            .getOrDefault(TypMapy.SVETLA)

    fun nastavTypMapy(ctx: Context, typ: TypMapy) {
        prefs(ctx).edit().putString("typ_mapy", typ.name).apply()
    }

    // soubor s aktuálním jízdním řádem (při aktualizaci se střídají a/b)
    fun souborJR(ctx: Context): String = prefs(ctx).getString("jr_soubor", null) ?: "jizdni_rad.db"

    fun nastavSouborJR(ctx: Context, soubor: String) {
        prefs(ctx).edit().putString("jr_soubor", soubor).commit()
    }

    // automatická aktualizace jízdního řádu jen přes Wi-Fi
    fun jenWifi(ctx: Context): Boolean = prefs(ctx).getBoolean("jen_wifi", true)

    fun nastavJenWifi(ctx: Context, zapnuto: Boolean) {
        prefs(ctx).edit().putBoolean("jen_wifi", zapnuto).apply()
    }

    // ladicí režim: u odjezdů ukazuje podrobnosti výpočtu
    fun ladeni(ctx: Context): Boolean = prefs(ctx).getBoolean("ladeni", false)

    fun nastavLadeni(ctx: Context, zapnuto: Boolean) {
        prefs(ctx).edit().putBoolean("ladeni", zapnuto).apply()
    }

    // čas posledního úspěšného stažení jízdního řádu (0 = ještě nestaženo)
    // v4 = hotová databáze se vzory jízd ze serveru (GitHub Actions)
    fun jrImportovan(ctx: Context): Long = prefs(ctx).getLong("jr_cas_v4", 0L)

    fun nastavJrImportovan(ctx: Context, cas: Long) {
        prefs(ctx).edit().putLong("jr_cas_v4", cas).commit()
    }
}