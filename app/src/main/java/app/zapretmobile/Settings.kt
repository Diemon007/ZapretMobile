package app.zapretmobile

import android.content.Context
import android.content.SharedPreferences
import app.zapretmobile.ui.Mode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Настройки пользователя (SharedPreferences).
 * Режимы фильтрации:
 *  - EXCLUDE: "Весь трафик (кроме исключений)"
 *  - ALLOW:   "Только выбранные сервисы"
 */
object Settings {
    private var sp: SharedPreferences? = null

    @Volatile
    private var _sstpChanged = false

    @Volatile
    private var _zapretChanged = false

    fun markSstpChanged() {
        _sstpChanged = true
    }

    fun markZapretChanged() {
        _zapretChanged = true
    }

    data class PendingChanges(val sstpChanged: Boolean, val zapretChanged: Boolean)

    fun consumePendingChangesTypes(): PendingChanges {
        val res = PendingChanges(_sstpChanged, _zapretChanged)
        _sstpChanged = false
        _zapretChanged = false
        return res
    }

    fun consumePendingChanges(): Boolean {
        val ret = _sstpChanged || _zapretChanged
        _sstpChanged = false
        _zapretChanged = false
        return ret
    }

    // Общие режим и профиль Запрета DPI
    private val _mode = MutableStateFlow(Mode.EXCLUDE)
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

    // Настройки SSTP VPN
    private val _sstpEnabled = MutableStateFlow(false)
    private val _sstpMode = MutableStateFlow(Mode.EXCLUDE)
    private val _sstpAutoFallback = MutableStateFlow(false)
    private val _sstpHost = MutableStateFlow("")
    private val _sstpPort = MutableStateFlow(443)
    private val _sstpUsername = MutableStateFlow("")
    private val _sstpPassword = MutableStateFlow("")
    private val _sstpAuthProtocol = MutableStateFlow("MSCHAPv2")
    private val _sstpUseByeDpi = MutableStateFlow(false)
    private val _sstpVerifyCert = MutableStateFlow(false)
    private val _sstpCustomSni = MutableStateFlow("")
    private val _sstpAppsOnly = MutableStateFlow<Set<String>>(emptySet())
    private val _sstpAppsSkip = MutableStateFlow<Set<String>>(emptySet())
    private val _sstpSitesOnly = MutableStateFlow<List<String>>(emptyList())
    private val _sstpSitesSkip = MutableStateFlow<List<String>>(emptyList())

    val sstpEnabled: StateFlow<Boolean> = _sstpEnabled
    val sstpMode: StateFlow<Mode> = _sstpMode
    val sstpAutoFallback: StateFlow<Boolean> = _sstpAutoFallback
    val sstpHost: StateFlow<String> = _sstpHost
    val sstpPort: StateFlow<Int> = _sstpPort
    val sstpUsername: StateFlow<String> = _sstpUsername
    val sstpPassword: StateFlow<String> = _sstpPassword
    val sstpAuthProtocol: StateFlow<String> = _sstpAuthProtocol
    val sstpUseByeDpi: StateFlow<Boolean> = _sstpUseByeDpi
    val sstpVerifyCert: StateFlow<Boolean> = _sstpVerifyCert
    val sstpCustomSni: StateFlow<String> = _sstpCustomSni
    val sstpAppsOnly: StateFlow<Set<String>> = _sstpAppsOnly
    val sstpAppsSkip: StateFlow<Set<String>> = _sstpAppsSkip
    val sstpSitesOnly: StateFlow<List<String>> = _sstpSitesOnly
    val sstpSitesSkip: StateFlow<List<String>> = _sstpSitesSkip

