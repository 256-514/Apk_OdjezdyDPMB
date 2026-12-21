package cz.odjezdy.app

import java.text.Normalizer

// Pomocné funkce pro práci s textem

fun bezDiakritiky(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .lowercase()
