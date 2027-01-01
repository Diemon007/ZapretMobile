package app.zapretmobile.sstp

import android.net.VpnService
import app.zapretmobile.Dbg
import app.zapretmobile.Settings
import app.zapretmobile.ZapretVpnService
import app.zapretmobile.sstp.client.SSTP_REQUEST_TIMEOUT
import app.zapretmobile.sstp.client.SstpClient
import app.zapretmobile.sstp.client.ppp.*
import app.zapretmobile.sstp.client.ppp.auth.*
import app.zapretmobile.sstp.io.IncomingManager
import app.zapretmobile.sstp.io.OutgoingManager
import app.zapretmobile.sstp.unit.SSTP_MESSAGE_TYPE_CALL_ABORT
import app.zapretmobile.sstp.unit.SSTP_MESSAGE_TYPE_CALL_DISCONNECT
import app.zapretmobile.sstp.unit.SSTP_MESSAGE_TYPE_CALL_DISCONNECT_ACK
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

enum class SstpState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTING,
    ERROR
}

class SstpManager(private val service: ZapretVpnService, private val builder: VpnService.Builder) {
    val instanceId: String = UUID.randomUUID().toString()

    companion object {
        private val _state = MutableStateFlow(SstpState.DISCONNECTED)
        val state: StateFlow<SstpState> = _state

        private val _lastError = MutableStateFlow<String?>(null)
        val lastError: StateFlow<String?> = _lastError

        @Volatile
        private var activeInstanceId: String? = null

        @Volatile
        var isStopping = false
            private set

        fun updateState(instanceId: String?, newState: SstpState, errorText: String? = null) {
            if (instanceId != null && instanceId != activeInstanceId) {
                return
            }
            if (newState == SstpState.CONNECTING) {
                _lastError.value = null
            }
            if (instanceId != null && _state.value == SstpState.ERROR && (newState == SstpState.DISCONNECTED || newState == SstpState.DISCONNECTING)) {
                return
            }
            _state.value = newState
            if (errorText != null) {
                _lastError.value = errorText
                Dbg.log("SSTP", "Ошибка VPN: $errorText")
            }
            if (newState == SstpState.ERROR && !isStopping) {
                Settings.setSstpEnabled(false)
            }
        }

        fun resetState() {
            _state.value = SstpState.DISCONNECTED
            _lastError.value = null
        }
    }

    private val bridge = SstpBridge(service, builder)
    private var sstpClient: SstpClient? = null
    private var pppClient: PPPClient? = null
    private var incomingManager: IncomingManager? = null
    private var outgoingManager: OutgoingManager? = null

    private var lcpClient: LCPClient? = null
    private var papClient: PAPClient? = null
    private var chapClient: ChapClient? = null
    private var eapClient: EAPClient? = null
    private var ipcpClient: IpcpClient? = null
    private var ipv6cpClient: Ipv6cpClient? = null

    private var jobMain: Job? = null
    private val mutex = Mutex()

    private fun attachHandler() {
        bridge.handler = CoroutineExceptionHandler { _, throwable ->
            if (isStopping || instanceId != activeInstanceId) return@CoroutineExceptionHandler
            Dbg.log("SSTP", "Критическая ошибка SSTP: ${throwable.message}\n${throwable.stackTraceToString()}")
            kill(false) {
                updateState(instanceId, SstpState.ERROR, "Ошибка: ${throwable.localizedMessage ?: throwable.message}")
                service.onSstpFailed()
            }
        }
    }

    fun start() {
        activeInstanceId = instanceId
        isStopping = false
        attachHandler()
        updateState(instanceId, SstpState.CONNECTING, null)

        jobMain = service.scope.launch(bridge.handler) {
            bridge.attachSSLTerminal()
            bridge.attachIPTerminal()

            Dbg.log("SSTP", "Инициализация SSL терминала...")
            bridge.sslTerminal!!.initialize()
            if (!expectProceeded(Where.SSL, 15000L)) return@launch

            Dbg.log("SSTP", "Запуск менеджера входящих пакетов...")
            IncomingManager(bridge).also {
                it.launchJobMain()
                incomingManager = it
            }

            Dbg.log("SSTP", "Отправка запроса подключения SSTP...")
            SstpClient(bridge).also {
                sstpClient = it
                incomingManager!!.registerMailbox(it)
                it.launchJobRequest()

                if (!expectProceeded(Where.SSTP_REQUEST, SSTP_REQUEST_TIMEOUT)) return@launch
                sstpClient!!.launchJobControl()
            }

            Dbg.log("SSTP", "Согласование PPP и LCP...")
            PPPClient(bridge).also {
                pppClient = it
                incomingManager!!.registerMailbox(it)
                it.launchJobControl()
            }

            LCPClient(bridge).also {
                incomingManager!!.registerMailbox(it)
                it.launchJobNegotiation()

                if (!expectProceeded(Where.LCP, 15000L)) return@launch
                incomingManager!!.unregisterMailbox(it)
            }

            Dbg.log("SSTP", "Аутентификация (${bridge.currentAuth})...")
            when (bridge.currentAuth) {
                "PAP" -> PAPClient(bridge).also {
                    incomingManager!!.registerMailbox(it)
                    it.launchJobAuth()

                    if (!expectProceeded(Where.PAP, 15000L)) return@launch
                    incomingManager!!.unregisterMailbox(it)
                }
                "MSCHAPv2" -> ChapMSCHAPV2Client(bridge).also {
                    chapClient = it
                    incomingManager!!.registerMailbox(it)
                    it.launchJobAuth()

                    if (!expectProceeded(Where.CHAP, 15000L)) return@launch
                }
                "EAP-MSCHAPv2" -> EAPMSAuthClient(bridge).also {
                    eapClient = it
                    incomingManager!!.registerMailbox(it)
                    it.launchJobAuth()

                    if (!expectProceeded(Where.EAP, 15000L)) return@launch
                }
                else -> {
                    updateState(instanceId, SstpState.ERROR, "Неподдерживаемый метод аутентификации")
                    service.onSstpFailed()
                    return@launch
                }
            }

            Dbg.log("SSTP", "Отправка пакета Call Connected...")
            sstpClient!!.sendCallConnected()

            if (bridge.PPP_IPv4_ENABLED) {
                Dbg.log("SSTP", "Согласование IPCP (IPv4)...")
                IpcpClient(bridge).also {
                    incomingManager!!.registerMailbox(it)
                    it.launchJobNegotiation()

                    if (!expectProceeded(Where.IPCP, 15000L)) return@launch
                    incomingManager!!.unregisterMailbox(it)
                }
            }

            Dbg.log("SSTP", "Инициализация IP терминала...")
            bridge.ipTerminal!!.initialize()
            if (!expectProceeded(Where.IP, null)) return@launch

            Dbg.log("SSTP", "Запуск менеджера исходящего трафика...")
            OutgoingManager(bridge).also {
                it.launchJobMain()
                outgoingManager = it
            }

            Dbg.log("SSTP", "SSTP VPN УСПЕШНО ПОДКЛЮЧЕН!")
            updateState(instanceId, SstpState.CONNECTED, null)

            expectProceeded(Where.SSTP_CONTROL, null)
        }
    }