    @Synchronized
    fun init(ctx: Context) {
        if (sp != null) return
        val p = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        sp = p

        // Запрет DPI
        val rawMode = p.getString("mode", "") ?: ""
        _mode.value = runCatching {
            when (rawMode) {
                "ALL", "EXCLUDE" -> Mode.EXCLUDE
                "APPS", "LISTS", "ALLOW" -> Mode.ALLOW
                else -> Mode.EXCLUDE
            }
        }.getOrDefault(Mode.EXCLUDE)

        val profileId = p.getString("profile_id", "") ?: ""
        _profile.value = BypassProfiles.findById(profileId)
        _appsOnly.value = p.getStringSet("apps", emptySet())?.toSet() ?: emptySet()
        _appsSkip.value = p.getStringSet("apps_skip", emptySet())?.toSet() ?: emptySet()
        _sitesOnly.value = (p.getStringSet("sites", emptySet()) ?: emptySet()).sorted()
        _sitesSkip.value = (p.getStringSet("sites_skip", emptySet()) ?: emptySet()).sorted()

        // SSTP VPN
        val isServiceRunning = ZapretVpnService.running.value
        _sstpEnabled.value = if (isServiceRunning) p.getBoolean("sstp_enabled", false) else false
        if (!isServiceRunning) {
            p.edit().putBoolean("sstp_enabled", false).apply()
        }
        val rawSstpMode = p.getString("sstp_mode", "") ?: ""
        _sstpMode.value = if (rawSstpMode == "ALLOW") Mode.ALLOW else Mode.EXCLUDE
        _sstpAutoFallback.value = p.getBoolean("sstp_auto_fallback", false)
        _sstpHost.value = p.getString("sstp_host", "") ?: ""
        _sstpPort.value = p.getInt("sstp_port", 443)
        _sstpUsername.value = p.getString("sstp_username", "") ?: ""
        _sstpPassword.value = p.getString("sstp_password", "") ?: ""
        _sstpAuthProtocol.value = p.getString("sstp_auth_protocol", "MSCHAPv2") ?: "MSCHAPv2"
        _sstpUseByeDpi.value = p.getBoolean("sstp_use_byedpi", false)
        _sstpVerifyCert.value = p.getBoolean("sstp_verify_cert", false)
        _sstpCustomSni.value = p.getString("sstp_custom_sni", "") ?: ""
        _sstpAppsOnly.value = p.getStringSet("sstp_apps_only", emptySet())?.toSet() ?: emptySet()
        _sstpAppsSkip.value = p.getStringSet("sstp_apps_skip", emptySet())?.toSet() ?: emptySet()
        _sstpSitesOnly.value = (p.getStringSet("sstp_sites_only", emptySet()) ?: emptySet()).sorted()
        _sstpSitesSkip.value = (p.getStringSet("sstp_sites_skip", emptySet()) ?: emptySet()).sorted()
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
        if (_mode.value != m) {
            _mode.value = m
            markZapretChanged()
            sp?.edit()?.putString("mode", m.name)?.apply()
        }
    }

    fun setProfile(prof: BypassProfile) {
        if (_profile.value.id != prof.id) {
            _profile.value = prof
            markZapretChanged()
            sp?.edit()?.putString("profile_id", prof.id)?.apply()
        }
    }

    fun setSstpEnabled(enabled: Boolean) {
        if (_sstpEnabled.value != enabled) {
            _sstpEnabled.value = enabled
            markSstpChanged()
            sp?.edit()?.putBoolean("sstp_enabled", enabled)?.apply()
        }
    }

    fun setSstpMode(m: Mode) {
        if (_sstpMode.value != m) {
            _sstpMode.value = m
            markSstpChanged()
            sp?.edit()?.putString("sstp_mode", m.name)?.apply()
        }
    }

    fun setSstpAutoFallback(fallback: Boolean) {
        _sstpAutoFallback.value = fallback
        sp?.edit()?.putBoolean("sstp_auto_fallback", fallback)?.apply()
    }

