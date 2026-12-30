package app.zapretmobile.sstp.unit

import app.zapretmobile.sstp.extension.toIntAsUByte
import java.nio.ByteBuffer

internal const val EAP_CODE_REQUEST: Byte = 1
internal const val EAP_CODE_RESPONSE: Byte = 2
internal const val EAP_CODE_SUCCESS: Byte = 3
internal const val EAP_CODE_FAILURE: Byte = 4

internal const val EAP_TYPE_IDENTITY: Byte = 1
internal const val EAP_TYPE_NOTIFICATION: Byte = 2
internal const val EAP_TYPE_NAK: Byte = 3
internal const val EAP_TYPE_MS_AUTH: Byte = 26

internal abstract class EAPFrame : Frame() {
    override val protocol = PPP_PROTOCOL_EAP
}

internal abstract class EAPDataFrame : EAPFrame() {
    override val length: Int get() = headerSize + 1 + typeData.size
    internal var type: Byte = 0
    internal var typeData = ByteArray(0)

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        type = buffer.get()
        typeData = ByteArray(givenLength - length)
        buffer.get(typeData)
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        buffer.put(type)
        buffer.put(typeData)
    }
}

internal class EAPRequest : EAPDataFrame() { override val code = EAP_CODE_REQUEST }
internal class EAPResponse : EAPDataFrame() { override val code = EAP_CODE_RESPONSE }

internal abstract class EAPResultFrame : EAPFrame() {
    override val length = headerSize
    override fun read(buffer: ByteBuffer) { readHeader(buffer) }
    override fun write(buffer: ByteBuffer) { writeHeader(buffer) }
}

internal class EAPSuccess : EAPResultFrame() { override val code = EAP_CODE_SUCCESS }
internal class EAPFailure : EAPResultFrame() { override val code = EAP_CODE_FAILURE }

internal const val PAP_CODE_AUTHENTICATE_REQUEST: Byte = 1
internal const val PAP_CODE_AUTHENTICATE_ACK: Byte = 2
internal const val PAP_CODE_AUTHENTICATE_NAK: Byte = 3

internal abstract class PAPFrame : Frame() {
    override val protocol = PPP_PROTOCOL_PAP
}

internal class PAPAuthenticateRequest : PAPFrame() {
    override val code = PAP_CODE_AUTHENTICATE_REQUEST
    override val length: Int get() = headerSize + 1 + idFiled.size + 1 + passwordFiled.size
    internal var idFiled = ByteArray(0)
    internal var passwordFiled = ByteArray(0)

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        val idLength = buffer.get().toIntAsUByte()
        idFiled = ByteArray(idLength).also { buffer.get(it) }
        val passwordLength = buffer.get().toIntAsUByte()
        passwordFiled = ByteArray(passwordLength).also { buffer.get(it) }
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        buffer.put(idFiled.size.toByte())
        buffer.put(idFiled)
        buffer.put(passwordFiled.size.toByte())
        buffer.put(passwordFiled)
    }
}

internal abstract class PAPAuthenticateAcknowledgement : PAPFrame() {
    override val length: Int get() = headerSize + (if (message.isEmpty()) 0 else message.size + 1)
    private var message = ByteArray(0)

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        when (val remaining = length - headerSize) {
            0 -> {}
            in 1..Int.MAX_VALUE -> {
                val messageLength = buffer.get().toIntAsUByte()
                assertAlways(messageLength == remaining - 1)
                message = ByteArray(messageLength).also { buffer.get(it) }
            }
            else -> throw ParsingDataUnitException()
        }
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        if (message.isNotEmpty()) {
            buffer.put(message.size.toByte())
            buffer.put(message)
        }
    }
}

internal class PAPAuthenticateAck : PAPAuthenticateAcknowledgement() { override val code = PAP_CODE_AUTHENTICATE_ACK }
internal class PAPAuthenticateNak : PAPAuthenticateAcknowledgement() { override val code = PAP_CODE_AUTHENTICATE_NAK }

internal const val CHAP_CODE_CHALLENGE: Byte = 1
internal const val CHAP_CODE_RESPONSE: Byte = 2
internal const val CHAP_CODE_SUCCESS: Byte = 3
internal const val CHAP_CODE_FAILURE: Byte = 4

internal abstract class ChapFrame : Frame() {
    override val protocol = PPP_PROTOCOL_CHAP
}

internal class ChapValueNameFiled : DataUnit() {
    internal var value = ByteArray(0)
    internal var name = ByteArray(0)
    internal var givenLength = 0
    override val length: Int get() = 1 + value.size + name.size

    override fun read(buffer: ByteBuffer) {
        value = ByteArray(buffer.get().toIntAsUByte())
        buffer.get(value)
        name = ByteArray(givenLength - length)
        buffer.get(name)
    }

    override fun write(buffer: ByteBuffer) {
        buffer.put(value.size.toByte())
        buffer.put(value)
        buffer.put(name)
    }
}

internal class ChapMessageField : DataUnit() {
    internal var message = ByteArray(0)
    internal var givenLength = 0
    override val length: Int get() = message.size

    override fun read(buffer: ByteBuffer) {
        message = ByteArray(givenLength)
        buffer.get(message)
    }

    override fun write(buffer: ByteBuffer) {
        buffer.put(message)
    }
}

internal abstract class ChapValueNameFrame : ChapFrame() {
    internal var valueName = ChapValueNameFiled()
    override val length: Int get() = headerSize + valueName.length

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        valueName.givenLength = givenLength - headerSize
        valueName.read(buffer)
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        valueName.write(buffer)
    }
}

internal class ChapChallenge : ChapValueNameFrame() { override val code = CHAP_CODE_CHALLENGE }
internal class ChapResponse : ChapValueNameFrame() { override val code = CHAP_CODE_RESPONSE }

internal abstract class ChapMessageFrame : ChapFrame() {
    internal var message = ChapMessageField()
    override val length: Int get() = headerSize + message.length

    override fun read(buffer: ByteBuffer) {
        readHeader(buffer)
        message.givenLength = givenLength - headerSize
        message.read(buffer)
    }

    override fun write(buffer: ByteBuffer) {
        writeHeader(buffer)
        message.write(buffer)
    }
}

internal class ChapSuccess : ChapMessageFrame() { override val code = CHAP_CODE_SUCCESS }
internal class ChapFailure : ChapMessageFrame() { override val code = CHAP_CODE_FAILURE }
