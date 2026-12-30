package app.zapretmobile.sstp.terminal

import android.os.ParcelFileDescriptor
import app.zapretmobile.Dbg
import app.zapretmobile.Settings
import app.zapretmobile.sstp.ControlMessage
import app.zapretmobile.sstp.Result
import app.zapretmobile.sstp.SstpBridge
import app.zapretmobile.sstp.Where
import app.zapretmobile.ui.Mode
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.nio.ByteBuffer

internal class IPTerminal(private val bridge: SstpBridge) {
    internal var fd: ParcelFileDescriptor? = null
    private var inputStream: FileInputStream? = null
    private var outputStream: FileOutputStream? = null

    internal suspend fun initialize() {
        if (bridge.PPP_IPv4_ENABLED) {
            if (bridge.currentIPv4.contentEquals(ByteArray(4))) {
                bridge.controlMailbox.send(ControlMessage(Where.IPv4, Result.ERR_INVALID_ADDRESS))
                return
            }

            InetAddress.getByAddress(bridge.currentIPv4).also {
                bridge.builder.addAddress(it, 32)
            }

            if (!bridge.currentProposedDNS.contentEquals(ByteArray(4))) {
                InetAddress.getByAddress(bridge.currentProposedDNS).also {
                    bridge.builder.addDnsServer(it)
                }
            }
            bridge.builder.addDnsServer("1.1.1.1")
            bridge.builder.addDnsServer("8.8.8.8")

            bridge.builder.addRoute("0.0.0.0", 0)
        }

        // Выбор приложений в соответствии с выбранным режимом фильтрации SSTP VPN
        val sstpMode = Settings.sstpMode.value
        val pkgName = bridge.service.packageName
        val only = Settings.sstpAppsOnly.value.filter { it != pkgName }
        val skip = Settings.sstpAppsSkip.value

        if (sstpMode == Mode.ALLOW) {
            only.forEach { runCatching { bridge.builder.addAllowedApplication(it) } }
        } else {
            bridge.builder.addDisallowedApplication(pkgName)
            skip.forEach { runCatching { bridge.builder.addDisallowedApplication(it) } }
        }

        bridge.builder.setMtu(bridge.PPP_MTU)
        bridge.builder.setBlocking(true)

        val tunFd = bridge.builder.establish()
        if (tunFd == null) {
            Dbg.log("SSTP", "ОШИБКА: establish() вернул null в IPTerminal")
            bridge.controlMailbox.send(ControlMessage(Where.IP, Result.ERR_INVALID_ADDRESS))
            return
        }

        fd = tunFd
        inputStream = FileInputStream(tunFd.fileDescriptor)
        outputStream = FileOutputStream(tunFd.fileDescriptor)

        Dbg.log("SSTP", "IPTerminal TUN интерфейс успешно установлен")
        bridge.controlMailbox.send(ControlMessage(Where.IP, Result.PROCEEDED))
    }

    internal fun writePacket(start: Int, size: Int, buffer: ByteBuffer) {
        outputStream?.write(buffer.array(), start, size)
    }

    internal fun readPacket(buffer: ByteBuffer) {
        buffer.clear()
        buffer.position(inputStream?.read(buffer.array(), 0, bridge.PPP_MTU) ?: buffer.position())
        buffer.flip()
    }

    internal fun close() {
        runCatching { fd?.close() }
        fd = null
    }
}
