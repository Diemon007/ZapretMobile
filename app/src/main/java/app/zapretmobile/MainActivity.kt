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
import app.zapretmobile.ui.AppsScreen
import app.zapretmobile.ui.LogsScreen
import app.zapretmobile.ui.MainScreen
import app.zapretmobile.ui.Mode
import app.zapretmobile.ui.SitesScreen
import app.zapretmobile.ui.TelegramScreen
import app.zapretmobile.ui.ZapretTheme

enum class Screen { MAIN, APPS, SITES, TELEGRAM, LOGS }

class MainActivity : ComponentActivity() {

    private var screen by mutableStateOf(Screen.MAIN)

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
                val lines by Dbg.lines.collectAsState()
                val mode by Settings.mode.collectAsState()
                val selectedProfile by Settings.profile.collectAsState()
                val appsOnly by Settings.appsOnly.collectAsState()
                val appsSkip by Settings.appsSkip.collectAsState()
                val sitesOnly by Settings.sitesOnly.collectAsState()
                val sitesSkip by Settings.sitesSkip.collectAsState()
                val recentDomains by DomainTracker.recent.collectAsState()
                val tgRunning by TgProxyService.running.collectAsState()
                val tgStats by TgProxyService.stats.collectAsState()
                when (screen) {
                    Screen.MAIN -> MainScreen(
                        running = running,
                        tgRunning = tgRunning,
                        mode = mode,
                        selectedProfile = selectedProfile,
                        onProfileChange = { Settings.setProfile(it); applyIfRunning() },
                        onMode = { Settings.setMode(it); applyIfRunning() },
                        onOpenApps = { screen = Screen.APPS },
                        onOpenSites = { screen = Screen.SITES },
                        onOpenTelegram = { screen = Screen.TELEGRAM },
                        onOpenLogs = { screen = Screen.LOGS },
                        onToggle = {
                            Dbg.log("UI", "нажатие, running=$running")
                            if (running) stopVpn() else requestStart()
                        }
                    )
                    Screen.APPS -> {
                        BackHandler { closeApps() }
                        AppsScreen(
                            mode,
                            if (mode == Mode.APPS) appsOnly else appsSkip,
                            { Settings.toggleApp(mode, it) },
                            ::closeApps
                        )
                    }
                    Screen.TELEGRAM -> {
                        BackHandler { screen = Screen.MAIN }
                        TelegramScreen(
                            running = tgRunning,
                            stats = tgStats,
                            link = Settings.tgLink(TgProxyService.PORT),
                            onToggle = { on -> if (on) startTg() else stopTg() },
                            onBack = { screen = Screen.MAIN }
                        )
                    }
                    Screen.SITES -> {
                        BackHandler { closeApps() }
                        SitesScreen(
                            mode,
                            if (mode == Mode.LISTS) sitesOnly else sitesSkip,
                            recentDomains,
                            { Settings.addSites(mode, it) },
                            { Settings.removeSite(mode, it) },
                            ::closeApps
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

    private fun closeApps() {
        screen = Screen.MAIN
        applyIfRunning()
    }

    /** Если VPN уже включён, перезапускаем его с новыми настройками. */
    private fun applyIfRunning() {
        if (ZapretVpnService.running.value) {
            startService(
                Intent(this, ZapretVpnService::class.java).setAction(ZapretVpnService.ACTION_RESTART)
            )
        }
    }

    private fun installCrashLogger() {
        Dbg.init(this)
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            Dbg.log("CRASH", "${t.name}: $e\n" + e.stackTrace.take(8).joinToString("\n"))
            prev?.uncaughtException(t, e)
        }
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
