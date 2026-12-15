package com.singboxtv.app.model

import java.io.File

/**
 * Сборка JSON-конфигурации sing-box для ТВ-приставки.
 *
 * Логика маршрутизации:
 *   - адреса из удалённого списка (правило rule_set "warp-list") -> endpoint "warp" (WireGuard / Cloudflare WARP)
 *   - всё остальное -> outbound "direct" (прямое соединение)
 *   - если список пуст / не загружен / WARP не зарегистрирован -> правила к WARP нет,
 *     final = direct (прямое соединение), WireGuard-endpoint в конфиг не добавляется вовсе,
 *     чтобы его потенциальные ошибки не могли сломать прямое соединение.
 *
 * Туннель без root: Android VpnService создаёт TUN-интерфейс и маршруты к нему,
 * а fd готового TUN передаётся процессу sing-box через окружение SINGBOX_TUN_FD
 * (поддержка добавлена патчем protocol/tun/inbound.go в sing-box). Поэтому
 * tun-inbound здесь без auto_route/strict_route — маршруты не трогаем.
 *
 * NB: синтаксис конфига — под sing-box 1.12+ (актуальная ветка в корне проекта):
 * DNS-серверы нового формата {tag,type}, WireGuard живёт в "endpoints",
 * а не в "outbounds"; stack "lwip" удалён — используется "gvisor"
 * (сборка бинарника с тегом with_gvisor, см. build_singbox_android.sh).
 */
object SingBoxConfig {

    const val TUN_TAG = "tun-in"
    const val WARP_OUTBOUND_TAG = "warp"
    const val DIRECT_OUTBOUND_TAG = "direct"
    const val RULESET_TAG = "warp-list"

    // Well-known Cloudflare WARP server public key (WireGuard).
    // Используется как значение по умолчанию, если регистрация не вернула своего.
    const val DEFAULT_WARP_SERVER_PUBLIC_KEY = "bmXOC+F1FxEMF9dyiK2H5/1SSizHPSbloosV8gULc="
    const val DEFAULT_WARP_ENDPOINT = "162.159.192.1"
    const val DEFAULT_WARP_PORT = 2408

    // Запасной локальный адрес интерфейса WARP, если регистрация не вернула свой
    // (старые регистрации до парсинга config.interface.addresses).
    const val DEFAULT_WARP_ADDRESS_V4 = "172.16.0.2/32"

