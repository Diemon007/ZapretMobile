package app.zapretmobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.zapretmobile.tg.TgWsProxy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.InetSocketAddress

/** Фоновая служба с локальным прокси для Telegram (работает независимо от VPN). */
class TgProxyService : Service() {

    private var proxy: TgWsProxy? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Dbg.init(this)
        Settings.init(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopProxy()
            return START_NOT_STICKY
        }
        startProxy()
        return START_STICKY
    }

    private fun startProxy() {
        if (proxy != null) return
        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
        val p = TgWsProxy(
            secretHex = Settings.tgSecret(),
            port = PORT,
            // если VPN включён, ByeDPI уже слушает порт 1080: запасной TCP-путь пойдёт через него
            socks = { if (ZapretVpnService.running.value) InetSocketAddress("127.0.0.1", ByeDpiRunner.PORT) else null },
            log = { Dbg.log("TG", it) },
            onStats = { ws, tcp, fail -> _stats.value = "WebSocket: $ws · TCP: $tcp · ошибок: $fail" }
        )
        try {
            p.start()
            proxy = p
            _running.value = true
            registerNetCallback()
            Dbg.log("TG", "прокси слушает 127.0.0.1:$PORT")
        } catch (e: Exception) {
            Dbg.log("TG", "ОШИБКА запуска (порт $PORT занят?): $e")
            p.stop()
            stopProxy()
        }
    }

    private fun registerNetCallback() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        var currentNet: Network? = null
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (currentNet != null && currentNet != network) {
                    proxy?.resetNetworkState()
                }
                currentNet = network
            }
            override fun onLost(network: Network) {
                if (currentNet == network) {
                    currentNet = null
                    proxy?.resetNetworkState()
                }
            }
        }
        runCatching {
            cm.registerDefaultNetworkCallback(cb)
            netCallback = cb
        }
    }

    private fun unregisterNetCallback() {
        val cb = netCallback ?: return
        netCallback = null
        runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) }
    }

    private fun stopProxy() {
        unregisterNetCallback()
        proxy?.stop()
        proxy = null
        _running.value = false
        _stats.value = ""
        Dbg.log("TG", "прокси остановлен")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        unregisterNetCallback()
        proxy?.stop()
        proxy = null
        _running.value = false
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Telegram-прокси", NotificationManager.IMPORTANCE_LOW)
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Telegram-прокси работает")
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_STOP = "app.zapretmobile.TG_STOP"
        const val PORT = 1443
        private const val CHANNEL_ID = "tgproxy"
        private const val NOTIF_ID = 2
        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running
        private val _stats = MutableStateFlow("")
        val stats: StateFlow<String> = _stats
    }
}
