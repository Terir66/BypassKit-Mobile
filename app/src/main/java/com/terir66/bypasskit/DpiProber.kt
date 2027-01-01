package com.terir66.bypasskit

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

data class DpiCheckResult(
    val ok: Boolean,
    val yt: Int,
    val dc: Int,
    val total: Int,
    val ms: Int,
    val fails: List<String> = emptyList(),
    val err: String = "",
    val cancelled: Boolean = false,
)

/** Проверка способов ByeDPI: запуск libciadpi.so и проверка 13 хостов через его SOCKS5. */
object DpiProber {
    val YOUTUBE_HOSTS = listOf(
        "youtube.com", "i.ytimg.com", "yt3.ggpht.com", "youtubei.googleapis.com",
        "manifest.googlevideo.com", "rr1---sn-4axm-n8vs.googlevideo.com",
    )
    val DISCORD_HOSTS = listOf(
        "discord.com", "gateway.discord.gg", "cdn.discordapp.com", "media.discordapp.net",
        "discordapp.com", "dl.discordapp.net", "discord.gg",
    )
    val CHECK_HOSTS: List<Pair<String, String>> =
        YOUTUBE_HOSTS.map { "yt" to it } + DISCORD_HOSTS.map { "dc" to it }

    private data class Outcome(val group: String, val host: String, val ok: Boolean, val detail: String)

    fun exeFile(context: Context): File = File(context.applicationInfo.nativeLibraryDir, "libciadpi.so")

    private val ipCache = HashMap<String, Pair<String?, Long>>()
    private const val IP_CACHE_MS = 5 * 60_000L
    private const val RESOLVE_TIMEOUT_MS = 2500L

    /**
     * IPv4-адреса хостов проверки: кэш 5 минут, разрешение параллельно с таймаутом 2,5 с на хост
     * (чтобы проверка не зависала, если DNS оператора отвечает медленно или не отвечает).
     */
    suspend fun resolveAll(force: Boolean = false): Map<String, String?> {
        val now = System.currentTimeMillis()
        val out = HashMap<String, String?>()
        val missing = ArrayList<String>()
        synchronized(ipCache) {
            for ((_, host) in CHECK_HOSTS) {
                val c = ipCache[host]
                if (!force && c != null && c.first != null && now - c.second < IP_CACHE_MS) out[host] = c.first
                else missing.add(host)
            }
        }
        if (missing.isNotEmpty()) {
            coroutineScope {
                val jobs = missing.map { host ->
                    async(Dispatchers.IO) {
                        val ip = try {
                            withTimeoutOrNull(RESOLVE_TIMEOUT_MS) { Net.resolveIPv4(host) }
                        } catch (e: Exception) {
                            null
                        }
                        host to ip
                    }
                }
                for (j in jobs) {
                    val (host, ip) = j.await()
                    out[host] = ip
                    synchronized(ipCache) { ipCache[host] = Pair(ip, now) }
                }
            }
        }
        return out
    }

    fun portOpen(port: Int): Boolean {
        return try {
            Socket().use { s ->
                s.connect(InetSocketAddress("127.0.0.1", port), 150)
                true
            }
        } catch (e: Exception) {
            false
        }
    }

    fun freePort(start: Int, span: Int = 25): Int {
        var p = start
        while (p < start + span) {
            if (!portOpen(p)) return p
            p++
        }
        return start
    }

