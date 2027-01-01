package app.zapretmobile.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zapretmobile.BypassProfile
import app.zapretmobile.BypassProfiles
import app.zapretmobile.Settings
import app.zapretmobile.sstp.SstpManager
import app.zapretmobile.sstp.SstpState

enum class Mode { EXCLUDE, ALLOW }

private val card = RoundedCornerShape(14.dp)

private enum class HeaderButtonState {
    INACTIVE,
    CONNECTING,
    CONNECTED,
    ERROR
}

private data class HeaderButtonColors(
    val bgGradient: List<Color>,
    val borderColor: Color,
    val iconTint: Color,
    val glowColor: Color
)

@Composable
fun MainScreen(
    running: Boolean,
    tgRunning: Boolean,
    sstpRunning: Boolean,
    mode: Mode,
    selectedProfile: BypassProfile,
    onProfileChange: (BypassProfile) -> Unit,
    onMode: (Mode) -> Unit,
    onSstpMode: (Mode) -> Unit,
    onOpenApps: () -> Unit,
    onOpenSites: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleZapret: () -> Unit,
    onToggleSstp: () -> Unit,
    onToggleTg: () -> Unit
) {
    val scrollState = rememberScrollState()
    val sstpState by SstpManager.state.collectAsState()
    val lastError by SstpManager.lastError.collectAsState()
    val sstpMode by Settings.sstpMode.collectAsState()

    val vpnButtonState = when {
        sstpRunning || sstpState == SstpState.CONNECTED -> HeaderButtonState.CONNECTED
        sstpState == SstpState.CONNECTING || sstpState == SstpState.DISCONNECTING -> HeaderButtonState.CONNECTING
        sstpState == SstpState.ERROR -> HeaderButtonState.ERROR
        else -> HeaderButtonState.INACTIVE
    }

    val tgButtonState = if (tgRunning) HeaderButtonState.CONNECTED else HeaderButtonState.INACTIVE

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .systemBarsPadding()
            .padding(16.dp)
            .verticalScroll(scrollState),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Шапка: Иконки Ключ (SSTP), Telegram (Прокси), Шестерёнка (Настройки)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Zapret Mobile", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((-2).dp)
            ) {
                HeaderIconButton(
                    icon = Icons.Filled.VpnKey,
                    state = vpnButtonState,
                    onClick = onToggleSstp,
                    title = when (vpnButtonState) {
                        HeaderButtonState.CONNECTED -> "SSTP Включён"
                        HeaderButtonState.CONNECTING -> "SSTP Подключение..."
                        HeaderButtonState.ERROR -> "Ошибка SSTP"
                        HeaderButtonState.INACTIVE -> "Включить SSTP"
                    }
                )
                HeaderIconButton(
                    icon = Icons.AutoMirrored.Filled.Send,
                    state = tgButtonState,
                    onClick = onToggleTg,
                    title = if (tgRunning) "TG Прокси Активен" else "Включить TG Прокси"
                )
                HeaderIconButton(
                    icon = Icons.Filled.Settings,
                    state = HeaderButtonState.INACTIVE,
                    onClick = onOpenSettings,
                    title = "Настройки"
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        val context = androidx.compose.ui.platform.LocalContext.current

        // Статус Запрет DPI и компактный статус SSTP VPN
        Text(
            if (running) "Запрет DPI: ${selectedProfile.name}" else "Запрет DPI: Выключен",
            color = TextMain,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            textAlign = TextAlign.Center
        )
        Text(
            text = when (sstpState) {
                SstpState.CONNECTED -> "SSTP VPN: Подключено"
                SstpState.CONNECTING, SstpState.DISCONNECTING -> "SSTP VPN: Подключение..."
                SstpState.ERROR -> {
                    val err = lastError ?: "Ошибка"
                    val shortErr = when {
                        err.contains("Неверный адрес") || err.contains("Unknown host") -> "Неверный адрес сервера"
                        err.contains("Сервер недоступен") || err.contains("refused") -> "Сервер недоступен"
                        err.contains("Таймаут") || err.contains("Timeout") -> "Таймаут соединения"
                        err.contains("логин или пароль") || err.contains("аутентификаци") || err.contains("авторизаци") -> "Неверный логин или пароль"
                        err.contains("сертификат") || err.contains("SSL") || err.contains("cert") -> "Ошибка SSL-сертификата"
                        else -> err.lineSequence().firstOrNull()?.take(40) ?: "Ошибка подключения"
                    }
                    "SSTP VPN: $shortErr"
                }
                else -> "SSTP VPN: Выключен"
            },
            color = if (sstpRunning) Green else if (sstpState == SstpState.ERROR) Color(0xFFFF8A80) else TextDim,
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = if (sstpState == SstpState.ERROR && !lastError.isNullOrEmpty()) {
                Modifier.clickable {
                    android.widget.Toast.makeText(context, lastError, android.widget.Toast.LENGTH_LONG).show()
                }
            } else Modifier
        )

        Spacer(Modifier.height(20.dp))

        // Идеально симметричный ряд: Слева режим VPN, по центру круглая кнопка Запрета, Справа режим Запрета
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("VPN", color = TextDim, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(2.dp))
                ModeSwitch(sstpMode, onSstpMode)
            }

            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                PowerButton(running, onToggleZapret)
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Запрет", color = TextDim, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(2.dp))
                ModeSwitch(mode, onMode)
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                when (sstpMode) {
                    Mode.EXCLUDE -> "VPN: Черный список"
                    Mode.ALLOW -> "VPN: Белый список"
                },
                color = TextDim,
                fontSize = 10.sp,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Start
            )
            Text(
                when (mode) {
                    Mode.EXCLUDE -> "Запрет: Черный список"
                    Mode.ALLOW -> "Запрет: Белый список"
                },
                color = TextDim,
                fontSize = 10.sp,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.End
            )
        }

        Spacer(Modifier.height(20.dp))

        ProfileDropdown(selectedProfile, BypassProfiles.all, onProfileChange)

        Spacer(Modifier.height(12.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onOpenApps,
                colors = ButtonDefaults.buttonColors(containerColor = Panel, contentColor = TextMain),
                modifier = Modifier.weight(1f).border(1.dp, Stroke, RoundedCornerShape(12.dp)),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Apps, null, tint = Green, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Приложения", fontWeight = FontWeight.Medium)
                }
            }

            Button(
                onClick = onOpenSites,
                colors = ButtonDefaults.buttonColors(containerColor = Panel, contentColor = TextMain),
                modifier = Modifier.weight(1f).border(1.dp, Stroke, RoundedCornerShape(12.dp)),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Language, null, tint = Green, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Сайты", fontWeight = FontWeight.Medium)
                }
            }
        }

        Spacer(Modifier.height(20.dp))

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
        Modifier
            .size(190.dp)
            .background(Brush.radialGradient(listOf(glow.copy(alpha = 0.35f), Color.Transparent)), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(140.dp)
                .clip(CircleShape)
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
private fun HeaderIconButton(
    icon: ImageVector,
    state: HeaderButtonState,
    onClick: () -> Unit,
    title: String = ""
) {
    val infiniteTransition = rememberInfiniteTransition(label = "HeaderButtonAnim")

    val rotationAngle by if (state == HeaderButtonState.CONNECTING) {
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(1200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "Rotation"
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }

    val pulseAlpha by if (state == HeaderButtonState.CONNECTING) {
        infiniteTransition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.70f,
            animationSpec = infiniteRepeatable(
                animation = tween(800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "PulseAlpha"
        )
    } else {
        remember { mutableFloatStateOf(0.45f) }
    }

    val iconScale by if (state == HeaderButtonState.CONNECTING) {
        infiniteTransition.animateFloat(
            initialValue = 0.90f,
            targetValue = 1.08f,
            animationSpec = infiniteRepeatable(
                animation = tween(700, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "IconScale"
        )
    } else {
        remember { mutableFloatStateOf(1.0f) }
    }

    val colors = when (state) {
        HeaderButtonState.CONNECTED -> HeaderButtonColors(
            bgGradient = listOf(Green, GreenDark),
            borderColor = Green,
            iconTint = Bg,
            glowColor = Green.copy(alpha = 0.45f)
        )
        HeaderButtonState.CONNECTING -> HeaderButtonColors(
            bgGradient = listOf(Color(0xFFFFC107), Color(0xFFF57C00)),
            borderColor = Color(0xFFFFD54F),
            iconTint = Bg,
            glowColor = Color(0xFFFFB74D).copy(alpha = pulseAlpha)
        )
        HeaderButtonState.ERROR -> HeaderButtonColors(
            bgGradient = listOf(Color(0xFFEF5350), Color(0xFFC62828)),
            borderColor = Color(0xFFEF5350),
            iconTint = Bg,
            glowColor = Color(0xFFE57373).copy(alpha = 0.40f)
        )
        HeaderButtonState.INACTIVE -> HeaderButtonColors(
            bgGradient = listOf(Panel, Bg),
            borderColor = Stroke,
            iconTint = TextDim,
            glowColor = Color.Transparent
        )
    }

    Box(
        modifier = Modifier
            .size(56.dp)
            .background(
                brush = Brush.radialGradient(
                    colors = listOf(colors.glowColor, Color.Transparent)
                ),
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Brush.verticalGradient(colors.bgGradient))
                .border(1.5.dp, colors.borderColor, CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            if (state == HeaderButtonState.CONNECTING) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeWidth = 2.dp.toPx()
                    val highlightColor = Color(0xFFFFF59D)
                    val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                    val arcOffset = Offset(strokeWidth / 2f, strokeWidth / 2f)

                    rotate(rotationAngle) {
                        drawArc(
                            color = highlightColor,
                            startAngle = 0f,
                            sweepAngle = 110f,
                            useCenter = false,
                            style = DrawStroke(width = strokeWidth, cap = StrokeCap.Round),
                            size = arcSize,
                            topLeft = arcOffset
                        )
                        drawArc(
                            color = highlightColor.copy(alpha = 0.5f),
                            startAngle = 180f,
                            sweepAngle = 60f,
                            useCenter = false,
                            style = DrawStroke(width = strokeWidth, cap = StrokeCap.Round),
                            size = arcSize,
                            topLeft = arcOffset
                        )
                    }
                }
            }

            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = colors.iconTint,
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                    }
            )
        }
    }
}

@Composable
private fun ModeSwitch(mode: Mode, onChange: (Mode) -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .clip(shape)
            .background(Panel)
            .border(1.dp, Stroke, shape)
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        listOf(
            Mode.EXCLUDE to Icons.Filled.Public,
            Mode.ALLOW to Icons.Filled.Checklist
        ).forEach { (m, icon) ->
            val sel = m == mode
            IconButton(
                onClick = { onChange(m) },
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (sel) Green.copy(alpha = 0.25f) else Color.Transparent)
            ) { Icon(icon, null, tint = if (sel) Green else TextDim, modifier = Modifier.size(20.dp)) }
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
            Modifier
                .fillMaxWidth()
                .clip(card)
                .background(Panel)
                .border(1.dp, Green.copy(alpha = 0.6f), card)
                .clickable { open = true }
                .padding(horizontal = 16.dp, vertical = 14.dp),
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
