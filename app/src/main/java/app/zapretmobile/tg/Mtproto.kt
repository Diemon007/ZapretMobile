package app.zapretmobile.tg

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Теги транспорта MTProto (байты 56..59 расшифрованного init). */
enum class Proto(val tag: ByteArray) {
    ABRIDGED(byteArrayOf(0xef.toByte(), 0xef.toByte(), 0xef.toByte(), 0xef.toByte())),
    INTERMEDIATE(byteArrayOf(0xee.toByte(), 0xee.toByte(), 0xee.toByte(), 0xee.toByte())),
    PADDED(byteArrayOf(0xdd.toByte(), 0xdd.toByte(), 0xdd.toByte(), 0xdd.toByte()));

    companion object {
        fun fromBytes(b: ByteArray, off: Int): Proto? =
            entries.firstOrNull { p -> (0 until 4).all { p.tag[it] == b[off + it] } }
    }
}

internal fun readFully(inp: InputStream, buf: ByteArray, off: Int = 0, len: Int = buf.size - off): Boolean {
    var p = 0
    while (p < len) {
        val n = inp.read(buf, off + p, len - p)
        if (n < 0) return false
        p += n
    }
    return true
}

internal fun hexToBytes(s: String): ByteArray =
    ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

/** Результат разбора 64-байтного obfuscated2-init от клиента. */
class Handshake(
    val dc: Int,
    val media: Boolean,
    val proto: Proto,
    val prekeyIv: ByteArray,   // hs[8..56]
    val cltDec: Cipher         // расшифровка потока клиент -> прокси (уже перемотан на 64 байта)
)

/** Пара шифров для соединения прокси -> Telegram и сам init-пакет. */
class Relay(val init: ByteArray, val enc: Cipher, val dec: Cipher)

object Mtproto {
    private val rnd = SecureRandom()

    fun aesCtr(key: ByteArray, iv: ByteArray): Cipher {
        val c = Cipher.getInstance("AES/CTR/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return c
    }

    private fun sha256(a: ByteArray, b: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(a)
        md.update(b)
        return md.digest()
    }

    /** Секрет из ссылки: необязательный префикс dd/ee + 16 байт ключа. */
    fun secretKey(raw: ByteArray): ByteArray =
        if (raw.size >= 17 && (raw[0] == 0xdd.toByte() || raw[0] == 0xee.toByte())) raw.copyOfRange(1, 17) else raw

    fun parseHandshake(hs: ByteArray, secret: ByteArray): Handshake? {
        val prekeyIv = hs.copyOfRange(8, 56)
        val key = sha256(prekeyIv.copyOfRange(0, 32), secret)
        val dec = aesCtr(key, prekeyIv.copyOfRange(32, 48))
        val buf = dec.update(hs) ?: return null
        val proto = Proto.fromBytes(buf, 56) ?: return null
        val idx = (((buf[61].toInt() and 0xff) shl 8) or (buf[60].toInt() and 0xff)).toShort().toInt()
        return Handshake(kotlin.math.abs(idx), idx < 0, proto, prekeyIv, dec)
    }

    /** Шифр прокси -> клиент: обратные prekey+iv, ключ = SHA256(prekey' + secret). */
    fun clientEnc(prekeyIv: ByteArray, secret: ByteArray): Cipher {
        val rev = prekeyIv.reversedArray()
        val key = sha256(rev.copyOfRange(0, 32), secret)
        return aesCtr(key, rev.copyOfRange(32, 48))
    }

    private val reservedStarts = listOf(
        byteArrayOf(0x48, 0x45, 0x41, 0x44),                                   // HEAD
        byteArrayOf(0x50, 0x4f, 0x53, 0x54),                                   // POST
        byteArrayOf(0x47, 0x45, 0x54, 0x20),                                   // "GET "
        byteArrayOf(0xee.toByte(), 0xee.toByte(), 0xee.toByte(), 0xee.toByte()),
        byteArrayOf(0xdd.toByte(), 0xdd.toByte(), 0xdd.toByte(), 0xdd.toByte()),
        byteArrayOf(0x16, 0x03, 0x01, 0x02)                                    // TLS ClientHello
    )

    /** Собственный init-пакет прокси для Telegram (ключи лежат в самом пакете, без секрета). */
    fun generateRelay(proto: Proto, dcIdx: Int): Relay {
        while (true) {
            val r = ByteArray(64)
            rnd.nextBytes(r)
            if (r[0] == 0xef.toByte()) continue
            if (reservedStarts.any { s -> (0 until 4).all { s[it] == r[it] } }) continue
            if (r[4].toInt() == 0 && r[5].toInt() == 0 && r[6].toInt() == 0 && r[7].toInt() == 0) continue

            val enc = aesCtr(r.copyOfRange(8, 40), r.copyOfRange(40, 56))
            val ks = enc.update(ByteArray(64)) // гамма для первых 64 байт, шифр уже перемотан

            val tail = ByteArray(8)
            System.arraycopy(proto.tag, 0, tail, 0, 4)
            tail[4] = (dcIdx and 0xff).toByte()
            tail[5] = ((dcIdx shr 8) and 0xff).toByte()
            tail[6] = rnd.nextInt().toByte()
            tail[7] = rnd.nextInt().toByte()

            val out = r.copyOf()
            for (i in 0 until 8) out[56 + i] = (tail[i].toInt() xor ks[56 + i].toInt()).toByte()

            val rev = r.copyOfRange(8, 56).reversedArray()
            val dec = aesCtr(rev.copyOfRange(0, 32), rev.copyOfRange(32, 48))
            return Relay(out, enc, dec)
        }
    }
}

/**
 * Telegram ждёт, что каждое WebSocket-сообщение содержит ровно один пакет транспорта MTProto.
 * Сплиттер режет расшифрованный поток клиента на пакеты и шифрует их ключом relay.
 */
class MsgSplitter(private val proto: Proto) {
    private val packet = ByteArrayOutputStream()
    private val header = ByteArray(4)
    private var headerLen = 0
    private var packetLen = -1
    private var disabled = false