    fun setSstpCredentials(host: String, port: Int, user: String, pass: String) {
        var cleanHost = host.trim()
        cleanHost = cleanHost.removePrefix("https://").removePrefix("http://")
        cleanHost = cleanHost.substringBefore('/').substringBefore('?')
        var finalPort = port
        if (cleanHost.contains(':')) {
            val parts = cleanHost.split(':')
            cleanHost = parts[0]
            parts[1].toIntOrNull()?.let { finalPort = it }
        }
        if (_sstpHost.value != cleanHost || _sstpPort.value != finalPort || _sstpUsername.value != user.trim() || _sstpPassword.value != pass.trim()) {
            markSstpChanged()
        }
        _sstpHost.value = cleanHost
        _sstpPort.value = finalPort
        _sstpUsername.value = user.trim()
        _sstpPassword.value = pass.trim()
        sp?.edit()
            ?.putString("sstp_host", cleanHost)
            ?.putInt("sstp_port", finalPort)
            ?.putString("sstp_username", user.trim())
            ?.putString("sstp_password", pass.trim())
            ?.apply()
    }

    fun setSstpAdvanced(authProtocol: String, useByeDpi: Boolean, verifyCert: Boolean, customSni: String) {
        if (_sstpAuthProtocol.value != authProtocol || _sstpVerifyCert.value != verifyCert || _sstpCustomSni.value != customSni) {
            markSstpChanged()
        }
        _sstpAuthProtocol.value = authProtocol
        _sstpUseByeDpi.value = useByeDpi
        _sstpVerifyCert.value = verifyCert
        _sstpCustomSni.value = customSni
        sp?.edit()
            ?.putString("sstp_auth_protocol", authProtocol)
            ?.putBoolean("sstp_use_byedpi", useByeDpi)
            ?.putBoolean("sstp_verify_cert", verifyCert)
            ?.putString("sstp_custom_sni", customSni)
            ?.apply()
    }

    fun toggleApp(mode: Mode, pkg: String, isVpn: Boolean = false) {
        val flow = if (isVpn) (if (mode == Mode.ALLOW) _sstpAppsOnly else _sstpAppsSkip)
                   else (if (mode == Mode.ALLOW) _appsOnly else _appsSkip)
        val key = if (isVpn) (if (mode == Mode.ALLOW) "sstp_apps_only" else "sstp_apps_skip")
                  else (if (mode == Mode.ALLOW) "apps" else "apps_skip")
        val cur = flow.value
        val next = if (pkg in cur) cur - pkg else cur + pkg
        flow.value = next
        if (isVpn) markSstpChanged() else markZapretChanged()
        sp?.edit()?.putStringSet(key, next)?.apply()
    }

    fun addSites(mode: Mode, raw: String, isVpn: Boolean = false): Int {
        val flow = if (isVpn) (if (mode == Mode.ALLOW) _sstpSitesOnly else _sstpSitesSkip)
                   else (if (mode == Mode.ALLOW) _sitesOnly else _sitesSkip)
        val key = if (isVpn) (if (mode == Mode.ALLOW) "sstp_sites_only" else "sstp_sites_skip")
                  else (if (mode == Mode.ALLOW) "sites" else "sites_skip")
        val parsed = raw.split(Regex("[\\s,;]+")).mapNotNull(::normalizeDomain)
        val cur = flow.value
        val next = (cur + parsed).toSortedSet().toList()
        val added = next.size - cur.size
        if (added > 0) {
            flow.value = next
            if (isVpn) markSstpChanged() else markZapretChanged()
            sp?.edit()?.putStringSet(key, next.toSet())?.apply()
        }
        return added
    }

    fun removeSite(mode: Mode, site: String, isVpn: Boolean = false) {
        val flow = if (isVpn) (if (mode == Mode.ALLOW) _sstpSitesOnly else _sstpSitesSkip)
                   else (if (mode == Mode.ALLOW) _sitesOnly else _sitesSkip)
        val key = if (isVpn) (if (mode == Mode.ALLOW) "sstp_sites_only" else "sstp_sites_skip")
                  else (if (mode == Mode.ALLOW) "sites" else "sites_skip")
        val next = flow.value - site
        flow.value = next
        if (isVpn) markSstpChanged() else markZapretChanged()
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

    fun addTelegramDefaults(mode: Mode = Mode.ALLOW, isVpn: Boolean = false): Int {
        return addSites(mode, telegramDefaultDomains.joinToString(" "), isVpn)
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
