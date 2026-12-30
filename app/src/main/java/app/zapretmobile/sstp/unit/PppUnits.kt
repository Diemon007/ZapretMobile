package app.zapretmobile.sstp.unit

import app.zapretmobile.sstp.extension.probeByte
import app.zapretmobile.sstp.extension.toIntAsUByte
import app.zapretmobile.sstp.extension.toIntAsUShort
import java.nio.ByteBuffer

internal const val PPP_HDLC_HEADER = 0xFF03.toShort()
internal const val PPP_HEADER_SIZE = 4

internal const val PPP_PROTOCOL_LCP = 0xC021.toShort()
internal const val PPP_PROTOCOL_PAP = 0xC023.toShort()
internal const val PPP_PROTOCOL_CHAP = 0xC223.toShort()
internal const val PPP_PROTOCOL_EAP = 0xC227.toShort()
internal const val PPP_PROTOCOL_IPCP = 0x8021.toShort()
internal const val PPP_PROTOCOL_IPv6CP = 0x8057.toShort()
internal const val PPP_PROTOCOL_IP = 0x0021.toShort()
internal const val PPP_PROTOCOL_IPv6 = 0x0057.toShort()

internal const val LCP_CODE_CONFIGURE_REQUEST: Byte = 1
internal const val LCP_CODE_CONFIGURE_ACK: Byte = 2
internal const val LCP_CODE_CONFIGURE_NAK: Byte = 3
internal const val LCP_CODE_CONFIGURE_REJECT: Byte = 4
internal const val LCP_CODE_TERMINATE_REQUEST: Byte = 5
internal const val LCP_CODE_TERMINATE_ACK: Byte = 6
internal const val LCP_CODE_CODE_REJECT: Byte = 7
internal const val LCP_CODE_PROTOCOL_REJECT: Byte = 8
internal const val LCP_CODE_ECHO_REQUEST: Byte = 9
internal const val LCP_CODE_ECHO_REPLY: Byte = 10
internal const val LCP_CODE_DISCARD_REQUEST: Byte = 11

internal const val OPTION_TYPE_LCP_MRU: Byte = 1
internal const val OPTION_TYPE_LCP_AUTH: Byte = 3
internal const val CHAP_ALGORITHM_MSCHAPv2 = 0x81.toByte()

internal const val OPTION_TYPE_IPCP_IP: Byte = 0x03
internal const val OPTION_TYPE_IPCP_DNS = 0x81.toByte()
internal const val OPTION_TYPE_IPv6CP_IDENTIFIER: Byte = 0x01

internal abstract class Option : DataUnit() {
    internal abstract val type: Byte
    protected val headerSize = 2
    protected var givenLength = 0

    protected open fun readHeader(buffer: ByteBuffer) {
        assertAlways(type == buffer.get())
        givenLength = buffer.get().toIntAsUByte()
    }

    protected open fun writeHeader(buffer: ByteBuffer) {
        buffer.put(type)
        buffer.put(length.toByte())
    }
}

internal class UnknownOption(unknownType: Byte) : Option() {
    override val type = unknownType
    override val length: Int get() = headerSize + holder.size
    internal var holder = ByteArray(0)

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        val holderSize = givenLength - length
        assertAlways(holderSize >= 0)
        if (holderSize > 0) holder = ByteArray(holderSize).also { buffer.get(it) }
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        buffer.put(holder)
    }
}

internal abstract class OptionPack(private val givenLength: Int) : DataUnit() {
    internal abstract val knownOptions: List<Option>
    internal var unknownOptions = listOf<UnknownOption>()
    internal val allOptions: List<Option> get() = knownOptions + unknownOptions
    internal var order: MutableMap<Byte, Int> = mutableMapOf()

    override val length: Int get() = allOptions.fold(0) { sum, option -> sum + option.length }
    protected abstract fun retrieveOption(buffer: ByteBuffer): Option

    private fun ensureValidOrder() {
        var nextIndex = order.values.maxOrNull() ?: 0
        allOptions.forEach {
            if (!order.containsKey(it.type)) {
                order[it.type] = nextIndex
                nextIndex++
            }
        }
    }

    override fun read(buffer: ByteBuffer) {
        var remaining = givenLength - length
        val currentOrder = mutableMapOf<Byte, Int>()
        val currentUnknownOptions = mutableListOf<UnknownOption>()
        var i = 0
        while (true) {
            assertAlways(remaining >= 0)
            if (remaining == 0) break
            retrieveOption(buffer).also {
                currentOrder[it.type] = i
                remaining -= it.length
                if (it is UnknownOption) currentUnknownOptions.add(it)
            }
            i++
        }
        order = currentOrder
        unknownOptions = currentUnknownOptions.toList()
    }

    override fun write(buffer: ByteBuffer) {
        ensureValidOrder()
        allOptions.sortedBy { option -> order[option.type] }.forEach { it.write(buffer) }
    }
}

