package app.zapretmobile.ui

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zapretmobile.Settings
import app.zapretmobile.sstp.SstpManager
import app.zapretmobile.sstp.SstpState

private val cardShape = RoundedCornerShape(14.dp)

@Composable
fun SstpScreen(
    onOpenAppsVpn: () -> Unit,
    onOpenSitesVpn: () -> Unit,
    onBack: () -> Unit
) {
    val enabled by Settings.sstpEnabled.collectAsState()
    val sstpState by SstpManager.state.collectAsState()
    val lastError by SstpManager.lastError.collectAsState()

    val sstpMode by Settings.sstpMode.collectAsState()
    val host by Settings.sstpHost.collectAsState()
    val port by Settings.sstpPort.collectAsState()
    val username by Settings.sstpUsername.collectAsState()
    val password by Settings.sstpPassword.collectAsState()
    val authProtocol by Settings.sstpAuthProtocol.collectAsState()
    val useByeDpi by Settings.sstpUseByeDpi.collectAsState()
    val verifyCert by Settings.sstpVerifyCert.collectAsState()
    val customSni by Settings.sstpCustomSni.collectAsState()
    val autoFallback by Settings.sstpAutoFallback.collectAsState()

    var hostInput by remember(host) { mutableStateOf(host) }
    var portInput by remember(port) { mutableStateOf(port.toString()) }
    var userInput by remember(username) { mutableStateOf(username) }
    var passInput by remember(password) { mutableStateOf(password) }
    var passVisible by remember { mutableStateOf(false) }

    var showAdvanced by remember { mutableStateOf(false) }

    val scrollState = rememberScrollState()

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .systemBarsPadding()
            .padding(16.dp)
            .verticalScroll(scrollState)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Green)
            }
            Text("SSTP VPN", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        }

        Spacer(Modifier.height(12.dp))

        // Карточка статуса и переключателя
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val statusColor = when (sstpState) {
                            SstpState.CONNECTED -> Green
                            SstpState.CONNECTING -> Color(0xFFFFB74D)
                            SstpState.ERROR -> Color(0xFFEF5350)
                            else -> TextDim
                        }
                        Box(
                            Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when (sstpState) {
                                SstpState.CONNECTED -> "Подключено"
                                SstpState.CONNECTING -> "Подключение..."
                                SstpState.DISCONNECTING -> "Отключение..."
                                SstpState.ERROR -> "Ошибка подключения"
                                SstpState.DISCONNECTED -> "Отключено"
                            },
                            color = TextMain,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }

                    Switch(
                        checked = enabled,
                        onCheckedChange = { isChecked ->
                            val p = portInput.toIntOrNull() ?: 443
                            Settings.setSstpCredentials(hostInput.trim(), p, userInput.trim(), passInput)
                            Settings.setSstpEnabled(isChecked)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Bg,
                            checkedTrackColor = Green,
                            uncheckedThumbColor = TextDim,
                            uncheckedTrackColor = Stroke
                        )
                    )
                }

                if (sstpState == SstpState.ERROR && !lastError.isNullOrEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = lastError!!,
                        color = Color(0xFFEF5350),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // Карточка реквизитов подключения
        Text("Реквизиты сервера", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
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
                OutlinedTextField(
                    value = hostInput,
                    onValueChange = { hostInput = it },
                    label = { Text("Сервер (имя хоста или IP)", color = TextDim) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Green,
                        unfocusedBorderColor = Stroke,
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain
                    )
                )

                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = portInput,
                    onValueChange = { portInput = it },
                    label = { Text("Порт (по умолчанию 443)", color = TextDim) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Green,
                        unfocusedBorderColor = Stroke,
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain
                    )
                )

                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = userInput,
                    onValueChange = { userInput = it },
                    label = { Text("Имя пользователя (Логин)", color = TextDim) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Green,
                        unfocusedBorderColor = Stroke,
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain
                    )
                )

                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = passInput,
                    onValueChange = { passInput = it },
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
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Green,
                        unfocusedBorderColor = Stroke,
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain
                    )
                )

                Spacer(Modifier.height(12.dp))

                Button(
                    onClick = {
                        val p = portInput.toIntOrNull() ?: 443
                        Settings.setSstpCredentials(hostInput.trim(), p, userInput.trim(), passInput)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Bg)
                ) {
                    Text("Сохранить реквизиты", fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // Карточка выбора режима работы и списков
        Text("Режим трафика и списки VPN", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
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
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = sstpMode == Mode.EXCLUDE,
                        onClick = { Settings.setSstpMode(Mode.EXCLUDE) },
                        label = { Text("Весь трафик (с исключениями)", fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Green.copy(alpha = 0.2f),
                            selectedLabelColor = Green,
                            containerColor = Panel,
                            labelColor = TextDim
                        )
                    )
                    Spacer(Modifier.width(8.dp))
                    FilterChip(
                        selected = sstpMode == Mode.ALLOW,
                        onClick = { Settings.setSstpMode(Mode.ALLOW) },
                        label = { Text("Только выбранное", fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Green.copy(alpha = 0.2f),
                            selectedLabelColor = Green,
                            containerColor = Panel,
                            labelColor = TextDim
                        )
                    )
                }

                Spacer(Modifier.height(4.dp))
                Text(
                    if (sstpMode == Mode.EXCLUDE) "Весь интернет идет через VPN. Указанные приложения и сайты работают напрямую."
                    else "Через VPN идут только указанные сервисы. Все остальное идет напрямую.",
                    color = TextDim,
                    fontSize = 11.sp
                )

                Spacer(Modifier.height(12.dp))

                val appsText = if (sstpMode == Mode.EXCLUDE) "Исключить приложения (VPN)" else "Выбранные приложения (VPN)"
                val sitesText = if (sstpMode == Mode.EXCLUDE) "Исключить сайты (VPN)" else "Выбранные сайты (VPN)"

                OutlinedButton(
                    onClick = onOpenAppsVpn,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain)
                ) {
                    Text(appsText, fontSize = 13.sp)
                }

                Spacer(Modifier.height(6.dp))

                OutlinedButton(
                    onClick = onOpenSitesVpn,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain)
                ) {
                    Text(sitesText, fontSize = 13.sp)
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // Дополнительные параметры
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showAdvanced = !showAdvanced }
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Расширенные настройки", color = Green, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Icon(
                if (showAdvanced) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                null,
                tint = Green
            )
        }

        AnimatedVisibility(visible = showAdvanced) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(Panel)
                    .border(1.dp, Stroke, cardShape),
                colors = CardDefaults.cardColors(containerColor = Panel)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("Протокол аутентификации", color = TextMain, fontSize = 13.sp)
                    Row(Modifier.fillMaxWidth()) {
                        listOf("MSCHAPv2", "PAP", "EAP-MSCHAPv2").forEach { proto ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clickable { Settings.setSstpAdvanced(proto, useByeDpi, verifyCert, customSni) }
                                    .padding(end = 12.dp, top = 4.dp, bottom = 4.dp)
                            ) {
                                RadioButton(
                                    selected = authProtocol == proto,
                                    onClick = { Settings.setSstpAdvanced(proto, useByeDpi, verifyCert, customSni) },
                                    colors = RadioButtonDefaults.colors(selectedColor = Green)
                                )
                                Text(proto, color = TextMain, fontSize = 12.sp)
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Desync SSTP через ByeDPI", color = TextMain, fontSize = 13.sp)
                            Text("Обход блокировки самого VPN-сервера на порту 443", color = TextDim, fontSize = 11.sp)
                        }
                        Switch(
                            checked = useByeDpi,
                            onCheckedChange = { Settings.setSstpAdvanced(authProtocol, it, verifyCert, customSni) },
                            colors = SwitchDefaults.colors(checkedTrackColor = Green)
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Проверять SSL-сертификат", color = TextMain, fontSize = 13.sp)
                            Text("Отключите для самоподписанных сертификатов", color = TextDim, fontSize = 11.sp)
                        }
                        Switch(
                            checked = verifyCert,
                            onCheckedChange = { Settings.setSstpAdvanced(authProtocol, useByeDpi, it, customSni) },
                            colors = SwitchDefaults.colors(checkedTrackColor = Green)
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Авто-переход на Запрет DPI", color = TextMain, fontSize = 13.sp)
                            Text("Переключаться на Запрет при ошибке подключения VPN", color = TextDim, fontSize = 11.sp)
                        }
                        Switch(
                            checked = autoFallback,
                            onCheckedChange = { Settings.setSstpAutoFallback(it) },
                            colors = SwitchDefaults.colors(checkedTrackColor = Green)
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    OutlinedTextField(
                        value = customSni,
                        onValueChange = { Settings.setSstpAdvanced(authProtocol, useByeDpi, verifyCert, it) },
                        label = { Text("Кастомный SNI (при необходимости)", color = TextDim) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Green,
                            unfocusedBorderColor = Stroke,
                            focusedTextColor = TextMain,
                            unfocusedTextColor = TextMain
                        )
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}
