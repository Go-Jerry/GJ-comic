package com.gcomic.app.data.online

import android.util.Log
import okhttp3.Dns
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/**
 * 哔咔（picacomic.com）域名解析兜底。
 *
 * 背景：官方 API 域 `picaapi.picacomic.com` 与本机 DNS 给出的地址不通（TCP 443 直接超时），
 * 但该站在 Cloudflare 上的节点实际可用 —— 2026-12-02 实测：用 Cloudflare 节点 IP + 原域作为
 * SNI 请求 `/auth/sign-in` 可正常拿到 token，说明卡点只在「解析到的 IP 不可达」，不在站点本身。
 *
 * 策略（不改变任何证书校验语义：SNI 仍是原始域名）：
 * 1. 只接管 [suffixes] 命中的域名，其余一律走系统解析，避免影响其它图源；
 * 2. 系统解析结果里只要有一个 IP 的 443 能连通，就照用系统结果；
 * 3. 全都不通时改用 [fallbackIps] 里已验证连通的节点 IP；
 * 4. 结果缓存 [ttlMs]，避免每次请求都做连通性探测。
 */
object PicaDns : Dns {

    private const val TAG = "PicaDns"
    private const val TTL_MS = 10 * 60 * 1000L
    private const val PROBE_TIMEOUT_MS = 900

    /** 需要接管解析的域名后缀（API 与图片 CDN 都在同一套 Cloudflare 节点上） */
    private val suffixes = listOf("picacomic.com")

    /** Cloudflare 上该站的可用节点（2026-12-02 实测可连） */
    private val fallbackIps = listOf("104.20.42.9", "172.66.173.71", "104.20.43.9")

    private val cache = ConcurrentHashMap<String, Pair<List<InetAddress>, Long>>()

    override fun lookup(hostname: String): List<InetAddress> {
        val host = hostname.lowercase()
        if (suffixes.none { host == it || host.endsWith(".$it") }) return Dns.SYSTEM.lookup(hostname)
        cache[hostname]?.let { (addrs, at) ->
            if (System.currentTimeMillis() - at < TTL_MS && addrs.isNotEmpty()) return addrs
        }
        val resolved = runCatching { resolve(hostname) }.getOrElse { Dns.SYSTEM.lookup(hostname) }
        if (resolved.isNotEmpty()) cache[hostname] = resolved to System.currentTimeMillis()
        return resolved
    }

    private fun resolve(hostname: String): List<InetAddress> {
        val system = Dns.SYSTEM.lookup(hostname)
        if (system.any { reachable(it.hostAddress) }) return system
        val hit = fallbackIps.firstOrNull { reachable(it) }
        if (hit == null) {
            Log.w(TAG, "$hostname 系统解析与备用节点都连不上，沿用系统结果")
            return system
        }
        Log.i(TAG, "$hostname 系统解析 ${system.joinToString { it.hostAddress }} 不可达，改用 $hit")
        return listOfNotNull(runCatching { InetAddress.getByName(hit) }.getOrNull())
    }

    private fun reachable(ip: String): Boolean = runCatching {
        Socket().use { socket -> socket.connect(InetSocketAddress(ip, 443), PROBE_TIMEOUT_MS) }
        true
    }.getOrDefault(false)
}
