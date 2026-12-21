package cz.odjezdy.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Modrá horní lišta s ikonou vlevo, nadpisem a akcemi vpravo

@Composable
fun HorniLista(
    nazev: String,
    ikona: ImageVector,
    onIkona: () -> Unit,
    akce: @Composable RowScope.() -> Unit = {}
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Modra)
            .statusBarsPadding()
            .height(56.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(56.dp)
                .clickable { onIkona() },
            contentAlignment = Alignment.Center
        ) {
            Icon(ikona, contentDescription = null, tint = Bila, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.width(16.dp))
        Text(
            text = nazev,
            color = Bila,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        akce()
    }
}
