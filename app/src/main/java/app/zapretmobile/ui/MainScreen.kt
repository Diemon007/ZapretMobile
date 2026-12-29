package app.zapretmobile.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class Mode { ALL, APPS, LISTS }

private val card = RoundedCornerShape(14.dp)

@Composable
fun MainScreen(
    running: Boolean,
    logLines: List<String>,
    mode: Mode,
    onMode: (Mode) -> Unit,
    onOpenApps: () -> Unit,
    onOpenSites: () -> Unit,
    onOpenTelegram: () -> Unit,
    onToggle: () -> Unit
) {
    var profile by remember { mutableStateOf("general (ALT)") } // заглушка, профили будут на шаге 7

    Column(
        Modifier.fillMaxSize().background(Bg).systemBarsPadding().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            RoundIcon(Icons.Filled.Settings) {}
            RoundIcon(Icons.AutoMirrored.Filled.Send, onOpenTelegram)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (running) "Включён: $profile" else "Выключен",
            color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(52.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { PowerButton(running, onToggle) }
            ModeSwitch(mode, onMode)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            when (mode) {
                Mode.ALL -> "Весь трафик, кроме исключений (приложения и сайты)"
                Mode.APPS -> "Только выбранные приложения"
                Mode.LISTS -> "Все приложения, обход по спискам сайтов"
            },
            color = TextDim, fontSize = 12.sp
        )
        Spacer(Modifier.height(24.dp))
        ProfileDropdown(profile, listOf("general (ALT)")) { profile = it }
        Spacer(Modifier.height(12.dp))
        WideButton("Приложения", onOpenApps)
        Spacer(Modifier.height(8.dp))
        WideButton("Менеджер сайтов", onOpenSites)
        Spacer(Modifier.height(8.dp))
        WideButton("Настройки") {}
        Spacer(Modifier.height(12.dp))
        SelectionContainer(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text(
                logLines.joinToString("\n"),
                color = TextDim, fontSize = 11.sp, fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun PowerButton(running: Boolean, onClick: () -> Unit) {
    val glow = if (running) Green else Stroke
    Box(
        Modifier.size(190.dp)
            .background(Brush.radialGradient(listOf(glow.copy(alpha = 0.35f), Color.Transparent)), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(140.dp).clip(CircleShape)
                .background(Brush.verticalGradient(if (running) listOf(Green, GreenDark) else listOf(Panel, Bg)))
                .border(2.dp, if (running) Green else Stroke, CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Text("Z", fontSize = 56.sp, fontWeight = FontWeight.Bold, color = if (running) Bg else TextDim)
        }
    }
}

@Composable
private fun ModeSwitch(mode: Mode, onChange: (Mode) -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.clip(shape).background(Panel).border(1.dp, Stroke, shape).padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        listOf(
            Mode.ALL to Icons.Filled.Public,
            Mode.APPS to Icons.Filled.GridView,
            Mode.LISTS to Icons.AutoMirrored.Filled.List
        ).forEach { (m, icon) ->
            val sel = m == mode
            IconButton(
                onClick = { onChange(m) },
                modifier = Modifier.size(44.dp).clip(CircleShape)
                    .background(if (sel) Green.copy(alpha = 0.25f) else Color.Transparent)
            ) { Icon(icon, null, tint = if (sel) Green else TextDim) }
        }
    }
}

@Composable
private fun ProfileDropdown(selected: String, items: List<String>, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().clip(card).background(Panel)
                .border(1.dp, Green.copy(alpha = 0.6f), card)
                .clickable { open = true }.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(selected, Modifier.weight(1f), color = TextMain)
            Icon(Icons.Filled.KeyboardArrowDown, null, tint = Green)
        }
        DropdownMenu(open, { open = false }) {
            items.forEach { DropdownMenuItem(text = { Text(it) }, onClick = { onSelect(it); open = false }) }
        }
    }
}

@Composable
private fun WideButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(card).background(Panel).border(1.dp, Stroke, card)
            .clickable(onClick = onClick).padding(vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, color = TextMain, fontWeight = FontWeight.Medium) }
}

@Composable
private fun RoundIcon(icon: ImageVector, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(Panel)
            .border(1.dp, Green.copy(alpha = 0.6f), CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = Green) }
}
