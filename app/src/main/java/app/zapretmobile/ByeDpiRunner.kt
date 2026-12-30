package app.zapretmobile

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import kotlin.concurrent.thread

/** Запускает ByeDPI (ciadpi) как отдельный процесс: локальный SOCKS5 на 127.0.0.1:PORT. */
class ByeDpiRunner(private val ctx: Context) {

    private var proc: Process? = null
    @Volatile private var shouldRun = false
    @Volatile private var lastArgs: List<String> = emptyList()

    val alive: Boolean get() = proc?.isAlive == true

    fun start(args: List<String>) {
        stop()
        shouldRun = true
        lastArgs = args
        launch(args)
    }

    private fun launch(args: List<String>) {
        val bin = File(ctx.applicationInfo.nativeLibraryDir, "libciadpi.so")
        Dbg.log(TAG, "файл: ${bin.absolutePath} есть=${bin.exists()} exec=${bin.canExecute()}")
        if (!bin.exists()) {
            Dbg.log(TAG, "ОШИБКА: libciadpi.so не найден в APK")
            return
        }
        DomainTracker.clear()
        // -x 1: подробный вывод, из него собираем список запрошенных доменов
        val cmd = listOf(bin.absolutePath, "-i", "127.0.0.1", "-p", PORT.toString(), "-x", "1") + args
        try {
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            proc = p
            Dbg.log(TAG, "процесс запущен")
            thread(isDaemon = true) {
                var noise = 0
                var lastSummary = System.currentTimeMillis()
                try {
                    p.inputStream.bufferedReader().forEachLine { line ->
                        DomainTracker.feed(line)
                        if (isNoise(line)) {
                            noise++
                            val now = System.currentTimeMillis()
                            if (now - lastSummary > 30_000) {
                                Dbg.log(TAG, "за 30 с служебных строк: $noise (таймауты подключения и т.п.)")
                                noise = 0
                                lastSummary = now
                            }
                        } else {
                            Dbg.log(TAG, line)
                        }
                    }
                } catch (_: java.io.IOException) {
                    // поток закрыт при остановке процесса, это нормально
                }
                val code = runCatching { p.waitFor() }.getOrNull()
                Dbg.log(TAG, "процесс завершён, код=$code")
                if (shouldRun && proc === p) {
                    Dbg.log(TAG, "перезапуск ByeDPI через 500 мс...")
                    Thread.sleep(500)
                    if (shouldRun && proc === p) launch(lastArgs)
                }
            }
        } catch (e: Exception) {
            Dbg.log(TAG, "ОШИБКА запуска: $e")
        }
    }

    fun stop() {
        shouldRun = false
        proc?.destroyForcibly()
        runCatching { proc?.waitFor() }
        proc = null
    }

    /** Ждёт, пока ByeDPI начнёт слушать 127.0.0.1:PORT (до 2 секунд). */
    fun waitReady(timeoutMs: Long = 2000L): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && alive) {
            try {
                java.net.Socket().use { s ->
                    s.connect(InetSocketAddress("127.0.0.1", PORT), 100)
                    return true
                }
            } catch (_: Exception) {
                Thread.sleep(50)
            }
        }
        return false
    }

    /** Открывает страницу напрямую и через ByeDPI, чтобы сравнить. Вызывать не из главного потока. */
    fun selfTest(url: String = "https://www.youtube.com/"): String {
        fun get(proxy: Proxy): String = try {
            val c = URL(url).openConnection(proxy) as HttpURLConnection
            c.connectTimeout = 5000
            c.readTimeout = 5000
            val code = c.responseCode
            val n = c.inputStream.use { it.readBytes().size }
            "HTTP $code, $n байт"
        } catch (e: Exception) {
            "ошибка: ${e.javaClass.simpleName}"
        }
        val direct = get(Proxy.NO_PROXY)
        val viaDpi = get(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", PORT)))
        return "напрямую=[$direct]  через ByeDPI=[$viaDpi]"
    }

    private fun isNoise(line: String): Boolean = noisePrefixes.any { line.startsWith(it) }

    companion object {
        private val noisePrefixes = listOf(
            "connect: Connection timed out", "state:", "pos reduced", "split cancel", "tlsrec cancel",
            "resolve:", "new conn:", "close:", "desync", "host:", "send:", "split:", "alloc new",
            "accept:", "new event", "buffers count", "group:", "exit", "disorder", "fake", "tlsrec:"
        )

        /**
         * Оборачивает профиль в «обход только для доменов из файла»:
         * перед каждой группой параметров (началом профиля и после каждого -A/--auto) ставится -H <файл>.
         */
        fun withHosts(args: List<String>, hostsPath: String): List<String> {
            val out = mutableListOf("-H", hostsPath)
            var i = 0
            while (i < args.size) {
                val a = args[i]
                out += a
                val isAuto = a == "-A" || a == "--auto" || a.startsWith("--auto=") ||
                    (a.startsWith("-A") && !a.startsWith("--"))
                if (isAuto) {
                    if (a == "-A" || a == "--auto") {
                        i++
                        if (i < args.size) out += args[i]
                    }
                    out += listOf("-H", hostsPath)
                }
                i++
            }
            return out
        }

        /** Обход для всего, КРОМЕ доменов из файла: группа «хосты без параметров», затем профиль. */
        fun withoutHosts(args: List<String>, hostsPath: String): List<String> =
            listOf("-H", hostsPath, "-An") + args

        const val PORT = 1080
        const val TAG = "ByeDPI"

        // Ваша рабочая строка для YouTube
        val YOUTUBE_ARGS: List<String> = (
            "-d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -r1+s -S -a1 " +
            "-As -d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -S -a1"
        ).split(" ")
    }
}
