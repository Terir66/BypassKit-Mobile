package com.terir66.bypasskit.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.IpPrefix
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import com.terir66.bypasskit.AppController
import com.terir66.bypasskit.MainActivity
import com.terir66.bypasskit.R
import io.nekohasekai.libbox.CommandClient
import io.nekohasekai.libbox.CommandClientHandler
import io.nekohasekai.libbox.CommandClientOptions
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.ConnectionEvents
import io.nekohasekai.libbox.LogIterator
import io.nekohasekai.libbox.OutboundGroupItemIterator
import io.nekohasekai.libbox.OutboundGroupIterator
import io.nekohasekai.libbox.StatusMessage
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Notification as LibboxNotification
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import java.io.File
import java.net.InetAddress
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

sealed class VpnEvent {
    data class Connected(val mode: String) : VpnEvent()
    data class Error(val message: String) : VpnEvent()
    object Stopped : VpnEvent()
}

/** Мост между UI-контроллером и VpnService (оба в одном процессе). */
object VpnRuntime {
    @Volatile
    var service: BoxVpnService? = null

    @Volatile
    var listener: ((VpnEvent) -> Unit)? = null

    fun emit(event: VpnEvent) {
        listener?.invoke(event)
    }

    fun start(context: Context, mode: String, configJson: String, dpiArgs: String?, dpiPort: Int, protectPath: String?) {
        val intent = Intent(context, BoxVpnService::class.java).apply {
            action = BoxVpnService.ACTION_START
            putExtra(BoxVpnService.EXTRA_MODE, mode)
            putExtra(BoxVpnService.EXTRA_CONFIG, configJson)
            putExtra(BoxVpnService.EXTRA_DPI_ARGS, dpiArgs ?: "")
            putExtra(BoxVpnService.EXTRA_DPI_PORT, dpiPort)
            putExtra(BoxVpnService.EXTRA_PROTECT_PATH, protectPath ?: "")
        }
        context.startForegroundService(intent)
    }

    fun stop() {
        service?.requestStop()
    }
}

class BoxVpnService : VpnService() {
    companion object {
        const val ACTION_START = "com.terir66.bypasskit.action.START"
        const val ACTION_STOP = "com.terir66.bypasskit.action.STOP"
        const val EXTRA_MODE = "mode"
        const val EXTRA_CONFIG = "config"
        const val EXTRA_DPI_ARGS = "dpi_args"
        const val EXTRA_DPI_PORT = "dpi_port"
        const val EXTRA_PROTECT_PATH = "protect_path"
        private const val TAG = "BoxVpnService"
        private const val CHANNEL_ID = "bypasskit_vpn"
        private const val NOTIF_ID = 1001
    }

    private var engine: VpnEngine? = null
    private var mode: String = ""
    private var tunPfd: ParcelFileDescriptor? = null

    /** Создаёт VPN-интерфейс по параметрам TUN от libbox и возвращает fd для sing-box. */
    fun establishTun(options: TunOptions): Int {
        try {
            return establishTunInternal(options)
        } catch (e: Throwable) {
            val detail = "${e.javaClass.simpleName}: ${e.message ?: "ошибка"}"
            Log.e(TAG, "establishTun failed: $detail", e)
            throw IllegalStateException("TUN: $detail", e)
        }
    }

