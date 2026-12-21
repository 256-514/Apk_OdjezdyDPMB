package cz.odjezdy.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Barevná značka linky (např. červená „1“) a provizorní barvy linek

@Composable
fun ZnackaLinky(
    linka: String,
    barva: Color,
    barvaTextu: Color = Bila,
    modifier: Modifier = Modifier
) {
    Box(
        modifier.background(barva),
        contentAlignment = Alignment.Center
    ) {
        Text(linka, color = barvaTextu, fontSize = 16.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
    }
}

// Provizorní barvy linek pro mimořádnosti (odjezdy už berou barvy z jízdního řádu)
fun barvaLinky(linka: String): Color {
    val c = linka.toIntOrNull() ?: return Color(0xFF666666)
    return when (c) {
        1 -> Color(0xFFC4261D)
        2 -> Color(0xFF2E8B57)
        3 -> Color(0xFF3F9A9A)
        4 -> Color(0xFFE07B1F)
        5 -> Color(0xFF8E5BA8)
        6 -> Color(0xFFD94F70)
        7 -> Color(0xFF2B7BD8)
        8 -> Color(0xFF6CA632)
        9 -> Color(0xFF7A7A7A)
        10 -> Color(0xFF9A5B32)
        11 -> Color(0xFF3E6FB0)
        12 -> Color(0xFF3FAEE0)
        in 25..39 -> Color(0xFF2E7D32) // trolejbusy
        in 40..99 -> Color(0xFF4A8AD0) // autobusy
        else -> Color(0xFF5A6B80)       // regionální linky
    }
}
