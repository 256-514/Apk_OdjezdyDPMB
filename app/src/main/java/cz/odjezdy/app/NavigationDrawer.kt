package cz.odjezdy.app

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Boční (hamburgerové) menu

// ---------- Boční menu ----------
val Cervena = barvaP3(0xFFD2483E)        // červený pruh pod hlavičkou
val OddelovacMenu = Color(0xFF8A8A8A)  // světlá tenká čára mezi položkami (jako v původní appce)
val ZatemneniMenu = Color(0x9E000000)  // ztmavení obsahu za otevřeným menu (~62 %, jako v původní appce)

@Composable
fun Menu(aktivni: Obrazovka, onVyber: (Obrazovka) -> Unit) {
    ModalDrawerSheet(
        drawerContainerColor = Karta,
        drawerShape = RectangleShape,
        modifier = Modifier.width(280.dp)
    ) {
        // hlavička: modrý blok s logem + červený pruh
        Box(
            Modifier
                .fillMaxWidth()
                .height(86.dp)
                .background(Modra),
            contentAlignment = Alignment.Center
        ) {
            LogoMenu("DPMB", stringResource(R.string.drawer_subtitle))
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .background(Cervena),
            contentAlignment = Alignment.Center
        ) {
            Text(stringResource(R.string.drawer_slogan), color = Bila, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))

        Obrazovka.entries.forEach { o ->
            val vybrana = o == aktivni
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(if (vybrana) Bila else Karta)
                    .clickable { onVyber(o) },
                verticalAlignment = Alignment.CenterVertically
            ) {
                // ikona v kroužku (u vybrané položky obráceně)
                Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(25.dp)
                            .clip(CircleShape)
                            .background(if (vybrana) Color.Black else Bila),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            o.ikona,
                            contentDescription = null,
                            tint = if (vybrana) Bila else Color.Black,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Spacer(Modifier.width(16.dp))
                Text(
                    stringResource(o.vMenu),
                    color = if (vybrana) Color.Black else Bila,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            HorizontalDivider(thickness = Dp.Hairline, color = OddelovacMenu)
        }
    }
}

/**
 * Logo v hlavičce menu: velký nápis a pod ním malý text roztažený přesně na šířku nápisu.
 * Prázdné místo nad velkými písmeny se ořízne, aby byl celý blok opticky na středu.
 */
@Composable
private fun LogoMenu(nazev: String, podtitul: String) {
    val merici = rememberTextMeasurer()
    val hustota = LocalDensity.current
    val velikostLoga = 38.sp
    val stylLoga = TextStyle(
        color = Bila,
        fontSize = velikostLoga,
        fontFamily = FontFamily.SansSerif,      // systémové písmo (Roboto), nic se nestahuje
        fontWeight = FontWeight.Black,
        letterSpacing = (-1).sp,                // písmena těsněji u sebe jako v logu
        textGeometricTransform = TextGeometricTransform(scaleX = 1.25f), // široká písmena
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    )
    val stylPodtitulu = TextStyle(
        color = Bila,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    )
    // rozestup písmen malého textu tak, aby byl stejně široký jako logo
    val rozestup = remember(nazev, podtitul) {
        val sirkaLoga = merici.measure(nazev, stylLoga).size.width
        val sirkaPodtitulu = merici.measure(podtitul, stylPodtitulu).size.width
        with(hustota) { ((sirkaLoga - sirkaPodtitulu).toFloat() / podtitul.length).toSp() }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            nazev,
            style = stylLoga,
            // jen výška velkých písmen: od jejich horní hrany po účaří (bez prázdna nad a pod)
            modifier = Modifier.layout { meritko, omezeni ->
                val p = meritko.measure(omezeni)
                val ucari = p[FirstBaseline]
                val vyskaVersalek = (velikostLoga.toPx() * 0.72f).toInt()
                layout(p.width, vyskaVersalek) { p.place(0, vyskaVersalek - ucari) }
            }
        )
        Spacer(Modifier.height(5.dp))   // mezera mezi logem a malým textem
        Text(podtitul, style = stylPodtitulu.copy(letterSpacing = rozestup))
    }
}
