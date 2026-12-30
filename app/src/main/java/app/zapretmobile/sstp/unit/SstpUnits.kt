package app.zapretmobile.sstp.unit

import app.zapretmobile.sstp.extension.move
import app.zapretmobile.sstp.extension.padZeroByte
import app.zapretmobile.sstp.extension.toIntAsUShort
import java.nio.ByteBuffer

internal const val SSTP_ATTRIBUTE_ID_NO_ERROR: Byte = 0
internal const val SSTP_ATTRIBUTE_ID_ENCAPSULATED_PROTOCOL_ID: Byte = 1
internal const val SSTP_ATTRIBUTE_ID_STATUS_INFO: Byte = 2
internal const val SSTP_ATTRIBUTE_ID_CRYPTO_BINDING: Byte = 3
internal const val SSTP_ATTRIBUTE_ID_CRYPTO_BINDING_REQ: Byte = 4

internal const val CERT_HASH_PROTOCOL_SHA1: Byte = 1
internal const val CERT_HASH_PROTOCOL_SHA256: Byte = 2

internal const val SSTP_PACKET_TYPE_DATA: Short = 0x1000
internal const val SSTP_PACKET_TYPE_CONTROL: Short = 0x1001

internal const val SSTP_MESSAGE_TYPE_CALL_CONNECT_REQUEST: Short = 1
internal const val SSTP_MESSAGE_TYPE_CALL_CONNECT_ACK: Short = 2
internal const val SSTP_MESSAGE_TYPE_CALL_CONNECT_NAK: Short = 3
internal const val SSTP_MESSAGE_TYPE_CALL_CONNECTED: Short = 4
internal const val SSTP_MESSAGE_TYPE_CALL_ABORT: Short = 5
internal const val SSTP_MESSAGE_TYPE_CALL_DISCONNECT: Short = 6
internal const val SSTP_MESSAGE_TYPE_CALL_DISCONNECT_ACK: Short = 7
internal const val SSTP_MESSAGE_TYPE_ECHO_REQUEST: Short = 8
internal const val SSTP_MESSAGE_TYPE_ECHO_RESPONSE: Short = 9

internal abstract class Attribute : DataUnit() {
    internal abstract val id: Byte
    protected var givenLength = 0

    protected fun readHeader(buffer: ByteBuffer) {
        buffer.move(1)
        assertAlways(buffer.get() == id)
        givenLength = buffer.short.toIntAsUShort()
    }

    protected fun writeHeader(buffer: ByteBuffer) {
        buffer.put(0)
        buffer.put(id)
        buffer.putShort(length.toShort())
    }
}

internal class EncapsulatedProtocolId : Attribute() {
    override val id = SSTP_ATTRIBUTE_ID_ENCAPSULATED_PROTOCOL_ID
    override val length = 6
    internal var protocolId: Short = 1

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        assertAlways(givenLength == length)
        protocolId = buffer.short
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        buffer.putShort(protocolId)
    }
}

internal class StatusInfo : Attribute() {
    override val id = SSTP_ATTRIBUTE_ID_STATUS_INFO
    override val length: Int
        get() = minimumLength + holder.size

    private val minimumLength = 12
    private val maximumHolderSize = 64
    internal var targetId: Byte = 0
    internal var status: Int = 0
    internal var holder = ByteArray(0)

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        val holderSize = givenLength - minimumLength
        assertAlways(holderSize in 0..maximumHolderSize)
        buffer.move(3)
        targetId = buffer.get()
        status = buffer.int
        holder = ByteArray(holderSize).also { buffer.get(it) }
    }

    override fun write(buffer: ByteBuffer) {
        assertAlways(holder.size <= maximumHolderSize)
        writeHeader(buffer)
        buffer.padZeroByte(3)
        buffer.put(targetId)
        buffer.putInt(status)
        buffer.put(holder)
    }
}

internal class CryptoBinding : Attribute() {
    override val id = SSTP_ATTRIBUTE_ID_CRYPTO_BINDING
    override val length = 104
    internal var hashProtocol: Byte = 2
    internal val nonce = ByteArray(32)
    internal val certHash = ByteArray(32)
    internal val compoundMac = ByteArray(32)

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        assertAlways(givenLength == length)
        buffer.move(3)
        hashProtocol = buffer.get()
        buffer.get(nonce)
        buffer.get(certHash)
        buffer.get(compoundMac)
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        buffer.padZeroByte(3)
        buffer.put(hashProtocol)
        buffer.put(nonce)
        buffer.put(certHash)
        buffer.put(compoundMac)
    }
}

