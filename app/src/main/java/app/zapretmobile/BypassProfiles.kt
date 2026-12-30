package app.zapretmobile

data class BypassProfile(
    val id: String,
    val name: String,
    val description: String,
    val args: List<String>
)

object BypassProfiles {

    val GENERAL_ALT = BypassProfile(
        id = "general_alt",
        name = "Основной (General ALT)",
        description = "Универсальный профиль для YouTube, сайтов и сервисов",
        args = (
            "-d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -r1+s -S -a1 " +
            "-As -d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -S -a1"
        ).split(" ")
    )

    val YOUTUBE_DISCORD = BypassProfile(
        id = "youtube_discord",
        name = "YouTube и Discord (Быстрый)",
        description = "Агрессивная разрезка пакетов для видео и чатов",
        args = "-s1 -q1 -d1 -r1+s -S -a1 -As -s1 -q1 -d1 -r1+s -S -a1".split(" ")
    )

    val DISCORD_MEDIA = BypassProfile(
        id = "discord_media",
        name = "Discord Voice и Медиа",
        description = "Оптимизирован под CDN-серверы Discord и голосовые каналы",
        args = "-s1 -q1 -d1 -r1+s -S -l1 -a1 -As -s1 -q1 -d1 -r1+s -S -l1 -a1".split(" ")
    )

    val TELEGRAM_DOH = BypassProfile(
        id = "telegram_doh",
        name = "Telegram и DoH",
        description = "Усиленный обход для шлюзов Telegram и Cloudflare DoH",
        args = "-t 1+s -o1 -s1 -d1 -r1+s -a1 -As -t 1+s -o1 -s1 -d1 -r1+s -a1".split(" ")
    )

    val SIMPLE_SPLIT = BypassProfile(
        id = "simple_split",
        name = "Лёгкий split",
        description = "Простая разрезка TCP-пакетов с минимальной нагрузкой",
        args = "-s1+s -a1 -As -s1+s -a1".split(" ")
    )

    val FAKE_TLS = BypassProfile(
        id = "fake_tls",
        name = "Fake TLS / Подмена SNI",
        description = "Фейковый ClientHello заголовок против глубоких блокировок DPI",
        args = "-f -1 -r1+s -S -a1 -As -f -1 -r1+s -S -a1".split(" ")
    )

    val all: List<BypassProfile> = listOf(
        GENERAL_ALT,
        YOUTUBE_DISCORD,
        DISCORD_MEDIA,
        TELEGRAM_DOH,
        SIMPLE_SPLIT,
        FAKE_TLS
    )

    fun findById(id: String): BypassProfile =
        all.firstOrNull { it.id == id } ?: GENERAL_ALT
}
