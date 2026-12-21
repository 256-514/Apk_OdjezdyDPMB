package cz.odjezdy.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Uložená šalinkarta: jen obsah QR kódu (žádný obrázek), popisek a datum uložení.
// Data jsou v soukromém úložišti appky, zašifrovaná klíčem v Android Keystore (AES-GCM),
// a vyřazená ze zálohy do cloudu (res/xml/backup_rules.xml a data_extraction_rules.xml).

data class Salinkarta(
    val obsah: ByteArray,          // přesný obsah QR kódu (bajty)
    val jeText: Boolean,           // true = text (UTF-8), false = binární data
    val urovenOpravy: String?,     // úroveň opravy chyb původního QR (L/M/Q/H), když je známá
    val popisek: String,           // např. e-mail účtu
    val ulozeno: Long,             // kdy byl QR uložen (ms)
    val matice: String? = null     // přesné moduly původního QR ("n:base64") => vykreslí se stejně jako originál
)

object UlozisteSalinkarty {
    private const val SOUBOR = "salinkarta"          // => shared_prefs/salinkarta.xml (vyřazeno ze zálohy)
    private const val ALIAS = "odjezdy_salinkarta"
    private const val KEYSTORE = "AndroidKeyStore"

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(SOUBOR, Context.MODE_PRIVATE)

    private fun klic(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun zasifruj(data: ByteArray): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, klic())
        val iv = c.iv
        val sifra = c.doFinal(data)
        return Base64.encodeToString(iv + sifra, Base64.NO_WRAP)
    }

    private fun desifruj(text: String): ByteArray {
        val vse = Base64.decode(text, Base64.NO_WRAP)
        val iv = vse.copyOfRange(0, 12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, klic(), GCMParameterSpec(128, iv))
        return c.doFinal(vse.copyOfRange(12, vse.size))
    }

    fun uloz(ctx: Context, s: Salinkarta) {
        prefs(ctx).edit()
            .putString("obsah", zasifruj(s.obsah))
            .putString("popisek", zasifruj(s.popisek.toByteArray(Charsets.UTF_8)))
            .putBoolean("text", s.jeText)
            .putString("oprava", s.urovenOpravy)
            .putLong("ulozeno", s.ulozeno)
            .putString("matice", s.matice?.let { zasifruj(it.toByteArray(Charsets.UTF_8)) })
            .apply()
    }

    /** Uložená šalinkarta, nebo null (nic uloženého nebo nejde dešifrovat). */
    fun nacti(ctx: Context): Salinkarta? {
        val p = prefs(ctx)
        val obsah = p.getString("obsah", null) ?: return null
        return try {
            Salinkarta(
                obsah = desifruj(obsah),
                jeText = p.getBoolean("text", true),
                urovenOpravy = p.getString("oprava", null),
                popisek = p.getString("popisek", null)?.let { String(desifruj(it), Charsets.UTF_8) } ?: "",
                ulozeno = p.getLong("ulozeno", 0L),
                matice = p.getString("matice", null)?.let { String(desifruj(it), Charsets.UTF_8) }
            )
        } catch (_: Exception) {
            null // např. po obnovení telefonu ze zálohy klíč neexistuje => načíst znovu
        }
    }

    fun smaz(ctx: Context) {
        prefs(ctx).edit().clear().apply()
    }
}