internal class CryptoBindingRequest : Attribute() {
    override val id = SSTP_ATTRIBUTE_ID_CRYPTO_BINDING_REQ
    override val length = 40
    internal var bitmask: Byte = 3
    internal val nonce = ByteArray(32)

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        assertAlways(givenLength == length)
        buffer.move(3)
        bitmask = buffer.get()
        buffer.get(nonce)
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        buffer.padZeroByte(3)
        buffer.put(bitmask)
        buffer.put(nonce)
    }
}

internal abstract class ControlPacket : DataUnit() {
    internal abstract val type: Short
    internal abstract val numAttribute: Int
    protected var givenLength = 0
    protected var givenNumAttribute = 0

    protected fun readHeader(buffer: ByteBuffer) {
        assertAlways(buffer.short == SSTP_PACKET_TYPE_CONTROL)
        givenLength = buffer.short.toIntAsUShort()
        assertAlways(buffer.short == type)
        givenNumAttribute = buffer.short.toIntAsUShort()
    }

    protected fun writeHeader(buffer: ByteBuffer) {
        buffer.putShort(SSTP_PACKET_TYPE_CONTROL)
        buffer.putShort(length.toShort())
        buffer.putShort(type)
        buffer.putShort(numAttribute.toShort())
    }
}

internal class SstpCallConnectRequest : ControlPacket() {
    override val type = SSTP_MESSAGE_TYPE_CALL_CONNECT_REQUEST
    override val length = 14
    override val numAttribute = 1
    internal var protocol = EncapsulatedProtocolId()

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        assertAlways(givenLength == length)
        assertAlways(givenNumAttribute == numAttribute)
        protocol.read(buffer)
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        protocol.write(buffer)
    }
}

internal class SstpCallConnectAck : ControlPacket() {
    override val type = SSTP_MESSAGE_TYPE_CALL_CONNECT_ACK
    override val length = 48
    override val numAttribute = 1
    internal var request = CryptoBindingRequest()

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        assertAlways(givenLength == length)
        assertAlways(givenNumAttribute == numAttribute)
        request.read(buffer)
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        request.write(buffer)
    }
}

internal class SstpCallConnectNak : ControlPacket() {
    override val type = SSTP_MESSAGE_TYPE_CALL_CONNECT_NAK
    override val length: Int
        get() = 8 + statusInfos.fold(0) { sum, info -> sum + info.length } + holder.size

    override val numAttribute: Int
        get() = statusInfos.size

    internal val statusInfos = mutableListOf<StatusInfo>()
    internal var holder = ByteArray(0)

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        repeat(givenNumAttribute) {
            StatusInfo().also {
                it.read(buffer)
                statusInfos.add(it)
            }
        }
        val holderSize = givenLength - length
        assertAlways(holderSize >= 0)
        if (holderSize > 0) {
            holder = ByteArray(holderSize).also { buffer.get(it) }
        }
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        statusInfos.forEach { it.write(buffer) }
        buffer.put(holder)
    }
}

internal class SstpCallConnected : ControlPacket() {
    override val type = SSTP_MESSAGE_TYPE_CALL_CONNECTED
    override val length = 112
    override val numAttribute = 1
    internal var binding = CryptoBinding()

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        assertAlways(givenLength == length)
        assertAlways(givenNumAttribute == numAttribute)
        binding.read(buffer)
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        binding.write(buffer)
    }
}

internal abstract class TerminatePacket : ControlPacket() {
    override val length: Int
        get() = 8 + (statusInfo?.length ?: 0)

    override val numAttribute: Int
        get() = statusInfo?.let { 1 } ?: 0

    internal var statusInfo: StatusInfo? = null

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        statusInfo = when (givenNumAttribute) {
            0 -> null
            1 -> StatusInfo().also { it.read(buffer) }
            else -> throw ParsingDataUnitException()
        }
        assertAlways(givenLength == length)
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        statusInfo?.also { it.write(buffer) }
    }
}

internal class SstpCallAbort : TerminatePacket() {
    override val type = SSTP_MESSAGE_TYPE_CALL_ABORT
}

internal class SstpCallDisconnect : TerminatePacket() {
    override val type = SSTP_MESSAGE_TYPE_CALL_DISCONNECT
}

internal abstract class NoAttributePacket : ControlPacket() {
    override val length = 8
    override val numAttribute = 0

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
    }
}

internal class SstpCallDisconnectAck : NoAttributePacket() {
    override val type = SSTP_MESSAGE_TYPE_CALL_DISCONNECT_ACK
}

internal class SstpEchoRequest : NoAttributePacket() {
    override val type = SSTP_MESSAGE_TYPE_ECHO_REQUEST
}

internal class SstpEchoResponse : NoAttributePacket() {
    override val type = SSTP_MESSAGE_TYPE_ECHO_RESPONSE
}
