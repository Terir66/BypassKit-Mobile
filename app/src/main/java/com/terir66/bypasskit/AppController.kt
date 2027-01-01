package com.terir66.bypasskit

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.VpnService
import com.terir66.bypasskit.vpn.VpnEvent
import com.terir66.bypasskit.vpn.VpnRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class Screen { Main, Settings, Log }

data class UiState(
    val screen: Screen = Screen.Main,
    val theme: String = "light",
    val version: String = "0.5",
    // подключение
    val mode: String = "dpi",
    val busy: Boolean = false,
    val busyMode: String? = null,
    val activeMode: String? = null,
    val connectingText: String = "",
    val ipText: String = "—",
    val checkText: String = "",
    val checking: Boolean = false,
    /** Причина последней неудачной попытки подключения (показывается на главном экране). */
    val connectError: String = "",
    // настройки
    val autoProbe: Boolean = true,
    val verifyAfter: Boolean = true,
    val doh: String = "cloudflare",
    val mtu: Int = 1500,
    val stack: String = "gvisor",
    val strictRoute: Boolean = true,
    val directBypass: String = "",
    val verboseLog: Boolean = false,
    // обход DPI
    val dpiMethods: List<DpiMethod> = emptyList(),
    val dpiSelected: Int = 0,
    val dpiResults: Map<String, DpiCheckResult> = emptyMap(),
    val dpiScanning: Boolean = false,
    val dpiScanSingle: Boolean = false,
    val dpiDone: Int = 0,
    val dpiTotal: Int = 0,
    val dpiCheckName: String = "",
    val dpiBest: Int? = null,
    val dpiRemoteLoading: Boolean = false,
    // свой сервер
    val linkSource: String = "public",
    val linkUri: String = "",
    val linkItems: List<LinkItem> = emptyList(),
    val linkSelected: Int = 0,
    val linkLoading: Boolean = false,
    val linkError: String = "",
    val linkProbing: Boolean = false,
    val linkProbeDone: Int = 0,
    val linkProbeTotal: Int = 0,
    val linkProbeOk: Int = 0,
    val linkProbeBestKbps: Int = 0,
    // cloudflare
    val cfUrl: String = "",
    val cfUuid: String = "",
    val cfPath: String = "",
    // журнал
    val logLines: List<String> = emptyList(),
)

object AppController {
    lateinit var app: Application
        private set
    private lateinit var prefs: SharedPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    private var initialized = false
    private var dpiSeq = 0
    private var dpiCancel = AtomicBoolean(false)
    private val dpiProcs = ConcurrentHashMap<Int, Process>()
    private var dpiAutoPending = false
    private var startupAutoProbe = false
    private var pendingAutoCheck = false
    private var pendingStartMode: String? = null
    private var connectJob: Job? = null
    private var verifyJob: Job? = null
    private var linkJob: Job? = null
    private var linkProbeJob: Job? = null
    private val linkProbeCancel = AtomicBoolean(false)
    private var checkJob: Job? = null
    private var lastDpiProofArgs: String? = null
    private var startupDone = false

    /** Activity регистрирует здесь запуск запроса разрешения VPN (VpnService.prepare). */
    var requestVpnPermission: (() -> Unit)? = null
    /** Activity регистрирует запрос разрешения на уведомления (Android 13+). */
    var requestNotificationPermission: (() -> Unit)? = null

    private val remoteCacheFile: File get() = File(app.filesDir, "dpi_methods_remote.json")
    private val linkCacheFile: File get() = File(app.filesDir, "link_items.json")

    val PUBLIC_SOURCES = listOf(
        "splate: общий пул" to "https://github.com/splatedk-web/vless-splate-configs-country/raw/refs/heads/main/subscriptions/vless.txt",
        "splate: AI" to "https://github.com/splatedk-web/vless-splate-configs-country/raw/refs/heads/main/subscriptions/ai.txt",
        "splate: только VLESS" to "https://github.com/splatedk-web/vless-splate-configs-country/raw/refs/heads/main/subscriptions/only_vless.txt",
        "igareck: Shadowsocks" to "https://github.com/igareck/vpn-configs-for-russia/raw/refs/heads/main/BLACK_SS_WEAK_DPI_RUS.txt",
        "splate: белые списки" to "https://github.com/splatedk-web/vless-splate-configs-country/raw/refs/heads/main/subscriptions/whitelist.txt",
        "splate: Россия" to "https://github.com/splatedk-web/vless-splate-configs-country/raw/refs/heads/main/subscriptions/ru.txt",
        "splate: Россия + YouTube" to "https://github.com/splatedk-web/vless-splate-configs-country/raw/refs/heads/main/subscriptions/ru_youtube.txt",
        "radikal: туннели Россия" to "https://github.com/0xRadikal/Free-v2ray-Configs/raw/refs/heads/main/Tunnels/Russia.txt",
        "snakem: v2ray-2" to "https://github.com/snakem982/proxypool/raw/refs/heads/main/source/v2ray-2.txt",
        "igareck: Reality White Lists" to "https://github.com/igareck/vpn-configs-for-russia/raw/refs/heads/main/Vless-Reality-White-Lists-Rus-Mobile.txt",
        "igareck: VLESS для РФ" to "https://github.com/igareck/vpn-configs-for-russia/raw/refs/heads/main/BLACK_VLESS_RUS.txt",
        "igareck: VLESS Mobile" to "https://github.com/igareck/vpn-configs-for-russia/raw/refs/heads/main/BLACK_VLESS_RUS_mobile.txt",
        "igareck: Shadowsocks/Trojan/VMess" to "https://github.com/igareck/vpn-configs-for-russia/raw/refs/heads/main/BLACK_SS+All_RUS.txt",
    )

