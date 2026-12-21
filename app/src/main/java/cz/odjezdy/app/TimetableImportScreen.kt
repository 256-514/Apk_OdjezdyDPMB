package cz.odjezdy.app

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Obrazovka se stahováním jízdního řádu (při prvním spuštění a při aktualizaci)

// ---------- Stažení jízdního řádu ----------
@Composable
fun ImportObrazovka(onHotovo: () -> Unit) {
    val ctx = LocalContext.current
    var zprava by remember { mutableStateOf(ctx.getString(R.string.import_preparing)) }
    var podil by remember { mutableStateOf(0f) }
    var chyba by remember { mutableStateOf<String?>(null) }
    var pokus by remember { mutableStateOf(0) }

    LaunchedEffect(pokus) {
        chyba = null
        try {
            ImportJR.importuj(ctx) { text, p -> zprava = text; podil = p }
            onHotovo()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            chyba = popisChyby(ctx, e)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Pozadi)
            .statusBarsPadding()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(stringResource(R.string.import_title), color = Bila, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(32.dp))
        val c = chyba
        if (c == null) {
            Text(zprava, color = Bila, fontSize = 18.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                progress = { podil },
                color = Bila,
                trackColor = Oddelovac,
                modifier = Modifier.fillMaxWidth().height(6.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.percent, (podil * 100).toInt()), color = TextSedy, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.import_info),
                color = TextSedy,
                fontSize = 15.sp,
                textAlign = TextAlign.Center
            )
        } else {
            Text(
                stringResource(R.string.import_failed, c),
                color = Bila,
                fontSize = 17.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = { pokus++ },
                colors = ButtonDefaults.buttonColors(containerColor = Modra, contentColor = Bila)
            ) {
                Text(stringResource(R.string.try_again), fontSize = 18.sp)
            }
        }
    }
}
