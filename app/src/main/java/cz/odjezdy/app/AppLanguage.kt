package cz.odjezdy.app

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

// Jazyk appky (bez knihovny AppCompat – appka zůstává malá).
//
// Android 13+: jazyk drží systém (LocaleManager) – stejná volba je i v Nastavení telefonu
//   → Aplikace → Odjezdy → Jazyk. Aktivita má v manifestu configChanges="locale|layoutDirection",
//   takže se po změně neotevírá znovu (žádné černé probliknutí) – Compose jen přepíše texty.
// Automaticky = jazyk telefonu; když ho appka neumí (např. španělština), použije se angličtina
//   (výchozí texty ve values/strings.xml).
// Android 8–12: jazyk se uloží do nastavení appky a aktivita se otevře s upraveným kontextem
//   (MainActivity.attachBaseContext).

object Jazyk {
    /** Jazyky appky: kód (prázdný = podle telefonu) a název v daném jazyce. */
    val JAZYKY = listOf(
        "" to null,                 // Automaticky – text z strings.xml (language_auto)
        "cs" to "Čeština",
        "sk" to "Slovenčina",
        "en" to "English",
        "uk" to "Українська"
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("odjezdy", Context.MODE_PRIVATE)

    /** Aktuálně zvolený jazyk ("" = podle telefonu). */
    fun aktualni(ctx: Context): String =
        if (Build.VERSION.SDK_INT >= 33) {
            ctx.getSystemService(LocaleManager::class.java)?.applicationLocales
                ?.takeIf { !it.isEmpty }?.get(0)?.language ?: ""
        } else {
            prefs(ctx).getString("jazyk", "") ?: ""
        }

    /** Nastaví jazyk a přepne do něj appku. */
    fun nastav(aktivita: Activity, kod: String) {
        if (kod == aktualni(aktivita)) return
        if (Build.VERSION.SDK_INT >= 33) {
            // systém si volbu uloží; texty se přepnou bez znovuotevření aktivity (configChanges v manifestu)
            aktivita.getSystemService(LocaleManager::class.java)?.applicationLocales =
                if (kod.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(kod)
        } else {
            prefs(aktivita).edit().putString("jazyk", kod).commit()
            aktivita.recreate()
        }
    }

    /** Android 8–12: kontext aktivity se zvoleným jazykem (na 13+ to řeší systém). */
    fun obal(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val kod = prefs(base).getString("jazyk", "") ?: ""
        if (kod.isEmpty()) return base
        val locale = Locale.forLanguageTag(kod)
        Locale.setDefault(locale)
        val konfigurace = Configuration(base.resources.configuration)
        konfigurace.setLocale(locale)
        return base.createConfigurationContext(konfigurace)
    }
}