    // ------------------------------------------------------------------ init
    fun init(application: Application) {
        if (initialized) return
        initialized = true
        app = application
        prefs = application.getSharedPreferences("bypasskit", Context.MODE_PRIVATE)
        val s = _state.value
        var mode = prefs.getString("mode", "dpi") ?: "dpi"
        if (mode !in listOf("dpi", "link", "cf")) mode = "dpi"
        val theme = prefs.getString("theme", "light") ?: "light"
        val savedStack = prefs.getString("stack", "gvisor") ?: "gvisor"
        // одноразовая миграция: в 0.1 по умолчанию сохранялся «mixed», который на Android может не поднимать трафик
        var stack = if (savedStack == "mixed") "mixed" else "gvisor"
        if (!prefs.getBoolean("stack_v3_migrated", false)) {
            if (stack == "mixed") {
                stack = "gvisor"
                prefs.edit().putString("stack", "gvisor").apply()
            }
            prefs.edit().putBoolean("stack_v3_migrated", true).apply()
        }
        var cfUuid = prefs.getString("cf_uuid", "") ?: ""
        var cfPath = prefs.getString("cf_path", "") ?: ""
        if (cfUuid.isEmpty()) {
            cfUuid = UUID.randomUUID().toString(); prefs.edit().putString("cf_uuid", cfUuid).apply()
        }
        if (cfPath.isEmpty()) {
            cfPath = "/ws-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16)
            prefs.edit().putString("cf_path", cfPath).apply()
        }
        startupAutoProbe = prefs.getBoolean("auto_probe", true)
        _state.value = s.copy(
            mode = mode, theme = theme,
            autoProbe = prefs.getBoolean("auto_probe", true),
            verifyAfter = prefs.getBoolean("verify_after_connect", true),
            doh = prefs.getString("doh", "cloudflare") ?: "cloudflare",
            mtu = prefs.getInt("mtu", 1500),
            stack = stack,
            strictRoute = prefs.getBoolean("strict_route", true),
            directBypass = prefs.getString("direct_bypass", "") ?: "",
            verboseLog = prefs.getBoolean("verbose_log", false),
            linkSource = prefs.getString("link_source", "public") ?: "public",
            linkUri = prefs.getString("link_uri", "") ?: "",
            cfUrl = prefs.getString("cf_url", "") ?: "",
            cfUuid = cfUuid, cfPath = cfPath,
        )
        VpnRuntime.listener = { ev -> scope.launch { onVpnEvent(ev) } }
        // DPI: кэш способов + выбор
        val (ts, remoteItems) = DpiMethods.loadRemoteCache(remoteCacheFile)
        dpiRemoteItems = remoteItems
        reloadDpiMethods(preferArgs = null, useSaved = true)
        if (System.currentTimeMillis() / 1000 - ts > 12 * 3600) {
            scope.launch { delay(1500); refreshDpiMethods(auto = true) }
        }
        // Ссылки: кэш серверов и автообновление
        val savedItems = loadLinkCache()
        if (savedItems.isNotEmpty()) {
            _state.update { it.copy(linkItems = savedItems, linkSelected = clampLink(prefs.getInt("link_selected", 0), savedItems.size)) }
        }
        startupDone = true
        afterStartup()
    }

    private fun afterStartup() {
        val s = _state.value
        if (s.linkSource == "public") {
            scope.launch { startLinkFetch(PUBLIC_MARKER, announce = false) }
        } else if (s.linkUri.isNotBlank()) {
            scope.launch { applyLinkInput(s.linkUri, silent = true) }
        }
        maybeAutoDpiCheck(startup = true)
    }

    private var dpiRemoteItems: List<Pair<String, String>> = emptyList()

    // ------------------------------------------------------------- утилиты
    fun log(text: String) {
        val ts = synchronized(timeFmt) { timeFmt.format(Date()) }
        val line = "[$ts] $text"
        android.util.Log.d("BypassKit", text)
        _state.update { st -> st.copy(logLines = (st.logLines + line).takeLast(500)) }
    }

    private fun clampLink(idx: Int, n: Int): Int = if (n <= 0) 0 else idx.coerceIn(0, n - 1)

    private fun persist() {
        val s = _state.value
        prefs.edit()
            .putString("mode", s.mode).putString("theme", s.theme)
            .putBoolean("auto_probe", s.autoProbe).putBoolean("verify_after_connect", s.verifyAfter)
            .putString("doh", s.doh).putInt("mtu", s.mtu).putString("stack", s.stack)
            .putBoolean("strict_route", s.strictRoute).putString("direct_bypass", s.directBypass)
            .putBoolean("verbose_log", s.verboseLog)
            .putString("link_source", s.linkSource).putString("link_uri", s.linkUri)
            .putInt("link_selected", s.linkSelected)
            .putString("cf_url", s.cfUrl).putString("cf_uuid", s.cfUuid).putString("cf_path", s.cfPath)
            .putString("dpi_method", savedDpiArgs).putString("dpi_method_name", savedDpiName)
            .apply()
    }

    private fun settings(): ConfigBuilder.Settings {
        val s = _state.value
        return ConfigBuilder.Settings(s.doh, s.mtu, s.stack, s.strictRoute, s.directBypass, s.verboseLog)
    }

    // ------------------------------------------------------------- навигация/тема
    fun setScreen(screen: Screen) {
        _state.update { it.copy(screen = screen) }
    }

    fun setTheme(name: String) {
        if (name != "light" && name != "dark") return
        if (_state.value.theme == name) return
        _state.update { it.copy(theme = name) }
        persist()
        log("Тема оформления: ${if (name == "dark") "Тёмная" else "Светлая"}.")
    }

    fun toggleTheme() = setTheme(if (_state.value.theme == "dark") "light" else "dark")

    // ------------------------------------------------------------- настройки
    fun toggleAutoProbe() { _state.update { it.copy(autoProbe = !it.autoProbe) }; persist() }
    fun toggleVerify() { _state.update { it.copy(verifyAfter = !it.verifyAfter) }; persist() }
    fun toggleStrict() { _state.update { it.copy(strictRoute = !it.strictRoute) }; persist() }
    fun toggleVerbose() { _state.update { it.copy(verboseLog = !it.verboseLog) }; persist() }
    fun setDoh(v: String) { if (v in ConfigBuilder.DOH_SERVERS) { _state.update { it.copy(doh = v) }; persist() } }
    fun setMtu(v: Int) { if (v in listOf(1500, 1400, 1280)) { _state.update { it.copy(mtu = v) }; persist() } }
    fun setStack(v: String) { if (v in listOf("mixed", "gvisor")) { _state.update { it.copy(stack = v) }; persist() } }
    fun setDirectBypass(text: String) { _state.update { it.copy(directBypass = text) }; persist() }

    fun setCfUrl(v: String) { _state.update { it.copy(cfUrl = v.trim()) }; persist() }
    fun setCfUuid(v: String) { _state.update { it.copy(cfUuid = v.trim()) }; persist() }
    fun setCfPath(v: String) { _state.update { it.copy(cfPath = v.trim()) }; persist() }

    fun copyText(label: String, text: String) {
        try {
            val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
            log("Скопировано в буфер обмена: $label")
        } catch (e: Exception) {
            log("Не удалось скопировать: ${e.message}")
        }
        lastCopied = text
    }

    @Volatile
    var lastCopied: String? = null

    fun workerCode(): String {
        val s = _state.value
        return try {
            app.assets.open("worker.template.js").bufferedReader().use { it.readText() }
                .replace("__UUID__", s.cfUuid).replace("__WS_PATH__", s.cfPath)
        } catch (e: Exception) {
            ""
        }
    }

    fun copyWorkerCode() {
        val code = workerCode()
        if (code.isEmpty()) { log("Не удалось прочитать шаблон Worker"); return }
        copyText("Код Worker (worker.generated.js)", code)
    }

    // ------------------------------------------------------------- режим
    fun selectMode(mode: String) {
        if (mode !in listOf("dpi", "link", "cf")) return
        val s = _state.value
        if (s.busy || mode == s.mode) return
        if (s.dpiScanning) cancelDpiScan(silent = true)
        if (mode == "dpi") dpiTriedArgs.clear()
        _state.update { it.copy(mode = mode, connectError = "") }
        persist()
        val titles = mapOf("dpi" to "Обход DPI", "link" to "Свой сервер", "cf" to "Cloudflare Workers")
        log("Способ подключения: ${titles[mode]}.")
        if (s.activeMode != null && s.activeMode != mode) {
            pendingStartMode = mode
            disable()
        } else if (mode == "dpi") {
            maybeAutoDpiCheck(startup = false)
        } else if (mode == "link") {
            // при включённом автоподборе сразу ищем рабочий сервер, если в этой сессии ещё не искали
            val cur = _state.value
            if (cur.autoProbe && cur.linkSource == "public" && !linkProbedOnce && !cur.linkLoading && cur.linkItems.isNotEmpty()) {
                startLinkProbe()
            }
        }
    }

