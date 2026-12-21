package cz.odjezdy.app

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// Obrazovka Odjezdy: oblíbené zastávky a vyhledávání

// ---------- Seznam / vyhledávání zastávek ----------
@Composable
fun SeznamZastavek(
    oblibene: List<String>,
    onOtevrit: (String) -> Unit,
    onHvezda: (String) -> Unit
) {
    var hledat by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
    ) {
        // vyhledávací pole (nižší než standardní Material pole, jako v původní appce)
        BasicTextField(
            value = hledat,
            onValueChange = { hledat = it },
            singleLine = true,
            textStyle = TextStyle(color = Bila, fontSize = 18.sp),
            cursorBrush = SolidColor(Bila),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 20.dp, bottom = 6.dp),
            decorationBox = { pole ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Karta)
                        .border(1.dp, Color(0xFF8A8A8A), RoundedCornerShape(6.dp))
                        .padding(start = 15.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f)) {
                        if (hledat.isEmpty()) {
                            Text(stringResource(R.string.search_hint), color = TextSedy, fontSize = 18.sp)
                        }
                        pole()
                    }
                    if (hledat.isNotEmpty()) {
                        Box(
                            Modifier
                                .size(50.dp)
                                .clickable { hledat = "" },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Ikony.Smazat, contentDescription = stringResource(R.string.cd_clear), tint = Bila, modifier = Modifier.size(24.dp))
                        }
                    }
                }
            }
        )

        val ctx = LocalContext.current
        var vysledky by remember { mutableStateOf(emptyList<String>()) }
        LaunchedEffect(hledat) {
            val dotaz = bezDiakritiky(hledat.trim())
            vysledky = if (dotaz.length < 2) emptyList() else {
                delay(150) // počká, až dopíšeš
                withContext(Dispatchers.IO) { Databaze.get(ctx).hledej(dotaz) }
            }
        }
        val hleda = hledat.isNotBlank()
        val seznam = if (hleda) vysledky else oblibene

        LazyColumn(Modifier.fillMaxSize()) {
            items(seznam) { z ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onOtevrit(z) }
                        .padding(top = 9.dp, bottom = 9.dp, start = 5.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        z,
                        color = Bila,
                        fontSize = 18.sp,
                        lineHeight = 22.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (!hleda) {
                        Icon(
                            Ikony.Hvezda,
                            contentDescription = stringResource(R.string.cd_remove_favorite),
                            tint = Hvezda,
                            modifier = Modifier
                                .clickable { onHvezda(z) }
                                .padding(horizontal = 4.dp)
                                .size(26.dp)
                        )
                    }
                }
                HorizontalDivider(color = Oddelovac)
            }
        }
    }
}
