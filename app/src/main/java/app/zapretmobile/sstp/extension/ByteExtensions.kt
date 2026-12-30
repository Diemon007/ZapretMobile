package app.zapretmobile.sstp.extension

internal fun Byte.toIntAsUByte(): Int {
    return this.toInt() and 0x000000FF
}

internal fun Short.toIntAsUShort(): Int {
    return this.toInt() and 0x0000FFFF
}
