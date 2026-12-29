package app.zapretmobile.tg

import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * Локальный MTProto-прокси для Telegram: принимает подключения клиента на 127.0.0.1,
 * по DC из obfuscated2-рукопожатия открывает WebSocket к kwsN.web.telegram.org
 * и перешифровывает поток между клиентом и Telegram.
 * Если WebSocket недоступен — прямое TCP-подключение к DC (через ByeDPI, если он запущен).
 */
class TgWsProxy(
    secretHex: String,
    private val port: Int,
    private val socks: () -> InetSocketAddress?,
    private val log: (String) -> Unit,
    private val onStats: (ws: Long, tcp: Long, fail: Long) -> Unit
) {
    private val secret = Mtproto.secretKey(hexToBytes(secretHex))
    @Volatile private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "tg-conn").apply { isDaemon = true } }
    private val seen = ConcurrentHashMap.newKeySet<String>()
    private val wsFailUntil = ConcurrentHashMap<String, Long>()
    private val lastGood = ConcurrentHashMap<String, Pair<String, String>>()
    private val wsCount = AtomicLong()
    private val tcpCount = AtomicLong()
    private val failCount = AtomicLong()

    fun start() {
        val ss = ServerSocket()
        ss.reuseAddress = true
        ss.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port))
        server = ss
        pool.execute {
            while (!ss.isClosed) {
                try {
                    val c = ss.accept()
                    pool.execute { handle(c) }
                } catch (_: Exception) {
                    break
                }
            }
        }
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
        pool.shutdownNow()
    }

    private fun stats() = onStats(wsCount.get(), tcpCount.get(), failCount.get())

    private fun handle(client: Socket) {
        var ws: WsConn? = null
        var up: Socket? = null
        try {
            client.tcpNoDelay = true
            client.soTimeout = 10_000
            val cin = client.getInputStream()
            val cout = client.getOutputStream()
            val hs = ByteArray(64)
            if (!readFully(cin, hs)) return
            val h = Mtproto.parseHandshake(hs, secret)
            if (h == null) {
                if (seen.add("bad-hs")) log("рукопожатие отклонено: неверный secret или это не Telegram")
                return
            }
            client.soTimeout = 0
            val tag = "DC${h.dc}${if (h.media) "m" else ""}"
            val relay = Mtproto.generateRelay(h.proto, if (h.media) -h.dc else h.dc)
            val cltEnc = Mtproto.clientEnc(h.prekeyIv, secret)

            ws = connectWs(h.dc, h.media, tag)
            if (ws != null) {
                if (seen.add("$tag-ws")) log("$tag → WebSocket")
                wsCount.incrementAndGet(); stats()
                ws.sendBinary(relay.init)
                bridgeWs(client, cin, cout, ws, h, relay, cltEnc)
            } else {
                up = connectTcp(h.dc)
                if (up == null) {
                    failCount.incrementAndGet(); stats()
                    if (seen.add("$tag-fail")) log("$tag: нет соединения ни по WebSocket, ни по TCP")
                    return
                }
                if (seen.add("$tag-tcp")) log("$tag → TCP (WebSocket недоступен)")
                tcpCount.incrementAndGet(); stats()
                up.getOutputStream().write(relay.init)
                up.getOutputStream().flush()
                bridgeTcp(client, cin, cout, up, h, relay, cltEnc)
            }
        } catch (_: Exception) {
            // соединение оборвалось, это обычное дело
        } finally {
            runCatching { client.close() }
            runCatching { ws?.close() }
            runCatching { up?.close() }
        }
    }

    // ---------- WebSocket ----------

    private val wsIps = mapOf(
        1 to listOf("149.154.167.220", "149.154.174.100"),
        2 to listOf("149.154.167.220"),
        3 to listOf("149.154.167.220", "149.154.174.100"),
        4 to listOf("149.154.167.220"),
        5 to listOf("149.154.167.220", "149.154.170.100")
    )

    private val ipBad = ConcurrentHashMap<String, Long>()

    private fun connectWs(dc: Int, media: Boolean, tag: String): WsConn? {
        val wsDc = if (dc == 203) 2 else dc
        val ips = wsIps[wsDc] ?: return null
        val now = System.currentTimeMillis()
        if ((wsFailUntil[tag] ?: 0L) > now) return null

        val domains = if (media) listOf("kws$wsDc-1.web.telegram.org", "kws$wsDc.web.telegram.org")
        else listOf("kws$wsDc.web.telegram.org", "kws$wsDc-1.web.telegram.org")

        var allRedirects = true
        fun attempt(ip: String, d: String): WsConn? {
            if ((ipBad[ip] ?: 0L) > System.currentTimeMillis()) return null
            val r = WsConn.connect(ip, d, 5000)
            if (r.conn != null) {
                lastGood[tag] = ip to d
                return r.conn
            }
            if (r.status !in 300..399) allRedirects = false
            // адрес не отвечает: не тратим на него время ближайшие 3 минуты
            if (r.error?.contains("Timeout") == true) ipBad[ip] = System.currentTimeMillis() + 180_000L
            if (seen.add("wsfail-$tag-$ip-$d")) log("$tag: WebSocket $d через $ip: ${r.error}")
            return null
        }

        // 1) последний удачный, 2) проверенные адреса, 3) адреса из DNS/DoH
        lastGood[tag]?.let { (ip, d) -> attempt(ip, d)?.let { return it } }
        for (d in domains) for (ip in ips) attempt(ip, d)?.let { return it }
        for (d in domains) for (ip in resolveIps(d)) if (ip !in ips) attempt(ip, d)?.let { return it }

        // не пытаемся снова сразу: редирект означает, что WS закрыт надолго
        wsFailUntil[tag] = now + if (allRedirects) 300_000L else 30_000L
        return null
    }

    // ---------- поиск адресов kwsN.web.telegram.org ----------

    private val ipCache = ConcurrentHashMap<String, Pair<Long, List<String>>>()

    private fun resolveIps(domain: String): List<String> {
        val now = System.currentTimeMillis()
        ipCache[domain]?.let { if (now - it.first < 600_000L) return it.second }
        val out = LinkedHashSet<String>()
        runCatching {
            InetAddress.getAllByName(domain).forEach { a -> if (a is Inet4Address) a.hostAddress?.let(out::add) }
        }
        runCatching { out.addAll(dohResolve(domain)) }
        if (seen.add("dns-$domain")) log("DNS $domain: ${out.joinToString().ifEmpty { "нет адресов" }}")
        ipCache[domain] = now to out.toList()
        return out.toList()
    }

    /** DNS-over-HTTPS у Cloudflare (JSON). Нужен, если системный DNS отдаёт неверные адреса. */
    private fun dohResolve(domain: String): List<String> {
        val c = URL("https://1.1.1.1/dns-query?name=$domain&type=A").openConnection() as HttpsURLConnection
        c.setRequestProperty("accept", "application/dns-json")
        c.connectTimeout = 3000
        c.readTimeout = 3000
        val body = c.inputStream.bufferedReader().use { it.readText() }
        return Regex("\"data\":\"(\\d+\\.\\d+\\.\\d+\\.\\d+)\"").findAll(body).map { it.groupValues[1] }.toList()
    }

    private fun bridgeWs(
        client: Socket, cin: InputStream, cout: OutputStream, ws: WsConn,
        h: Handshake, relay: Relay, cltEnc: javax.crypto.Cipher
    ) {
        // Telegram -> клиент
        pool.execute {
            try {
                while (true) {
                    val m = ws.readMessage() ?: break
                    val plain = relay.dec.update(m) ?: continue
                    val enc = cltEnc.update(plain) ?: continue
                    cout.write(enc)
                    cout.flush()
                }
            } catch (_: Exception) {
            } finally {
                runCatching { client.close() }
                ws.close()
            }
        }
        // клиент -> Telegram, пакет в каждом WebSocket-сообщении
        val splitter = MsgSplitter(h.proto)
        val buf = ByteArray(32 * 1024)
        try {
            while (true) {
                val n = cin.read(buf)
                if (n < 0) break
                val plain = h.cltDec.update(buf, 0, n) ?: continue
                for (p in splitter.splitAndEncrypt(plain, plain.size, relay.enc)) ws.sendBinary(p)
            }
            for (p in splitter.flush()) ws.sendBinary(p)
        } finally {
            ws.close()
            runCatching { client.close() }
        }
    }

    // ---------- TCP-запасной путь ----------

    private val tcpIps = mapOf(
        1 to "149.154.175.50", 2 to "149.154.167.51", 3 to "149.154.175.100",
        4 to "149.154.167.91", 5 to "149.154.171.5", 203 to "91.105.192.100"
    )

    private fun connectTcp(dc: Int): Socket? {
        val ip = tcpIps[dc] ?: return null
        val s = Socket()
        return try {
            s.tcpNoDelay = true
            val sp = socks()
            if (sp != null) {
                s.connect(sp, 5000)
                s.soTimeout = 5000
                socks5Connect(s, ip, 443)
            } else {
                s.connect(InetSocketAddress(ip, 443), 8000)
            }
            s.soTimeout = 0
            s
        } catch (e: Exception) {
            runCatching { s.close() }
            null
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

    private fun bridgeTcp(
        client: Socket, cin: InputStream, cout: OutputStream, up: Socket,
        h: Handshake, relay: Relay, cltEnc: javax.crypto.Cipher
    ) {
        val uin = up.getInputStream()
        val uout = up.getOutputStream()
        pool.execute {
            val buf = ByteArray(32 * 1024)
            try {
                while (true) {
                    val n = uin.read(buf)
                    if (n < 0) break
                    val plain = relay.dec.update(buf, 0, n) ?: continue
                    val enc = cltEnc.update(plain) ?: continue
                    cout.write(enc)
                    cout.flush()
                }
            } catch (_: Exception) {
            } finally {
                runCatching { client.close() }
                runCatching { up.close() }
            }
        }
        val buf = ByteArray(32 * 1024)
        try {
            while (true) {
                val n = cin.read(buf)
                if (n < 0) break
                val plain = h.cltDec.update(buf, 0, n) ?: continue
                val enc = relay.enc.update(plain) ?: continue
                uout.write(enc)
                uout.flush()
            }
        } finally {
            runCatching { up.close() }
            runCatching { client.close() }
        }
    }
}