    // ================================================================== ОБХОД DPI
    private var savedDpiArgs: String = ""
    private var savedDpiName: String = ""

    private fun reloadDpiMethods(preferArgs: String?, useSaved: Boolean) {
        if (useSaved) {
            savedDpiArgs = prefs.getString("dpi_method", "") ?: ""
            savedDpiName = prefs.getString("dpi_method_name", "") ?: ""
        }
        val s = _state.value
        val cur = preferArgs ?: s.dpiMethods.getOrNull(s.dpiSelected)?.args ?: ""
        val userPairs = loadUserDpiMethods()
        val methods = DpiMethods.allMethods(userPairs, dpiRemoteItems, savedDpiArgs, savedDpiName)
        val want = cur.ifEmpty { savedDpiArgs }
        var idx = methods.indexOfFirst { it.args == want }
        if (idx < 0 && savedDpiArgs.isEmpty() && (preferArgs == null || preferArgs.isEmpty())) {
            val b2 = methods.indexOfFirst { it.id == "b2" }
            if (b2 >= 0) idx = b2
        }
        if (idx < 0) idx = 0
        val m = methods.getOrNull(idx)
        if (m != null) {
            savedDpiArgs = m.args; savedDpiName = m.name
        }
        _state.update { it.copy(dpiMethods = methods, dpiSelected = idx.coerceAtLeast(0)) }
    }

