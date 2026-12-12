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
        "lijit.com", "advertising.com", "quantserve.com", "hotjar.com", "mouseflow.com",
        "fullstory.com", "analytics.tiktok.com", "ads.tiktok.com", "ads-twitter.com",
        "ads.linkedin.com", "ads.snapchat.com", "snapads.com", "stats.g.doubleclick.net",
        "pagead2.googlesyndication.com", "tpc.googlesyndication.com", "googleads.g.doubleclick.net",
        "securepubads.g.doubleclick.net", "ad.doubleclick.net", "adclick.g.doubleclick.net"
    )
    @Volatile private var allowlist: Set<String> = emptySet()
    private val blockedCounter = AtomicInteger(0)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopVpn(); return START_NOT_STICKY }
        if (!running) startVpn()
        return START_STICKY
    }

    private fun startVpn() {
        allowlist = getSharedPreferences("hub_adblock", MODE_PRIVATE)
            .getStringSet("allowlist", emptySet())?.map { it.lowercase().trim().removePrefix("*.") }?.toSet() ?: emptySet()
        blockedCounter.set(getSharedPreferences("hub_adblock_stats", MODE_PRIVATE).getInt("blocked_count", 0))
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

        try {
            tunnel = Builder()
                .setSession("Smart Hub DNS Filter")
                .setMtu(1500)
                .addAddress("10.88.0.2", 32)
                .addDnsServer("10.88.0.1")
                .addRoute("10.88.0.1", 32)
                .establish()
            val fd = tunnel ?: throw IllegalStateException("VPN permission not granted")
            running = true
            worker = Thread { processPackets(fd) }.also { it.name = "HubDnsFilter"; it.start() }
        } catch (_: Exception) {
            stopVpn()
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
            } catch (_: Exception) {
                if (running) continue else break
            }
        }
    }

    private fun handleDnsPacket(data: ByteArray, length: Int): ByteArray? {
        if (length < 28 || (data[0].toInt() and 0xF0) != 0x40) return null
        val ihl = (data[0].toInt() and 0x0F) * 4
        if (ihl < 20 || length < ihl + 8 || data[9].toInt() != 17) return null
        val udp = ByteBuffer.wrap(data, ihl, length - ihl).order(ByteOrder.BIG_ENDIAN)
        val sourcePort = udp.short.toInt() and 0xffff
        val destPort = udp.short.toInt() and 0xffff
        val udpLength = udp.short.toInt() and 0xffff
        if (destPort != 53 || udpLength < 20 || length < ihl + udpLength) return null
        val dns = data.copyOfRange(ihl + 8, ihl + udpLength)
        val domain = readQuestionName(dns) ?: return null
        val isAllowed = allowlist.any { domain == it || domain.endsWith(".$it") }
        val isBlocked = !isAllowed && blocked.any { domain == it || domain.endsWith(".$it") }
        if (isBlocked) {
            val count = blockedCounter.incrementAndGet()
            if (count % 5 == 0) getSharedPreferences("hub_adblock_stats", MODE_PRIVATE).edit().putInt("blocked_count", count).apply()
        }
        val dnsResponse = if (isBlocked) makeBlockedResponse(dns) else queryUpstream(dns) ?: return null
        val sourceIp = data.copyOfRange(12, 16)
        val destIp = data.copyOfRange(16, 20)
        return wrapUdp(sourceIp = destIp, destIp = sourceIp, sourcePort = 53, destPort = sourcePort, payload = dnsResponse)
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
        var socket: DatagramSocket? = null
        return try {
            socket = DatagramSocket()
            if (!protect(socket)) return null
            socket.soTimeout = 3500
            val server = InetAddress.getByName("1.1.1.1")
            socket.send(DatagramPacket(query, query.size, server, 53))
            val buffer = ByteArray(4096)
            val reply = DatagramPacket(buffer, buffer.size)
            socket.receive(reply)
            buffer.copyOf(reply.length)
        } catch (_: SocketTimeoutException) { null }
        catch (_: Exception) { null }
        finally { socket?.close() }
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
        getSharedPreferences("hub_adblock_stats", MODE_PRIVATE).edit().putInt("blocked_count", blockedCounter.get()).apply()
        try { tunnel?.close() } catch (_: Exception) { }
        tunnel = null
        worker = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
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
