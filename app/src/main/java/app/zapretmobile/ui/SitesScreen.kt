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
import app.zapretmobile.Settings
import kotlinx.coroutines.delay

@Composable
fun SitesScreen(
    initialIsVpn: Boolean = false,
    onBack: () -> Unit
) {
    var isVpnTab by remember { mutableStateOf(initialIsVpn) }
    var text by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }

    val mode by Settings.mode.collectAsState()
    val sitesOnly by Settings.sitesOnly.collectAsState()
    val sitesSkip by Settings.sitesSkip.collectAsState()

    val sstpMode by Settings.sstpMode.collectAsState()
    val sstpSitesOnly by Settings.sstpSitesOnly.collectAsState()
    val sstpSitesSkip by Settings.sstpSitesSkip.collectAsState()

    val currentMode = if (isVpnTab) sstpMode else mode
    val currentSites = if (isVpnTab) (if (currentMode == Mode.ALLOW) sstpSitesOnly else sstpSitesSkip)
                       else (if (currentMode == Mode.ALLOW) sitesOnly else sitesSkip)

    val recent by DomainTracker.recent.collectAsState()

    LaunchedEffect(Unit) {
        while (true) {
            DomainTracker.refresh()
            delay(2000)
        }
    }

    val suggestions = recent
        .filter { s -> currentSites.none { s.domain == it || s.domain.endsWith(".$it") } }
        .sortedWith(compareByDescending<DomainStat> { it.noData > 0 }.thenByDescending { it.last })
        .take(40)

    val title = if (isVpnTab) {
        if (currentMode == Mode.ALLOW) "Выбранные сайты (SSTP VPN)" else "Исключения сайтов (SSTP VPN)"
    } else {
        if (currentMode == Mode.ALLOW) "Выбранные сайты (Запрет DPI)" else "Исключения сайтов (Запрет DPI)"
    }

    val subtitle = if (currentMode == Mode.ALLOW) "Защищаются только указанные сайты (Белый список)"
                   else "Исключения: эти сайты идут напрямую без защиты (Черный список)"

    Column(Modifier.fillMaxSize().background(Bg).systemBarsPadding().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Green) }
            Column {
                Text(title, color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(subtitle, color = TextDim, fontSize = 11.sp)
            }
        }

        Spacer(Modifier.height(8.dp))

        // Переключатель вкладок Запрет DPI / SSTP VPN
        TabRow(
            selectedTabIndex = if (isVpnTab) 1 else 0,
            containerColor = Panel,
            contentColor = Green
        ) {
            Tab(
                selected = !isVpnTab,
                onClick = { isVpnTab = false },
                text = { Text("Запрет (DPI)", color = if (!isVpnTab) Green else TextDim) }
            )
            Tab(
                selected = isVpnTab,
                onClick = { isVpnTab = true },
                text = { Text("SSTP VPN", color = if (isVpnTab) Green else TextDim) }
            )
        }

        Spacer(Modifier.height(8.dp))

        if (currentMode == Mode.ALLOW) {
            ElevatedButton(
                onClick = {
                    val n = Settings.addTelegramDefaults(currentMode, isVpnTab)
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
                    val n = Settings.addSites(currentMode, text, isVpnTab)
                    msg = if (n > 0) "Добавлено: $n" else "Нечего добавлять"
                    if (n > 0) text = ""
                },
                colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Bg)
            ) { Text("Добавить") }
        }

        Text(
            if (msg.isEmpty()) "Домены можно вставлять списком через пробел или с новой строки." else msg,
            color = TextDim, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp)
        )

        LazyColumn(Modifier.fillMaxSize()) {
            if (suggestions.isNotEmpty()) {
                item(key = "h-recent") {
                    Text(
                        "Недавно запрашивали (нажмите для добавления): ⚠ — заблокирован.",
                        color = TextDim, fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                items(suggestions, key = { "s:" + it.domain }) { s ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                val n = Settings.addSites(currentMode, s.domain, isVpnTab)
                                msg = if (n > 0) "Добавлено: ${s.domain}" else "Уже в списке"
                            }
                            .padding(vertical = 8.dp),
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
            items(currentSites, key = { "l:$it" }) { site ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(site, Modifier.weight(1f), color = TextMain)
                    IconButton(onClick = { Settings.removeSite(currentMode, site, isVpnTab) }) {
                        Icon(Icons.Filled.Close, null, tint = TextDim)
                    }
                }
            }
        }
    }
}
