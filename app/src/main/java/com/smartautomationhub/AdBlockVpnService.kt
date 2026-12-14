package com.smartautomationhub

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.net.VpnService
import android.content.Intent
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentHashMap

class AdBlockVpnService : VpnService() {
    @Volatile private var running = false
    private var tunnel: ParcelFileDescriptor? = null
    private var worker: Thread? = null
    private val channel = "hub_adblock_vpn"
    private val blocked = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adsafeprotected.com", "amazon-adsystem.com",
        "adservice.google.com", "adnxs.com", "adsystem.com", "adform.net", "adroll.com",
        "taboola.com", "outbrain.com", "scorecardresearch.com", "app-measurement.com",
        "analytics.google.com", "google-analytics.com", "pixel.facebook.com", "connect.facebook.net",
        "branch.io", "adjust.com", "appsflyer.com", "kochava.com", "singular.net",
        "unityads.unity3d.com", "vungle.com", "applovin.com", "ironsrc.com", "inmobi.com",
        "chartboost.com", "mintegral.com", "tapjoy.com", "startappservice.com", "fyber.com",
        "criteo.com", "criteo.net", "adsrvr.org", "revcontent.com", "mgid.com", "zemanta.com",
        "smartadserver.com", "rubiconproject.com", "openx.net", "pubmatic.com", "sharethrough.com",
        "triplelift.com", "indexexchange.com", "casalemedia.com", "33across.com", "sovrn.com",
        "ad-delivery.net", "adserver.com", "adserver.org", "adtech.de", "adtechus.com",
        "advertising.com", "adnxs-simple.com", "adsafeprotected.com", "adsymptotic.com",
        "contextweb.com", " lijit.com", "media.net", "moatads.com", " monetate.net",
        "yieldmo.com", "yieldmanager.com", "zemanta.com", "zedo.com", "zedo.net",
        "lijit.com", "advertising.com", "quantserve.com", "hotjar.com", "mouseflow.com",
        "fullstory.com", "analytics.tiktok.com", "ads.tiktok.com", "ads-twitter.com",
        "ads.linkedin.com", "ads.snapchat.com", "snapads.com", "stats.g.doubleclick.net",
        "pagead2.googlesyndication.com", "tpc.googlesyndication.com", "googleads.g.doubleclick.net",
        "securepubads.g.doubleclick.net", "ad.doubleclick.net", "adclick.g.doubleclick.net"
    )
    @Volatile private var allowlist: Set<String> = emptySet()
    @Volatile private var remoteBlocked: Set<String> = emptySet()
    private val blockedCounter = AtomicInteger(0)
    private data class CachedDnsResponse(val bytes: ByteArray, val expiresAt: Long)
    private val dnsCache = ConcurrentHashMap<String, CachedDnsResponse>()
    @Volatile private var lastStatsPersistAt = 0L
    // Remember the resolver that last answered successfully to avoid repeated timeouts on this network.
    @Volatile private var preferredDnsServer = "1.1.1.1"

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopVpn(); return START_NOT_STICKY }
        if (!running) startVpn()
        return START_STICKY
    }

    private fun startVpn() {
        allowlist = getSharedPreferences("hub_adblock", MODE_PRIVATE)
            .getStringSet("allowlist", emptySet())?.map { it.lowercase().trim().removePrefix("*.") }?.toSet() ?: emptySet()
        blockedCounter.set(getSharedPreferences("hub_adblock_stats", MODE_PRIVATE).getInt("blocked_count", 0))
        val stats = getSharedPreferences("hub_adblock_stats", MODE_PRIVATE)
        remoteBlocked = stats.getString("remote_domains", "")?.split('\n')
            ?.filter { it.isNotBlank() }?.toSet() ?: emptySet()

        createChannel()
        val stop = PendingIntent.getService(this, 91, Intent(this, AdBlockVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Smart Hub Ad Blocker")
            .setContentText("DNS ad and tracker filtering is active")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stop)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(91, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else startForeground(91, notification)

        running = true
        worker = Thread {
            refreshRemoteBlocklist()
            if (!running) return@Thread
            try {
                val fd = Builder()
                    .setSession("Smart Hub DNS Filter")
                    .setMtu(1500)
                    .addAddress("10.88.0.2", 32)
                    .addDnsServer("10.88.0.1")
                    .addRoute("10.88.0.1", 32)
                    // IPv6 DNS endpoint: allows Android devices and apps preferring IPv6 DNS to use the filter too.
                    .addAddress("fd88:88::2", 128)
                    .addDnsServer("fd88:88::1")
                    .addRoute("fd88:88::1", 128)
                    .establish() ?: throw IllegalStateException("VPN permission not granted")
                tunnel = fd
                if (running) processPackets(fd)
            } catch (_: Exception) {
                if (running) stopVpn()
            }
        }.also { it.name = "HubDnsFilter"; it.start() }
    }

    /** Refresh a maintained hosts list before establishing the VPN; cached data remains as fallback. */
    private fun refreshRemoteBlocklist() {
        val stats = getSharedPreferences("hub_adblock_stats", MODE_PRIVATE)
        val lastUpdated = stats.getLong("blocklist_updated_at", 0L)
        if (System.currentTimeMillis() - lastUpdated < 24L * 60L * 60L * 1000L) return

        var connection: java.net.HttpURLConnection? = null
        try {
            connection = (java.net.URL("https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts").openConnection()
                as java.net.HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 12000
                requestMethod = "GET"
            }
            if (connection.responseCode !in 200..299) return
            val domains = linkedSetOf<String>()
            connection.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    if (domains.size < 25000) {
                        val parts = line.trim().split(Regex("\\s+"))
                        if (parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1")) {
                            val host = parts[1].lowercase().trimEnd('.')
                            if (host.contains(".") && host != "localhost" && !host.endsWith(".local") &&
                                host.length <= 253 && host.all { ch -> ch.isLetterOrDigit() || ch == '.' || ch == '-' }) {
                                domains.add(host)
                            }
                        }
                    }
                }
            }
            if (domains.isNotEmpty()) {
                remoteBlocked = domains
                getSharedPreferences("hub_adblock_stats", MODE_PRIVATE).edit()
                    .putString("remote_domains", domains.joinToString("\n"))
                    .putLong("blocklist_updated_at", System.currentTimeMillis())
                    .apply()
            }
        } catch (_: Exception) {
            // Keep the cached and built-in lists if the network is unavailable.
        } finally {
            connection?.disconnect()
        }
    }

    private fun processPackets(fd: ParcelFileDescriptor) {
        val input = FileInputStream(fd.fileDescriptor)
        val output = FileOutputStream(fd.fileDescriptor)
        val packet = ByteArray(32767)
        while (running) {
            try {
                val n = input.read(packet)
                if (n <= 0) continue
                val response = handleDnsPacket(packet, n) ?: continue
                output.write(response)
            } catch (_: java.io.IOException) {
                // A closed/broken TUN descriptor must not spin in a tight loop and drain the battery.
                if (running) stopVpn()
                break
            } catch (_: Exception) {
                // Ignore a malformed individual packet; the next packet can still be processed.
                continue
            }
        }
    }

    private fun handleDnsPacket(data: ByteArray, length: Int): ByteArray? {
        if (length < 28) return null
        val version = (data[0].toInt() ushr 4) and 0x0f
        val isV4 = version == 4
        val isV6 = version == 6
        if (!isV4 && !isV6) return null

        val ipHeaderLength: Int
        val sourceIp: ByteArray
        val destIp: ByteArray
        val sourcePort: Int
        val udpLength: Int
        if (isV4) {
            ipHeaderLength = (data[0].toInt() and 0x0f) * 4
            if (ipHeaderLength < 20 || length < ipHeaderLength + 8 ||
                (data[9].toInt() and 0xff) != 17) return null
            sourceIp = data.copyOfRange(12, 16)
            destIp = data.copyOfRange(16, 20)
            val udp = ByteBuffer.wrap(data, ipHeaderLength, length - ipHeaderLength).order(ByteOrder.BIG_ENDIAN)
            sourcePort = udp.short.toInt() and 0xffff
            val destPort = udp.short.toInt() and 0xffff
            udpLength = udp.short.toInt() and 0xffff
            if (destPort != 53 || udpLength < 20 || length < ipHeaderLength + udpLength) return null
        } else {
            // Handle ordinary IPv6 UDP DNS packets. Extension-header chains and TCP DNS are not
            // intercepted here; they are deliberately left untouched rather than misparsed.
            ipHeaderLength = 40
            if (length < 48 || (data[6].toInt() and 0xff) != 17) return null
            sourceIp = data.copyOfRange(8, 24)
            destIp = data.copyOfRange(24, 40)
            val udp = ByteBuffer.wrap(data, 40, length - 40).order(ByteOrder.BIG_ENDIAN)
            sourcePort = udp.short.toInt() and 0xffff
            val destPort = udp.short.toInt() and 0xffff
            udpLength = udp.short.toInt() and 0xffff
            if (destPort != 53 || udpLength < 20 || length < 40 + udpLength) return null
        }

        val dns = data.copyOfRange(ipHeaderLength + 8, ipHeaderLength + udpLength)
        val domain = readQuestionName(dns) ?: return null
        val isAllowed = matchesDomain(domain, allowlist)
        val isBlocked = !isAllowed && (matchesDomain(domain, blocked) || matchesDomain(domain, remoteBlocked))
        if (isBlocked) {
            blockedCounter.incrementAndGet()
            persistStatsIfDue()
        }
        val cacheKey = domain + ":" + dns.copyOfRange(2, dns.size).contentToString()
        val now = System.currentTimeMillis()
        val cached = dnsCache[cacheKey]
        val dnsResponse = if (cached != null && cached.expiresAt > now) {
            cached.bytes.copyOf().also {
                it[0] = dns[0]
                it[1] = dns[1]
            }
        } else {
            val fresh = if (isBlocked) makeBlockedResponse(dns) else queryUpstream(dns) ?: return null
            if (dnsCache.size >= 2048) {
                dnsCache.entries.removeIf { it.value.expiresAt <= now }
                if (dnsCache.size >= 2048) dnsCache.keys.take(512).forEach { dnsCache.remove(it) }
            }
            dnsCache[cacheKey] = CachedDnsResponse(fresh.copyOf(), now + 60_000L)
            fresh
        }
        return if (isV4) {
            wrapUdp(sourceIp = destIp, destIp = sourceIp, sourcePort = 53, destPort = sourcePort, payload = dnsResponse)
        } else {
            wrapUdpV6(sourceIp = destIp, destIp = sourceIp, sourcePort = 53, destPort = sourcePort, payload = dnsResponse)
        }
    }

    private fun matchesDomain(domain: String, domains: Set<String>): Boolean {
        var candidate = domain
        while (candidate.isNotEmpty()) {
            if (domains.contains(candidate)) return true
            val dot = candidate.indexOf('.')
            if (dot < 0) return false
            candidate = candidate.substring(dot + 1)
        }
        return false
    }

    private fun readQuestionName(dns: ByteArray): String? {
        if (dns.size < 17) return null
        var p = 12
        val labels = mutableListOf<String>()
        while (p < dns.size) {
            val size = dns[p++].toInt() and 0xff
            if (size == 0) break
            if ((size and 0xC0) != 0 || size > 63 || p + size > dns.size) return null
            labels += String(dns, p, size, Charsets.US_ASCII).lowercase()
            p += size
        }
        if (labels.isEmpty() || p + 4 > dns.size) return null
        return labels.joinToString(".")
    }

    private fun makeBlockedResponse(query: ByteArray): ByteArray {
        val response = query.copyOf()
        val flags = ((query[2].toInt() and 0x01) shl 8) or (query[3].toInt() and 0xff)
        val newFlags = (flags or 0x8000 or 0x0080) and 0xfffc or 0x0003
        response[2] = (newFlags shr 8).toByte()
        response[3] = newFlags.toByte()
        response[6] = 0; response[7] = 0
        response[8] = 0; response[9] = 0
        response[10] = 0; response[11] = 0
        return response
    }

    private fun queryUpstream(query: ByteArray): ByteArray? {
        // Prefer the last resolver that succeeded on this network. Keep independent
        // fallback resolvers so DNS continues to work when a provider is unreachable.
        val fallbackServers = listOf("1.1.1.1", "1.0.0.1", "8.8.8.8", "8.8.4.4", "9.9.9.9")
        val servers = (listOf(preferredDnsServer) + fallbackServers).distinct()
        for (address in servers) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket()
                if (!protect(socket)) continue
                socket.soTimeout = 1500
                val server = InetAddress.getByName(address)
                socket.send(DatagramPacket(query, query.size, server, 53))
                val buffer = ByteArray(4096)
                val reply = DatagramPacket(buffer, buffer.size)
                socket.receive(reply)
                if (reply.length >= 12) {
                    preferredDnsServer = address
                    return buffer.copyOf(reply.length)
                }
            } catch (_: Exception) {
                // Try the next resolver rather than dropping the DNS request immediately.
            } finally {
                socket?.close()
            }
        }
        return null
    }

    private fun wrapUdp(sourceIp: ByteArray, destIp: ByteArray, sourcePort: Int, destPort: Int, payload: ByteArray): ByteArray {
        val udpLength = 8 + payload.size
        val total = 20 + udpLength
        val out = ByteBuffer.allocate(total).order(ByteOrder.BIG_ENDIAN)
        out.put(0x45.toByte()); out.put(0.toByte()); out.putShort(total.toShort())
        out.putShort(0.toShort()); out.putShort(0x4000.toShort()); out.put(64.toByte()); out.put(17.toByte())
        out.putShort(0.toShort()); out.put(sourceIp); out.put(destIp)
        val ipChecksum = checksum(out.array(), 0, 20)
        out.putShort(10, ipChecksum.toShort())
        out.position(20)
        out.putShort(sourcePort.toShort()); out.putShort(destPort.toShort()); out.putShort(udpLength.toShort()); out.putShort(0.toShort())
        out.put(payload)
        return out.array()
    }

    /** Build an IPv6 UDP response with the mandatory UDP pseudo-header checksum. */
    private fun wrapUdpV6(sourceIp: ByteArray, destIp: ByteArray, sourcePort: Int, destPort: Int, payload: ByteArray): ByteArray {
        val udpLength = 8 + payload.size
        val out = ByteBuffer.allocate(40 + udpLength).order(ByteOrder.BIG_ENDIAN)
        out.putInt(0x60000000)
        out.putShort(udpLength.toShort())
        out.put(17.toByte()) // UDP; no IPv6 extension headers in this response
        out.put(64.toByte())
        out.put(sourceIp)
        out.put(destIp)
        val udpStart = 40
        out.putShort(sourcePort.toShort())
        out.putShort(destPort.toShort())
        out.putShort(udpLength.toShort())
        out.putShort(0)
        out.put(payload)

        val pseudo = ByteBuffer.allocate(40 + udpLength).order(ByteOrder.BIG_ENDIAN)
        pseudo.put(sourceIp)
        pseudo.put(destIp)
        pseudo.putInt(udpLength)
        pseudo.put(byteArrayOf(0, 0, 0, 17))
        pseudo.put(out.array(), udpStart, udpLength)
        var udpChecksum = checksum(pseudo.array(), 0, pseudo.capacity())
        if (udpChecksum == 0) udpChecksum = 0xffff
        out.putShort(udpStart + 6, udpChecksum.toShort())
        return out.array()
    }

    private fun checksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        while (i < offset + length) {
            val high = data[i].toInt() and 0xff
            val low = if (i + 1 < offset + length) data[i + 1].toInt() and 0xff else 0
            sum += (high shl 8) or low
            i += 2
        }
        while ((sum shr 16) != 0L) sum = (sum and 0xffff) + (sum shr 16)
        return sum.inv().toInt() and 0xffff
    }

    private fun stopVpn() {
        running = false
        persistStatsIfDue(force = true)
        dnsCache.clear()
        try { tunnel?.close() } catch (_: Exception) { }
        tunnel = null
        worker = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun persistStatsIfDue(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (force || now - lastStatsPersistAt >= 30_000L) {
            getSharedPreferences("hub_adblock_stats", MODE_PRIVATE).edit()
                .putInt("blocked_count", blockedCounter.get())
                .apply()
            lastStatsPersistAt = now
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(channel, "Ad blocker VPN", NotificationManager.IMPORTANCE_LOW))
        }
    }

    override fun onRevoke() { stopVpn(); super.onRevoke() }
    override fun onDestroy() { stopVpn(); super.onDestroy() }

    companion object {
        const val ACTION_START = "com.smartautomationhub.ADBLOCK_START"
        const val ACTION_STOP = "com.smartautomationhub.ADBLOCK_STOP"
    }
}
