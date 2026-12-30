package app.zapretmobile.tg

import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

class WsResult(val conn: WsConn?, val status: Int, val error: String?)

/** Минимальный WebSocket-клиент (RFC 6455) поверх TLS для wss://kwsN.web.telegram.org/apiws. */
class WsConn private constructor(private val sock: SSLSocket, private val inp: InputStream) : Closeable {

    private val out = sock.outputStream
    private val sendLock = Any()
    private val rnd = SecureRandom()

    fun sendBinary(payload: ByteArray) = sendFrame(0x2, payload)

    private fun sendFrame(op: Int, p: ByteArray) {
        val n = p.size
        val hdr = ByteArrayOutputStream(14)
        hdr.write(0x80 or op)
        when {
            n < 126 -> hdr.write(0x80 or n)
            n < 65536 -> {
                hdr.write(0x80 or 126)
                hdr.write(n shr 8)
                hdr.write(n and 0xff)
            }
            else -> {
                hdr.write(0x80 or 127)
                for (i in 7 downTo 0) hdr.write(((n.toLong() shr (8 * i)) and 0xff).toInt())
            }
        }
        val mask = ByteArray(4)
        rnd.nextBytes(mask)
        hdr.write(mask)
        val body = ByteArray(n) { (p[it].toInt() xor mask[it and 3].toInt()).toByte() }
        synchronized(sendLock) {
            out.write(hdr.toByteArray())
            out.write(body)
            out.flush()
        }
    }

    /** Следующее целое сообщение или null, если соединение закрыто. */
    fun readMessage(): ByteArray? {
        var acc: ByteArrayOutputStream? = null
        while (true) {
            val h = ByteArray(2)
            if (!readFully(inp, h)) return null
            val fin = (h[0].toInt() and 0x80) != 0
            val op = h[0].toInt() and 0x0f
            val masked = (h[1].toInt() and 0x80) != 0
            var len = (h[1].toInt() and 0x7f).toLong()
            if (len == 126L) {
                val e = ByteArray(2)
                if (!readFully(inp, e)) return null
                len = (((e[0].toInt() and 0xff) shl 8) or (e[1].toInt() and 0xff)).toLong()
            } else if (len == 127L) {
                val e = ByteArray(8)
                if (!readFully(inp, e)) return null
                len = 0
                for (b in e) len = (len shl 8) or (b.toLong() and 0xff)
            }
            if (len < 0 || len > MAX_MSG) return null
            var mask: ByteArray? = null
            if (masked) {
                mask = ByteArray(4)
                if (!readFully(inp, mask)) return null
            }
            val payload = ByteArray(len.toInt())
            if (!readFully(inp, payload)) return null
            if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
            when (op) {
                0x8 -> return null
                0x9 -> sendFrame(0xA, payload)
                0xA -> {}
                else -> {
                    if (fin && acc == null) return payload
                    if (acc == null) acc = ByteArrayOutputStream()
                    acc.write(payload)
                    if (fin) return acc.toByteArray()
                }
            }
        }
    }

    val isClosed: Boolean
        get() = sock.isClosed || !sock.isConnected || sock.isInputShutdown || sock.isOutputShutdown

    override fun close() {
        runCatching { sock.close() }
    }

    companion object {
        private const val MAX_MSG = 8L * 1024 * 1024
        private const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        /** TCP на [ip]:443, TLS с SNI = [domain], затем апгрейд до WebSocket. */
        fun connect(ip: String, domain: String, timeoutMs: Int, socksProxy: InetSocketAddress? = null): WsResult {
            val raw = Socket()
            try {
                raw.tcpNoDelay = true
                if (socksProxy != null) {
                    raw.connect(socksProxy, timeoutMs)
                    raw.soTimeout = timeoutMs
                    socks5Connect(raw, ip, 443)
                } else {
                    raw.connect(InetSocketAddress(ip, 443), timeoutMs)
                    raw.soTimeout = timeoutMs
                }
                val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                    .createSocket(raw, domain, 443, true) as SSLSocket
                ssl.startHandshake()
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(domain, ssl.session)) {
                    ssl.close()
                    return WsResult(null, 0, "сертификат не подходит для $domain")
                }
                val keyBytes = ByteArray(16)
                SecureRandom().nextBytes(keyBytes)
                val req = "GET /apiws HTTP/1.1\r\n" +
                    "Host: $domain\r\n" +
                    "Upgrade: websocket\r\n" +
                    "Connection: Upgrade\r\n" +
                    "Sec-WebSocket-Key: ${Base64.encodeToString(keyBytes, Base64.NO_WRAP)}\r\n" +
                    "Sec-WebSocket-Version: 13\r\n" +
                    "Sec-WebSocket-Protocol: binary\r\n" +
                    "Origin: https://web.telegram.org\r\n" +
                    "User-Agent: $UA\r\n\r\n"
                ssl.outputStream.write(req.toByteArray(Charsets.ISO_8859_1))
                ssl.outputStream.flush()

                val ins = ssl.inputStream
                val head = ByteArrayOutputStream()
                var tail = 0
                while (tail != 0x0d0a0d0a) {
                    val b = ins.read()
                    if (b < 0) break
                    head.write(b)
                    tail = ((tail shl 8) or (b and 0xff))
                }
                val resp = head.toString("ISO-8859-1")
                val status = resp.lines().firstOrNull()?.split(" ")?.getOrNull(1)?.toIntOrNull() ?: 0
                if (status != 101) {
                    ssl.close()
                    return WsResult(null, status, "HTTP статус $status")
                }
                return WsResult(WsConn(ssl, ins), status, null)
            } catch (e: Exception) {
                runCatching { raw.close() }
                return WsResult(null, 0, e.message ?: e.toString())
            }
        }

        private fun socks5Connect(s: Socket, ip: String, port: Int) {
            val o = s.getOutputStream()
            val i = s.getInputStream()
            o.write(byteArrayOf(5, 1, 0))
            o.flush()
            val r1 = ByteArray(2)
            if (!readFully(i, r1) || r1[0].toInt() != 5 || r1[1].toInt() != 0) error("SOCKS: отказ в рукопожатии")
            val addr = InetAddress.getByName(ip).address
            o.write(byteArrayOf(5, 1, 0, 1) + addr + byteArrayOf((port shr 8).toByte(), (port and 0xff).toByte()))
            o.flush()
            val r2 = ByteArray(4)
            if (!readFully(i, r2) || r2[1].toInt() != 0) error("SOCKS: connect отклонён")
            val skip = when (r2[3].toInt()) {
                1 -> 4 + 2
                4 -> 16 + 2
                3 -> (i.read() and 0xff) + 2
                else -> error("SOCKS: неизвестный тип адреса")
            }
            readFully(i, ByteArray(skip))
        }
    }
}
