package app.zapretmobile

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class DomainStat(val domain: String, val count: Int, val noData: Int, val last: Long)

/**
 * Разбирает отладочный вывод ByeDPI (-x 1) и собирает список недавно запрошенных доменов.
 * Домен помечается «без ответа», если удалённая сторона закрылась, не передав ни байта.
 */
object DomainTracker {
    private class Acc(var last: Long, var count: Int, var noData: Int)

    private val map = LinkedHashMap<String, Acc>()
    private val fdDomain = HashMap<Int, String>()
    private var lastResolve: String? = null
    private var lastPublish = 0L
    private val _recent = MutableStateFlow<List<DomainStat>>(emptyList())
    val recent: StateFlow<List<DomainStat>> = _recent

    private val reResolve = Regex("^resolve: (\\S+)")
    private val reConn = Regex("^new conn: fd=(\\d+), pair=(-?\\d+)")
    private val reClose = Regex("^close: fd=(\\d+) \\(pair=(-?\\d+)\\), recv: (\\d+)")

    @Synchronized
    fun clear() {
        map.clear()
        fdDomain.clear()
        lastResolve = null
        _recent.value = emptyList()
    }

    @Synchronized
    fun refresh() = publish(System.currentTimeMillis(), force = true)

    @Synchronized
    fun feed(line: String) {
        val now = System.currentTimeMillis()
        val r = reResolve.find(line)
        if (r != null) {
            val d = r.groupValues[1].lowercase()
            lastResolve = if (d.any { it.isLetter() } && d.contains('.')) registrable(d) else null
            return
        }
        val c = reConn.find(line)
        if (c != null) {
            val dom = lastResolve ?: return
            lastResolve = null
            if (fdDomain.size > 2000) fdDomain.clear()
            fdDomain[c.groupValues[1].toInt()] = dom
            val a = map.getOrPut(dom) { Acc(now, 0, 0) }
            a.count++
            a.last = now
            if (map.size > 400) {
                val oldest = map.entries.minByOrNull { it.value.last }?.key
                if (oldest != null) map.remove(oldest)
            }
            publish(now)
            return
        }
        val x = reClose.find(line)
        if (x != null) {
            val fd = x.groupValues[1].toInt()
            val pair = x.groupValues[2].toInt()
            val recv = x.groupValues[3].toInt()
            val dom = fdDomain.remove(fd) ?: return
            if (pair >= 0 && recv == 0) {
                map[dom]?.let {
                    it.noData++
                    it.last = now
                }
                publish(now)
            }
        }
    }

    private fun publish(now: Long, force: Boolean = false) {
        if (!force && now - lastPublish < 1000) return
        lastPublish = now
        _recent.value = map.entries
            .sortedByDescending { it.value.last }
            .take(80)
            .map { DomainStat(it.key, it.value.count, it.value.noData, it.value.last) }
    }

    /** Основной домен: last two labels, для co.uk-подобных — три. */
    fun registrable(domain: String): String {
        val l = domain.trim('.').split('.')
        if (l.size <= 2) return domain
        val tld = l.last()
        val sld = l[l.size - 2]
        return if (tld.length == 2 && sld in setOf("co", "com", "org", "net", "gov", "edu", "ac")) {
            l.takeLast(3).joinToString(".")
        } else {
            l.takeLast(2).joinToString(".")
        }
    }
}
