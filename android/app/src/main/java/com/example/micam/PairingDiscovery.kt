package com.example.micam

import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.security.SecureRandom

internal fun discoverPairingEndpoint(privateIp: (String) -> Boolean): JSONObject {
    val nonce = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    val request = "MiCamPIN:$nonce".toByteArray(Charsets.US_ASCII)
    val addresses = NetworkInterface.getNetworkInterfaces().toList().flatMap { it.interfaceAddresses }
        .filter { it.address is Inet4Address && privateIp(it.address.hostAddress.orEmpty()) }
        .mapNotNull { it.broadcast }
        .toSet() + InetAddress.getByName("255.255.255.255")
    DatagramSocket().use { connection ->
        connection.broadcast = true
        connection.soTimeout = 1000
        val data = ByteArray(512)
        repeat(4) {
            addresses.forEach { address ->
                runCatching { connection.send(DatagramPacket(request, request.size, address, 45871)) }
            }
            val until = android.os.SystemClock.elapsedRealtime() + 1000
            while (android.os.SystemClock.elapsedRealtime() < until) {
                val packet = DatagramPacket(data, data.size)
                try { connection.receive(packet) } catch (_: SocketTimeoutException) { break }
                val peer = packet.address.hostAddress.orEmpty()
                if (!privateIp(peer)) continue
                val answer = runCatching {
                    JSONObject(String(packet.data, 0, packet.length, Charsets.UTF_8))
                }.getOrNull() ?: continue
                if (answer.optString("nonce") == nonce && answer.optString("host") == peer &&
                    answer.optInt("port") in 1..65535 && answer.optString("fingerprint").matches(Regex("[0-9a-f]{64}"))) {
                    return JSONObject().put("host", peer).put("port", answer.getInt("port"))
                        .put("fp", answer.getString("fingerprint"))
                }
            }
        }
    }
    throw SocketTimeoutException("No Windows MiCam found")
}
