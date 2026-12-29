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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class AppInfo(val pkg: String, val label: String, val icon: ImageBitmap)

@Composable
fun AppsScreen(
    mode: Mode,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<AppInfo>?>(null) }
    var query by remember { mutableStateOf("") }
    val initial = remember { selected } // выбранные сначала, порядок не прыгает при нажатиях

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.Default) {
            loadApps(ctx).sortedWith(compareBy({ it.pkg !in initial }, { it.label.lowercase() }))
        }
    }

    val title = when (mode) {
        Mode.APPS -> "Обход только для этих приложений"
        Mode.ALL -> "Исключения: эти приложения не трогаем"
        Mode.LISTS -> "Приложения"
    }

    Column(Modifier.fillMaxSize().background(Bg).systemBarsPadding().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Green) }
            Text(title, color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
        if (mode == Mode.LISTS) {
            Text(
                "В режиме «Списки» приложения не выбираются: обход идёт по сайтам.",
                color = TextDim, fontSize = 12.sp
            )
            return@Column
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Поиск") },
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
                    Row(
                        Modifier.fillMaxWidth().clickable { onToggle(app.pkg) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(app.icon, null, Modifier.size(40.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.label, color = TextMain)
                            Text(app.pkg, color = TextDim, fontSize = 11.sp)
                        }
                        Checkbox(
                            checked = app.pkg in selected,
                            onCheckedChange = { onToggle(app.pkg) },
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