    private fun establishTunInternal(options: TunOptions): Int {
        if (prepare(this) != null) error("нет разрешения VPN — подтвердите запрос системы заново")
        val builder = Builder()
            .setSession("BypassKit")
            .setMtu(options.mtu)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setMetered(false)
        val inet4 = options.inet4Address
        var has4 = false
        while (inet4.hasNext()) {
            val a = inet4.next()
            builder.addAddress(a.address(), a.prefix())
            has4 = true
        }
        val inet6 = options.inet6Address
        var has6 = false
        while (inet6.hasNext()) {
            val a = inet6.next()
            builder.addAddress(a.address(), a.prefix())
            has6 = true
        }
        if (options.autoRoute) {
            val dnsMode = options.dnsMode
            if (dnsMode == null || dnsMode.value != Libbox.DNSModeDisabled) {
                val dns = options.dnsServerAddress
                if (dns != null) {
                    while (dns.hasNext()) {
                        runCatching { builder.addDnsServer(dns.next()) }
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                var any4 = false
                val routes4 = options.inet4RouteAddress
                if (routes4 != null) {
                    while (routes4.hasNext()) {
                        val r = routes4.next()
                        builder.addRoute(IpPrefix(InetAddress.getByName(r.address()), r.prefix()))
                        any4 = true
                    }
                }
                if (!any4 && has4) builder.addRoute("0.0.0.0", 0)
                var any6 = false
                val routes6 = options.inet6RouteAddress
                if (routes6 != null) {
                    while (routes6.hasNext()) {
                        val r = routes6.next()
                        builder.addRoute(IpPrefix(InetAddress.getByName(r.address()), r.prefix()))
                        any6 = true
                    }
                }
                if (!any6 && has6) builder.addRoute("::", 0)
                val excl4 = options.inet4RouteExcludeAddress
                if (excl4 != null) while (excl4.hasNext()) {
                    val r = excl4.next()
                    runCatching { builder.excludeRoute(IpPrefix(InetAddress.getByName(r.address()), r.prefix())) }
                }
                val excl6 = options.inet6RouteExcludeAddress
                if (excl6 != null) while (excl6.hasNext()) {
                    val r = excl6.next()
                    runCatching { builder.excludeRoute(IpPrefix(InetAddress.getByName(r.address()), r.prefix())) }
                }
            } else {
                var any4 = false
                val ranges4 = options.inet4RouteRange
                if (ranges4 != null) {
                    while (ranges4.hasNext()) {
                        val r = ranges4.next()
                        builder.addRoute(r.address(), r.prefix())
                        any4 = true
                    }
                }
                if (!any4 && has4) builder.addRoute("0.0.0.0", 0)
                val ranges6 = options.inet6RouteRange
                if (ranges6 != null) while (ranges6.hasNext()) {
                    val r = ranges6.next()
                    builder.addRoute(r.address(), r.prefix())
                }
            }
        }
        val established = builder.establish() ?: error("VpnService.Builder.establish() вернул null (VPN-разрешение отозвано?)")
        tunPfd = established
        return established.fd
    }

    fun closeTun() {
        runCatching { tunPfd?.close() }
        tunPfd = null
    }

    override fun onCreate() {
        super.onCreate()
        VpnRuntime.service = this
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                requestStop()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                mode = intent.getStringExtra(EXTRA_MODE) ?: "link"
                val config = intent.getStringExtra(EXTRA_CONFIG) ?: ""
                val dpiArgs = intent.getStringExtra(EXTRA_DPI_ARGS)?.takeIf { it.isNotEmpty() }
                val dpiPort = intent.getIntExtra(EXTRA_DPI_PORT, 1088)
                val protectPath = intent.getStringExtra(EXTRA_PROTECT_PATH)?.takeIf { it.isNotEmpty() }
                try {
                    startForegroundCompat(modeTitle(mode))
                } catch (e: Throwable) {
                    Log.e(TAG, "startForeground failed", e)
                    VpnRuntime.emit(VpnEvent.Error("не удалось запустить foreground-сервис: ${e.javaClass.simpleName}: ${e.message ?: ""}".take(180)))
                    runCatching { stopSelf() }
                    return START_NOT_STICKY
                }
                if (engine != null) {
                    engine?.stop(notify = false)
                    engine = null
                }
                val eng = VpnEngine(this, config, mode, dpiArgs, dpiPort, protectPath)
                engine = eng
                eng.startAsync()
                return START_NOT_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    private fun modeTitle(m: String): String = when (m) {
        "dpi" -> "Обход DPI"
        "cf" -> "Cloudflare Workers"
        "tor" -> "Tor Snowflake"
        else -> "Свой сервер"
    }

    @Synchronized
    fun requestStop() {
        val eng = engine
        engine = null
        Thread {
            runCatching { eng?.stop() }
            // если сервис успели переиспользовать для нового подключения (переключение режима),
            // не останавливаем его: новый движок уже работает в этом же экземпляре
            val stillStopped = synchronized(this@BoxVpnService) { engine == null }
            if (stillStopped) {
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                runCatching { stopSelf() }
            }
        }.start()
    }

    override fun onRevoke() {
        Log.i(TAG, "VPN revoked")
        requestStop()
        super.onRevoke()
    }

    override fun onDestroy() {
        val eng = engine
        engine = null
        runCatching { eng?.stop(notify = false) }
        if (VpnRuntime.service === this) VpnRuntime.service = null
        // Stopped от обычной остановки уже отправил сам движок; здесь — только если сервис
        // уничтожили с живым движком (например, отзыв разрешения VPN системой)
        if (eng != null) VpnRuntime.emit(VpnEvent.Stopped)
        super.onDestroy()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(CHANNEL_ID, "VPN", NotificationManager.IMPORTANCE_LOW)
        ch.description = "Состояние VPN-подключения BypassKit"
        ch.setShowBadge(false)
        nm.createNotificationChannel(ch)
    }

    private fun startForegroundCompat(text: String) {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif: Notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("BypassKit")
            .setContentText("$text · подключено")
            .setSmallIcon(R.drawable.ic_stat_vpn)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    /** Движок: libbox CommandServer + PlatformInterface; для DPI — ещё protect-сервер и процесс libciadpi.so. */
    class VpnEngine(
        private val service: BoxVpnService,
        private val configJson: String,
        private val mode: String,
        private val dpiArgs: String?,
        private val dpiPort: Int,
        private val protectPath: String?,
    ) : CommandServerHandler, PlatformHolder {
        private val platform = PlatformImpl(service, this)
        @Volatile private var server: CommandServer? = null
        @Volatile private var logClient: CommandClient? = null
        private val logHandler = object : CommandClientHandler {
            override fun connected() {}
            override fun disconnected(message: String?) {}
            override fun clearLogs() {}
            override fun initializeClashMode(modeList: StringIterator?, currentMode: String?) {}
            override fun setDefaultLogLevel(level: Int) {}
            override fun updateClashMode(newMode: String?) {}
            override fun writeConnectionEvents(events: ConnectionEvents?) {}
            override fun writeGroups(message: OutboundGroupIterator?) {}
            override fun writeOutbounds(message: OutboundGroupItemIterator?) {}
            override fun writeStatus(message: StatusMessage?) {}
            override fun writeLogs(messageList: LogIterator) {
                try {
                    val verbose = com.terir66.bypasskit.AppController.state.value.verboseLog
                    while (messageList.hasNext()) {
                        val e = messageList.next()
                        val msg = e.message ?: ""
                        // уровни sing-box: 0 panic, 1 fatal, 2 error, 3 warn, 4 info, 5 debug, 6 trace
                        val important = e.level <= 2
                        if (important || (verbose && e.level <= 4)) {
                            Log.i("BkCore", "[${e.level}] $msg")
                            com.terir66.bypasskit.AppController.onCoreLog(e.level, msg)
                        }
                    }
                } catch (ex: Throwable) {
                    Log.w(TAG, "writeLogs failed", ex)
                }
            }
        }
        @Volatile private var byeDpi: Process? = null
        @Volatile private var protectStarted = false
        @Volatile private var stopped = false
        private val exec = Executors.newSingleThreadExecutor()

        fun startAsync() {
            exec.execute {
                try {
                    startBlocking()
                } catch (e: Throwable) {
                    Log.e(TAG, "engine start failed", e)
                    fail("${e.javaClass.simpleName}: ${e.message ?: "ошибка запуска"}".take(220))
                }
            }
        }

        private fun stage(text: String) {
            Log.i(TAG, text)
            runCatching { com.terir66.bypasskit.AppController.onEngineLog(text) }
        }

        private fun tailOf(file: File, lines: Int): String {
            return try {
                if (!file.isFile) return ""
                val all = file.readLines().filter { it.isNotBlank() }
                all.takeLast(lines).joinToString(" | ").replace(Regex("\\s+"), " ").take(140)
            } catch (e: Throwable) {
                ""
            }
        }

        private fun startBlocking() {
            if (dpiArgs != null) {
                val path = protectPath
                if (path != null) {
                    val ok = try {
                        ProtectServer.nativeStart(service, path)
                    } catch (e: Throwable) {
                        Log.e(TAG, "protect server load failed", e)
                        fail("protect-сервер: ${e.javaClass.simpleName}: ${e.message ?: "ошибка"}".take(200))
                        return
                    }
                    if (ok) protectStarted = true else stage("VPN: protect-сервер не запустился ($path)")
                }
                Log.i(TAG, "protect server started=$protectStarted path=$path")
                val exe = File(service.applicationInfo.nativeLibraryDir, "libciadpi.so")
                if (!exe.isFile) {
                    fail("не найден libciadpi.so (${exe.absolutePath})")
                    return
                }
                val toks = com.terir66.bypasskit.DpiMethods.splitArgs(dpiArgs) ?: emptyList()
                val cmd = ArrayList<String>()
                cmd.add(exe.absolutePath)
                cmd.addAll(listOf("-i", "127.0.0.1", "-p", dpiPort.toString()))
                if (path != null) cmd.addAll(listOf("-P", path))
                cmd.addAll(toks)
                val logFile = File(service.filesDir, "byedpi.log")
                val pb = ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(logFile))
                val p = try {
                    pb.start()
                } catch (e: Throwable) {
                    fail("ByeDPI не запустился: ${e.javaClass.simpleName}: ${e.message ?: ""}".take(200))
                    return
                }
                byeDpi = p
                var ready = false
                val deadline = System.currentTimeMillis() + 3000
                while (System.currentTimeMillis() < deadline) {
                    if (!p.isAlive) break
                    if (com.terir66.bypasskit.DpiProber.portOpen(dpiPort)) {
                        ready = true
                        break
                    }
                    Thread.sleep(40)
                }
                if (!ready) {
                    val code = if (!p.isAlive) " (код ${runCatching { p.exitValue() }.getOrNull()})" else ""
                    val tail = tailOf(logFile, 2)
                    fail("ByeDPI не запустился$code${if (tail.isNotEmpty()) ": $tail" else ""}".take(240))
                    return
                }
                stage("VPN: ByeDPI запущен (127.0.0.1:$dpiPort)")
            }
            stage("VPN: запуск ядра sing-box…")
            val cs = CommandServer(this, platform)
            try {
                cs.start()
            } catch (e: Throwable) {
                runCatching { cs.closeService() }
                fail("sing-box: ${e.javaClass.simpleName}: ${e.message ?: "ошибка запуска"}".take(220))
                return
            }
            server = cs
            try {
                cs.startOrReloadService(configJson, OverrideOptions())
            } catch (e: Throwable) {
                Log.e(TAG, "startOrReloadService failed", e)
                fail("sing-box: ${e.message ?: "ошибка конфигурации"}".take(240))
                return
            }
            try {
                val opt = CommandClientOptions()
                opt.addCommand(Libbox.CommandLog)
                opt.setStatusInterval(0L)
                val lc = CommandClient(logHandler, opt)
                lc.connect()
                logClient = lc
            } catch (e: Throwable) {
                Log.w(TAG, "log client failed: ${e.message}")
            }
            stage("VPN: ядро sing-box запущено")
            Log.i(TAG, "service started mode=$mode stopped=$stopped")
            if (stopped) return
            VpnRuntime.emit(VpnEvent.Connected(mode))
        }

        private fun fail(message: String) {
            if (stopped) return
            stopped = true
            runCatching { stopInternal() }
            VpnRuntime.emit(VpnEvent.Error(message))
            runCatching { service.requestStop() }
        }

        fun stop(notify: Boolean = true) {
            if (stopped) {
                runCatching { stopInternal() }
                return
            }
            stopped = true
            exec.execute {
                runCatching { stopInternal() }
                if (notify) VpnRuntime.emit(VpnEvent.Stopped)
            }
        }

        private fun stopInternal() {
            val lc = logClient
            logClient = null
            if (lc != null) {
                runCatching { lc.disconnect() }
            }
            val cs = server
            server = null
            if (cs != null) {
                runCatching { cs.closeService() }
                runCatching { cs.close() }
            }
            runCatching { service.closeTun() }
            val p = byeDpi
            byeDpi = null
            if (p != null && p.isAlive) {
                runCatching { p.destroy() }
                runCatching { p.waitFor(600, TimeUnit.MILLISECONDS) }
                if (p.isAlive) runCatching { p.destroyForcibly() }
            }
            if (protectStarted) {
                protectStarted = false
                runCatching { ProtectServer.nativeStop() }
            }
        }

        // -------- PlatformHolder
        override fun protectFd(fd: Int): Boolean = try {
            service.protect(fd)
        } catch (e: Exception) {
            false
        }

        override fun openTunInternal(options: TunOptions): Int = service.establishTun(options)

        private fun hasInet4(options: TunOptions): Boolean = options.inet4Address?.hasNext() ?: false
        private fun hasInet6(options: TunOptions): Boolean = options.inet6Address?.hasNext() ?: false

        // -------- CommandServerHandler
        override fun serviceReload() {}

        override fun serviceStop() {
            Log.w(TAG, "libbox requested serviceStop (mode=$mode)")
            if (!stopped) {
                stopped = true
                runCatching { stopInternal() }
                VpnRuntime.emit(VpnEvent.Error("VPN-ядро остановило соединение"))
            }
            runCatching { service.requestStop() }
        }

        override fun getSystemProxyStatus(): SystemProxyStatus = SystemProxyStatus().apply {
            setAvailable(false)
            setEnabled(false)
        }

        override fun setSystemProxyEnabled(enabled: Boolean) {}

        override fun connectSSHAgent(): Int = throw UnsupportedOperationException("ssh agent is not supported")

        override fun triggerNativeCrash() {}

        override fun writeDebugMessage(message: String) {
            Log.d(TAG, message)
        }
    }
}
