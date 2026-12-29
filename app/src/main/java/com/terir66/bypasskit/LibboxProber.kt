package com.terir66.bypasskit

import io.nekohasekai.libbox.BridgeOptions
import io.nekohasekai.libbox.BridgeSession
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NeighborUpdateListener
import io.nekohasekai.libbox.Notification
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.PlatformUser
import io.nekohasekai.libbox.ShellSession
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import io.nekohasekai.libbox.NetworkInterface as LibboxNetworkInterface
import io.nekohasekai.libbox.NetworkInterfaceIterator

data class ProbeResult(val ok: Boolean, val kbps: Int, val err: String = "")

/** Проверка сервера (outbound) через libbox: локальный SOCKS5-вход без TUN. */
class LibboxProber : CommandServerHandler {
    companion object {
        private const val SOCKS_PORT = 18611
    }

    private val platform = object : PlatformInterface {
        override fun autoDetectInterfaceControl(fd: Int) {}
        override fun cancelNotification(identifier: String, typeID: Int) {}
        override fun checkPlatformShell() { throw UnsupportedOperationException() }
        override fun clearDNSCache() {}
        override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener?) {}
        override fun closeNeighborMonitor(listener: NeighborUpdateListener?) {}
        override fun createBridge(options: BridgeOptions): BridgeSession = throw UnsupportedOperationException()
        override fun findConnectionOwner(
            ipProtocol: Int, sourceAddress: String, sourcePort: Int, destinationAddress: String, destinationPort: Int,
        ): ConnectionOwner = ConnectionOwner()
        override fun getInterfaces(): NetworkInterfaceIterator = object : NetworkInterfaceIterator {
            override fun hasNext(): Boolean = false
            override fun next(): LibboxNetworkInterface = throw NoSuchElementException()
        }
        override fun includeAllNetworks(): Boolean = false
        override fun localDNSTransport(): LocalDNSTransport? = null
        override fun lookupSFTPServer(): String = throw UnsupportedOperationException()
        override fun lookupUser(username: String): PlatformUser = throw UnsupportedOperationException()
        override fun openShellSession(
            user: PlatformUser, command: String, environ: StringIterator, term: String, rows: Int, cols: Int,
        ): ShellSession = throw UnsupportedOperationException()
        override fun openTun(options: TunOptions): Int = throw UnsupportedOperationException("probe has no tun")
        override fun readSystemSSHHostKey(): String = throw UnsupportedOperationException()
        override fun readWIFIState(): WIFIState = WIFIState("", "")
        override fun registerMyInterface(name: String) {}
        override fun sendNotification(notification: Notification) {}
        override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener?) {}
        override fun startNeighborMonitor(listener: NeighborUpdateListener?) {}
        override fun tailscaleHostname(): String = ""
        override fun underAppStore(): Boolean = false
        override fun underNetworkExtension(): Boolean = false
        override fun usePlatformAutoDetectInterfaceControl(): Boolean = false
        override fun usePlatformBridge(): Boolean = false
        override fun usePlatformShell(): Boolean = false
    }

    private val server: CommandServer = CommandServer(this, platform).also { it.start() }

    fun test(outboundJson: String, idx: Int): ProbeResult {
        val t0 = System.currentTimeMillis()
        val cfg = ConfigBuilder.buildProbe(outboundJson, SOCKS_PORT)
        try {
            server.startOrReloadService(cfg, OverrideOptions())
        } catch (e: Exception) {
            return ProbeResult(false, 0, "config: ${(e.message ?: "ошибка").take(80)}")
        }
        val tStart = System.currentTimeMillis() - t0
        // ждём, пока SOCKS-вход поднимется
        var ready = false
        val deadline = System.currentTimeMillis() + 1500
        while (System.currentTimeMillis() < deadline) {
            if (DpiProber.portOpen(SOCKS_PORT)) {
                ready = true
                break
            }
            Thread.sleep(25)
        }
        val tPort = System.currentTimeMillis() - t0
        if (!ready) {
            android.util.Log.d("BkProbe", "idx=$idx start=${tStart}ms port=TIMEOUT(${tPort}ms)")
            return ProbeResult(false, 0, "sing-box не запустился")
        }
        val chk = Net.socksHttp(
            SOCKS_PORT, "cp.cloudflare.com", null, path = "/generate_204", useTls = false, method = "GET",
            timeoutMs = 4500, port = 80,
        )
        val tChk = System.currentTimeMillis() - t0
        if (!chk.ok || chk.code !in 200..399) {
            android.util.Log.d("BkProbe", "idx=$idx start=${tStart}ms port=${tPort}ms chk=${tChk}ms FAIL ${chk.err.ifEmpty { "HTTP ${chk.code}" }}")
            return ProbeResult(false, 0, chk.err.ifEmpty { "HTTP ${chk.code}" })
        }
        val sp = Net.socksHttp(
            SOCKS_PORT, "speed.cloudflare.com", null, path = "/__down?bytes=3000000", useTls = true, method = "GET",
            timeoutMs = 5000, readBodyBytes = 3_000_000, speedTimeoutMs = 6500,
        )
        val tSp = System.currentTimeMillis() - t0
        var kbps = 0
        if (sp.ok && sp.code in 200..399 && sp.bytes > 0 && sp.ms > 0) {
            kbps = (sp.bytes * 8 / sp.ms).toInt()
            android.util.Log.d("BkProbe", "idx=$idx start=${tStart}ms port=${tPort}ms chk=${tChk}ms sp=${tSp}ms OK ${kbps / 1000}Mbps")
        } else {
            android.util.Log.d("BkProbe", "idx=$idx start=${tStart}ms port=${tPort}ms chk=${tChk}ms sp=${tSp}ms OK-nospeed ${sp.err}")
        }
        return ProbeResult(true, kbps)
    }

    fun close() {
        runCatching { server.closeService() }
        runCatching { server.close() }
    }

    override fun connectSSHAgent(): Int = 0
    override fun getSystemProxyStatus(): SystemProxyStatus = SystemProxyStatus().apply {
        setAvailable(false); setEnabled(false)
    }
    override fun serviceReload() {}
    override fun serviceStop() {}
    override fun setSystemProxyEnabled(enabled: Boolean) {}
    override fun triggerNativeCrash() {}
    override fun writeDebugMessage(message: String) {}
}