    private suspend fun expectProceeded(where: Where, timeout: Long?): Boolean {
        val received = if (timeout != null) {
            withTimeoutOrNull(timeout) {
                bridge.controlMailbox.receive()
            } ?: ControlMessage(where, Result.ERR_TIMEOUT)
        } else {
            bridge.controlMailbox.receive()
        }

        if (received.result == Result.PROCEEDED) {
            return true
        }

        val lastPacketType = if (received.result == Result.ERR_DISCONNECT_REQUESTED) {
            SSTP_MESSAGE_TYPE_CALL_DISCONNECT_ACK
        } else {
            SSTP_MESSAGE_TYPE_CALL_ABORT
        }

        val errorDesc = translateError(where, received.result, received.supplement)
        Dbg.log("SSTP", "Сбой SSTP: $errorDesc")

        kill(false) {
            sstpClient?.sendLastPacket(lastPacketType)
            updateState(instanceId, SstpState.ERROR, errorDesc)
            service.onSstpFailed()
        }
        return false
    }

    private fun translateError(where: Where, result: Result, supplement: String?): String {
        if (where == Where.CHAP || where == Where.MSCHAPV2 || where == Where.PAP || where == Where.EAP) {
            if (result == Result.ERR_TERMINATE_REQUESTED || result == Result.ERR_AUTHENTICATION_FAILED || result == Result.ERR_ABORT_REQUESTED) {
                return "🔑 Ошибка входа: сервер отклонил логин или пароль. Проверьте учетные данные на сервере."
            }
        }
        val baseMsg = when (result) {
            Result.ERR_TIMEOUT -> "⌛ Таймаут: сервер не отвечает. Проверьте адрес сервера, порт и интернет-соединение."
            Result.ERR_AUTHENTICATION_FAILED -> "🔑 Ошибка входа: неверный логин или пароль. Перепроверьте учетные данные в настройках."
            Result.ERR_VERIFICATION_FAILED -> "🔒 Ошибка SSL: сертификат сервера не подтвержден. Попробуйте выключить «Проверять SSL-сертификат»."
            Result.ERR_NEGATIVE_ACKNOWLEDGED -> "❌ Сервер отклонил конфигурацию соединения (NAK)."
            Result.ERR_INVALID_ADDRESS -> "🌐 Ошибка сети: сервер не назначил IP-адрес."
            Result.ERR_ABORT_REQUESTED -> "⚠️ Соединение разорвано со стороны сервера."
            Result.ERR_DISCONNECT_REQUESTED -> "🔌 Сервер завершил сеанс связи."
            Result.ERR_TERMINATE_REQUESTED -> "🔑 Сервер отклонил авторизацию и завершил сеанс."
            else -> "❌ Ошибка на этапе [${where.name}]: ${result.name}"
        }
        return if (!supplement.isNullOrEmpty()) "$baseMsg\nДетали: $supplement" else baseMsg
    }

    fun stop(userInitiated: Boolean = false) {
        if (instanceId == activeInstanceId) {
            isStopping = true
            if (userInitiated || _state.value != SstpState.ERROR) {
                updateState(instanceId, SstpState.DISCONNECTING, null)
            }
        }
        kill(false) {
            sstpClient?.sendLastPacket(SSTP_MESSAGE_TYPE_CALL_DISCONNECT)
            if (instanceId == activeInstanceId && (userInitiated || _state.value != SstpState.ERROR)) {
                updateState(instanceId, SstpState.DISCONNECTED, null)
            }
        }
    }

    private fun kill(isReconnect: Boolean, cleanup: (suspend () -> Unit)?) {
        if (!mutex.tryLock()) return
        service.scope.launch {
            jobMain?.cancel()
            cancelClients()
            cleanup?.invoke()
            closeTerminals()
        }
    }

    private fun cancelClients() {
        lcpClient?.cancel()
        papClient?.cancel()
        chapClient?.cancel()
        eapClient?.cancel()
        ipcpClient?.cancel()
        ipv6cpClient?.cancel()
        sstpClient?.cancel()
        pppClient?.cancel()
        incomingManager?.cancel()
        outgoingManager?.cancel()
    }

    private fun closeTerminals() {
        bridge.sslTerminal?.close()
        bridge.ipTerminal?.close()
    }
}