    suspend fun probeMethod(
        context: Context,
        args: String,
        port: Int,
        ips: Map<String, String?>,
        timeoutMs: Int = 5000,
        retryTimeoutMs: Int = 7500,
        cancel: AtomicBoolean,
        onProcess: (Process?) -> Unit = {},
    ): DpiCheckResult = withContext(Dispatchers.IO) {
        val norm = DpiMethods.normalizeArgs(args)
            ?: return@withContext DpiCheckResult(false, 0, 0, 0, 0, err = "некорректная команда способа")
        val exe = exeFile(context)
        if (!exe.isFile) return@withContext DpiCheckResult(false, 0, 0, 0, 0, err = "не найден libciadpi.so")
        if (cancel.get()) return@withContext DpiCheckResult(false, 0, 0, 0, 0, cancelled = true, err = "отменено")
        val toks = DpiMethods.splitArgs(norm)
            ?: return@withContext DpiCheckResult(false, 0, 0, 0, 0, err = "некорректная команда способа")
        val usePort = freePort(port, 28)
        val t0 = System.currentTimeMillis()
        var proc: Process? = null
        val diag = StringBuilder()
        try {
            val cmd = ArrayList<String>()
            cmd.add(exe.absolutePath)
            cmd.addAll(listOf("-i", "127.0.0.1", "-p", usePort.toString()))
            cmd.addAll(toks)
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            proc = p
            onProcess(p)
            val reader = Thread {
                try {
                    p.inputStream.bufferedReader().use { r ->
                        while (true) {
                            val line = r.readLine() ?: break
                            synchronized(diag) {
                                if (diag.length < 500) diag.append(line).append('\n')
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }
            reader.isDaemon = true
            reader.start()
            var ready = false
            val deadline = System.currentTimeMillis() + 2500
            while (System.currentTimeMillis() < deadline) {
                if (cancel.get()) break
                if (!p.isAlive) break
                if (portOpen(usePort)) {
                    ready = true
                    break
                }
                delay(35)
            }
            if (!ready) {
                val code = if (!p.isAlive) runCatching { p.exitValue() }.getOrNull() else null
                if (cancel.get()) return@withContext DpiCheckResult(false, 0, 0, 0, (System.currentTimeMillis() - t0).toInt(), cancelled = true, err = "отменено")
                return@withContext DpiCheckResult(
                    false, 0, 0, 0, (System.currentTimeMillis() - t0).toInt(),
                    err = "ciadpi не запустился" + (code?.let { " (код $it)" } ?: ""),
                )
            }

            suspend fun runPass(list: List<Pair<String, String>>, tmo: Int): List<Outcome> = coroutineScope {
                list.map { (grp, host) ->
                    async(Dispatchers.IO) {
                        if (cancel.get()) return@async Outcome(grp, host, false, "cancelled")
                        val r = Net.socksHttp(usePort, host, ips[host], useTls = true, method = "HEAD", timeoutMs = tmo)
                        val ok = r.ok && r.code in 100..599
                        Outcome(grp, host, ok, if (ok) "" else r.err)
                    }
                }.awaitAll()
            }

            var checks = runPass(CHECK_HOSTS, timeoutMs)
            val firstOk = checks.count { it.ok }
            // повтор неудачных хостов — только у перспективных способов (>= 10 из 13 с первого прохода):
            // так подбор по всему списку идёт заметно быстрее
            if (!cancel.get() && firstOk >= 10) {
                val failed = checks.filter { !it.ok }.map { it.group to it.host }
                if (failed.isNotEmpty()) {
                    val retry = runPass(failed, retryTimeoutMs).associateBy { it.host }
                    checks = checks.map { c -> if (!c.ok) (retry[c.host] ?: c) else c }
                }
            }
            val yt = checks.count { it.group == "yt" && it.ok }
            val dc = checks.count { it.group == "dc" && it.ok }
            DpiCheckResult(
                ok = true, yt = yt, dc = dc, total = yt + dc,
                ms = (System.currentTimeMillis() - t0).toInt(),
                fails = checks.filter { !it.ok && it.detail != "cancelled" }.map { it.host },
                cancelled = cancel.get(),
            )
        } catch (e: Exception) {
            DpiCheckResult(false, 0, 0, 0, (System.currentTimeMillis() - t0).toInt(), err = (e.message ?: e.javaClass.simpleName).take(120))
        } finally {
            runCatching { onProcess(null) }
            val pr = proc
            if (pr != null) {
                runCatching { pr.destroy() }
                try {
                    if (!pr.waitFor(800, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                        pr.destroyForcibly()
                    }
                } catch (_: Exception) {
                    runCatching { pr.destroyForcibly() }
                }
            }
        }
    }
}
