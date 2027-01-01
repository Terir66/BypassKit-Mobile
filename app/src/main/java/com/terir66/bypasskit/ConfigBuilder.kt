package com.terir66.bypasskit

import org.json.JSONArray
import org.json.JSONObject

/** Построение конфигураций sing-box (libbox) для мобильных режимов. */
object ConfigBuilder {
    val DOH_SERVERS = mapOf(
        "cloudflare" to "1.1.1.1", "google" to "8.8.8.8", "quad9" to "9.9.9.9", "adguard" to "94.140.14.14",
    )
    val PRIVATE_CIDRS = listOf(
        "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "169.254.0.0/16", "224.0.0.0/4", "fc00::/7", "fe80::/10",
    )
    private val DOMAIN_RE = Regex("^(?=.{1,253}$)([a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?\\.)+[a-z]{2,63}$")

    /** Разбирает «Напрямую мимо VPN»: домены и IP/CIDR через запятую/пробел/строку. */
    fun splitDirectRules(text: String): Pair<List<String>, List<String>> {
        val domains = ArrayList<String>()
        val cidrs = ArrayList<String>()
        for (raw in text.split(Regex("[\\s,;]+"))) {
            var tok = raw.trim().lowercase()
            if (tok.isEmpty() || tok.startsWith("#")) continue
            if (tok.startsWith("*.")) tok = tok.substring(2)
            tok = tok.trimStart('.')
            if (tok.isEmpty()) continue
            if (tok.contains('/') || Regex("^[0-9a-f:.]+$").matches(tok)) {
                try {
                    val net = java.net.InetAddress.getByName(tok.substringBefore('/')).let { addr ->
                        val p = tok.substringAfter('/', "")
                        // проверка через ipaddress-подобную логику: используем regex + InetAddress
                        val prefix = if (p.isEmpty()) (if (tok.contains(':')) 128 else 32) else p.toInt()
                        if (prefix < 0 || prefix > (if (tok.contains(':')) 128 else 32)) throw IllegalArgumentException()
                        val full = (if (addr.address.size == 4) addr.hostAddress else tok.substringBefore('/')) + "/" + prefix
                        full
                    }
                    val norm = normalizeCidr(tok)
                    if (norm != null && norm !in cidrs) cidrs.add(norm)
                    continue
                } catch (e: Exception) {
                    if (tok.contains('/') || tok.contains(':') || tok.count { it == '.' } == 3) continue
                }
            }
            if (DOMAIN_RE.matches(tok) && tok !in domains) domains.add(tok)
        }
        return Pair(domains, cidrs)
    }

