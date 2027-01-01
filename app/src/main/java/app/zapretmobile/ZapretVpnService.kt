package app.zapretmobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.zapretmobile.sstp.SstpManager
import app.zapretmobile.sstp.SstpState
import app.zapretmobile.ui.Mode
import hev.htproxy.TProxyService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import kotlin.concurrent.thread

class ZapretVpnService : VpnService() {

    val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var tun: ParcelFileDescriptor? = null
    private val runner by lazy { ByeDpiRunner(this) }
    private var sstpManager: SstpManager? = null

    @Volatile
    private var alive = false

    @Volatile
    private var gen = 0

    override fun onCreate() {
        super.onCreate()
        Dbg.init(this)
        Settings.init(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_UPDATE_ZAPRET) {
            updateZapretDpi()
            return START_STICKY
        }
        if (intent?.action == ACTION_RESTART) {
            teardown()
            startVpn()
            return START_STICKY
        }
        startVpn()
        return START_STICKY
    }

    private fun startVpn() {
        val runZapret = _zapretEnabled.value
        val runSstp = Settings.sstpEnabled.value

        if (!runZapret && !runSstp) {
            Dbg.log("VPN", "Ни Запрет DPI, ни SSTP VPN не включены. Остановка службы.")
            stopVpn()
            return
        }

        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification(runZapret, runSstp),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )

        Dbg.log("VPN", "Запуск службы VPN (Запрет DPI=$runZapret, SSTP VPN=$runSstp)")

