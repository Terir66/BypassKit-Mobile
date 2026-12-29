package com.terir66.bypasskit

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

data class LinkItem(val type: String, val title: String, val uri: String, val outboundJson: String)

/** Разбор ссылок-конфигураций и подписок в outbound-объекты sing-box (порт link_parser.py). */
object LinkParser {
    private val GOOGLE_FP = setOf("chrome", "firefox", "safari", "ios", "android", "edge", "360", "qq", "random", "randomized")

    private fun b64decode(s: String): String {
        var t = s.trim().replace('-', '+').replace('_', '/')
        val pad = (4 - t.length % 4) % 4
        t += "=".repeat(pad)
        val bytes = Base64.getDecoder().decode(t)
        return String(bytes, Charsets.UTF_8)
    }

    private fun pctDecode(s: String, plusAsSpace: Boolean = false): String {
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 <= s.length - 1) {
                val hex = s.substring(i + 1, i + 3)
                val v = hex.toIntOrNull(16)
                if (v != null) {
                    out.write(v); i += 3; continue
                }
            }
            if (plusAsSpace && c == '+') {
                out.write(' '.code); i++; continue
            }
            // одиночный суррогат заменяем, остальное кодируем в UTF-8 как есть
            val cp = s.codePointAt(i)
            if (Character.isValidCodePoint(cp) && cp !in 0xD800..0xDFFF) {
                out.write(String(Character.toChars(cp)).toByteArray(Charsets.UTF_8))
                i += Character.charCount(cp)
            } else {
                out.write('?'.code); i++
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private fun normFp(fp: String?): String {
        val f = (fp ?: "").trim().lowercase()
        return if (f in GOOGLE_FP) f else "chrome"
    }

    private fun truthy(v: String?): Boolean = (v ?: "").trim().lowercase() in setOf("1", "true", "yes", "on")

    private fun alpn(v: String?): JSONArray? {
        if (v.isNullOrBlank()) return null
        val items = v.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (items.isEmpty()) return null
        return JSONArray(items)
    }

    private fun tls(
        security: String?, sni: String?, host: String?, fp: String?, alpn: String?, insecure: Boolean,
        pbk: String = "", sid: String = "",
    ): JSONObject? {
        var sec = (security ?: "").lowercase()
        if (sec == "xtls") sec = "tls"
        if (sec.isEmpty() || sec == "none") return null
        val t = JSONObject()
        t.put("enabled", true)
        val name = sni?.takeIf { it.isNotEmpty() } ?: host.orEmpty()
        if (name.isNotEmpty()) t.put("server_name", name)
        t.put("utls", JSONObject().put("enabled", true).put("fingerprint", normFp(fp)))
        alpn(alpn)?.let { t.put("alpn", it) }
        if (insecure) t.put("insecure", true)
        if (sec == "reality") {
            val r = JSONObject().put("enabled", true).put("public_key", pbk).put("short_id", sid)
            t.put("reality", r)
        }
        return t
    }

    private fun transport(net: String?, path: String?, host: String?, service: String?): JSONObject? {
        val n = (net ?: "tcp").lowercase()
        return when (n) {
            "ws" -> JSONObject().put("type", "ws").put("path", path?.takeIf { it.isNotEmpty() } ?: "/").also { tr ->
                if (!host.isNullOrEmpty()) tr.put("headers", JSONObject().put("Host", host))
            }
            "grpc" -> JSONObject().put("type", "grpc").put("service_name", service?.takeIf { it.isNotEmpty() } ?: path.orEmpty())
            "httpupgrade" -> JSONObject().put("type", "httpupgrade").put("path", path?.takeIf { it.isNotEmpty() } ?: "/").also { tr ->
                if (!host.isNullOrEmpty()) tr.put("host", host)
            }
            "h2", "http" -> JSONObject().put("type", "http").put("path", path?.takeIf { it.isNotEmpty() } ?: "/").also { tr ->
                if (!host.isNullOrEmpty()) tr.put("host", JSONArray(host.split(',').map { it.trim() }.filter { it.isNotEmpty() }))
            }
            else -> null
        }
    }

    private data class Parts(val userinfo: String, val host: String, val port: Int, val path: String, val query: String, val fragment: String, val ok: Boolean)

    private fun splitUri(uri: String, defaultPort: Int = 443): Parts {
        val schemeIdx = uri.indexOf("://")
        if (schemeIdx < 0) return Parts("", "", 0, "", "", "", false)
        var rest = uri.substring(schemeIdx + 3)
        var fragment = ""
        val hIdx = rest.indexOf('#')
        if (hIdx >= 0) {
            fragment = pctDecode(rest.substring(hIdx + 1))
            rest = rest.substring(0, hIdx)
        }
        var query = ""
        val qIdx = rest.indexOf('?')
        if (qIdx >= 0) {
            query = rest.substring(qIdx + 1)
            rest = rest.substring(0, qIdx)
        }
        var path = ""
        val slashIdx = rest.indexOf('/')
        if (slashIdx >= 0) {
            path = rest.substring(slashIdx)
            rest = rest.substring(0, slashIdx)
        }
        var userinfo = ""
        val atIdx = rest.lastIndexOf('@')
        if (atIdx >= 0) {
            userinfo = rest.substring(0, atIdx)
            rest = rest.substring(atIdx + 1)
        }
        var host = rest
        var port = defaultPort
        if (rest.startsWith("[")) {
            val e = rest.indexOf(']')
            if (e > 0) {
                host = rest.substring(1, e)
                val after = rest.substring(e + 1)
                if (after.startsWith(":")) port = after.substring(1).toIntOrNull() ?: defaultPort
            }
        } else if (rest.contains(":")) {
            val c = rest.lastIndexOf(':')
            val p = rest.substring(c + 1)
            if (p.isNotEmpty() && p.all { it.isDigit() }) {
                host = rest.substring(0, c); port = p.toIntOrNull() ?: defaultPort
            }
        }
        return Parts(userinfo, host.lowercase(), if (port > 0) port else defaultPort, path, query, fragment, host.isNotEmpty())
    }

    private fun parseQuery(q: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        if (q.isEmpty()) return out
        for (part in q.split('&')) {
            if (part.isEmpty()) continue
            val i = part.indexOf('=')
            val k = if (i >= 0) part.substring(0, i) else part
            val v = if (i >= 0) part.substring(i + 1) else ""
            val key = pctDecode(k, true).lowercase()
            if (!out.containsKey(key)) out[key] = pctDecode(v, true)
        }
        return out
    }

    private fun parseVless(uri: String): LinkItem? {
        val p = splitUri(uri)
        if (!p.ok || p.userinfo.isEmpty()) return null
        val q = parseQuery(p.query)
        val uuid = pctDecode(p.userinfo)
        val security = q["security"] ?: "none"
        val flow = q["flow"] ?: ""
        val net = q["type"] ?: "tcp"
        val hostHdr = q["host"] ?: ""
        val t = tls(
            security, q["sni"] ?: q["peer"] ?: "", hostHdr, q["fp"] ?: "", q["alpn"] ?: "",
            truthy(q["allowinsecure"] ?: q["insecure"] ?: "0"), q["pbk"] ?: "", q["sid"] ?: ""
        )
        if (security.lowercase() == "reality" && q["pbk"].isNullOrEmpty()) return null
        val out = JSONObject()
        out.put("type", "vless").put("tag", "proxy").put("server", p.host).put("server_port", p.port).put("uuid", uuid)
        if ((flow == "xtls-rprx-vision" || flow == "xtls-rprx-vision-udp443") && net.lowercase() == "tcp") out.put("flow", "xtls-rprx-vision")
        if (t != null) out.put("tls", t)
        val tr = transport(net, q["path"] ?: "", hostHdr, q["servicename"] ?: "")
        if (tr != null) out.put("transport", tr)
        else if (net.lowercase() in setOf("kcp", "quic", "xhttp", "splithttp")) return null
        return LinkItem("vless", p.fragment.ifEmpty { p.host }, uri, out.toString())
    }

    private fun parseVmess(uri: String): LinkItem? {
        var raw = uri.substring("vmess://".length).substringBefore("#").trim()
        if (raw.lowercase().startsWith("vmess://")) raw = raw.substring("vmess://".length)
        val data = try {
            JSONObject(if (raw.startsWith("{")) raw else b64decode(raw))
        } catch (e: Exception) {
            return null
        }
        val add = data.optString("add", "").trim()
        val uid = data.optString("id", "").trim()
        if (add.isEmpty() || uid.isEmpty()) return null
        val port = data.opt("port")?.toString()?.trim()?.toIntOrNull() ?: return null
        val net = data.optString("net", "tcp").lowercase()
        val out = JSONObject()
        out.put("type", "vmess").put("tag", "proxy").put("server", add).put("server_port", port).put("uuid", uid)
        out.put("security", data.optString("scy", "").ifEmpty { data.optString("security", "").ifEmpty { "auto" } })
        out.put("alter_id", data.opt("aid")?.toString()?.trim()?.toIntOrNull() ?: 0)
        val tlsFlag = data.optString("tls", "").lowercase()
        if (tlsFlag in setOf("tls", "reality", "1", "true")) {
            val t = tls(
                "tls", data.optString("sni", ""), data.optString("host", ""), data.optString("fp", ""),
                data.optString("alpn", ""), data.optBoolean("allowInsecure", false) || data.optBoolean("skip-cert-verify", false)
            )
            if (t != null) out.put("tls", t)
        }
        val tr = transport(net, data.optString("path", ""), data.optString("host", ""), data.optString("path", ""))
        if (tr != null) out.put("transport", tr)
        else if (net.isNotEmpty() && net != "tcp") return null
        return LinkItem("vmess", data.optString("ps", "").ifEmpty { add }, uri, out.toString())
    }

    private fun parseTrojan(uri: String): LinkItem? {
        val p = splitUri(uri)
        if (!p.ok || p.userinfo.isEmpty()) return null
        val q = parseQuery(p.query)
        val pw = pctDecode(p.userinfo)
        var security = q["security"] ?: "tls"
        if (security.lowercase() == "none") security = "tls"
        val alpnVal = q["alpn"]?.takeIf { it.isNotEmpty() } ?: if (q["type"] == "grpc") "h2,http/1.1" else ""
        val t = tls(security, q["sni"] ?: q["peer"] ?: "", q["host"] ?: "", q["fp"] ?: "", alpnVal, truthy(q["allowinsecure"] ?: q["insecure"] ?: "0"))
        if (t == null) return null
        val out = JSONObject()
        out.put("type", "trojan").put("tag", "proxy").put("server", p.host).put("server_port", p.port).put("password", pw).put("tls", t)
        transport(q["type"] ?: "tcp", q["path"] ?: "", q["host"] ?: "", q["servicename"] ?: "")?.let { out.put("transport", it) }
        return LinkItem("trojan", p.fragment.ifEmpty { p.host }, uri, out.toString())
    }

    private fun parseHysteria2(uri: String): LinkItem? {
        val p = splitUri(uri)
        if (!p.ok || p.host.isEmpty()) return null
        val q = parseQuery(p.query)
        var pw = pctDecode(p.userinfo)
        if (pw.isEmpty()) return null
        val out = JSONObject()
        out.put("type", "hysteria2").put("tag", "proxy").put("server", p.host).put("server_port", p.port).put("password", pw)
        val mport = (q["mport"] ?: "").ifEmpty { q["ports"] ?: "" }
        if (mport.isNotEmpty()) {
            val ports = JSONArray()
            for (part0 in mport.split(',')) {
                val part = part0.trim()
                if (Regex("^\\d+-\\d+$").matches(part)) {
                    val (a, b) = part.split("-", limit = 2)
                    ports.put("$a:$b")
                } else if (part.all { it.isDigit() } && part.isNotEmpty()) ports.put("$part:$part")
            }
            if (ports.length() > 0) {
                out.remove("server_port")
                out.put("server_ports", ports)
                out.put("hop_interval", (q["hop_interval"] ?: "").ifEmpty { "30s" })
            }
        }
        val obfs = (q["obfs"] ?: "").lowercase()
        val obfsPw = q["obfs-password"] ?: ""
        if (obfs in setOf("salamander", "gecko") && obfsPw.isNotEmpty()) {
            out.put("obfs", JSONObject().put("type", obfs).put("password", obfsPw))
        }
        val t = JSONObject().put("enabled", true)
        val sni = (q["sni"] ?: "").ifEmpty { q["peer"] ?: "" }
        if (sni.isNotEmpty()) t.put("server_name", sni)
        if (truthy(q["insecure"] ?: q["allowinsecure"] ?: "0")) t.put("insecure", true)
        alpn(q["alpn"] ?: "")?.let { t.put("alpn", it) }
        if ((q["pinsha256"] ?: "").isNotEmpty()) t.put("certificate_public_key_sha256", JSONArray().put(q["pinsha256"]))
        out.put("tls", t)
        return LinkItem("hysteria2", p.fragment.ifEmpty { p.host }, uri, out.toString())
    }

    private fun parseTuic(uri: String): LinkItem? {
        val p = splitUri(uri)
        if (!p.ok || p.userinfo.isEmpty()) return null
        val q = parseQuery(p.query)
        val t = JSONObject().put("enabled", true)
        if (!q["sni"].isNullOrEmpty()) t.put("server_name", q["sni"])
        t.put("alpn", alpn(q["alpn"] ?: "") ?: JSONArray().put("h3"))
        if (truthy(q["allow_insecure"] ?: q["insecure"] ?: "0")) t.put("insecure", true)
        if (!q["fp"].isNullOrEmpty()) t.put("utls", JSONObject().put("enabled", true).put("fingerprint", normFp(q["fp"])))
        if (truthy(q["disable_sni"] ?: "0")) t.put("disable_sni", true)
        val out = JSONObject()
        out.put("type", "tuic").put("tag", "proxy").put("server", p.host).put("server_port", p.port)
        out.put("uuid", pctDecode(p.userinfo)).put("password", pctDecode(p.userinfo.substringAfter(':', "")))
        // пароль TUIC хранится после uuid через ':' — в userinfo вида uuid:password
        val ui = pctDecode(p.userinfo)
        val ci = ui.indexOf(':')
        if (ci >= 0) {
            out.put("uuid", ui.substring(0, ci)); out.put("password", ui.substring(ci + 1))
        }
        out.put("congestion_control", (q["congestion_control"] ?: "").ifEmpty { (q["congestion"] ?: "").ifEmpty { "bbr" } })
        out.put("udp_relay_mode", (q["udp_relay_mode"] ?: "").ifEmpty { "native" })
        out.put("tls", t)
        return LinkItem("tuic", p.fragment.ifEmpty { p.host }, uri, out.toString())
    }

    private fun parseAnytls(uri: String): LinkItem? {
        val p = splitUri(uri)
        if (!p.ok || p.userinfo.isEmpty()) return null
        val q = parseQuery(p.query)
        val t = tls("tls", q["sni"] ?: "", "", q["fp"] ?: "", q["alpn"] ?: "", truthy(q["insecure"] ?: q["allowinsecure"] ?: "0"))
            ?: JSONObject().put("enabled", true)
        val out = JSONObject()
        out.put("type", "anytls").put("tag", "proxy").put("server", p.host).put("server_port", p.port)
        out.put("password", pctDecode(p.userinfo)).put("tls", t)
        return LinkItem("anytls", p.fragment.ifEmpty { p.host }, uri, out.toString())
    }

    private fun splitHostPort(hp0: String, defaultPort: Int = 443): Pair<String, Int> {
        val hp = hp0.trim().trimEnd('/')
        if (hp.startsWith("[")) {
            val e = hp.indexOf(']')
            val host = hp.substring(1, e)
            val rest = hp.substring(e + 1)
            val port = if (rest.startsWith(":") && rest.substring(1).all { it.isDigit() } && rest.length > 1) rest.substring(1).toInt() else defaultPort
            return Pair(host, port)
        }
        val c = hp.lastIndexOf(':')
        if (c >= 0) {
            val p = hp.substring(c + 1)
            if (p.isNotEmpty() && p.all { it.isDigit() }) return Pair(hp.substring(0, c), p.toInt())
        }
        return Pair(hp, defaultPort)
    }

    private fun parseSs(uri: String): LinkItem? {
        var body = uri.substring("ss://".length)
        var frag = ""
        val h = body.indexOf('#')
        if (h >= 0) {
            frag = pctDecode(body.substring(h + 1)); body = body.substring(0, h)
        }
        var query = ""
        val qi = body.indexOf('?')
        if (qi >= 0) {
            query = body.substring(qi + 1); body = body.substring(0, qi)
        }
        val q = parseQuery(query)
        var method = ""; var password = ""; var host = ""; var port = 0
        if (body.contains('@')) {
            val at = body.lastIndexOf('@')
            var userinfo = pctDecode(body.substring(0, at))
            val hostport = body.substring(at + 1)
            if (userinfo.contains(':')) {
                method = userinfo.substringBefore(':'); password = userinfo.substringAfter(':')
            } else {
                val dec = try { b64decode(userinfo) } catch (e: Exception) { return null }
                if (!dec.contains(':')) return null
                method = dec.substringBefore(':'); password = dec.substringAfter(':')
            }
            val hp = splitHostPort(hostport)
            host = hp.first; port = hp.second
        } else {
            val dec = try { b64decode(body) } catch (e: Exception) { return null }
            val at = dec.lastIndexOf('@')
            if (at < 0) return null
            val creds = dec.substring(0, at); val hostport = dec.substring(at + 1)
            if (!creds.contains(':')) return null
            method = creds.substringBefore(':'); password = creds.substringAfter(':')
            val hp = splitHostPort(hostport)
            host = hp.first; port = hp.second
        }
        if (method.isEmpty() || host.isEmpty() || port <= 0) return null
        val out = JSONObject()
        out.put("type", "shadowsocks").put("tag", "proxy").put("server", host).put("server_port", port)
        out.put("method", method).put("password", password)
        val plugin = q["plugin"] ?: ""
        if (plugin.isNotEmpty()) {
            val parts = pctDecode(plugin).split(';').filter { it.isNotEmpty() }
            val name = parts.firstOrNull()?.lowercase() ?: ""
            val opts = parts.drop(1).joinToString(";")
            when (name) {
                "obfs-local", "simple-obfs", "obfs" -> {
                    out.put("plugin", "obfs-local"); out.put("plugin_opts", opts)
                }
                "v2ray-plugin" -> {
                    out.put("plugin", "v2ray-plugin"); out.put("plugin_opts", opts)
                }
                else -> return null
            }
        }
        return LinkItem("shadowsocks", frag.ifEmpty { host }, uri, out.toString())
    }

    fun parseShareLink(uri0: String): LinkItem? {
        val uri = uri0.trim()
        if (uri.isEmpty()) return null
        val low = uri.lowercase()
        return try {
            when {
                low.startsWith("vless://") -> parseVless(uri)
                low.startsWith("vmess://") -> parseVmess(uri)
                low.startsWith("trojan://") -> parseTrojan(uri)
                low.startsWith("hysteria2://") || low.startsWith("hy2://") -> parseHysteria2(uri)
                low.startsWith("tuic://") -> parseTuic(uri)
                low.startsWith("anytls://") -> parseAnytls(uri)
                low.startsWith("ss://") -> parseSs(uri)
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    fun looksLikeUrl(text: String): Boolean = Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(text.trim())

    fun decodeSubscription(text0: String): String {
        val text = text0.trim()
        if (text.isEmpty()) return ""
        if (text.take(2000).contains("://")) return text
        val compact = text.replace(Regex("\\s+"), "")
        if (compact.length >= 16 && Regex("^[A-Za-z0-9+/=_\\-]+$").matches(compact)) {
            try {
                val dec = b64decode(compact)
                if (dec.contains("://")) return dec
            } catch (_: Exception) {
            }
        }
        return text
    }

    fun parseSubscriptionText(text0: String): List<LinkItem> {
        val text = decodeSubscription(text0)
        val items = ArrayList<LinkItem>()
        val seen = HashSet<String>()
        for (line0 in text.split(Regex("[\\r\\n]+"))) {
            val line = line0.trim()
            if (line.isEmpty() || !line.contains("://")) continue
            val item = parseShareLink(line) ?: continue
            if (!seen.add(item.outboundJson)) continue
            items.add(item)
        }
        return items
    }

    fun fetchSubscription(url: String, timeoutMs: Int = 15000): String {
        if (!looksLikeUrl(url)) throw IllegalArgumentException("нужен адрес http(s)://…")
        return Net.httpGetText(url.trim(), timeoutMs, 4_000_000, ua = "v2rayNG/1.9.16")
    }
}