internal class MRUOption : Option() {
    override val type = OPTION_TYPE_LCP_MRU
    override val length = headerSize + Short.SIZE_BYTES
    internal var unitSize = 0

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        unitSize = buffer.short.toIntAsUShort()
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        buffer.putShort(unitSize.toShort())
    }
}

internal class AuthOption : Option() {
    override val type = OPTION_TYPE_LCP_AUTH
    internal var protocol: Short = 0
    internal var holder = ByteArray(0)
    override val length: Int get() = headerSize + Short.SIZE_BYTES + holder.size

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        protocol = buffer.getShort()
        val holderSize = givenLength - length
        assertAlways(holderSize >= 0)
        if (holderSize > 0) holder = ByteArray(holderSize).also { buffer.get(it) }
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        buffer.putShort(protocol)
        buffer.put(holder)
    }
}

internal class LCPOptionPack(givenLength: Int = 0) : OptionPack(givenLength) {
    internal var mruOption: MRUOption? = null
    internal var authOption: AuthOption? = null

    override val knownOptions: List<Option>
        get() = mutableListOf<Option>().also { options ->
            mruOption?.also { options.add(it) }
            authOption?.also { options.add(it) }
        }

    override fun retrieveOption(buffer: ByteBuffer): Option {
        val option = when (val type = buffer.probeByte(0)) {
            OPTION_TYPE_LCP_MRU -> MRUOption().also { mruOption = it }
            OPTION_TYPE_LCP_AUTH -> AuthOption().also { authOption = it }
            else -> UnknownOption(type)
        }
        option.read(buffer)
        return option
    }
}

internal class IpcpAddressOption(override val type: Byte) : Option() {
    internal val address = ByteArray(4)
    override val length = headerSize + address.size

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        buffer.get(address)
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        buffer.put(address)
    }
}

internal class IpcpOptionPack(givenLength: Int = 0) : OptionPack(givenLength) {
    internal var ipOption: IpcpAddressOption? = null
    internal var dnsOption: IpcpAddressOption? = null

    override val knownOptions: List<Option>
        get() = mutableListOf<Option>().also { options ->
            ipOption?.also { options.add(it) }
            dnsOption?.also { options.add(it) }
        }

    override fun retrieveOption(buffer: ByteBuffer): Option {
        val option = when (val type = buffer.probeByte(0)) {
            OPTION_TYPE_IPCP_IP -> IpcpAddressOption(type).also { ipOption = it }
            OPTION_TYPE_IPCP_DNS -> IpcpAddressOption(type).also { dnsOption = it }
            else -> UnknownOption(type)
        }
        option.read(buffer)
        return option
    }
}

internal class Ipv6cpIdentifierOption : Option() {
    override val type = OPTION_TYPE_IPv6CP_IDENTIFIER
    internal val identifier = ByteArray(8)
    override val length = headerSize + identifier.size

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        buffer.get(identifier)
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        buffer.get(identifier)
    }
}

internal class Ipv6cpOptionPack(givenLength: Int = 0) : OptionPack(givenLength) {
    internal var identifierOption: Ipv6cpIdentifierOption? = null

    override val knownOptions: List<Option>
        get() = mutableListOf<Option>().also { options ->
            identifierOption?.also { options.add(it) }
        }

    override fun retrieveOption(buffer: ByteBuffer): Option {
        val option = when (val type = buffer.probeByte(0)) {
            OPTION_TYPE_IPv6CP_IDENTIFIER -> Ipv6cpIdentifierOption().also { identifierOption = it }
            else -> UnknownOption(type)
        }
        option.read(buffer)
        return option
    }
}

internal abstract class Frame : DataUnit() {
    internal abstract val code: Byte
    internal abstract val protocol: Short
    private val offsetSize = 8
    protected val headerSize = offsetSize + PPP_HEADER_SIZE
    protected var givenLength = 0
    internal var id: Byte = 0

    protected fun readHeader(buffer: ByteBuffer) {
        assertAlways(buffer.short == SSTP_PACKET_TYPE_DATA)
        givenLength = buffer.short.toIntAsUShort()
        assertAlways(buffer.short == PPP_HDLC_HEADER)
        assertAlways(buffer.short == protocol)
        assertAlways(buffer.get() == code)
        id = buffer.get()
        assertAlways(buffer.short.toIntAsUShort() + offsetSize == givenLength)
    }

    protected fun writeHeader(buffer: ByteBuffer) {
        buffer.putShort(SSTP_PACKET_TYPE_DATA)
        buffer.putShort(length.toShort())
        buffer.putShort(PPP_HDLC_HEADER)
        buffer.putShort(protocol)
        buffer.put(code)
        buffer.put(id)
        buffer.putShort((length - offsetSize).toShort())
    }
}

internal abstract class LCPFrame : Frame() {
    override val protocol = PPP_PROTOCOL_LCP
}

