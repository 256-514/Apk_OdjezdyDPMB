# Pravidla pro R8 (zmenšení a optimalizace kódu v release buildu)

# Jsoup: volitelné knihovny, které appka nepoužívá – R8 je nemá hledat
-dontwarn com.google.re2j.**
-dontwarn org.jspecify.annotations.**
