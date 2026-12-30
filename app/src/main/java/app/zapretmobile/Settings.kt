package app.zapretmobile

import android.content.Context
import android.content.SharedPreferences
import app.zapretmobile.ui.Mode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Настройки пользователя (SharedPreferences).
 * Списки раздельные по режимам:
 *  - ALL:   appsSkip / sitesSkip  — исключения (не трогаем)
 *  - APPS:  appsOnly              — обход только для этих приложений
 *  - LISTS: sitesOnly             — обход только для этих сайтов
 */
object Settings {
    private var sp: SharedPreferences? = null

    private val _mode = MutableStateFlow(Mode.ALL)
    private val _profile = MutableStateFlow(BypassProfiles.GENERAL_ALT)
    private val _appsOnly = MutableStateFlow<Set<String>>(emptySet())
    private val _appsSkip = MutableStateFlow<Set<String>>(emptySet())
    private val _sitesOnly = MutableStateFlow<List<String>>(emptyList())
    private val _sitesSkip = MutableStateFlow<List<String>>(emptyList())

    val mode: StateFlow<Mode> = _mode
    val profile: StateFlow<BypassProfile> = _profile
    val appsOnly: StateFlow<Set<String>> = _appsOnly
    val appsSkip: StateFlow<Set<String>> = _appsSkip
    val sitesOnly: StateFlow<List<String>> = _sitesOnly
    val sitesSkip: StateFlow<List<String>> = _sitesSkip

    @Synchronized
    fun init(ctx: Context) {
        if (sp != null) return
        val p = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        sp = p
        _mode.value = runCatching { Mode.valueOf(p.getString("mode", "") ?: "") }.getOrDefault(Mode.ALL)
        val profileId = p.getString("profile_id", "") ?: ""
        _profile.value = BypassProfiles.findById(profileId)
        _appsOnly.value = p.getStringSet("apps", emptySet())?.toSet() ?: emptySet()
        _appsSkip.value = p.getStringSet("apps_skip", emptySet())?.toSet() ?: emptySet()
        _sitesOnly.value = (p.getStringSet("sites", emptySet()) ?: emptySet()).sorted()
        _sitesSkip.value = (p.getStringSet("sites_skip", emptySet()) ?: emptySet()).sorted()
    }

    /** Секрет локального Telegram-прокси: создаётся один раз и хранится. */
    fun tgSecret(): String {
        val p = sp ?: return ""
        p.getString("tg_secret", null)?.let { return it }
        val b = ByteArray(16)
        java.security.SecureRandom().nextBytes(b)
        val s = b.joinToString("") { "%02x".format(it) }
        p.edit().putString("tg_secret", s).apply()
        return s
    }

    fun tgLink(port: Int): String = "tg://proxy?server=127.0.0.1&port=$port&secret=dd${tgSecret()}"

    fun setMode(m: Mode) {
        _mode.value = m
        sp?.edit()?.putString("mode", m.name)?.apply()
        if (m == Mode.LISTS && _sitesOnly.value.isEmpty()) {
            addTelegramDefaults(Mode.LISTS)
        }
    }

    fun setProfile(prof: BypassProfile) {
        _profile.value = prof
        sp?.edit()?.putString("profile_id", prof.id)?.apply()
    }

    fun toggleApp(mode: Mode, pkg: String) {
        val flow = if (mode == Mode.APPS) _appsOnly else _appsSkip
        val key = if (mode == Mode.APPS) "apps" else "apps_skip"
        val cur = flow.value
        val next = if (pkg in cur) cur - pkg else cur + pkg
        flow.value = next
        sp?.edit()?.putStringSet(key, next)?.apply()
    }

    /** Принимает несколько доменов через пробел, запятую или перенос строки. Возвращает, сколько новых добавлено. */
    fun addSites(mode: Mode, raw: String): Int {
        val flow = if (mode == Mode.LISTS) _sitesOnly else _sitesSkip
        val key = if (mode == Mode.LISTS) "sites" else "sites_skip"
        val parsed = raw.split(Regex("[\\s,;]+")).mapNotNull(::normalizeDomain)
        val cur = flow.value
        val next = (cur + parsed).toSortedSet().toList()
        flow.value = next
        sp?.edit()?.putStringSet(key, next.toSet())?.apply()
        return next.size - cur.size
    }

    fun removeSite(mode: Mode, site: String) {
        val flow = if (mode == Mode.LISTS) _sitesOnly else _sitesSkip
        val key = if (mode == Mode.LISTS) "sites" else "sites_skip"
        val next = flow.value - site
        flow.value = next
        sp?.edit()?.putStringSet(key, next.toSet())?.apply()
    }

    val telegramDefaultDomains = listOf(
        "telegram.org",
        "t.me",
        "telegram.me",
        "web.telegram.org",
        "kws1.web.telegram.org",
        "kws2.web.telegram.org",
        "kws3.web.telegram.org",
        "kws4.web.telegram.org",
        "kws5.web.telegram.org"
    )

    fun addTelegramDefaults(mode: Mode = Mode.LISTS): Int {
        return addSites(mode, telegramDefaultDomains.joinToString(" "))
    }

    private val domainRe =
        Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$")

    private fun normalizeDomain(s: String): String? {
        var d = s.trim().lowercase()
        if (d.isEmpty()) return null
        d = d.removePrefix("https://").removePrefix("http://")
        d = d.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
        d = d.removePrefix("*.").trim('.')
        d = runCatching { java.net.IDN.toASCII(d) }.getOrDefault(d)
        return if (domainRe.matches(d)) d else null
    }
}
