package com.terir66.bypasskit

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

data class SocksHttpResult(val ok: Boolean, val code: Int, val ms: Int, val bytes: Long, val err: String = "")

object Net {

    /** Простой GET текста (для GitHub, подписок и т.п.). */
    fun httpGetText(url: String, timeoutMs: Int = 15000, maxBytes: Int = 2_000_000, ua: String = "BypassKit/0.1 (Android)"): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", ua)
        conn.setRequestProperty("Accept", "*/*")
        try {
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code")
            val inp = conn.inputStream
            return inp.use { readLimited(it, maxBytes).toString(Charsets.UTF_8) }
        } finally {
            conn.disconnect()
        }
    }

    fun httpGet(url: String, timeoutMs: Int = 12000, ua: String = "Mozilla/5.0 (Linux; Android 15) BypassKit/0.1"): Pair<Int, String> {
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", ua)
            conn.setRequestProperty("Accept", "*/*")
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.use { readLimited(it, 4096).toString(Charsets.UTF_8) } ?: ""
            conn.disconnect()
            Pair(code, body)
        } catch (e: Exception) {
            Pair(0, e.message ?: "")
        }
    }

    fun readLimited(inp: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        var total = 0
        while (total < maxBytes) {
            val want = minOf(buf.size, maxBytes - total)
            val n = inp.read(buf, 0, want)
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }

    fun resolveIPv4(host: String): String? {
        if (host.isEmpty()) return null
        return try {
            InetAddress.getAllByName(host).firstOrNull { it is Inet4Address }?.hostAddress
        } catch (e: Exception) {
            null
        }
    }

    private fun readFully(inp: InputStream, buf: ByteArray): Boolean {
        var off = 0
        while (off < buf.size) {
            val n = inp.read(buf, off, buf.size - off)
            if (n < 0) return false
            off += n
        }
        return true
    }

    /** Устанавливает TCP-соединение через SOCKS5-прокси 127.0.0.1:proxyPort к host:port (по IP, если он известен). */
    fun openSocks(proxyPort: Int, host: String, port: Int, ip: String?, timeoutMs: Int): Socket {
        val raw = Socket()
        try {
            raw.tcpNoDelay = true
            raw.connect(InetSocketAddress("127.0.0.1", proxyPort), minOf(timeoutMs, 3000))
            raw.soTimeout = timeoutMs
            val out = raw.getOutputStream()
            val inp = raw.getInputStream()
            out.write(byteArrayOf(5, 1, 0))
            out.flush()
            val g = ByteArray(2)
            if (!readFully(inp, g) || g[0] != 5.toByte() || g[1] != 0.toByte()) error("SOCKS5 greeting failed")
            val req = ByteArrayOutputStream()
            req.write(5); req.write(1); req.write(0)
            if (ip != null) {
                req.write(1)
                req.write(InetAddress.getByName(ip).address)
            } else {
                val hb = host.toByteArray(Charsets.UTF_8)
                req.write(3); req.write(hb.size); req.write(hb)
            }
            req.write((port shr 8) and 0xff); req.write(port and 0xff)
            out.write(req.toByteArray()); out.flush()
            val rep = ByteArray(4)
            if (!readFully(inp, rep) || rep[0] != 5.toByte()) error("SOCKS5 connect failed")
            if (rep[1] != 0.toByte()) error("SOCKS5 rep=${rep[1]}")
            when (rep[3].toInt()) {
                1 -> if (!readFully(inp, ByteArray(6))) error("SOCKS5 addr read")
                4 -> if (!readFully(inp, ByteArray(18))) error("SOCKS5 addr read")
                3 -> {
                    val l = inp.read()
                    if (l < 0 || !readFully(inp, ByteArray(l + 2))) error("SOCKS5 addr read")
                }
                else -> error("SOCKS5 atyp=${rep[3]}")
            }
            return raw
        } catch (e: Exception) {
            runCatching { raw.close() }
            throw e
        }
    }

    /**
     * HTTP-запрос через SOCKS5-прокси (с TLS для https). Возвращает код ответа, время и число байт тела.
     * maxBodyBytes > 0 — читает тело (для замера скорости), иначе только заголовки (HEAD/GET и закрытие).
     */
    fun socksHttp(
        proxyPort: Int,
        host: String,
        ip: String?,
        path: String = "/",
        useTls: Boolean = true,
        method: String = "HEAD",
        timeoutMs: Int = 5000,
        readBodyBytes: Int = 0,
        speedTimeoutMs: Int = 0,
        port: Int = if (useTls) 443 else 80,
    ): SocksHttpResult {
        val t0 = System.currentTimeMillis()
        var raw: Socket? = null
        var tls: SSLSocket? = null
        try {
            raw = openSocks(proxyPort, host, port, ip, timeoutMs)
            val sock: Socket = if (useTls) {
                val ctx = SSLContext.getDefault()
                tls = ctx.socketFactory.createSocket(raw, host, port, true) as SSLSocket
                tls.soTimeout = timeoutMs
                tls.startHandshake()
                tls
            } else raw
            val out = sock.getOutputStream()
            val hostHdr = if ((useTls && port != 443) || (!useTls && port != 80)) "$host:$port" else host
            val req = "$method $path HTTP/1.1\r\nHost: $hostHdr\r\nUser-Agent: Mozilla/5.0 (Linux; Android 15)\r\nAccept: */*\r\nConnection: close\r\n\r\n"
            out.write(req.toByteArray(Charsets.ISO_8859_1))
            out.flush()
            val buf = java.io.BufferedInputStream(sock.getInputStream())
            val status = readLine(buf)
            val code = Regex("^HTTP/\\d(?:\\.\\d)?\\s+(\\d{3})").find(status)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            if (code == 0) return SocksHttpResult(false, 0, (System.currentTimeMillis() - t0).toInt(), 0, "bad status: $status")
            // дочитываем заголовки
            var headerBytes = 0
            while (true) {
                val l = readLine(buf)
                headerBytes += l.length + 2
                if (l.isEmpty() || headerBytes > 65536) break
            }
            var bytes = 0L
            if (readBodyBytes > 0) {
                sock.soTimeout = maxOf(speedTimeoutMs, 1500)
                val tmp = ByteArray(16384)
                val deadline = System.currentTimeMillis() + speedTimeoutMs
                while (bytes < readBodyBytes && System.currentTimeMillis() < deadline) {
                    val n = buf.read(tmp, 0, minOf(tmp.size.toLong(), readBodyBytes - bytes).toInt())
                    if (n <= 0) break
                    bytes += n
                }
            }
            val ms = (System.currentTimeMillis() - t0).toInt()
            return SocksHttpResult(true, code, ms, bytes)
        } catch (e: Exception) {
            return SocksHttpResult(false, 0, (System.currentTimeMillis() - t0).toInt(), 0, e.message ?: e.javaClass.simpleName)
        } finally {
            runCatching { tls?.close() }
            runCatching { raw?.close() }
        }
    }

    private fun readLine(inp: InputStream): String {
        val sb = StringBuilder()
        while (sb.length < 4096) {
            val c = inp.read()
            if (c < 0) break
            if (c == '\n'.code) break
            if (c != '\r'.code) sb.append(c.toChar())
        }
        return sb.toString()
    }
}