    private fun loadUserDpiMethods(): List<Pair<String, String>> {
        val raw = prefs.getString("dpi_user_methods", "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<Pair<String, String>>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(Pair(o.optString("name"), o.optString("args")))
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveUserDpiMethods(list: List<Pair<String, String>>) {
        val arr = JSONArray()
        for ((n, a) in list) arr.put(JSONObject().put("name", n).put("args", a))
        prefs.edit().putString("dpi_user_methods", arr.toString()).apply()
    }

    fun currentDpi(): DpiMethod? = _state.value.dpiMethods.getOrNull(_state.value.dpiSelected)
    fun currentDpiResult(): DpiCheckResult? = currentDpi()?.let { _state.value.dpiResults[it.args] }

    private fun selectDpiIndex(idx: Int) {
        val s = _state.value
        if (s.busy || s.dpiScanning || s.dpiMethods.isEmpty()) return
        val i = ((idx % s.dpiMethods.size) + s.dpiMethods.size) % s.dpiMethods.size
        if (i == s.dpiSelected) return
        val m = s.dpiMethods[i]
        savedDpiArgs = m.args; savedDpiName = m.name
        _state.update { it.copy(dpiSelected = i) }
        persist()
        log("Способ обхода DPI ${i + 1} из ${s.dpiMethods.size}: ${m.name}")
        if (s.activeMode == "dpi" && !s.busy) {
            pendingStartMode = "dpi"
            disable()
        }
    }

    fun cycleDpi(delta: Int) = selectDpiIndex(_state.value.dpiSelected + delta)

    fun selectDpiAt(index: Int) {
        if (_state.value.busy || _state.value.dpiScanning) return
        selectDpiIndex(index)
    }

    /** Сколько способов максимум перепробовать через VPN при проверке связи (включая выбранный). */
    const val DPI_VERIFY_MAX_ATTEMPTS = 5
    private val dpiTriedArgs = HashSet<String>()

    /**
     * Способ годится для подключения: 12 и более сайтов из 13 — это YouTube 6/6 + Discord 6/7
     * либо YouTube 5/6 + Discord 7/7 (пропускаем и 5/6 по YouTube — реальная проверка связи всё равно
     * проверит открытие YouTube через VPN).
     */
    fun dpiGoodEnough(r: DpiCheckResult): Boolean = r.ok && !r.cancelled && r.total >= 12

    fun maybeAutoDpiCheck(startup: Boolean) {
        val s = _state.value
        if (s.mode != "dpi" || s.busy || s.dpiScanning || s.linkProbing || s.activeMode != null) return
        if (!s.autoProbe) return
        val m = currentDpi() ?: return
        val r = s.dpiResults[m.args]
        if (r != null && dpiGoodEnough(r)) return
        if (!startup && lastDpiProofArgs == m.args) return
        lastDpiProofArgs = m.args
        log("Автопроверка способа обхода DPI: «${m.name}»…")
        startDpiScan(single = true, auto = true)
    }

    fun checkSelectedDpi() {
        val s = _state.value
        if (s.busy || s.dpiScanning || s.linkProbing || s.activeMode != null) return
        if (currentDpi() == null) return
        startDpiScan(single = true, auto = false)
    }

    fun startDpiScan(single: Boolean = false, auto: Boolean = false) {
        val s = _state.value
        if (s.busy || s.dpiScanning || s.linkProbing || s.activeMode != null) return
        val todo: List<DpiMethod> = if (single) listOfNotNull(currentDpi()) else s.dpiMethods
        if (todo.isEmpty()) return
        dpiSeq++
        val seq = dpiSeq
        val cancel = AtomicBoolean(false)
        val stopScan = AtomicBoolean(false)
        dpiCancel = cancel
        dpiProcs.clear()
        dpiAutoPending = auto && single
        val total = todo.size
        _state.update {
            it.copy(
                dpiScanning = true, dpiScanSingle = single, dpiDone = 0, dpiTotal = total,
                dpiCheckName = todo[0].name, dpiBest = null,
            )
        }
        if (single) log("Проверка способа «${todo[0].name}»: YouTube 6 + Discord 7…")
        else log("Подбор способа обхода DPI: проверяю все $total способов (YouTube 6 + Discord 7)…")

        scope.launch {
            val ips = withContext(Dispatchers.Default) { DpiProber.resolveAll() }
            val next = AtomicInteger(0)
            val workers = if (single) 1 else 6
            coroutineScope {
                repeat(workers) { wid ->
                    launch(Dispatchers.IO) {
                        val basePort = 18950 + wid * 4
                        while (isActive && !cancel.get() && !stopScan.get()) {
                            val k = next.getAndIncrement()
                            if (k >= todo.size) break
                            val m = todo[k]
                            val r = DpiProber.probeMethod(
                                app, m.args, basePort, ips, timeoutMs = 4000, retryTimeoutMs = 3500, cancel = cancel,
                                onProcess = { p -> if (p != null) dpiProcs[wid * 1000 + k] = p else dpiProcs.remove(wid * 1000 + k) },
                            )
                            if (r.cancelled && r.total == 0) continue
                            withContext(Dispatchers.Main.immediate) {
                                if (seq != dpiSeq) return@withContext
                                onDpiResult(seq, single, k, todo, r, stopScan)
                            }
                            if (dpiGoodEnough(r)) {
                                stopScan.set(true)
                                break
                            }
                        }
                    }
                }
            }
            withContext(Dispatchers.Main.immediate) {
                if (seq == dpiSeq && _state.value.dpiScanning) finishDpiScan(seq, single, todo, emptyMap())
            }
        }
    }

    private fun onDpiResult(
        seq: Int, single: Boolean, k: Int, todo: List<DpiMethod>, r: DpiCheckResult, stopScan: AtomicBoolean,
    ) {
        val m = todo.getOrNull(k) ?: return
        val s = _state.value
        if (!s.dpiScanning || seq != dpiSeq) return
        val results = s.dpiResults.toMutableMap()
        results[m.args] = r
        val done = (s.dpiDone + 1).coerceAtMost(s.dpiTotal)
        val bestSoFar = maxOf(s.dpiBest ?: 0, if (!r.cancelled) r.total else 0)
        _state.update { it.copy(dpiResults = results, dpiDone = done, dpiBest = bestSoFar) }
        if (r.ok && !r.cancelled) {
            val mark = if (dpiGoodEnough(r)) "OK " else "нет"
            val fails = if (r.fails.isEmpty()) "" else " · не прошли: ${r.fails.take(3).joinToString(", ")}"
            log("[$mark] ${m.name}: сайты ${r.total}/13 (YouTube ${r.yt}/6, Discord ${r.dc}/7) · ${r.ms / 1000.0} с$fails")
        } else if (!r.ok) {
            log("[ошибка] ${m.name}: ${r.err.ifEmpty { "не удалось проверить" }}")
        }
        if (single) {
            // одиночная проверка: НЕ запускаем автоматически перебор всего списка
            if (r.ok && !r.cancelled) finishDpiScan(seq, single, todo, emptyMap(), winnerArgs = m.args)
        } else if (dpiGoodEnough(r)) {
            // достаточно для подключения (12+ из 13, в т.ч. YouTube 5/6 при Discord 7/7) — останавливаем подбор
            stopScan.set(true)
            finishDpiScan(seq, single, todo, emptyMap(), winnerArgs = m.args)
        }
    }

    private fun finishDpiScan(
        seq: Int, single: Boolean, todo: List<DpiMethod>, runIdx: Map<Int, DpiCheckResult>, winnerArgs: String? = null,
    ) {
        if (seq != dpiSeq) return
        dpiSeq++
        dpiCancel.set(true)
        dpiProcs.values.forEach { runCatching { it.destroy() } }
        dpiProcs.clear()
        val s = _state.value
        val results = s.dpiResults
        // выбираем лучший среди проверенных в этом запуске
        var bestArgs: String? = winnerArgs
        var best: DpiCheckResult? = bestArgs?.let { results[it] }
        if (best == null) {
            for (m in todo) {
                val r = results[m.args] ?: continue
                if (!r.ok || r.cancelled) continue
                if (best == null || r.total > best.total ||
                    (r.total == best.total && (r.yt > best.yt || (r.yt == best.yt && r.ms < best.ms)))
                ) {
                    best = r; bestArgs = m.args
                }
            }
        }
        if (single) {
            dpiAutoPending = false
            if (best != null && bestArgs != null) {
                val m = s.dpiMethods.firstOrNull { it.args == bestArgs }
                log("Проверка «${m?.name ?: "способ"}»: сайты ${best.total} из 13 (YouTube ${best.yt}/6, Discord ${best.dc}/7).")
                if (!dpiGoodEnough(best)) {
                    if (best.total <= 0) log("Способ не работает — нажмите «Подобрать», чтобы найти рабочий.")
                    else log("Способ работает частично — нажмите «Подобрать», чтобы найти лучший.")
                }
            } else {
                log("Не удалось проверить способ — проверьте подключение к интернету.")
            }
            _state.update { it.copy(dpiScanning = false) }
            return
        }
        // подбор по всему списку (до ранней остановки на хорошем способе)
        val checked = results.count { r -> r.value.ok && !r.value.cancelled && todo.any { it.args == r.key } }
        if (bestArgs != null && best != null) {
            val m = s.dpiMethods.firstOrNull { it.args == bestArgs }
            val idx = s.dpiMethods.indexOfFirst { it.args == bestArgs }
            if (idx >= 0) {
                savedDpiArgs = bestArgs
                savedDpiName = m?.name ?: ""
                _state.update { it.copy(dpiSelected = idx) }
                persist()
            }
            log("Подбор способа завершён: проверено $checked из ${todo.size}, лучший — «${m?.name ?: "способ"}» — сайты ${best.total} из 13 (YouTube ${best.yt}/6, Discord ${best.dc}/7), ${best.ms / 1000.0} с.")
            if (!dpiGoodEnough(best)) log("Способ с 12 из 13 сайтов не найден — выбран лучший из проверенных (дальше проверю его через VPN).")
        } else {
            log("Подбор способа завершён: рабочих способов не найдено (проверено $checked из ${todo.size}).")
        }
        _state.update { it.copy(dpiScanning = false) }
    }

    fun cancelDpiScan(silent: Boolean = false) {
        if (!_state.value.dpiScanning) return
        dpiCancel.set(true)
        dpiProcs.values.forEach { runCatching { it.destroy() } }
        if (!silent) log("Подбор способа прерван — беру лучший из уже проверенных.")
    }

    fun refreshDpiMethods(auto: Boolean = false) {
        val s = _state.value
        if (s.dpiRemoteLoading || s.busy) return
        if (s.dpiScanning && !auto) return
        _state.update { it.copy(dpiRemoteLoading = true) }
        if (!auto) log("Обновление способов обхода DPI с GitHub…")
        scope.launch {
            val (items, err) = withContext(Dispatchers.IO) { DpiMethods.fetchRemote(15000) }
            if (items.isNotEmpty()) {
                dpiRemoteItems = items
                DpiMethods.saveRemoteCache(remoteCacheFile, items, System.currentTimeMillis() / 1000)
                val before = _state.value.dpiMethods.size
                reloadDpiMethods(preferArgs = currentDpi()?.args ?: "", useSaved = false)
                val added = (_state.value.dpiMethods.size - before).coerceAtLeast(0)
                if (!auto || added > 0) log("Список способов обновлён: получено с GitHub ${items.size}, новых $added.")
            } else if (!auto) {
                log("Не удалось обновить способы с GitHub: ${err.ifEmpty { "нет ответа" }.take(160)}")
            }
            _state.update { it.copy(dpiRemoteLoading = false) }
        }
    }

    fun addDpiMethod(text: String): Boolean {
        val s = _state.value
        if (s.busy || s.dpiScanning) return false
        val (name, args) = DpiMethods.parseSharedText(text)
        if (args == null) return false
        val existing = s.dpiMethods.indexOfFirst { it.args == args }
        if (existing >= 0) {
            log("Такой способ уже есть в списке.")
            selectDpiIndex(existing)
            return true
        }
        val raw = loadUserDpiMethods().toMutableList()
        raw.add((name ?: "Свой способ ${raw.size + 1}") to args)
        saveUserDpiMethods(raw)
        reloadDpiMethods(preferArgs = args, useSaved = false)
        val m = currentDpi()
        if (m != null) {
            savedDpiArgs = m.args; savedDpiName = m.name
            persist()
            log("Способ добавлен: «${m.name}». Запускаю проверку…")
        }
        startDpiScan(single = true, auto = false)
        return true
    }

    fun deleteCurrentDpiMethod() {
        val s = _state.value
        val m = currentDpi() ?: return
        if (m.cat != "user" || s.busy || s.dpiScanning) return
        val raw = loadUserDpiMethods().filter { DpiMethods.normalizeArgs(it.second) != m.args }
        saveUserDpiMethods(raw)
        if (savedDpiArgs == m.args) { savedDpiArgs = ""; savedDpiName = "" }
        _state.update { it.copy(dpiResults = it.dpiResults - m.args) }
        reloadDpiMethods(preferArgs = "", useSaved = false)
        persist()
        log("Способ «${m.name}» удалён.")
    }

    // ================================================================== СВОЙ СЕРВЕР / ССЫЛКИ
    private fun saveLinkCache(items: List<LinkItem>) {
        try {
            val arr = JSONArray()
            for (it in items.take(2500)) {
                arr.put(JSONObject().put("type", it.type).put("title", it.title).put("uri", it.uri).put("outbound", it.outboundJson))
            }
            linkCacheFile.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }

    private fun loadLinkCache(): List<LinkItem> {
        return try {
            if (!linkCacheFile.isFile) return emptyList()
            val arr = JSONArray(linkCacheFile.readText())
            val out = ArrayList<LinkItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(LinkItem(o.optString("type"), o.optString("title"), o.optString("uri"), o.optString("outbound")))
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun setLinkUri(text: String) {
        _state.update { it.copy(linkUri = text) }
    }

    fun toggleLinkSource() {
        val s = _state.value
        if (s.busy || s.linkProbing) return
        if (s.linkSource == "public") {
            _state.update { it.copy(linkSource = "manual") }
            persist()
            log("Источник конфигураций: своя ссылка или подписка.")
            val uri = _state.value.linkUri
            if (uri.isNotBlank()) scope.launch { applyLinkInput(uri, silent = false) }
        } else {
            _state.update { it.copy(linkSource = "public", linkError = "") }
            persist()
            log("Источник конфигураций: публичные списки (РФ).")
            scope.launch { startLinkFetch(PUBLIC_MARKER, announce = true) }
        }
    }

    fun applyLinkInput(text: String = _state.value.linkUri, silent: Boolean = false) {
        val t = text.trim()
        _state.update { it.copy(linkUri = t) }
        persist()
        if (t.isEmpty()) {
            _state.update { it.copy(linkError = "", linkItems = emptyList(), linkSelected = 0) }
            return
        }
        if (LinkParser.looksLikeUrl(t)) {
            startLinkFetch(t, announce = !silent)
            return
        }
        val items = LinkParser.parseSubscriptionText(t)
        if (items.isEmpty()) {
            _state.update { it.copy(linkError = "Не удалось разобрать ссылку (vless, vmess, trojan, ss, hysteria2, tuic, anytls)", linkItems = emptyList()) }
            log("Ссылка не распознана. Поддерживаются vless://, vmess://, trojan://, ss://, hysteria2://, tuic://, anytls:// и подписки https://…")
            return
        }
        setLinkItems(items, keep = false)
        _state.update { it.copy(linkError = "") }
        saveLinkCache(items)
        val it0 = items.first()
        log("Конфигурация: ${linkDetail(it0)} · ${it0.title} (серверов: ${items.size})")
    }

    private fun setLinkItems(items: List<LinkItem>, keep: Boolean) {
        val s = _state.value
        val prevJson = s.linkItems.getOrNull(s.linkSelected)?.outboundJson
        val capped = items.take(2500)
        var idx = 0
        if (keep && prevJson != null) {
            val f = capped.indexOfFirst { it.outboundJson == prevJson }
            if (f >= 0) idx = f
        }
        if (idx == 0) idx = clampLink(prefs.getInt("link_selected", 0), capped.size)
        if (idx >= capped.size) idx = 0
        _state.update { it.copy(linkItems = capped, linkSelected = idx) }
        persist()
    }

    private const val PUBLIC_MARKER = "__public__"

    fun startLinkFetch(url: String, announce: Boolean = false) {
        val s = _state.value
        if (s.busy || s.linkProbing) return
        linkJob?.cancel()
        _state.update { it.copy(linkLoading = true, linkError = "") }
        if (announce) log(if (url == PUBLIC_MARKER) "Загрузка публичных списков…" else "Загрузка подписки…")
        linkJob = scope.launch {
            val result: Pair<String, String> = withContext(Dispatchers.IO) {
                try {
                    if (url == PUBLIC_MARKER) {
                        coroutineScope {
                            val parts: List<Pair<String, String>> = PUBLIC_SOURCES.map { (name, src) ->
                                async<Pair<String, String>>(Dispatchers.IO) {
                                    try {
                                        Pair(LinkParser.fetchSubscription(src, 15000), "")
                                    } catch (e: Exception) {
                                        Pair("", "$name: ${e.message ?: "ошибка"}")
                                    }
                                }
                            }.awaitAll()
                            val text = parts.joinToString("\n") { it.first }.trim()
                            val errs = parts.map { it.second }.filter { it.isNotEmpty() }.joinToString("; ")
                            Pair(text, errs)
                        }
                    } else {
                        Pair(LinkParser.fetchSubscription(url, 15000), "")
                    }
                } catch (e: Exception) {
                    Pair("", e.message ?: e.javaClass.simpleName)
                }
            }
            val text = result.first
            val err = result.second
            var done = false
            if (text.isNotBlank()) {
                val items = withContext(Dispatchers.Default) { LinkParser.parseSubscriptionText(text) }
                if (items.isNotEmpty()) {
                    setLinkItems(items, keep = true)
                    saveLinkCache(_state.value.linkItems)
                    _state.update {
                        it.copy(linkLoading = false, linkError = "", linkUri = if (url == PUBLIC_MARKER) "" else url)
                    }
                    persist()
                    val sel = _state.value.linkItems.getOrNull(_state.value.linkSelected)
                    var msg = "Загружено серверов: ${_state.value.linkItems.size} · выбран: ${sel?.title ?: "—"}"
                    if (err.isNotEmpty()) msg += " (часть списков не загрузилась: ${err.take(120)})"
                    log(msg)
                    done = true
                    val cur = _state.value
                    if (cur.autoProbe && !linkProbedOnce && cur.mode == "link" && cur.linkSource == "public" && !cur.busy && !cur.linkProbing) {
                        startupAutoProbe = false
                        startLinkProbe()
                    }
                }
            }
            if (!done) {
                startupAutoProbe = false
                _state.update { it.copy(linkLoading = false, linkError = "Не удалось загрузить: ${(err.ifEmpty { "нет поддерживаемых конфигураций" }).take(110)}") }
                log("Не удалось загрузить список: ${err.ifEmpty { "нет ответа" }.take(200)}")
            }
        }
    }

    fun refreshLinks() {
        val s = _state.value
        if (s.linkLoading || s.busy || s.linkProbing) return
        if (s.linkSource == "public") startLinkFetch(PUBLIC_MARKER, announce = true)
        else {
            val t = s.linkUri.trim()
            if (LinkParser.looksLikeUrl(t)) startLinkFetch(t, announce = true) else applyLinkInput(t)
        }
    }

    private fun linkDetail(it: LinkItem): String {
        return try {
            val ob = JSONObject(it.outboundJson)
            val tls = ob.optJSONObject("tls")
            var proto = it.type.uppercase()
            if (tls != null && tls.optBoolean("enabled")) {
                proto += if (tls.has("reality")) " Reality" else " TLS"
            }
            "$proto · ${ob.optString("server")}:${ob.optInt("server_port")}"
        } catch (e: Exception) {
            it.type
        }
    }

    fun linkTitle(): String = _state.value.linkItems.getOrNull(_state.value.linkSelected)?.title?.replace(Regex("\\s+"), " ") ?: ""
    fun linkDetailText(): String = _state.value.linkItems.getOrNull(_state.value.linkSelected)?.let { linkDetail(it) } ?: ""

    fun cycleLink(delta: Int) {
        val s = _state.value
        if (s.busy || s.linkProbing || s.linkItems.isEmpty()) return
        val n = s.linkItems.size
        val idx = ((s.linkSelected + delta) % n + n) % n
        _state.update { it.copy(linkSelected = idx) }
        persist()
        log("Сервер ${idx + 1} из $n: ${linkTitle()} · ${linkDetailText()}")
        if (s.activeMode == "link" && !s.busy) {
            pendingStartMode = "link"
            disable()
        }
    }

    private var linkProbedOnce = false
    private var linkProbeSeq = 0
    const val LINK_PROBE_MAX_CHECK = 48

    /**
     * Подбор сервера: несколько независимых libbox-«слотов» (свой SOCKS-порт, CommandServer
     * и свой cache-файл) проверяют серверы параллельно. Остановка — после 4 рабочих серверов
     * с лучшим >= 10 Мбит/с или после 48 проверенных. Типично 10–25 секунд вместо минут.
     */
    fun startLinkProbe() {
        val s = _state.value
        if (s.busy || s.linkProbing || s.dpiScanning || s.activeMode != null || s.linkItems.isEmpty()) return
        val items = s.linkItems
        val seq = ++linkProbeSeq
        val cancel = AtomicBoolean(false)
        linkProbeCancel.set(false)
        _state.update {
            it.copy(linkProbing = true, linkProbeDone = 0, linkProbeTotal = items.size, linkProbeOk = 0, linkProbeBestKbps = 0)
        }
        log("Подбор сервера: проверяю ${items.size} конфигураций (доступность и скорость)…")
        linkProbeJob = scope.launch {
            val stopCount = 4
            val stopMinKbps = 10000
            val maxCheck = LINK_PROBE_MAX_CHECK
            val probers = withContext(Dispatchers.IO) {
                (0 until LibboxProber.MAX_PARALLEL).mapNotNull { slot ->
                    runCatching { LibboxProber(slot) }.getOrNull()
                }
            }
            if (probers.isEmpty()) {
                log("Ошибка подбора: не удалось запустить проверку серверов.")
                if (seq == linkProbeSeq) _state.update { it.copy(linkProbing = false) }
                return@launch
            }
            try {
                val nextIdx = AtomicInteger(0)
                val done = AtomicInteger(0)
                val okCount = AtomicInteger(0)
                val bestKbps = AtomicInteger(0)
                val bestIdx = AtomicInteger(-1)
                val stop = AtomicBoolean(false)
                coroutineScope {
                    val jobs = probers.map { prober ->
                        launch(Dispatchers.IO) {
                            while (isActive && !cancel.get() && !stop.get()) {
                                val i = nextIdx.getAndIncrement()
                                if (i >= items.size || i >= maxCheck) break
                                val r = try {
                                    prober.test(items[i].outboundJson, i)
                                } catch (e: Throwable) {
                                    ProbeResult(false, 0, e.message ?: "ошибка")
                                }
                                val d = done.incrementAndGet()
                                if (r.ok) {
                                    okCount.incrementAndGet()
                                    synchronized(bestKbps) {
                                        if (r.kbps > bestKbps.get()) {
                                            bestKbps.set(r.kbps)
                                            bestIdx.set(i)
                                        }
                                    }
                                }
                                val ok = okCount.get()
                                val best = bestKbps.get()
                                withContext(Dispatchers.Main) {
                                    if (seq == linkProbeSeq) {
                                        _state.update { it.copy(linkProbeDone = d, linkProbeOk = ok, linkProbeBestKbps = best) }
                                    }
                                }
                                if (stopCount > 0 && ok >= stopCount && best >= stopMinKbps) stop.set(true)
                            }
                        }
                    }
                    jobs.forEach { it.join() }
                }
                if (seq == linkProbeSeq) {
                    linkProbedOnce = true
                    val bi = bestIdx.get()
                    val ok = okCount.get()
                    val checked = done.get()
                    if (bi >= 0 && bi < _state.value.linkItems.size) {
                        _state.update { it.copy(linkSelected = bi) }
                        persist()
                        log("Подбор завершён: проверено $checked, рабочих $ok. Лучший — «${linkTitle()}» (${linkDetailText()}), ${"%.1f".format(bestKbps.get() / 1000.0)} Мбит/с.")
                    } else {
                        log("Подбор завершён: рабочих серверов не найдено (проверено $checked). Нажмите «Обновить» позже или вставьте свою ссылку.")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("Ошибка подбора: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { probers.forEach { runCatching { it.close() } } }
                if (seq == linkProbeSeq) _state.update { it.copy(linkProbing = false) }
            }
        }
    }

    fun cancelLinkProbe(silent: Boolean = false) {
        if (!_state.value.linkProbing) return
        linkProbeCancel.set(true)
        linkProbedOnce = true
        linkProbeSeq++
        linkProbeJob?.cancel()
        if (!silent) log("Подбор сервера прерван.")
        _state.update { it.copy(linkProbing = false) }
    }

    // ================================================================== ПОДКЛЮЧЕНИЕ
    fun onVpnPermissionDenied() {
        val msg = "Без разрешения VPN подключение невозможно"
        log("$msg.")
        _state.update { it.copy(connectError = msg) }
    }

    fun onVpnPrepared() {
        if (_state.value.busy) return
        beginConnect()
    }

    fun requestEnable() {
        val s = _state.value
        if (s.busy || s.activeMode != null) return
        when (s.mode) {
            "dpi" -> {
                if (s.dpiScanning) {
                    // если способ уже проверен — прерываем подбор и подключаемся, иначе ждём
                    val r = currentDpiResult()
                    if (r == null || !r.ok || r.cancelled) {
                        log("Идёт подбор способа — дождитесь результата или нажмите «Остановить».")
                        return
                    }
                    cancelDpiScan(silent = true)
                }
                if (currentDpi() == null) {
                    log("Нет доступного способа обхода DPI.")
                    _state.update { it.copy(connectError = "Нет доступного способа обхода DPI") }
                    return
                }
            }
            "link" -> {
                if (s.linkItems.isEmpty() || s.linkSelected !in s.linkItems.indices) {
                    log("Вставьте ссылку-конфигурацию или загрузите публичные серверы.")
                    _state.update { it.copy(connectError = "Сначала загрузите список серверов или вставьте свою ссылку") }
                    return
                }
            }
            "cf" -> {
                if (s.cfUrl.isBlank() || !s.cfUrl.contains(".")) {
                    log("Вставьте адрес Worker вида https://имя.аккаунт.workers.dev")
                    _state.update { it.copy(connectError = "Вставьте адрес Worker вида https://имя.аккаунт.workers.dev") }
                    return
                }
                if (s.cfUuid.isBlank() || s.cfPath.isBlank()) {
                    log("Не заполнены UUID или путь WS для Worker.")
                    _state.update { it.copy(connectError = "Не заполнены UUID или путь WS для Worker") }
                    return
                }
            }
        }
        if (VpnService.prepare(app) != null) {
            log("Запрос разрешения на VPN…")
            requestVpnPermission?.invoke()
        } else {
            beginConnect()
        }
    }

    private fun buildConfigFor(mode: String): Triple<String, String?, String?>? {
        val s = _state.value
        val st = settings()
        return when (mode) {
            "dpi" -> {
                val m = currentDpi() ?: return null
                val port = 1088
                val cfg = ConfigBuilder.buildDpi(port, st)
                Triple(cfg, m.args, File(app.filesDir, "protect.sock").absolutePath)
            }
            "link" -> {
                val it = s.linkItems.getOrNull(s.linkSelected) ?: return null
                Triple(ConfigBuilder.buildLink(it.outboundJson, st), null, null)
            }
            "cf" -> {
                val host = normalizeHost(s.cfUrl)
                Triple(ConfigBuilder.buildCf(host, s.cfUuid, s.cfPath, st), null, null)
            }
            else -> null
        }
    }

    private fun normalizeHost(v: String): String {
        var t = v.trim()
        if (t.isEmpty()) return ""
        if (!t.contains("://")) t = "https://$t"
        return try {
            java.net.URI(t).host?.lowercase() ?: t.substringAfter("://").substringBefore("/").lowercase()
        } catch (e: Exception) {
            t.substringAfter("://").substringBefore("/").lowercase()
        }
    }

    private fun beginConnect() {
        val s = _state.value
        if (s.busy || s.activeMode != null) return
        val mode = s.mode
        val built = buildConfigFor(mode) ?: run { log("Не удалось собрать конфигурацию для подключения."); return }
        val (cfg, dpiArgs, protectPath) = built
        verifying = false
        vpnEventReceived = false
        lastEngineStage = ""
        if (mode == "dpi") currentDpi()?.let { dpiTriedArgs.add(it.args) }
        _state.update {
            it.copy(
                busy = true, busyMode = mode, connectingText = "запуск…", ipText = "—", checkText = "", connectError = "",
            )
        }
        log("Подключение: ${modeTitle(mode)}…")
        val titles = mapOf("dpi" to "Обход DPI", "link" to "Свой сервер", "cf" to "Cloudflare Workers")
        log("VPN-ядро: ${titles[mode]}…")
        connectJob?.cancel()
        connectJob = scope.launch {
            val started = withTimeoutOrNull(30000) {
                try {
                    VpnRuntime.start(app, mode, cfg, dpiArgs, 1088, protectPath)
                } catch (e: Throwable) {
                    val detail = "${e.javaClass.simpleName}: ${e.message ?: ""}".take(160)
                    log("VPN: не удалось запустить сервис: $detail")
                    vpnEventReceived = true
                    failConnect(mode, "не удалось запустить VPN-сервис ($detail)")
                    return@withTimeoutOrNull true
                }
                while (isActive && _state.value.busy && _state.value.busyMode == mode && !vpnEventReceived) delay(50)
                vpnEventReceived
            }
            if (started != true && _state.value.busy && _state.value.busyMode == mode) {
                // таймаут запуска
                VpnRuntime.stop()
                val stage = lastEngineStage.ifEmpty { "сервис не ответил" }
                failConnect(mode, "превышено время ожидания запуска VPN ($stage)")
            }
        }
    }

    @Volatile
    private var lastEngineStage: String = ""

    /** Этапы запуска VPN из сервиса (ByeDPI, protect-сервер, sing-box) — пишутся в журнал. */
    fun onEngineLog(text: String) {
        lastEngineStage = text
        log(text)
    }

    @Volatile
    private var vpnEventReceived = false
    @Volatile
    private var verifying = false

    private fun modeTitle(m: String?): String = when (m) {
        "dpi" -> "Обход DPI"
        "cf" -> "Cloudflare Workers"
        "tor" -> "Tor Snowflake"
        else -> "Свой сервер"
    }

    private fun onVpnEvent(ev: VpnEvent) {
        when (ev) {
            is VpnEvent.Connected -> {
                vpnEventReceived = true
                val s = _state.value
                if (!s.busy || s.busyMode != ev.mode) return
                _state.update { it.copy(connectingText = "проверка связи…") }
                if (!s.verifyAfter) {
                    finishConnected(ev.mode, null)
                    return
                }
                verifying = true
                verifyJob?.cancel()
                verifyJob = scope.launch {
                    val result: Pair<Boolean, String?> = withContext(Dispatchers.IO) {
                        if (ev.mode == "dpi") {
                            val (code, info) = Net.httpGet("https://www.youtube.com/", 8000)
                            if (code !in 200..399) {
                                log("YouTube через VPN не открылся: ${if (code == 0) "нет ответа (${info.take(80)})" else "HTTP $code"}")
                            }
                            Pair(code in 200..399, null)
                        } else {
                            val (code, body) = Net.httpGet("https://api.ipify.org", 14000)
                            val ip = body.trim()
                            if (code == 200 && ip.isNotEmpty() && ip.length <= 64 && !ip.contains(' ')) Pair(true, ip) else Pair(false, null)
                        }
                    }
                    if (!_state.value.busy || _state.value.busyMode != ev.mode) return@launch
                    verifying = false
                    if (result.first) {
                        finishConnected(ev.mode, result.second)
                    } else if (ev.mode == "dpi" && tryDpiFallback()) {
                        // переключились на следующий способ из проверенных: disable() → Stopped → requestEnable() → новое подключение
                    } else {
                        VpnRuntime.stop()
                        val tries = dpiTriedArgs.size
                        val msg = if (ev.mode == "dpi") {
                            if (tries > 1) "YouTube не открывается ни через один из проверенных способов ($tries шт.) — нажмите «Подобрать» или используйте «Свой сервер»"
                            else "YouTube не открывается через выбранный способ — нажмите «Подобрать» или выберите другой способ"
                        } else if (ev.mode == "cf") "Worker не отвечает — проверьте адрес и код Worker (или отключите «Проверять связь после включения»)"
                        else "сервер ${linkDetailText()} не отвечает — выберите другой или нажмите «Подобрать»"
                        failConnect(ev.mode, msg)
                    }
                }
            }
            is VpnEvent.Error -> {
                vpnEventReceived = true
                val s = _state.value
                val m = s.busyMode ?: s.mode
                if (s.busy) {
                    failConnect(m, ev.message)
                } else {
                    log("VPN: ${ev.message}")
                    _state.update { it.copy(activeMode = null, ipText = "—", connectError = ev.message) }
                }
            }
            VpnEvent.Stopped -> {
                val s = _state.value
                val wasConnected = s.activeMode != null
                val wasBusy = s.busy
                val wasVerifying = verifying
                verifying = false
                val pending = pendingStartMode
                var errText: String? = null
                if (wasConnected) {
                    log("Отключено.")
                    errText = ""
                } else if (wasBusy && wasVerifying) {
                    errText = "VPN-ядро остановилось во время проверки связи"
                    log("Не удалось подключиться: $errText")
                } else if (wasBusy && s.busyMode != null && pending == null) {
                    errText = "VPN-ядро остановилось при запуске"
                    log("Не удалось подключиться: $errText")
                }
                _state.update {
                    it.copy(
                        activeMode = null, busy = false, busyMode = null, ipText = "—", connectingText = "",
                        connectError = errText ?: it.connectError,
                    )
                }
                if (pending != null) {
                    pendingStartMode = null
                    if (_state.value.mode == pending && !_state.value.busy) requestEnable()
                }
            }
        }
    }

    /**
     * Проверка связи в «Обходе DPI» не прошла: берём следующий лучший способ из уже проверенных
     * («Подобрать»/автопроверка) и пробуем подключиться с ним — пока реальная проверка через VPN
     * не пройдёт или не закончатся попытки (DPI_VERIFY_MAX_ATTEMPTS).
     */
    private fun tryDpiFallback(): Boolean {
        val s = _state.value
        if (s.mode != "dpi") return false
        if (dpiTriedArgs.size >= DPI_VERIFY_MAX_ATTEMPTS) return false
        val cur = currentDpi()
        val cands = s.dpiMethods.filter { m ->
            m.args !in dpiTriedArgs && m.args != cur?.args &&
                s.dpiResults[m.args]?.let { it.ok && !it.cancelled && it.total > 0 } == true
        }.sortedWith(
            compareByDescending<DpiMethod> { s.dpiResults[it.args]?.yt ?: 0 }
                .thenByDescending { s.dpiResults[it.args]?.total ?: 0 }
                .thenBy { s.dpiResults[it.args]?.ms ?: Int.MAX_VALUE }
        )
        val next = cands.firstOrNull() ?: return false
        val idx = s.dpiMethods.indexOfFirst { it.args == next.args }
        if (idx < 0) return false
        savedDpiArgs = next.args
        savedDpiName = next.name
        _state.update { it.copy(dpiSelected = idx) }
        persist()
        log("Способ «${cur?.name ?: "—"}» не прошёл проверку — пробую «${next.name}» (попытка ${dpiTriedArgs.size + 1} из $DPI_VERIFY_MAX_ATTEMPTS)…")
        verifying = false
        pendingStartMode = "dpi"
        disable()
        return true
    }

    private fun finishConnected(mode: String, knownIp: String?) {
        connectJob?.cancel()
        _state.update {
            it.copy(
                activeMode = mode, busy = false, busyMode = null, connectingText = "", ipText = knownIp ?: "—",
                connectError = "",
            )
        }
        log("Подключено: ${modeTitle(mode)}. VPN-интерфейс активен.")
        if (knownIp != null) log("Внешний IP: $knownIp") else fetchIpAsync()
    }

    private fun failConnect(mode: String, message: String) {
        log("Не удалось подключиться: $message")
        _state.update {
            it.copy(
                busy = false, busyMode = null, activeMode = null, connectingText = "", ipText = "—",
                connectError = message,
            )
        }
        pendingStartMode = null
    }

    fun onPower() {
        val s = _state.value
        if (s.busy) {
            // отмена подключения / отключение
            if (s.busyMode != null) {
                connectJob?.cancel()
                log("Отмена подключения…")
                vpnEventReceived = false
                _state.update { it.copy(busy = false, busyMode = null, activeMode = null, connectingText = "", ipText = "—", connectError = "") }
                VpnRuntime.stop()
            }
            return
        }
        if (s.activeMode != null) {
            disable()
        } else {
            _state.update { it.copy(busy = false) }
            pendingStartMode = null
            dpiTriedArgs.clear()
            requestEnable()
        }
    }

    fun disable() {
        val s = _state.value
        if (s.activeMode == null && !s.busy) return
        connectJob?.cancel()
        verifyJob?.cancel()
        verifying = false
        _state.update { it.copy(busy = true, busyMode = null, connectingText = "", checkText = "", connectError = "") }
        log("Отключение…")
        VpnRuntime.stop()
        // если сервис не запущен (например, завис) — сбросим состояние через таймаут
        scope.launch {
            delay(4000)
            if (_state.value.busy && _state.value.busyMode == null) {
                _state.update { it.copy(busy = false, activeMode = null, busyMode = null, ipText = "—") }
                val p = pendingStartMode
                pendingStartMode = null
                if (p != null && p == _state.value.mode) requestEnable()
            }
        }
    }

    private fun fetchIpAsync() {
        val modeNow = _state.value.activeMode
        scope.launch {
            val (code, body) = withContext(Dispatchers.IO) { Net.httpGet("https://api.ipify.org", 12000) }
            val ip = body.trim()
            if (code == 200 && ip.isNotEmpty() && ip.length <= 64 && _state.value.activeMode == modeNow && modeNow != null) {
                _state.update { it.copy(ipText = ip) }
                log("Внешний IP: $ip")
            }
        }
    }

    val CHECK_HOSTS = listOf(
        "YouTube" to "https://www.youtube.com/",
        "Instagram" to "https://www.instagram.com/",
        "Telegram Web" to "https://web.telegram.org/",
        "WhatsApp" to "https://web.whatsapp.com/",
        "X (Twitter)" to "https://x.com/",
        "Discord" to "https://discord.com/",
        "Medium" to "https://medium.com/",
        "ChatGPT" to "https://chatgpt.com/",
    )

    fun checkConnection() {
        val s = _state.value
        if (s.checking || s.activeMode == null || s.busy) return
        _state.update { it.copy(checking = true, checkText = "Проверка…") }
        log("Проверка доступа к сайтам через VPN…")
        checkJob?.cancel()
        checkJob = scope.launch {
            val (code, body) = withContext(Dispatchers.IO) { Net.httpGet("https://api.ipify.org", 15000) }
            val ip = if (code == 200 && body.trim().isNotEmpty()) body.trim() else "не определён"
            _state.update { it.copy(ipText = ip) }
            log("Внешний IP: $ip")
            var okCount = 0
            for ((label, url) in CHECK_HOSTS) {
                val (c, _) = withContext(Dispatchers.IO) { Net.httpGet(url, 12000) }
                val good = c in 200..499
                if (good) okCount++
                log((if (good) "[OK ] " else "[нет] ") + "$label: HTTP ${if (c == 0) "—" else c.toString()}")
            }
            _state.update { it.copy(checking = false, checkText = "Доступно $okCount из ${CHECK_HOSTS.size}") }
            log("Проверка завершена: доступно $okCount из ${CHECK_HOSTS.size}.")
        }
    }

    fun clearLog() {
        _state.update { it.copy(logLines = emptyList()) }
    }

    /** Сообщения ядра sing-box (уровни >= warn, либо все при подробном журнале). */
    fun onCoreLog(level: Int, message: String) {
        val name = when (level) {
            0 -> "panic"
            1 -> "fatal"
            2 -> "error"
            3 -> "warn"
            4 -> "info"
            5 -> "debug"
            else -> "trace"
        }
        val text = message.replace(Regex("\u001B\\[[0-9;]*m"), "").replace(Regex("\\s+"), " ").trim()
        if (text.isEmpty()) return
        log("sing-box [$name]: ${text.take(240)}")
    }

    // диалог «Добавить способ»: проверка строки без добавления
    fun validateDpiText(text: String): Pair<String?, String?> = DpiMethods.parseSharedText(text)
}