internal abstract class LCPConfigureFrame : LCPFrame() {
    override val length: Int get() = headerSize + options.length
    internal var options: LCPOptionPack = LCPOptionPack()

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        options = LCPOptionPack(givenLength - length).also { it.read(buffer) }
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        options.write(buffer)
    }
}

internal class LCPConfigureRequest : LCPConfigureFrame() { override val code = LCP_CODE_CONFIGURE_REQUEST }
internal class LCPConfigureAck : LCPConfigureFrame() { override val code = LCP_CODE_CONFIGURE_ACK }
internal class LCPConfigureNak : LCPConfigureFrame() { override val code = LCP_CODE_CONFIGURE_NAK }
internal class LCPConfigureReject : LCPConfigureFrame() { override val code = LCP_CODE_CONFIGURE_REJECT }

internal abstract class LCPDataHoldingFrame : LCPFrame() {
    override val length: Int get() = headerSize + holder.size
    internal var holder = ByteArray(0)

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        val holderSize = givenLength - length
        assertAlways(holderSize >= 0)
        if (holderSize > 0) holder = ByteArray(holderSize).also { buffer.get(it) }
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        buffer.put(holder)
    }
}

internal class LCPTerminalRequest : LCPDataHoldingFrame() { override val code = LCP_CODE_TERMINATE_REQUEST }
internal class LCPTerminalAck : LCPDataHoldingFrame() { override val code = LCP_CODE_TERMINATE_ACK }
internal class LCPCodeReject : LCPDataHoldingFrame() { override val code = LCP_CODE_CODE_REJECT }

internal class LCPProtocolReject : LCPFrame() {
    override val code = LCP_CODE_PROTOCOL_REJECT
    override val length: Int get() = headerSize + Short.SIZE_BYTES + holder.size
    internal var rejectedProtocol: Short = 0
    internal var holder = ByteArray(0)

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        rejectedProtocol = buffer.short
        val holderSize = givenLength - length
        assertAlways(holderSize >= 0)
        if (holderSize > 0) holder = ByteArray(holderSize).also { buffer.get(it) }
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        buffer.putShort(rejectedProtocol)
        buffer.put(holder)
    }
}

internal abstract class LCPMagicNumberFrame : LCPFrame() {
    override val length: Int get() = headerSize + Int.SIZE_BYTES + holder.size
    internal var magicNumber = 0
    internal var holder = ByteArray(0)

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        magicNumber = buffer.int
        val holderSize = givenLength - length
        assertAlways(holderSize >= 0)
        if (holderSize > 0) holder = ByteArray(holderSize).also { buffer.get(it) }
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        buffer.putInt(magicNumber)
        buffer.put(holder)
    }
}

internal class LCPEchoRequest : LCPMagicNumberFrame() { override val code = LCP_CODE_ECHO_REQUEST }
internal class LCPEchoReply : LCPMagicNumberFrame() { override val code = LCP_CODE_ECHO_REPLY }
internal class LcpDiscardRequest : LCPMagicNumberFrame() { override val code = LCP_CODE_DISCARD_REQUEST }

internal abstract class IpcpFrame : Frame() { override val protocol = PPP_PROTOCOL_IPCP }
internal abstract class IpcpConfigureFrame : IpcpFrame() {
    override val length: Int get() = headerSize + options.length
    internal var options: IpcpOptionPack = IpcpOptionPack()

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        options = IpcpOptionPack(givenLength - length).also { it.read(buffer) }
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        options.write(buffer)
    }
}

internal class IpcpConfigureRequest : IpcpConfigureFrame() { override val code = LCP_CODE_CONFIGURE_REQUEST }
internal class IpcpConfigureAck : IpcpConfigureFrame() { override val code = LCP_CODE_CONFIGURE_ACK }
internal class IpcpConfigureNak : IpcpConfigureFrame() { override val code = LCP_CODE_CONFIGURE_NAK }
internal class IpcpConfigureReject : IpcpConfigureFrame() { override val code = LCP_CODE_CONFIGURE_REJECT }

internal abstract class Ipv6cpFrame : Frame() { override val protocol = PPP_PROTOCOL_IPv6CP }
internal abstract class Ipv6cpConfigureFrame : Ipv6cpFrame() {
    override val length: Int get() = headerSize + options.length
    internal var options: Ipv6cpOptionPack = Ipv6cpOptionPack()

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        options = Ipv6cpOptionPack(givenLength - length).also { it.read(buffer) }
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        options.write(buffer)
    }
}

internal class Ipv6cpConfigureRequest : Ipv6cpConfigureFrame() { override val code = LCP_CODE_CONFIGURE_REQUEST }
internal class Ipv6cpConfigureAck : Ipv6cpConfigureFrame() { override val code = LCP_CODE_CONFIGURE_ACK }
internal class Ipv6cpConfigureNak : Ipv6cpConfigureFrame() { override val code = LCP_CODE_CONFIGURE_NAK }
internal class Ipv6cpConfigureReject : Ipv6cpConfigureFrame() { override val code = LCP_CODE_CONFIGURE_REJECT }