        if (runSstp) {
            startSstpVpn(runZapret)
        } else if (runZapret) {
            startByeDpiVpn()
        }
    }

    fun onSstpFailed() {
        scope.launch(Dispatchers.Main) {
            val runZapret = _zapretEnabled.value
            if (runZapret) {
                Dbg.log("VPN", "SSTP сбоил. Авто-переключение на Запрет DPI.")
                sstpManager?.stop(userInitiated = false)
                sstpManager = null
                startByeDpiVpn()
            } else {
                Dbg.log("VPN", "SSTP сбоил, Запрет DPI выключен. Остановка VPN.")
                stopVpn(userInitiated = false)
            }
        }
    }

    fun updateZapretDpi() {
        val runZapret = _zapretEnabled.value
        val runSstp = Settings.sstpEnabled.value
        val isSstpActive = sstpManager != null && SstpManager.state.value != SstpState.DISCONNECTED && SstpManager.state.value != SstpState.ERROR

        if (isSstpActive && runSstp) {
            if (runZapret) {
                val mode = Settings.mode.value
                runner.start(buildArgs(mode))
                Dbg.log("VPN", "Горячее обновление ByeDPI при активном SSTP VPN")
            } else {
                runner.stop()
                Dbg.log("VPN", "Отключение ByeDPI при активном SSTP VPN")
            }
            updateNotification(runZapret, runSstp)
            return
        }

        teardown()
        startVpn()
    }

    private fun updateNotification(runZapret: Boolean, runSstp: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(runZapret, runSstp))
    }

    private fun startSstpVpn(alsoRunZapret: Boolean) {
        val useByeDpi = Settings.sstpUseByeDpi.value || alsoRunZapret
        if (useByeDpi) {
            val mode = Settings.mode.value
            runner.start(buildArgs(mode))
        }

        thread {
            if (useByeDpi && !runner.waitReady()) {
                Dbg.log("VPN", "Предупреждение: ByeDPI SOCKS5 не ответил на порту ${ByeDpiRunner.PORT} за 2с")
            }
            sstpManager = SstpManager(this, Builder().setSession("Zapret Mobile SSTP")).also {
                it.start()
            }
        }
        _running.value = true
    }

    private fun startByeDpiVpn() {
        if (tun != null) {
            runCatching { TProxyService.TProxyStopService() }
            tun?.close()
            tun = null
        }
        val mode = Settings.mode.value
        val only = Settings.appsOnly.value.filter { it != packageName }
        val skip = Settings.appsSkip.value

        if (mode == Mode.ALLOW && only.isEmpty() && Settings.sitesOnly.value.isEmpty()) {
            Dbg.log("VPN", "Режим «Только выбранное»: списки приложений и сайтов пусты")
            stopVpn()
            return
        }

        val b = Builder()
            .setSession("Zapret Mobile")
            .setMtu(MTU)
            .addAddress(TUN_ADDR, 32)
            .addRoute("0.0.0.0", 0)
            .addAddress("fd00::1", 128)
            .addRoute("::", 0)
            .addDnsServer(DNS_ADDR)
            .addDnsServer("1.1.1.1")
            .addDnsServer("8.8.8.8")
            .addDisallowedApplication("com.google.android.gms")
            .addDisallowedApplication("com.android.vending")

        if (mode == Mode.ALLOW) {
            only.forEach { runCatching { b.addAllowedApplication(it) } }
        } else {
            b.addDisallowedApplication(packageName)
            skip.forEach { runCatching { b.addDisallowedApplication(it) } }
        }

        Dbg.log("VPN", "Режим=$mode (Запрет DPI), приложений: обход=${only.size}, исключения=${skip.size}")
        tun = b.establish()
        val fd = tun?.fd
        if (fd == null) {
            Dbg.log("VPN", "ОШИБКА: establish() вернул null")
            stopVpn()
            return
        }

        Dbg.log("VPN", "Туннель Запрет DPI поднят")
        alive = true
        runner.start(buildArgs(mode))
        _running.value = true

        val g = ++gen
        thread {
            if (!runner.waitReady()) {
                Dbg.log("VPN", "Предупреждение: ByeDPI не ответил на порту ${ByeDpiRunner.PORT} за 2с")
            }
            if (!alive || g != gen) return@thread
            startTunnel(fd)
            try {
                while (alive && g == gen) {
                    Thread.sleep(5000)
                    val s = TProxyService.TProxyGetStats()
                    Dbg.log("TUN", "вых ${s[0]} пак/${s[1]} Б, вх ${s[2]} пак/${s[3]} Б")
                }
            } catch (e: Throwable) {
                Dbg.log("TEST", "ОШИБКА: $e")
            }
        }
    }

    /** Параметры ByeDPI в зависимости от режима, выбранного профиля и списков сайтов. */
    private fun buildArgs(mode: Mode): List<String> {
        val base = Settings.profile.value.args
        Dbg.log("VPN", "профиль=${Settings.profile.value.name}, аргументов=${base.size}")
        return when (mode) {
            Mode.ALLOW -> {
                val only = Settings.sitesOnly.value
                if (only.isEmpty()) base else {
                    val f = File(filesDir, "hosts_only.txt")
                    f.writeText(only.joinToString("\n") + "\n")
                    ByeDpiRunner.withHosts(base, f.absolutePath)
                }
            }
            Mode.EXCLUDE -> {
                val skip = Settings.sitesSkip.value
                if (skip.isEmpty()) base else {
                    val f = File(filesDir, "hosts_skip.txt")
                    f.writeText(skip.joinToString("\n") + "\n")
                    ByeDpiRunner.withoutHosts(base, f.absolutePath)
                }
            }
        }
    }

    private fun startTunnel(fd: Int) {
        try {
            val dir = getExternalFilesDir(null) ?: filesDir
            val cfg = File(filesDir, "hev.yml")
            cfg.writeText(
                """
                tunnel:
                  mtu: $MTU
                  ipv4: $TUN_ADDR
                  ipv6: 'fd00::1'
                socks5:
                  port: ${ByeDpiRunner.PORT}
                  address: 127.0.0.1
                  udp: 'udp'
                mapdns:
                  address: $DNS_ADDR
                  port: 53
                  network: 198.19.0.0
                  netmask: 255.255.0.0
                  cache-size: 10000
                misc:
                  connect-timeout: 5000
                  log-file: ${File(dir, "hev.log").absolutePath}
                  log-level: warn
                """.trimIndent()
            )
            val ok = TProxyService.TProxyStartService(cfg.absolutePath, fd)
            Dbg.log("TUN", "hev запущен=$ok")
        } catch (e: Throwable) {
            Dbg.log("TUN", "ОШИБКА hev: $e")
        }
    }

    private fun teardown(userInitiated: Boolean = true) {
        alive = false
        gen++
        sstpManager?.stop(userInitiated)
        sstpManager = null
        runCatching { TProxyService.TProxyStopService() }
        runner.stop()
        tun?.close()
        tun = null
    }

    private fun stopVpn(userInitiated: Boolean = true) {
        Dbg.log("VPN", "остановка (userInitiated=$userInitiated)")
        teardown(userInitiated)
        _running.value = false
        _zapretEnabled.value = false
        Settings.setSstpEnabled(false)
        if (userInitiated) {
            SstpManager.resetState()
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() = stopVpn(userInitiated = true)

    override fun onDestroy() {
        teardown(userInitiated = false)
        _running.value = false
        _zapretEnabled.value = false
        Settings.setSstpEnabled(false)
        scope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(runZapret: Boolean, runSstp: Boolean): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Zapret Mobile", NotificationManager.IMPORTANCE_LOW)
        )
        val title = when {
            runZapret && runSstp -> "Запрет DPI + SSTP VPN активно"
            runSstp -> "SSTP VPN активно"
            else -> "Запрет DPI активно"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_STOP = "app.zapretmobile.STOP"
        const val ACTION_RESTART = "app.zapretmobile.RESTART"
        const val ACTION_UPDATE_ZAPRET = "app.zapretmobile.UPDATE_ZAPRET"
        private const val CHANNEL_ID = "vpn"
        private const val NOTIF_ID = 1
        private const val MTU = 8500
        private const val TUN_ADDR = "198.18.0.1"
        private const val DNS_ADDR = "198.18.0.2"

        private val _zapretEnabled = MutableStateFlow(false)
        val zapretEnabled: StateFlow<Boolean> = _zapretEnabled

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running

        fun setZapretEnabled(enabled: Boolean) {
            if (_zapretEnabled.value != enabled) {
                _zapretEnabled.value = enabled
                Settings.markZapretChanged()
            }
        }
    }
}
