package app.zapretmobile.sstp.unit

import java.nio.ByteBuffer

internal abstract class DataUnit {
    internal abstract val length: Int
    internal abstract fun write(buffer: ByteBuffer)
    internal abstract fun read(buffer: ByteBuffer)

    internal fun toByteBuffer(): ByteBuffer {
        val buffer = ByteBuffer.allocate(length)
        write(buffer)
        buffer.flip()
        return buffer
    }
}

internal class ParsingDataUnitException : Exception("Failed to parse data unit")

internal fun assertAlways(value: Boolean) {
    if (!value) {
        throw AssertionError()
    }
}
