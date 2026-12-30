package app.zapretmobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zapretmobile.BypassProfile
import app.zapretmobile.BypassProfiles

enum class Mode { EXCLUDE, ALLOW }

private val card = RoundedCornerShape(14.dp)

@Composable
fun MainScreen(
    running: Boolean,
    tgRunning: Boolean,
    sstpRunning: Boolean,
    mode: Mode,
    selectedProfile: BypassProfile,
    onProfileChange: (BypassProfile) -> Unit,
    onMode: (Mode) -> Unit,
    onOpenApps: () -> Unit,
    onOpenSites: () -> Unit,
    onOpenTelegram: () -> Unit,
    onOpenSstp: () -> Unit,
    onOpenLogs: () -> Unit,
    onToggle: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().background(Bg).systemBarsPadding().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.Filled.VpnKey, active = sstpRunning, onClick = onOpenSstp)
            Spacer(Modifier.width(8.dp))
            RoundIcon(Icons.AutoMirrored.Filled.Send, active = tgRunning, onClick = onOpenTelegram)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (running) "Включён: ${selectedProfile.name}" else "Выключен",
            color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(52.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { PowerButton(running, onToggle) }
            ModeSwitch(mode, onMode)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            when (mode) {
                Mode.EXCLUDE -> "Весь трафик защищается. Указанные приложения и сайты работают напрямую."
                Mode.ALLOW -> "Защищаются только указанные приложения и сайты. Всё остальное напрямую."
            },
            color = TextDim, fontSize = 12.sp, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        ProfileDropdown(selectedProfile, BypassProfiles.all, onProfileChange)
        Spacer(Modifier.height(12.dp))
        
        val appsTitle = if (mode == Mode.EXCLUDE) "Исключить приложения" else "Выбранные приложения"
        val appsSub = if (mode == Mode.EXCLUDE) "Приложения, работающие напрямую" else "Защищать только эти программы"
        WideButtonWithSub(appsTitle, appsSub, onOpenApps)
        
        Spacer(Modifier.height(8.dp))
        
        val sitesTitle = if (mode == Mode.EXCLUDE) "Исключить сайты" else "Выбранные сайты"
        val sitesSub = if (mode == Mode.EXCLUDE) "Сайты, работающие напрямую" else "Защищать только эти домены"
        WideButtonWithSub(sitesTitle, sitesSub, onOpenSites)
        
        Spacer(Modifier.height(8.dp))
        WideButtonWithSub("Системные логи", "Просмотр отладочных сообщений", onOpenLogs)
        Spacer(Modifier.weight(1f))
        
        val context = androidx.compose.ui.platform.LocalContext.current
        val pInfo = remember {
            try {
                context.packageManager.getPackageInfo(context.packageName, 0)
            } catch (e: Exception) {
                null
            }
        }
        val vName = pInfo?.versionName ?: "1.0"
        val buildDate = remember {
            try {
                val ai = context.packageManager.getApplicationInfo(context.packageName, 0)
                val apkFile = java.io.File(ai.sourceDir)
                val sdf = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault())
                sdf.format(java.util.Date(apkFile.lastModified()))
            } catch (e: Exception) {
                "Неизвестно"
            }
        }
        Text(
            "Версия $vName от $buildDate",
            color = TextDim,
            fontSize = 11.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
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
            Mode.EXCLUDE to Icons.Filled.Public,
            Mode.ALLOW to Icons.Filled.Checklist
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
private fun ProfileDropdown(
    selected: BypassProfile,
    items: List<BypassProfile>,
    onSelect: (BypassProfile) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Row(
            Modifier.fillMaxWidth().clip(card).background(Panel)
                .border(1.dp, Green.copy(alpha = 0.6f), card)
                .clickable { open = true }.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(selected.name, color = TextMain, fontWeight = FontWeight.Medium)
                Text(selected.description, color = TextDim, fontSize = 11.sp)
            }
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Filled.KeyboardArrowDown, null, tint = Green)
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier
                .width(320.dp)
                .background(Panel)
                .border(1.dp, Stroke, RoundedCornerShape(12.dp))
        ) {
            items.forEach { prof ->
                val isSel = prof.id == selected.id
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                prof.name,
                                color = if (isSel) Green else TextMain,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                            )
                            Text(prof.description, color = TextDim, fontSize = 11.sp)
                        }
                    },
                    trailingIcon = if (isSel) {
                        { Icon(Icons.Filled.Check, null, tint = Green) }
                    } else null,
                    onClick = {
                        onSelect(prof)
                        open = false
                    },
                    modifier = Modifier.background(if (isSel) Green.copy(alpha = 0.1f) else Color.Transparent)
                )
            }
        }
    }
}

@Composable
private fun WideButtonWithSub(title: String, subtitle: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(card).background(Panel).border(1.dp, Stroke, card)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Column {
            Text(title, color = TextMain, fontWeight = FontWeight.Medium, fontSize = 15.sp)
            Text(subtitle, color = TextDim, fontSize = 11.sp)
        }
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, active: Boolean = true, onClick: () -> Unit) {
    val borderColor = if (active) Green.copy(alpha = 0.6f) else Stroke
    val iconTint = if (active) Green else TextDim
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(Panel)
            .border(1.dp, borderColor, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = iconTint) }
}