    private fun normalizeCidr(tok: String): String? {
        return try {
            val part = tok.substringBefore('/')
            val p = tok.substringAfter('/', "")
            val addr = java.net.InetAddress.getByName(part)
            val max = if (addr.address.size == 4) 32 else 128
            val prefix = if (p.isEmpty()) max else p.toInt()
            if (prefix < 0 || prefix > max) return null
            if (addr.address.size == 4) {
                // маска сети
                val v = addr.address.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xff) }
                val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
                val n = v and mask
                "${(n shr 24) and 0xff}.${(n shr 16) and 0xff}.${(n shr 8) and 0xff}.${n and 0xff}/$prefix"
            } else {
                "${addr.hostAddress}/$prefix"
            }
        } catch (e: Exception) {
            null
        }
    }

    data class Settings(
        val doh: String = "cloudflare",
        val mtu: Int = 1500,
        val stack: String = "gvisor",
        val strictRoute: Boolean = true,
        val directBypass: String = "",
        val verboseLog: Boolean = false,
    )

    fun log(settings: Settings): JSONObject = JSONObject()
        .put("level", if (settings.verboseLog) "info" else "warn")
        .put("timestamp", true)

    fun tun(settings: Settings): JSONObject = JSONObject()
        .put("type", "tun")
        .put("tag", "tun-in")
        .put("address", JSONArray().put("172.19.0.1/30"))
        .put("mtu", settings.mtu)
        .put("auto_route", true)
        .put("strict_route", settings.strictRoute)
        .put("stack", if (settings.stack == "gvisor") "gvisor" else "mixed")

    /**
     * Прямой outbound. udp_fragment=true делает его «непустым» для detour DNS:
     * иначе sing-box отвергает detour на пустой direct («detour to an empty direct outbound makes no sense»).
     */
    fun directOutbound(): JSONObject = JSONObject()
        .put("type", "direct").put("tag", "direct").put("udp_fragment", true)

    fun dnsRemote(settings: Settings, detour: String = "proxy"): JSONObject = JSONObject()
        .put("type", "https")
        .put("tag", "dns-remote")
        .put("server", DOH_SERVERS[settings.doh] ?: "1.1.1.1")
        .put("detour", detour)

    /**
     * Прямой DNS для резолва адресов серверов и (в режиме DPI) обычных запросов.
     * detour="direct" — всегда через прямой outbound, не через proxy: иначе запрос
     * к DNS уходил бы в proxy (final) и резолв адреса самого сервера зацикливался бы.
     * type="tcp": DNS по TCP к 1.1.1.1:53 — не теряется в UDP и не перехватывается
     * прозрачным DNS-прокси провайдера (UDP/53 часто перехватывают и он «отвечает» мусором/таймаутами).
     */
    fun dnsLocal(): JSONObject = JSONObject()
        .put("type", "tcp").put("tag", "dns-direct").put("server", "1.1.1.1").put("server_port", 53)
        .put("detour", "direct")

    fun directRules(settings: Settings): JSONArray {
        val rules = JSONArray()
        val (doms, cidrsUser) = splitDirectRules(settings.directBypass)
        if (doms.isNotEmpty()) {
            rules.put(JSONObject().put("domain", JSONArray(doms)).put("outbound", "direct"))
            rules.put(JSONObject().put("domain_suffix", JSONArray(doms.map { ".$it" })).put("outbound", "direct"))
        }
        val cidrs = ArrayList<String>(PRIVATE_CIDRS)
        for (c in cidrsUser) if (c !in cidrs) cidrs.add(c)
        rules.put(JSONObject().put("ip_cidr", JSONArray(cidrs)).put("outbound", "direct"))
        return rules
    }

    private fun route(rules: List<JSONObject>, resolverTag: String): JSONObject {
        val arr = JSONArray()
        for (r in rules) arr.put(r)
        return JSONObject()
            .put("rules", arr)
            .put("final", "proxy")
            .put("auto_detect_interface", true)
            .put("default_domain_resolver", JSONObject().put("server", resolverTag))
    }

    private fun baseRules(settings: Settings, dnsRule: Boolean = true): MutableList<JSONObject> {
        val rules = ArrayList<JSONObject>()
        rules.add(JSONObject().put("action", "sniff"))
        if (dnsRule) rules.add(JSONObject().put("protocol", "dns").put("action", "hijack-dns"))
        val dr = directRules(settings)
        for (i in 0 until dr.length()) rules.add(dr.getJSONObject(i))
        return rules
    }

    /** Режим «Свой сервер»: TUN → выбранный outbound. */
    fun buildLink(outboundJson: String, settings: Settings, obfUsable: Boolean = true): String {
        val outbound = JSONObject(outboundJson)
        outbound.put("tag", "proxy")
        val dns = JSONObject()
            .put("servers", JSONArray().put(dnsLocal()).put(dnsRemote(settings, "proxy")))
            .put("final", "dns-remote")
        val cfg = JSONObject()
            .put("log", log(settings))
            .put("dns", dns)
            .put("inbounds", JSONArray().put(tun(settings)))
            .put("outbounds", JSONArray().put(outbound).put(directOutbound()))
            .put("route", route(baseRules(settings), "dns-direct"))
        return cfg.toString()
    }

    /** Режим «Cloudflare Workers»: TUN → VLESS over WebSocket/TLS на Worker. */
    fun buildCf(workerHost: String, uuid: String, wsPath: String, settings: Settings): String {
        val outbound = JSONObject()
            .put("type", "vless").put("tag", "proxy")
            .put("server", workerHost).put("server_port", 443)
            .put("uuid", uuid)
            .put("tls", JSONObject().put("enabled", true).put("server_name", workerHost)
                .put("alpn", JSONArray().put("http/1.1"))
                .put("utls", JSONObject().put("enabled", true).put("fingerprint", "chrome")))
            .put("transport", JSONObject().put("type", "ws").put("path", wsPath)
                .put("headers", JSONObject().put("Host", workerHost)))
        val dns = JSONObject()
            .put("servers", JSONArray().put(dnsLocal()).put(dnsRemote(settings, "proxy")))
            .put("final", "dns-remote")
        val cfg = JSONObject()
            .put("log", log(settings))
            .put("dns", dns)
            .put("inbounds", JSONArray().put(tun(settings)))
            .put("outbounds", JSONArray().put(outbound).put(directOutbound()))
            .put("route", route(baseRules(settings), "dns-direct"))
        return cfg.toString()
    }

    /**
     * Режим «Обход DPI»: TUN → локальный SOCKS5 ByeDPI (127.0.0.1:port).
     * DNS — UDP 1.1.1.1 напрямую через direct-outbound (защищённый сокет, detour=direct):
     * не проходит через десинк ByeDPI и не зависит от DNS-сервера провайдера.
     * DoH в этом режиме не используется: через ByeDPI TLS-сессия рвётся (ошибка сертификата).
     */
    fun buildDpi(byedpiPort: Int, settings: Settings): String {
        val outbound = JSONObject()
            .put("type", "socks").put("tag", "proxy")
            .put("server", "127.0.0.1").put("server_port", byedpiPort)
            .put("version", "5")
        val dns = JSONObject()
            .put("servers", JSONArray().put(dnsLocal()))
            .put("final", "dns-direct")
        val cfg = JSONObject()
            .put("log", log(settings))
            .put("dns", dns)
            .put("inbounds", JSONArray().put(tun(settings)))
            .put("outbounds", JSONArray().put(outbound).put(directOutbound()))
            .put("route", route(baseRules(settings), "dns-direct"))
        return cfg.toString()
    }

    /**
     * Конфиг для проверки сервера (без TUN): локальный SOCKS5 → outbound.
     * Свой файл кеша на каждый слот (socksPort): иначе параллельные libbox-инстансы
     * блокируют общий cache.db и падают с «initialize cache-file: timeout».
     */
    fun buildProbe(outboundJson: String, socksPort: Int): String {
        val outbound = JSONObject(outboundJson)
        outbound.put("tag", "proxy")
        val cfg = JSONObject()
            .put("log", JSONObject().put("level", "error"))
            .put(
                "experimental",
                JSONObject().put("cache_file", JSONObject().put("path", "probe_cache_$socksPort.db")),
            )
            .put("dns", JSONObject().put("servers", JSONArray().put(dnsLocal())))
            .put("inbounds", JSONArray().put(JSONObject().put("type", "socks").put("tag", "in").put("listen", "127.0.0.1").put("listen_port", socksPort)))
            .put("outbounds", JSONArray().put(outbound).put(directOutbound()))
            .put("route", JSONObject().put("final", "proxy").put("default_domain_resolver", JSONObject().put("server", "dns-direct")))
        return cfg.toString()
    }
}
