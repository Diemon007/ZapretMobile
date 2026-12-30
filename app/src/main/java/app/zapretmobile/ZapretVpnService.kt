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

        scope.launch {
            SstpManager.state.collect { state ->
                if (state == SstpState.ERROR && Settings.sstpEnabled.value && Settings.sstpAutoFallback.value) {
                    Dbg.log("VPN", "Сбой SSTP VPN! Запуск авто-резервирования (Fallback на Запрет DPI)")
                    Settings.setSstpEnabled(false)
                    startByeDpiVpn()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            return START_NOT_STICKY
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
        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
        if (Settings.sstpEnabled.value) {
            startSstpVpn()
        } else {
            startByeDpiVpn()
        }
    }

    private fun startSstpVpn() {
        Dbg.log("VPN", "Запуск режима SSTP VPN (Desync ByeDPI=${Settings.sstpUseByeDpi.value})")
        if (Settings.sstpUseByeDpi.value) {
            runner.start(buildArgs(Mode.EXCLUDE))
            thread {
                if (!runner.waitReady()) {
                    Dbg.log("VPN", "Предупреждение: ByeDPI SOCKS5 не ответил на порту ${ByeDpiRunner.PORT} за 2с")
                }
                sstpManager = SstpManager(this, Builder().setSession("Zapret Mobile SSTP")).also {
                    it.start()
                }
            }
        } else {
            sstpManager = SstpManager(this, Builder().setSession("Zapret Mobile SSTP")).also {
                it.start()
            }
        }
        _running.value = true
    }

    private fun startByeDpiVpn() {
        if (tun != null) return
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
            .addDisallowedApplication("com.google.android.gms")
            .addDisallowedApplication("com.android.vending")
            .addDisallowedApplication("com.android.chrome")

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

    private fun teardown() {
        alive = false
        gen++
        sstpManager?.stop()
        sstpManager = null
        runCatching { TProxyService.TProxyStopService() }
        runner.stop()
        tun?.close()
        tun = null
    }

    private fun stopVpn() {
        Dbg.log("VPN", "остановка")
        teardown()
        _running.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() = stopVpn()

    override fun onDestroy() {
        teardown()
        _running.value = false
        scope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Zapret Mobile", NotificationManager.IMPORTANCE_LOW)
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Zapret Mobile работает")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_STOP = "app.zapretmobile.STOP"
        const val ACTION_RESTART = "app.zapretmobile.RESTART"
        private const val CHANNEL_ID = "vpn"
        private const val NOTIF_ID = 1
        private const val MTU = 8500
        private const val TUN_ADDR = "198.18.0.1"
        private const val DNS_ADDR = "198.18.0.2"
        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running
    }
}
