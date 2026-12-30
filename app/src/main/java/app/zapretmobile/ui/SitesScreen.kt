package app.zapretmobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zapretmobile.DomainStat
import app.zapretmobile.DomainTracker
import kotlinx.coroutines.delay

@Composable
fun SitesScreen(
    mode: Mode,
    sites: List<String>,
    recent: List<DomainStat>,
    onAdd: (String) -> Int,
    onRemove: (String) -> Unit,
    onBack: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        while (true) {
            DomainTracker.refresh()
            delay(2000)
        }
    }

    val suggestions = recent
        .filter { s -> sites.none { s.domain == it || s.domain.endsWith(".$it") } }
        .sortedWith(compareByDescending<DomainStat> { it.noData > 0 }.thenByDescending { it.last })
        .take(40)

    Column(Modifier.fillMaxSize().background(Bg).systemBarsPadding().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Green) }
            Text("Менеджер сайтов", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
        Text(
            when (mode) {
                Mode.ALL -> "Исключения: эти сайты идут напрямую, без обхода."
                Mode.LISTS -> "Обход включается только для этих сайтов."
                Mode.APPS -> "В режиме «Выбранные приложения» списки сайтов не используются."
            },
            color = TextDim, fontSize = 12.sp
        )
        if (mode == Mode.APPS) return@Column
        Spacer(Modifier.height(8.dp))
        if (mode == Mode.LISTS) {
            ElevatedButton(
                onClick = {
                    val n = app.zapretmobile.Settings.addTelegramDefaults(Mode.LISTS)
                    msg = if (n > 0) "Добавлено доменов Telegram: $n" else "Домены Telegram уже в списке"
                },
                modifier = Modifier.padding(bottom = 8.dp),
                colors = ButtonDefaults.elevatedButtonColors(containerColor = Color(0xFF1E293B), contentColor = Green)
            ) {
                Text("✈ + Домены Telegram", fontSize = 12.sp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("youtube.com googlevideo.com …") },
                maxLines = 3,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = {
                    val n = onAdd(text)
                    msg = if (n > 0) "Добавлено: $n" else "Нечего добавлять"
                    if (n > 0) text = ""
                },
                colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Bg)
            ) { Text("Добавить") }
        }
        Text(
            if (msg.isEmpty()) "Домены можно вставлять списком: через пробел, запятую или с новой строки. Поддомены учитываются сами."
            else msg,
            color = TextDim, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp)
        )
        LazyColumn(Modifier.fillMaxSize()) {
            if (suggestions.isNotEmpty()) {
                item(key = "h-recent") {
                    Text(
                        "Недавно запрашивали: откройте сайт и нажмите на нужные домены. ⚠ — удалённый сервер не ответил, " +
                            "вероятно, домен заблокирован.",
                        color = TextDim, fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                items(suggestions, key = { "s:" + it.domain }) { s ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            val n = onAdd(s.domain)
                            msg = if (n > 0) "Добавлено: ${s.domain}" else "Нечего добавлять"
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(s.domain, Modifier.weight(1f), color = TextMain)
                        Text(
                            if (s.noData > 0) "⚠ ${s.noData}" else "×${s.count}",
                            color = if (s.noData > 0) Color(0xFFFFB74D) else TextDim,
                            fontSize = 12.sp
                        )
                    }
                }
                item(key = "h-list") {
                    Text(
                        "В списке", color = TextMain, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
                    )
                }
            }
            items(sites, key = { "l:$it" }) { site ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(site, Modifier.weight(1f), color = TextMain)
                    IconButton(onClick = { onRemove(site) }) {
                        Icon(Icons.Filled.Close, null, tint = TextDim)
                    }
                }
            }
        }
    }
}
