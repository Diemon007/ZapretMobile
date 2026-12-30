package app.zapretmobile.sstp.terminal

import app.zapretmobile.Dbg
import app.zapretmobile.Settings
import app.zapretmobile.sstp.ControlMessage
import app.zapretmobile.sstp.Result
import app.zapretmobile.sstp.SstpBridge
import app.zapretmobile.sstp.Where
import app.zapretmobile.sstp.extension.capacityAfterLimit
import app.zapretmobile.sstp.extension.slide
import app.zapretmobile.sstp.extension.toIntAsUByte
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import javax.net.ssl.SSLSession
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

private const val HTTP_DELIMITER = "\r\n"
private const val HTTP_SUFFIX = "\r\n\r\n"

internal class SSLTerminal(private val bridge: SstpBridge) {
    private val mutex = Mutex()

    private var socket: Socket? = null
    private lateinit var socketInputStream: InputStream
    private lateinit var socketOutputStream: OutputStream
    private lateinit var inboundBuffer: ByteBuffer
    private lateinit var outboundBuffer: ByteBuffer

    private lateinit var engine: SSLEngine
    private var jobInitialize: Job? = null

    private val sslHostname: String get() = Settings.sstpHost.value
    private val sslPort: Int get() = Settings.sstpPort.value
    private val verifyCert: Boolean get() = Settings.sstpVerifyCert.value
    private val customSni: String get() = Settings.sstpCustomSni.value

    internal fun initialize() {
        jobInitialize = bridge.service.scope.launch(bridge.handler) {
            if (!establishSSL()) return@launch
            if (!establishHttp()) return@launch

            bridge.controlMailbox.send(ControlMessage(Where.SSL, Result.PROCEEDED))
        }
    }

    private suspend fun establishSSL(): Boolean {
        Dbg.log("SSTP", "Установка SSL-соединения с $sslHostname:$sslPort")
        val trustManagers: Array<TrustManager> = if (!verifyCert) {
            arrayOf(object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            })
        } else {
            emptyArray()
        }

        val sslContext = if (verifyCert) {
            SSLContext.getDefault()
        } else {
            SSLContext.getInstance("TLS").also {
                it.init(null, trustManagers, SecureRandom())
            }
        }

        val sni = if (customSni.isNotEmpty()) customSni else sslHostname
        engine = sslContext.createSSLEngine(sni, sslPort)
        engine.useClientMode = true

        val sock = Socket()
        sock.soTimeout = 15000
        try {
            sock.connect(InetSocketAddress(sslHostname, sslPort), 15000)
        } catch (e: java.net.SocketTimeoutException) {
            Dbg.log("SSTP", "Таймаут соединения с SSTP сервером $sslHostname:$sslPort: $e")
            bridge.controlMailbox.send(ControlMessage(Where.PROXY, Result.ERR_TIMEOUT, "Таймаут соединения с сервером (Timeout)"))
            runCatching { sock.close() }
            return false
        } catch (e: java.net.ConnectException) {
            Dbg.log("SSTP", "Соединение отклонено сервером $sslHostname:$sslPort: $e")
            bridge.controlMailbox.send(ControlMessage(Where.PROXY, Result.ERR_UNEXPECTED_MESSAGE, "Сервер недоступен (Connection refused)"))
            runCatching { sock.close() }
            return false
        } catch (e: java.net.UnknownHostException) {
            Dbg.log("SSTP", "Неизвестный хост $sslHostname: $e")
            bridge.controlMailbox.send(ControlMessage(Where.PROXY, Result.ERR_PARSING_FAILED, "Неверный адрес сервера (Unknown host)"))
            runCatching { sock.close() }
            return false
        } catch (e: Throwable) {
            Dbg.log("SSTP", "Ошибка сети при подключении к $sslHostname:$sslPort: $e")
            bridge.controlMailbox.send(ControlMessage(Where.PROXY, Result.ERR_UNEXPECTED_MESSAGE, e.message ?: "Ошибка сети"))
            runCatching { sock.close() }
            return false
        }

        socket = sock
        bridge.service.protect(sock)
        socketInputStream = sock.getInputStream()
        socketOutputStream = sock.getOutputStream()

        inboundBuffer = ByteBuffer.allocate(engine.session.packetBufferSize).also { it.limit(0) }
        outboundBuffer = ByteBuffer.allocate(engine.session.packetBufferSize)

        try {
            startSSLHandshake()
            Dbg.log("SSTP", "SSL Рукопожатие с $sslHostname выполнено успешно")
        } catch (e: Throwable) {
            Dbg.log("SSTP", "ОШИБКА SSL Рукопожатия: $e")
            bridge.controlMailbox.send(ControlMessage(Where.SSL, Result.ERR_VERIFICATION_FAILED, e.message))
            sock.close()
            return false
        }

