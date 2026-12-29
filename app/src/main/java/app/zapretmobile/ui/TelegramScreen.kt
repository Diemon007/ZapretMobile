package app.zapretmobile.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zapretmobile.Dbg
import app.zapretmobile.TgProxyService

@Composable
fun TelegramScreen(
    running: Boolean,
    stats: String,
    link: String,
    onToggle: (Boolean) -> Unit,
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().background(Bg).systemBarsPadding().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Green) }
            Text("Telegram", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Прокси для Telegram", color = TextMain)
                Text(
                    if (running) "Работает на 127.0.0.1:${TgProxyService.PORT}" else "Выключен",
                    color = TextDim, fontSize = 12.sp
                )
            }
            Switch(
                checked = running,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(checkedTrackColor = Green, checkedThumbColor = Bg)
            )
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { openLink(ctx, link) },
            enabled = running,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Bg)
        ) { Text("Добавить в Telegram") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { copyLink(ctx, link) },
            enabled = running,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Скопировать ссылку") }
        Spacer(Modifier.height(16.dp))
        if (stats.isNotEmpty()) {
            Text(stats, color = TextDim, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
        }
        Text(
            "Включите прокси, нажмите «Добавить в Telegram» и в окне Telegram выберите «Подключить прокси». " +
                "Прокси работает, пока включён переключатель.",
            color = TextDim, fontSize = 12.sp
        )
    }
}

private fun openLink(ctx: Context, link: String) {
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Dbg.log("TG", "не удалось открыть ссылку: $e")
    }
}

private fun copyLink(ctx: Context, link: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Telegram proxy", link))
    Dbg.log("TG", "ссылка скопирована")
}
