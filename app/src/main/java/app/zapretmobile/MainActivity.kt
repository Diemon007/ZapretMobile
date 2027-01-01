package app.zapretmobile

import android.Manifest
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.zapretmobile.sstp.SstpManager
import app.zapretmobile.sstp.SstpState
import app.zapretmobile.ui.AppsScreen
import app.zapretmobile.ui.LogsScreen
import app.zapretmobile.ui.MainScreen
import app.zapretmobile.ui.SettingsScreen
import app.zapretmobile.ui.SitesScreen
import app.zapretmobile.ui.TelegramScreen
import app.zapretmobile.ui.ZapretTheme

enum class Screen { MAIN, SETTINGS, APPS, SITES, TELEGRAM, LOGS }

class MainActivity : ComponentActivity() {

    private var screen by mutableStateOf(Screen.MAIN)
    private var isVpnTabForAppsOrSites by mutableStateOf(false)

    private val vpnConsent = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { if (it.resultCode == RESULT_OK) startVpn() }

    private val notifPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashLogger()
        Settings.init(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        if (Build.VERSION.SDK_INT >= 33) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            ZapretTheme {
                val running by ZapretVpnService.running.collectAsState()
                val zapretActive by ZapretVpnService.zapretEnabled.collectAsState()
                val lines by Dbg.lines.collectAsState()
                val mode by Settings.mode.collectAsState()
                val selectedProfile by Settings.profile.collectAsState()
                val tgRunning by TgProxyService.running.collectAsState()
                val sstpState by SstpManager.state.collectAsState()
                val sstpRunning = sstpState == SstpState.CONNECTED

                when (screen) {
                    Screen.MAIN -> MainScreen(
                        running = running && zapretActive,
                        tgRunning = tgRunning,
                        sstpRunning = sstpRunning,
                        mode = mode,
                        selectedProfile = selectedProfile,
                        onProfileChange = { Settings.setProfile(it); applyIfRunning() },
                        onMode = { Settings.setMode(it); applyIfRunning() },
                        onSstpMode = { Settings.setSstpMode(it); applyIfRunning() },
                        onOpenApps = { isVpnTabForAppsOrSites = false; screen = Screen.APPS },
                        onOpenSites = { isVpnTabForAppsOrSites = false; screen = Screen.SITES },
                        onOpenSettings = { screen = Screen.SETTINGS },
                        onToggleZapret = {
                            val nextZapret = !zapretActive
                            ZapretVpnService.setZapretEnabled(nextZapret)
                            val sstpEnabled = Settings.sstpEnabled.value
                            if (!nextZapret && !sstpEnabled) {
                                stopVpn()
                            } else if (ZapretVpnService.running.value) {
                                val (sstpChanged, _) = Settings.consumePendingChangesTypes()
                                val action = if (sstpChanged) ZapretVpnService.ACTION_RESTART else ZapretVpnService.ACTION_UPDATE_ZAPRET
                                startService(Intent(this, ZapretVpnService::class.java).setAction(action))
                            } else if (nextZapret && mode == app.zapretmobile.ui.Mode.ALLOW && Settings.appsOnly.value.isEmpty() && Settings.sitesOnly.value.isEmpty() && !sstpEnabled) {
                                android.widget.Toast.makeText(
                                    this,
                                    "Для включения в режиме «Белый список» добавьте приложения или сайты",
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                                ZapretVpnService.setZapretEnabled(false)
                            } else {
                                requestStart()
                            }
                        },
                        onToggleSstp = {
                            val host = Settings.sstpHost.value.trim()
                            val user = Settings.sstpUsername.value.trim()
                            if (!Settings.sstpEnabled.value && (host.isEmpty() || user.isEmpty())) {
                                android.widget.Toast.makeText(
                                    this,
                                    "Укажите адрес сервера и логин SSTP в настройках",
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                                screen = Screen.SETTINGS
                            } else {
                                val nextSstp = !Settings.sstpEnabled.value
                                Settings.setSstpEnabled(nextSstp)
                                val zapretActive = ZapretVpnService.zapretEnabled.value
                                if (!nextSstp && !zapretActive) {
                                    stopVpn()
                                } else if (ZapretVpnService.running.value) {
                                    val (sstpChanged, _) = Settings.consumePendingChangesTypes()
                                    val action = if (sstpChanged) ZapretVpnService.ACTION_RESTART else ZapretVpnService.ACTION_UPDATE_ZAPRET
                                    startService(Intent(this, ZapretVpnService::class.java).setAction(action))
                                } else {
                                    requestStart()
                                }
                            }
                        },
                        onToggleTg = {
                            if (tgRunning) stopTg() else startTg()
                        }
                    )
                    Screen.SETTINGS -> {
                        BackHandler { closeSubScreen() }
                        SettingsScreen(
                            onOpenLogs = { screen = Screen.LOGS },
                            onBack = ::closeSubScreen
                        )
                    }
                    Screen.APPS -> {
                        BackHandler { closeSubScreen() }
                        AppsScreen(
                            initialIsVpn = isVpnTabForAppsOrSites,
                            onBack = ::closeSubScreen
                        )
                    }
                    Screen.SITES -> {
                        BackHandler { closeSubScreen() }
                        SitesScreen(
                            initialIsVpn = isVpnTabForAppsOrSites,
                            onBack = ::closeSubScreen
                        )
                    }
                    Screen.TELEGRAM -> {
                        BackHandler { screen = Screen.MAIN }
                        TelegramScreen(
                            running = tgRunning,
                            stats = TgProxyService.stats.collectAsState().value,
                            link = Settings.tgLink(TgProxyService.PORT),
                            onToggle = { on -> if (on) startTg() else stopTg() },
                            onBack = { screen = Screen.MAIN }
                        )
                    }
                    Screen.LOGS -> {
                        BackHandler { screen = Screen.MAIN }
                        LogsScreen(
                            logLines = lines,
                            onBack = { screen = Screen.MAIN }
                        )
                    }
                }
            }
        }
    }

    private fun startTg() {
        startForegroundService(Intent(this, TgProxyService::class.java))
    }

    private fun stopTg() {
        startService(Intent(this, TgProxyService::class.java).setAction(TgProxyService.ACTION_STOP))
    }

    private fun closeSubScreen() {
        screen = Screen.MAIN
        applyIfRunning()
    }

    /** Если VPN уже включён, обновляем настройки. При изменениях Запрета — без лишнего переподключения SSTP VPN. */
    private fun applyIfRunning() {
        val (sstpChanged, zapretChanged) = Settings.consumePendingChangesTypes()
        if (!sstpChanged && !zapretChanged) return
        if (ZapretVpnService.running.value) {
            val action = if (sstpChanged) ZapretVpnService.ACTION_RESTART else ZapretVpnService.ACTION_UPDATE_ZAPRET
            startService(
                Intent(this, ZapretVpnService::class.java).setAction(action)
            )
        }
    }

    private fun installCrashLogger() {
        Dbg.init(this)
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler(object : Thread.UncaughtExceptionHandler {
            override fun uncaughtException(t: Thread, e: Throwable) {
                Dbg.log("CRASH", "${t.name}: $e\n" + e.stackTrace.take(8).joinToString("\n"))
                prev?.uncaughtException(t, e)
            }
        })
    }

    private fun requestStart() {
        val consent = VpnService.prepare(this)
        if (consent != null) vpnConsent.launch(consent) else startVpn()
    }

    private fun startVpn() {
        startForegroundService(Intent(this, ZapretVpnService::class.java))
    }

    private fun stopVpn() {
        startService(
            Intent(this, ZapretVpnService::class.java).setAction(ZapretVpnService.ACTION_STOP)
        )
    }
}
