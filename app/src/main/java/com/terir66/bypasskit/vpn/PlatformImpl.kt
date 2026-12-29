package com.terir66.bypasskit.vpn

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.system.OsConstants
import io.nekohasekai.libbox.BridgeOptions
import io.nekohasekai.libbox.BridgeSession
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NeighborUpdateListener
import io.nekohasekai.libbox.Notification
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.PlatformUser
import io.nekohasekai.libbox.ShellSession
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import io.nekohasekai.libbox.NetworkInterface as LibboxNetworkInterface
import io.nekohasekai.libbox.NetworkInterfaceIterator
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetSocketAddress
import java.net.NetworkInterface

class StringListIterator(private val items: List<String>) : StringIterator {
    private var i = 0
    override fun hasNext(): Boolean = i < items.size
    override fun len(): Int = items.size - i
    override fun next(): String = items[i++]
}

class NetworkInterfaceListIterator(private val items: List<LibboxNetworkInterface>) : NetworkInterfaceIterator {
    private var i = 0
    override fun hasNext(): Boolean = i < items.size
    override fun next(): LibboxNetworkInterface = items[i++]
}

interface PlatformHolder {
    fun protectFd(fd: Int): Boolean
    fun openTunInternal(options: TunOptions): Int
}

/** Реализация PlatformInterface из sing-box libbox для Android VpnService. */
class PlatformImpl(private val context: Context, private val holder: PlatformHolder) : PlatformInterface {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var listener: InterfaceUpdateListener? = null
    private var callback: ConnectivityManager.NetworkCallback? = null