        if (verifyCert) {
            javax.net.ssl.HttpsURLConnection.getDefaultHostnameVerifier().also {
                if (!it.verify(sslHostname, engine.session)) {
                    Dbg.log("SSTP", "ОШИБКА: Проверка имени хоста SSL не пройдена ($sslHostname)")
                    bridge.controlMailbox.send(ControlMessage(Where.SSL, Result.ERR_VERIFICATION_FAILED))
                    sock.close()
                    return false
                }
            }
        }

        return true
    }

    private suspend fun startSSLHandshake() {
        val tempBuffer = ByteBuffer.allocate(0)
        engine.beginHandshake()

        while (true) {
            yield()
            when (engine.handshakeStatus) {
                SSLEngineResult.HandshakeStatus.NEED_WRAP -> {
                    val result = send(tempBuffer)
                    if (result.handshakeStatus == SSLEngineResult.HandshakeStatus.FINISHED) break
                }
                SSLEngineResult.HandshakeStatus.NEED_UNWRAP -> {
                    val result = receive(tempBuffer)
                    if (result.handshakeStatus == SSLEngineResult.HandshakeStatus.FINISHED) break
                }
                else -> break
            }
        }
    }

    private suspend fun establishHttp(): Boolean {
        val buffer = ByteBuffer.allocate(getApplicationBufferSize())
        val request = arrayOf(
            "SSTP_DUPLEX_POST /sra_{BA195980-CD49-458b-9E23-C84EE0ADCD75}/ HTTP/1.1",
            "Content-Length: 18446744073709551615",
            "Host: $sslHostname",
            "SSTPCORRELATIONID: {${bridge.guid}}"
        ).joinToString(separator = HTTP_DELIMITER, postfix = HTTP_SUFFIX).toByteArray(Charsets.US_ASCII)

        buffer.put(request)
        buffer.flip()
        send(buffer)

        buffer.position(0)
        buffer.limit(0)

        var response = ""
        outer@ while (true) {
            receive(buffer)
            for (i in 0 until buffer.remaining()) {
                response += buffer.get().toIntAsUByte().toChar()
                if (response.endsWith(HTTP_SUFFIX)) break@outer
            }
        }

        if (!response.split(HTTP_DELIMITER)[0].contains("200")) {
            Dbg.log("SSTP", "ОШИБКА SSTP HTTP Duplex ответа: $response")
            bridge.controlMailbox.send(ControlMessage(Where.SSL, Result.ERR_UNEXPECTED_MESSAGE, response))
            return false
        }

        Dbg.log("SSTP", "SSTP HTTP Duplex успешно установлен")
        socket?.soTimeout = 1000
        bridge.service.protect(socket)
        return true
    }

    internal fun getSession(): SSLSession = engine.session

    internal fun getServerCertificate(): ByteArray {
        return engine.session.peerCertificates[0].encoded
    }

    internal fun getApplicationBufferSize(): Int = engine.session.applicationBufferSize

    internal fun receive(buffer: ByteBuffer): SSLEngineResult {
        var startPayload: Int
        var result: SSLEngineResult

        while (true) {
            startPayload = buffer.position()
            buffer.position(buffer.limit())
            buffer.limit(buffer.capacity())

            result = engine.unwrap(inboundBuffer, buffer)

            when (result.status) {
                SSLEngineResult.Status.OK -> break
                SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                    buffer.limit(buffer.position())
                    buffer.position(startPayload)
                    buffer.slide()
                }
                SSLEngineResult.Status.BUFFER_UNDERFLOW -> {
                    buffer.limit(buffer.position())
                    buffer.position(startPayload)
                    inboundBuffer.slide()
                    try {
                        val readSize = socketInputStream.read(
                            inboundBuffer.array(),
                            inboundBuffer.limit(),
                            inboundBuffer.capacityAfterLimit
                        )
                        if (readSize > 0) {
                            inboundBuffer.limit(inboundBuffer.limit() + readSize)
                        }
                    } catch (_: SocketTimeoutException) { }
                }
                else -> throw NotImplementedError(result.status.name)
            }
        }

        buffer.limit(buffer.position())
        buffer.position(startPayload)
        return result
    }

    internal suspend fun send(buffer: ByteBuffer): SSLEngineResult {
        mutex.withLock {
            var result: SSLEngineResult
            while (true) {
                outboundBuffer.clear()
                result = engine.wrap(buffer, outboundBuffer)
                if (result.status != SSLEngineResult.Status.OK) {
                    throw NotImplementedError(result.status.name)
                }

                socketOutputStream.write(
                    outboundBuffer.array(),
                    0,
                    outboundBuffer.position()
                )

                if (!buffer.hasRemaining()) {
                    socketOutputStream.flush()
                    break
                }
            }
            return result
        }
    }

    internal fun close() {
        jobInitialize?.cancel()
        runCatching { socket?.close() }
    }
}