    /**
     * Собирает конфигурацию sing-box в Map, готовый к сериализации в JSON.
     *
     * @param filesDir  директория файлов приложения (тут лежат config.json и warp-list.json)
     * @param warpPrivateKey  приватный ключ устройства (от регистрации WARP)
     * @param warpServerPublicKey  публичный ключ сервера WARP
     * @param warpServerEndpoint  адрес сервера WARP
     * @param warpServerPort  порт сервера WARP
     * @param warpAddressV4  локальный IPv4-адрес интерфейса WARP (с CIDR или без)
     * @param warpAddressV6  локальный IPv6-адрес интерфейса WARP (с CIDR или без)
     * @param rulesetPath  абсолютный путь к сгенерированному warp-list.json
     * @param rulesetNonEmpty  true, если в списке есть адресы (и правило route к WARP должно быть активным)
     */
    fun build(
        filesDir: File,
        warpPrivateKey: String,
        warpServerPublicKey: String,
        warpServerEndpoint: String,
        warpServerPort: Int,
        rulesetPath: String,
        rulesetNonEmpty: Boolean,
        warpAddressV4: String = "",
        warpAddressV6: String = ""
    ): Map<String, Any> {
        val config = mutableMapOf<String, Any>()

        config["log"] = mapOf(
            "level" to "info",
            "output" to "",
            "timestamp" to true
        )

        // sing-box >= 1.12 не принимает легаси-формат DNS — только новый {tag, type}.
        // reverse_mapping нужен, чтобы доменные правила из списка совпадали
        // с трафиком TUN, который приходит на sing-box уже по IP после перехвата DNS.
        // NB: сервер типа "local" на Android падает в Go-резолвер на [::1]:53
        // ("connection refused") — эндпоинт WARP тогда не резолвится. Явный
        // UDP-резолвер 1.1.1.1 ходит напрямую (сокеты приложения исключены из VPN).
        config["dns"] = mapOf(
            "servers" to listOf(
                mapOf("tag" to "cloudflare", "type" to "udp", "server" to "1.1.1.1")
            ),
            "final" to "cloudflare",
            "strategy" to "ipv4_only",
            "reverse_mapping" to rulesetNonEmpty
        )

        // TUN inbound: fd приходит из Android VpnService (SINGBOX_TUN_FD), маршруты
        // уже настроены VpnService.Builder — auto_route/strict_route отключаем,
        // иначе sing-box пытался бы править маршруты через netlink (нужен root).
        config["inbounds"] = listOf(
            mapOf(
                "type" to "tun",
                "tag" to TUN_TAG,
                "address" to listOf("172.19.0.1/30", "fd00::1/126"),
                "mtu" to 1500,
                "auto_route" to false,
                "strict_route" to false,
                "dns_mode" to "hijack",
                // "go"-стек sing-tun на Android с внешним fd умирал сразу
                // (epoll wait: bad file descriptor) — используем gvisor,
                // как в sing-box-for-android (сборка с тегом with_gvisor).
                "stack" to "gvisor"
            )
        )

        // WARP нужен только когда список непустой и ключ зарегистрирован.
        // При пустом списке endpoint в конфиг не попадает: прямое соединение
        // не зависит от WARP вообще.
        val warpUsable = rulesetNonEmpty &&
            warpPrivateKey.isNotEmpty() &&
            warpServerPublicKey.isNotEmpty()

        if (warpUsable) {
            val addresses = mutableListOf<String>()
            normalizeAddress(warpAddressV4, 32)?.let { addresses.add(it) }
            normalizeAddress(warpAddressV6, 128)?.let { addresses.add(it) }
            if (addresses.isEmpty()) {
                addresses.add(DEFAULT_WARP_ADDRESS_V4)
            }

            val peer = mutableMapOf<String, Any>(
                "address" to warpServerEndpoint.ifEmpty { DEFAULT_WARP_ENDPOINT },
                "port" to if (warpServerPort > 0) warpServerPort else DEFAULT_WARP_PORT,
                "public_key" to warpServerPublicKey,
                "allowed_ips" to listOf("0.0.0.0/0", "::/0"),
                "persistent_keepalive_interval" to 25
            )

            // sing-box >= 1.12: WireGuard — это endpoint, а не outbound
            // (legacy outbound с private_key/peers отклоняется с FATAL unknown field).
            // Один peer: несколько peer'ов с одним публичным ключом wireguard-go
            // не поддерживает.
            config["endpoints"] = listOf(
                mapOf(
                    "type" to "wireguard",
                    "tag" to WARP_OUTBOUND_TAG,
                    "mtu" to 1280,
                    "address" to addresses,
                    "private_key" to warpPrivateKey,
                    "peers" to listOf(peer),
                    "udp_timeout" to "2m"
                )
            )
        }

        config["outbounds"] = listOf(
            mapOf(
                "type" to "direct",
                "tag" to DIRECT_OUTBOUND_TAG,
                "domain_strategy" to "ipv4_only"
            )
        )

        // Routing: адреса из списка -> WARP, иначе direct.
        val rules = mutableListOf<Map<String, Any>>()
        if (warpUsable) {
            rules.add(
                mapOf(
                    "rule_set" to listOf(RULESET_TAG),
                    "outbound" to WARP_OUTBOUND_TAG
                )
            )
        }

        config["route"] = mapOf(
            "rules" to rules,
            "rule_set" to listOf(
                mapOf(
                    "tag" to RULESET_TAG,
                    "type" to "local",
                    "path" to rulesetPath,
                    "format" to "source"
                )
            ),
            "final" to DIRECT_OUTBOUND_TAG
        )

        return config
    }

    /** Приводит адрес интерфейса WARP к CIDR-нотации; null если пуст или не похож на IP. */
    private fun normalizeAddress(raw: String, prefixBits: Int): String? {
        val value = raw.trim()
        if (value.isEmpty() || value.contains("/")) {
            return value.ifEmpty { null }
        }
        val looksV4 = value.matches(Regex("""\d{1,3}(\.\d{1,3}){3}"""))
        val looksV6 = value.contains(":")
        return when {
            prefixBits == 32 && looksV4 -> "$value/32"
            prefixBits == 128 && looksV6 -> "$value/128"
            else -> null
        }
    }

    /** Абсолютный путь к файлу набора правил во внутренней директории приложения. */
    fun rulesetPath(filesDir: File): String = File(filesDir, AppConfig.RULESET_FILE_NAME).absolutePath

    /** Абсолютный путь к конфигу sing-box. */
    fun configPath(filesDir: File): String = File(filesDir, AppConfig.CONFIG_FILE_NAME).absolutePath
}
