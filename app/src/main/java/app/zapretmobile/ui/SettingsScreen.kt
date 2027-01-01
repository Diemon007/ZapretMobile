package app.zapretmobile.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zapretmobile.Settings
import app.zapretmobile.TgProxyService
import app.zapretmobile.sstp.SstpManager
import app.zapretmobile.sstp.SstpState

private val cardShape = RoundedCornerShape(14.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onOpenLogs: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    val sstpState by SstpManager.state.collectAsState()
    val lastError by SstpManager.lastError.collectAsState()

    // SSTP Settings
    val host by Settings.sstpHost.collectAsState()
    val port by Settings.sstpPort.collectAsState()
    val username by Settings.sstpUsername.collectAsState()
    val password by Settings.sstpPassword.collectAsState()
    val authProtocol by Settings.sstpAuthProtocol.collectAsState()
    val verifyCert by Settings.sstpVerifyCert.collectAsState()
    val customSni by Settings.sstpCustomSni.collectAsState()
    val autoFallback by Settings.sstpAutoFallback.collectAsState()

    var hostInput by remember(host) { mutableStateOf(host) }
    var portInput by remember(port) { mutableStateOf(port.toString()) }
    var userInput by remember(username) { mutableStateOf(username) }
    var passInput by remember(password) { mutableStateOf(password) }
    var passVisible by remember { mutableStateOf(false) }

    var selectedAuth by remember(authProtocol) { mutableStateOf(authProtocol) }
    var authDropdownOpen by remember { mutableStateOf(false) }

    var verifyCertChecked by remember(verifyCert) { mutableStateOf(verifyCert) }
    var autoFallbackChecked by remember(autoFallback) { mutableStateOf(autoFallback) }
    var customSniInput by remember(customSni) { mutableStateOf(customSni) }

    // Telegram Settings
    val tgRunning by TgProxyService.running.collectAsState()
    val tgStats by TgProxyService.stats.collectAsState()
    val tgLink = remember { Settings.tgLink(TgProxyService.PORT) }

    fun saveSstpCredentials() {
        val p = portInput.toIntOrNull() ?: 443
        Settings.setSstpCredentials(hostInput.trim(), p, userInput.trim(), passInput.trim())
        Settings.setSstpAdvanced(selectedAuth, true, verifyCertChecked, customSniInput.trim())
        Settings.setSstpAutoFallback(autoFallbackChecked)
    }

    androidx.activity.compose.BackHandler {
        saveSstpCredentials()
        onBack()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .systemBarsPadding()
            .padding(16.dp)
            .verticalScroll(scrollState)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                saveSstpCredentials()
                onBack()
            }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Green)
            }
            Text("Настройки", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }

        Spacer(Modifier.height(16.dp))

        // SECTION: SSTP VPN
        SectionHeader("SSTP VPN Сервер", Icons.Filled.VpnKey)
        Spacer(Modifier.height(8.dp))

        if (sstpState == SstpState.ERROR && !lastError.isNullOrEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF5C1D1D)),
                shape = cardShape,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text("⚠️ Ошибка подключения к VPN:", color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(lastError!!, color = Color.White, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(Panel)
                .border(1.dp, Stroke, cardShape),
            colors = CardDefaults.cardColors(containerColor = Panel)
        ) {
            Column(Modifier.padding(16.dp)) {
                OutlinedTextField(
                    value = hostInput,
                    onValueChange = { hostInput = it; saveSstpCredentials() },
                    label = { Text("Адрес сервера (Host)", color = TextDim) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain,
                        focusedBorderColor = Green,
                        unfocusedBorderColor = Stroke
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = portInput,
                    onValueChange = { portInput = it; saveSstpCredentials() },
                    label = { Text("Порт", color = TextDim) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain,
                        focusedBorderColor = Green,
                        unfocusedBorderColor = Stroke
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = userInput,
                    onValueChange = { userInput = it; saveSstpCredentials() },
                    label = { Text("Имя пользователя", color = TextDim) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain,
                        focusedBorderColor = Green,
                        unfocusedBorderColor = Stroke
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = passInput,
                    onValueChange = { passInput = it; saveSstpCredentials() },
                    label = { Text("Пароль", color = TextDim) },
                    singleLine = true,
                    visualTransformation = if (passVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passVisible = !passVisible }) {
                            Icon(
                                if (passVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                null,
                                tint = TextDim
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain,
                        focusedBorderColor = Green,
                        unfocusedBorderColor = Stroke
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(12.dp))

                Text("Протокол авторизации", color = TextDim, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                Box(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Bg)
                            .border(1.dp, Stroke, RoundedCornerShape(8.dp))
                            .clickable { authDropdownOpen = true }
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(selectedAuth, color = TextMain, fontWeight = FontWeight.Medium)
                        Icon(Icons.Filled.ArrowDropDown, null, tint = Green)
                    }

                    DropdownMenu(
                        expanded = authDropdownOpen,
                        onDismissRequest = { authDropdownOpen = false },
                        modifier = Modifier.background(Panel).border(1.dp, Stroke, RoundedCornerShape(8.dp))
                    ) {
                        listOf("MSCHAPv2", "PAP", "EAP-MSCHAPv2").forEach { proto ->
                            DropdownMenuItem(
                                text = { Text(proto, color = if (proto == selectedAuth) Green else TextMain) },
                                onClick = {
                                    selectedAuth = proto
                                    authDropdownOpen = false
                                    saveSstpCredentials()
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                SwitchRow(
                    title = "Проверять SSL-сертификат",
                    subtitle = "Проверка подлинности SSL сертификата сервера",
                    checked = verifyCertChecked,
                    onCheckedChange = { verifyCertChecked = it; saveSstpCredentials() }
                )

                Spacer(Modifier.height(8.dp))

                SwitchRow(
                    title = "Авто-резервирование (Fallback)",
                    subtitle = "При сбое SSTP автоматически переключать на Запрет DPI",
                    checked = autoFallbackChecked,
                    onCheckedChange = { autoFallbackChecked = it; saveSstpCredentials() }
                )

                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = customSniInput,
                    onValueChange = { customSniInput = it; saveSstpCredentials() },
                    label = { Text("Кастомный SNI (опционально)", color = TextDim) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain,
                        focusedBorderColor = Green,
                        unfocusedBorderColor = Stroke
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        // SECTION: Telegram Proxy
        SectionHeader("Telegram Прокси", Icons.AutoMirrored.Filled.Send)
        Spacer(Modifier.height(8.dp))

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(Panel)
                .border(1.dp, Stroke, cardShape),
            colors = CardDefaults.cardColors(containerColor = Panel)
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (tgRunning) "Прокси активен (Порт ${TgProxyService.PORT})" else "Прокси выключен",
                        color = if (tgRunning) Green else TextDim,
                        fontWeight = FontWeight.SemiBold
                    )
                    Switch(
                        checked = tgRunning,
                        onCheckedChange = { on ->
                            if (on) {
                                context.startForegroundService(Intent(context, TgProxyService::class.java))
                            } else {
                                context.startService(Intent(context, TgProxyService::class.java).setAction(TgProxyService.ACTION_STOP))
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Bg,
                            checkedTrackColor = Green,
                            uncheckedThumbColor = TextDim,
                            uncheckedTrackColor = Stroke
                        )
                    )
                }

                if (tgRunning) {
                    Spacer(Modifier.height(8.dp))
                    Text(tgStats, color = TextDim, fontSize = 12.sp)

                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(tgLink)))
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Bg),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Подключить", fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("tg_proxy", tgLink))
                                Toast.makeText(context, "Ссылка скопирована", Toast.LENGTH_SHORT).show()
                            },
                            border = ButtonDefaults.outlinedButtonBorder(enabled = true).copy(brush = androidx.compose.ui.graphics.SolidColor(Green)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Копировать", color = Green)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        // SECTION: Logs & Diagnostics
        SectionHeader("Диагностика", Icons.Filled.BugReport)
        Spacer(Modifier.height(8.dp))

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(Panel)
                .border(1.dp, Stroke, cardShape),
            colors = CardDefaults.cardColors(containerColor = Panel)
        ) {
            Column(Modifier.padding(16.dp)) {
                SettingsActionRow(
                    icon = Icons.AutoMirrored.Filled.ReceiptLong,
                    title = "Системные логи",
                    subtitle = "Просмотр отладочных сообщений и консоли",
                    onClick = onOpenLogs
                )
            }
        }

        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun SectionHeader(title: String, icon: ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Green, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(title, color = Green, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextDim, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Bg,
                checkedTrackColor = Green,
                uncheckedThumbColor = TextDim,
                uncheckedTrackColor = Stroke
            )
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .extClickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Green.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = Green, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = TextMain, fontWeight = FontWeight.Medium, fontSize = 14.sp)
            Text(subtitle, color = TextDim, fontSize = 11.sp)
        }
        Icon(Icons.Filled.ChevronRight, null, tint = TextDim)
    }
}

private fun Modifier.extClickable(onClick: () -> Unit) = this.fillMaxWidth().clickable(onClick = onClick)