    private fun requiredHeaderLen(): Int =
        if (proto == Proto.ABRIDGED &&
            (headerLen == 0 || (header[0] != 0x7f.toByte() && header[0] != 0xff.toByte()))
        ) 1 else 4

    /** Длина пакета вместе с заголовком; null, если заголовок ещё не полный; 0 — особый случай. */
    private fun parsedPacketLen(): Int? {
        if (proto == Proto.ABRIDGED) {
            val extended = header[0] == 0x7f.toByte() || header[0] == 0xff.toByte()
            val hl = if (extended) 4 else 1
            if (headerLen < hl) return null
            val words = if (extended) {
                (header[1].toInt() and 0xff) or ((header[2].toInt() and 0xff) shl 8) or
                    ((header[3].toInt() and 0xff) shl 16)
            } else {
                header[0].toInt() and 0x7f
            }
            val payload = words.toLong() * 4
            if (payload == 0L) return 0
            val total = payload + hl
            return if (total > MAX_PACKET) 0 else total.toInt()
        }
        if (headerLen < 4) return null
        val payload = ((header[0].toInt() and 0xff) or ((header[1].toInt() and 0xff) shl 8) or
            ((header[2].toInt() and 0xff) shl 16) or ((header[3].toInt() and 0xff) shl 24)).toLong() and 0x7fffffffL
        if (payload == 0L) return 0
        val total = payload + 4
        return if (total > MAX_PACKET) 0 else total.toInt()
    }

    private fun enc(data: ByteArray, off: Int, len: Int, c: javax.crypto.Cipher) {
        if (len <= 0) return
        packet.write(c.update(data, off, len))
    }

    fun splitAndEncrypt(data: ByteArray, len: Int, c: javax.crypto.Cipher): List<ByteArray> {
        if (len == 0) return emptyList()
        if (disabled) return listOf(c.update(data, 0, len))
        val parts = ArrayList<ByteArray>()
        var offset = 0
        while (offset < len) {
            if (packetLen < 0) {
                val required = requiredHeaderLen()
                val take = minOf(required - headerLen, len - offset)
                System.arraycopy(data, offset, header, headerLen, take)
                headerLen += take
                enc(data, offset, take, c)
                offset += take
                if (headerLen < required) continue
                val pl = parsedPacketLen() ?: continue
                if (pl == 0) {
                    enc(data, offset, len - offset, c)
                    parts.add(packet.toByteArray())
                    packet.reset()
                    disabled = true
                    headerLen = 0
                    return parts
                }
                packetLen = pl
            }
            val remaining = packetLen - packet.size()
            val take = minOf(remaining, len - offset)
            enc(data, offset, take, c)
            offset += take
            if (packet.size() == packetLen) {
                parts.add(packet.toByteArray())
                packet.reset()
                headerLen = 0
                packetLen = -1
            }
        }
        return parts
    }

    fun flush(): List<ByteArray> {
        if (packet.size() == 0) return emptyList()
        val p = packet.toByteArray()
        packet.reset()
        headerLen = 0
        packetLen = -1
        return listOf(p)
    }

    private companion object {
        const val MAX_PACKET = 16L * 1024 * 1024
    }
}