    private fun underlyingNetwork(): Network? {
        try {
            val active = cm.activeNetwork
            if (active != null) {
                val caps = cm.getNetworkCapabilities(active)
                if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                ) return active
            }
            for (n in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(n) ?: continue
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                ) return n
            }
        } catch (_: Exception) {
        }
        return null
    }

    private fun pushDefaultInterface() {
        val l = listener ?: return
        val net = underlyingNetwork()
        if (net == null) {
            runCatching { l.updateDefaultInterface("", -1, false, false) }
            return
        }
        val lp = cm.getLinkProperties(net)
        val name = lp?.interfaceName
        if (name.isNullOrEmpty()) {
            runCatching { l.updateDefaultInterface("", -1, false, false) }
            return
        }
        val idx = try {
            android.system.Os.if_nametoindex(name)
        } catch (e: Exception) {
            -1
        }
        if (idx <= 0) {
            runCatching { l.updateDefaultInterface("", -1, false, false) }
            return
        }
        val caps = cm.getNetworkCapabilities(net)
        val expensive = !(caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ?: true)
        runCatching { l.updateDefaultInterface(name, idx, expensive, false) }
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener?) {
        this.listener = listener
        if (callback == null) {
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    main.post { pushDefaultInterface() }
                }

                override fun onLost(network: Network) {
                    main.post { pushDefaultInterface() }
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    main.post { pushDefaultInterface() }
                }

                override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
                    main.post { pushDefaultInterface() }
                }
            }
            try {
                cm.registerNetworkCallback(
                    NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), cb
                )
                callback = cb
            } catch (_: Exception) {
            }
        }
        pushDefaultInterface()
        main.postDelayed({ pushDefaultInterface() }, 300)
        main.postDelayed({ pushDefaultInterface() }, 1000)
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener?) {
        if (this.listener === listener) this.listener = null
        callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callback = null
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        val out = ArrayList<LibboxNetworkInterface>()
        try {
            for (network in cm.allNetworks) {
                val lp = cm.getLinkProperties(network) ?: continue
                val caps = cm.getNetworkCapabilities(network) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                val name = lp.interfaceName ?: continue
                val idx = try {
                    android.system.Os.if_nametoindex(name)
                } catch (e: Exception) {
                    0
                }
                if (idx <= 0) continue
                val li = LibboxNetworkInterface()
                li.setIndex(idx)
                li.setName(name)
                val mtu = try {
                    lp.javaClass.getMethod("getMtu").invoke(lp) as? Int ?: 1500
                } catch (e: Exception) {
                    1500
                }
                li.setMTU(if (mtu > 0) mtu else 1500)
                val addrs = ArrayList<String>()
                try {
                    for (la in lp.linkAddresses) {
                        val a = la.address ?: continue
                        addrs.add("${a.hostAddress}/${la.prefixLength}")
                    }
                } catch (_: Exception) {
                }
                li.setAddresses(StringListIterator(addrs))
                li.setDNSServer(StringListIterator(lp.dnsServers.mapNotNull { it.hostAddress }))
                val gateways = lp.routes.filter { it.destination.prefixLength == 0 }
                    .mapNotNull { it.gateway }.filterNot { it.isAnyLocalAddress }.mapNotNull { it.hostAddress }
                li.setGateway(StringListIterator(gateways))
                li.setType(
                    when {
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Libbox.InterfaceTypeWIFI
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Libbox.InterfaceTypeCellular
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Libbox.InterfaceTypeEthernet
                        else -> Libbox.InterfaceTypeOther
                    }
                )
                var flags = 0
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    flags = OsConstants.IFF_UP or OsConstants.IFF_RUNNING
                }
                li.setFlags(flags)
                li.setMetered(!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
                out.add(li)
            }
        } catch (_: Exception) {
        }
        return NetworkInterfaceListIterator(out)
    }

    override fun findConnectionOwner(
        ipProtocol: Int, sourceAddress: String, sourcePort: Int, destinationAddress: String, destinationPort: Int,
    ): ConnectionOwner {
        val owner = ConnectionOwner()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val uid = cm.getConnectionOwnerUid(
                    ipProtocol,
                    InetSocketAddress(sourceAddress, sourcePort),
                    InetSocketAddress(destinationAddress, destinationPort),
                )
                if (uid != Process.INVALID_UID) {
                    val pkgs = context.packageManager.getPackagesForUid(uid)?.toList() ?: emptyList()
                    owner.setUserId(uid)
                    owner.setUserName(pkgs.firstOrNull() ?: "")
                }
            }
        } catch (_: Exception) {
        }
        return owner
    }

    override fun openTun(options: TunOptions): Int = holder.openTunInternal(options)

    override fun autoDetectInterfaceControl(fd: Int) {
        holder.protectFd(fd)
    }

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun readWIFIState(): WIFIState = WIFIState("", "")

    override fun localDNSTransport(): LocalDNSTransport? = null

    override fun registerMyInterface(name: String) {}

    override fun clearDNSCache() {}

    override fun sendNotification(notification: Notification) {}

    override fun cancelNotification(identifier: String, typeID: Int) {}

    override fun startNeighborMonitor(listener: NeighborUpdateListener?) {}

    override fun closeNeighborMonitor(listener: NeighborUpdateListener?) {}

    override fun usePlatformBridge(): Boolean = false

    override fun createBridge(options: BridgeOptions): BridgeSession {
        throw UnsupportedOperationException("bridge is not supported")
    }

    override fun usePlatformShell(): Boolean = false

    override fun checkPlatformShell() {
        throw UnsupportedOperationException("shell is not supported")
    }

    override fun openShellSession(
        user: PlatformUser, command: String, environ: StringIterator, term: String, rows: Int, cols: Int,
    ): ShellSession {
        throw UnsupportedOperationException("shell is not supported")
    }

    override fun readSystemSSHHostKey(): String {
        throw UnsupportedOperationException("ssh is not supported")
    }

    override fun lookupSFTPServer(): String {
        throw UnsupportedOperationException("sftp is not supported")
    }

    override fun lookupUser(username: String): PlatformUser {
        throw UnsupportedOperationException("users are not supported")
    }

    override fun tailscaleHostname(): String = ""

    override fun underNetworkExtension(): Boolean = false

    override fun underAppStore(): Boolean = false

    override fun includeAllNetworks(): Boolean = false

    @Suppress("unused")
    private fun pm(): PackageManager = context.packageManager
}
