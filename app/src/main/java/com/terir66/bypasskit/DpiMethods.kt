package com.terir66.bypasskit

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class DpiMethod(val id: String, val name: String, val args: String, val cat: String) // cat: builtin | remote | user

/** Способы обхода DPI: встроенные + полученные с GitHub + свои. */
object DpiMethods {
    const val SNI_DOMAIN = "google.com"
    const val MAX_USER_METHODS = 40
    private const val REMOTE_BASE =
        "https://github.com/rupleide/NetFixMobile/raw/refs/heads/main/app/src/main/java/com/rupleide/netfix/core/dpibypass/"

    private val REMOTE_FILES = listOf(
        "StrategyTester.kt" to listOf(
            "val COMMUNITY_STRATEGIES = listOf(" to "Сообщество NetFix",
            "val MORE_USER_STRATEGIES = listOf(" to "Сообщество NetFix",
            "val YOUTUBE_VIDEO_STRATEGIES = listOf(" to "NetFix YouTube",
            "val defaultStrategies = listOf(" to "NetFix",
        ),
        "FreshStrategies.kt" to listOf("val LIST = listOf(" to "NetFix свежие"),
    )

    /** Нормализует и проверяет строку аргументов ciadpi; null — если строка не годится. */
    fun normalizeArgs(args: String?): String? {
        if (args == null) return null
        val text = args.replace("{sni}", SNI_DOMAIN).replace("\r", " ").replace("\n", " ").trim()
        if (text.isEmpty() || text.length > 900) return null
        if (text.any { it.code < 32 || it.code > 126 }) return null
        val toks = splitArgs(text) ?: return null
        if (toks.isEmpty() || !toks[0].startsWith("-")) return null
        for (t in toks) {
            if (t.isEmpty()) return null
            if (t.startsWith("--")) {
                val name = t.substring(2).substringBefore("=")
                if (name in setOf("ip", "port", "pidfile", "daemon", "transparent", "help", "version")) return null
            } else if (t.startsWith("-") && t.length >= 2) {
                // -i/-p задаёт сама программа, -h/-D/-w — служебные
                if (t[1] == 'i' || t[1] == 'p' || t[1] == 'h' || t[1] == 'D' || t[1] == 'w') return null
            } else if (t.startsWith("-")) return null
        }
        return text.split(Regex("\\s+")).joinToString(" ")
    }

