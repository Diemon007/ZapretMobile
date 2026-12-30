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
import app.zapretmobile.ui.Mode
import hev.htproxy.TProxyService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import kotlin.concurrent.thread

class ZapretVpnService : VpnService() {

    private var tun: ParcelFileDescriptor? = null
    private val runner by lazy { ByeDpiRunner(this) }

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
        if (intent?.action == ACTION_RESTART) {
            if (tun != null) {
                teardown()
                startVpn()
            }
            return START_STICKY
        }
        startVpn()
        return START_STICKY
    }

    private fun startVpn() {
        if (tun != null) return
        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
        val mode = Settings.mode.value
        val only = Settings.appsOnly.value.filter { it != packageName }
        val skip = Settings.appsSkip.value
        if (mode == Mode.APPS && only.isEmpty()) {
            Dbg.log("VPN", "режим «только выбранные»: приложения не выбраны")
            stopVpn()
            return
        }
        val b = Builder()
            .setSession("Zapret Mobile")
            .setMtu(MTU)
            .addAddress(TUN_ADDR, 32)
            .addRoute("0.0.0.0", 0)          // IPv4-трафик в туннель
            .addAddress("fd00::1", 128)      // Перехват IPv6 для защиты от утечек на 4G/LTE
            .addRoute("::", 0)               // IPv6-маршрут в туннель
            .addDnsServer(DNS_ADDR)          // DNS отвечает сам hev (mapdns)
            .addDisallowedApplication("com.google.android.gms") // Исключаем сервисы Google для проверки связи
            .addDisallowedApplication("com.android.vending")
            .addDisallowedApplication("com.android.chrome") // Chrome часто использует свой стек, пусть ходит напрямую если надо
        if (mode == Mode.APPS) {
            // в туннель попадают только выбранные приложения (само наше приложение не в списке)
            only.forEach { runCatching { b.addAllowedApplication(it) } }
        } else {
            b.addDisallowedApplication(packageName) // ByeDPI в туннель не заворачиваем
            if (mode == Mode.ALL) skip.forEach { runCatching { b.addDisallowedApplication(it) } }
        }
        Dbg.log("VPN", "режим=$mode, приложений: обход=${only.size}, исключения=${skip.size}")
        tun = b.establish()
        val fd = tun?.fd
        if (fd == null) {
            Dbg.log("VPN", "ОШИБКА: establish() вернул null")
            stopVpn()
            return
        }
        Dbg.log("VPN", "туннель поднят")
        alive = true
        runner.start(buildArgs(mode))
        _running.value = true

        val g = ++gen
        thread {
            if (!runner.waitReady()) {
                Dbg.log("VPN", "предупреждение: ByeDPI не ответил на порту ${ByeDpiRunner.PORT} за 2с")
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
            Mode.APPS -> base
            Mode.ALL -> {
                val skip = Settings.sitesSkip.value
                if (skip.isEmpty()) base else {
                    val f = File(filesDir, "hosts_skip.txt")
                    f.writeText(skip.joinToString("\n") + "\n")
                    Dbg.log("VPN", "сайтов-исключений: ${skip.size}")
                    ByeDpiRunner.withoutHosts(base, f.absolutePath)
                }
            }
            Mode.LISTS -> {
                val only = Settings.sitesOnly.value
                if (only.isEmpty()) {
                    Dbg.log("VPN", "режим «списки»: список сайтов пуст, обход не применяется")
                    emptyList()
                } else {
                    val f = File(filesDir, "hosts_only.txt")
                    f.writeText(only.joinToString("\n") + "\n")
                    Dbg.log("VPN", "режим «списки»: сайтов ${only.size}")
                    ByeDpiRunner.withHosts(base, f.absolutePath)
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
