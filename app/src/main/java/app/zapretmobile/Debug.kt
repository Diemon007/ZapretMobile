package app.zapretmobile

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Пишет в logcat, в панель на экране и в файл zapret.log. */
object Dbg {
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines

    private var file: File? = null
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val fileExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "dbg-log").apply { isDaemon = true }
    }

    /** Файл: /sdcard/Android/data/app.zapretmobile/files/zapret.log (виден в Device Explorer) */
    @Synchronized
    fun init(ctx: Context) {
        if (file != null) return
        val dir = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        val f = File(dir, "zapret.log")
        file = f
        runCatching {
            if (f.exists()) {
                if (f.length() > 300_000) {
                    f.writeText(f.readLines().takeLast(500).joinToString("\n") + "\n")
                }
                _lines.value = f.readLines().takeLast(200) // хвост прошлого запуска
            }
        }
    }

    fun log(tag: String, msg: String) {
        Log.i(tag, msg)
        val line = "${fmt.format(Date())} [$tag] $msg"
        _lines.update { (it + line).takeLast(200) }
        val target = file ?: return
        fileExecutor.execute {
            runCatching { target.appendText(line + "\n") }
        }
    }
}
