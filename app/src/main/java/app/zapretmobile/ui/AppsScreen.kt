package app.zapretmobile.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import app.zapretmobile.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class AppInfo(val pkg: String, val label: String, val icon: ImageBitmap)

@Composable
fun AppsScreen(
    initialIsVpn: Boolean = false,
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    var isVpnTab by remember { mutableStateOf(initialIsVpn) }

    val mode by Settings.mode.collectAsState()
    val appsOnly by Settings.appsOnly.collectAsState()
    val appsSkip by Settings.appsSkip.collectAsState()

    val sstpMode by Settings.sstpMode.collectAsState()
    val sstpAppsOnly by Settings.sstpAppsOnly.collectAsState()
    val sstpAppsSkip by Settings.sstpAppsSkip.collectAsState()

    val currentMode = if (isVpnTab) sstpMode else mode
    val currentSelected = if (isVpnTab) (if (currentMode == Mode.ALLOW) sstpAppsOnly else sstpAppsSkip)
                          else (if (currentMode == Mode.ALLOW) appsOnly else appsSkip)

    var apps by remember { mutableStateOf<List<AppInfo>?>(null) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.Default) {
            loadApps(ctx).sortedWith(compareBy({ it.pkg !in currentSelected }, { it.label.lowercase() }))
        }
    }

    val subtitle = if (currentMode == Mode.ALLOW) "Защищается только выбранное (Белый список)"
                   else "Исключения: эти приложения работают напрямую (Черный список)"

    Column(Modifier.fillMaxSize().background(Bg).systemBarsPadding().padding(16.dp)) {
        // Фиксированная шапка, чтобы не было прыжков интерфейса
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Green) }
                Text("Выбор приложений", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            }
            Spacer(Modifier.height(4.dp))
            Box(Modifier.height(24.dp).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                Text(subtitle, color = TextDim, fontSize = 11.sp, maxLines = 1)
            }
        }

        Spacer(Modifier.height(4.dp))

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

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Поиск приложения") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(8.dp))

        val list = apps
        if (list == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Green)
            }
        } else {
            val shown = list.filter {
                query.isBlank() || it.label.contains(query, true) || it.pkg.contains(query, true)
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.pkg }) { app ->
                    val isChecked = app.pkg in currentSelected
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { Settings.toggleApp(currentMode, app.pkg, isVpnTab) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(app.icon, null, Modifier.size(40.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.label, color = TextMain)
                            Text(app.pkg, color = TextDim, fontSize = 11.sp)
                        }
                        Checkbox(
                            checked = isChecked,
                            onCheckedChange = { Settings.toggleApp(currentMode, app.pkg, isVpnTab) },
                            colors = CheckboxDefaults.colors(checkedColor = Green, checkmarkColor = Bg)
                        )
                    }
                }
            }
        }
    }
}

private fun loadApps(ctx: Context): List<AppInfo> {
    val pm = ctx.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, 0)
        .map { it.activityInfo.packageName }
        .distinct()
        .filter { it != ctx.packageName }
        .mapNotNull { pkg ->
            runCatching {
                val ai = pm.getApplicationInfo(pkg, 0)
                AppInfo(
                    pkg,
                    pm.getApplicationLabel(ai).toString(),
                    pm.getApplicationIcon(ai).toBitmap(96, 96).asImageBitmap()
                )
            }.getOrNull()
        }
}