    /** Разбивает строку аргументов как shell (двойные кавычки, обратный слэш). */
    fun splitArgs(s: String): List<String>? {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        var inQ = false
        var has = false
        while (i < s.length) {
            val c = s[i]
            when {
                inQ -> when (c) {
                    '"' -> inQ = false
                    '\\' -> if (i + 1 < s.length) {
                        cur.append(s[i + 1]); i++
                    } else cur.append(c)
                    else -> cur.append(c)
                }
                c == '"' -> {
                    inQ = true; has = true
                }
                c == ' ' || c == '\t' -> if (has || cur.isNotEmpty()) {
                    out.add(cur.toString()); cur.setLength(0); has = false
                }
                c == '\\' -> if (i + 1 < s.length) {
                    cur.append(s[i + 1]); i++; has = true
                }
                else -> {
                    cur.append(c); has = true
                }
            }
            i++
        }
        if (inQ) return null
        if (has || cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    /** Разбирает текст «Способ NetFix «Название»\n-аргументы…» или просто строку аргументов. */
    fun parseSharedText(text: String?): Pair<String?, String?> {
        if (text == null) return Pair(null, null)
        val t = text.trim()
        if (t.isEmpty() || t.length > 4000) return Pair(null, null)
        val name = Regex("«([^»\\n]{1,60})»").find(t)?.groupValues?.get(1)
            ?.split(Regex("\\s+"))?.filter { it.isNotEmpty() }?.joinToString(" ")?.takeIf { it.isNotEmpty() }
        for (raw in t.lines()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("Способ NetFix") || line.startsWith("Чтобы добавить") || line.startsWith("Код для")) continue
            normalizeArgs(line)?.let { return Pair(name, it) }
            val idx = line.indexOf(" -")
            if (idx > 0) normalizeArgs(line.substring(idx + 1))?.let { return Pair(name, it) }
        }
        return Pair(name, null)
    }

    fun builtin(): List<DpiMethod> = BUILTIN_DPI.mapIndexedNotNull { i, p ->
        normalizeArgs(p.second)?.let { DpiMethod("b${i + 1}", p.first, it, "builtin") }
    }

    fun userMethods(raw: List<Pair<String, String>>): List<DpiMethod> {
        val out = ArrayList<DpiMethod>()
        val seen = HashSet<String>()
        for ((n, a) in raw) {
            if (out.size >= MAX_USER_METHODS) break
            val norm = normalizeArgs(a) ?: continue
            if (!seen.add(norm)) continue
            val name = n.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ").take(50)
                .ifEmpty { "Свой способ ${out.size + 1}" }
            out.add(DpiMethod("u${out.size + 1}", name, norm, "user"))
        }
        return out
    }

    fun parseRemoteSources(texts: Map<String, String>): List<Pair<String, String>> {
        val items = ArrayList<Pair<String, String>>()
        val seen = HashSet<String>()
        for ((fname, blocks) in REMOTE_FILES) {
            val text = texts[fname] ?: continue
            for ((marker, prefix) in blocks) {
                val i = text.indexOf(marker)
                if (i < 0) continue
                val j = text.indexOf(')', i)
                if (j < 0) continue
                val seg = text.substring(i + marker.length - 1, j)
                var n = 0
                for (m in Regex("\"((?:[^\"\\\\]|\\\\.)*)\"").findAll(seg)) {
                    val raw = m.groupValues[1].replace("\\\"", "\"").replace("\\\\", "\\").replace("{sni}", SNI_DOMAIN)
                    val norm = normalizeArgs(raw) ?: continue
                    if (!seen.add(norm)) continue
                    n++
                    items.add(Pair("$prefix $n", norm))
                }
            }
        }
        return items
    }

    /** Скачивает актуальные списки способов с GitHub. Возвращает (items, ошибка). */
    fun fetchRemote(timeoutMs: Int = 15000): Pair<List<Pair<String, String>>, String> {
        val texts = HashMap<String, String>()
        val errs = ArrayList<String>()
        for ((fname, _) in REMOTE_FILES) {
            try {
                texts[fname] = Net.httpGetText("$REMOTE_BASE$fname?t=${System.currentTimeMillis()}", timeoutMs, 2_000_000)
            } catch (e: Exception) {
                errs.add("$fname: ${e.message ?: e.javaClass.simpleName}")
            }
        }
        return Pair(parseRemoteSources(texts), errs.joinToString("; "))
    }

    fun loadRemoteCache(file: File): Pair<Long, List<Pair<String, String>>> {
        try {
            if (!file.isFile) return Pair(0L, emptyList())
            val j = JSONObject(file.readText())
            val ts = j.optLong("ts", 0L)
            val arr = j.optJSONArray("items") ?: JSONArray()
            val items = ArrayList<Pair<String, String>>()
            val seen = HashSet<String>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val norm = normalizeArgs(o.optString("args")) ?: continue
                if (!seen.add(norm)) continue
                items.add(Pair(o.optString("name", "Способ"), norm))
            }
            return Pair(ts, items)
        } catch (e: Exception) {
            return Pair(0L, emptyList())
        }
    }

    fun saveRemoteCache(file: File, items: List<Pair<String, String>>, ts: Long) {
        try {
            val arr = JSONArray()
            for ((n, a) in items) arr.put(JSONObject().put("name", n).put("args", a))
            file.writeText(JSONObject().put("ts", ts).put("items", arr).toString())
        } catch (_: Exception) {
        }
    }

    fun allMethods(user: List<Pair<String, String>>, remote: List<Pair<String, String>>, savedArgs: String, savedName: String): List<DpiMethod> {
        val out = ArrayList<DpiMethod>()
        val seen = HashSet<String>()
        for (m in builtin()) if (seen.add(m.args)) out.add(m)
        var ri = 0
        for ((n, a) in remote) {
            val norm = normalizeArgs(a) ?: continue
            if (!seen.add(norm)) continue
            ri++
            out.add(DpiMethod("r$ri", n, norm, "remote"))
        }
        for (m in userMethods(user)) if (seen.add(m.args)) out.add(m)
        val norm = normalizeArgs(savedArgs)
        if (norm != null && seen.add(norm)) {
            out.add(DpiMethod("saved", savedName.take(50).ifEmpty { "Сохранённый способ" }, norm, "user"))
        }
        return out
    }
}
