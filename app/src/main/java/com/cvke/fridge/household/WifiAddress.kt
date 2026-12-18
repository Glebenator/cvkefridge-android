// Accept only private IPv4 hosts on the same directly connected Wi-Fi subnet.
package com.cvke.fridge.household

import java.net.Inet4Address
import java.net.InetAddress

internal class WifiAddress(val address: Inet4Address, val prefix: Int) {
    private val mask = -1 shl (32 - prefix)
    private val network = number(address) and mask
    private val broadcast = network or mask.inv()

    init {
        require(prefix in 8..30 && address.isSiteLocalAddress)
        require(number(address) != network && number(address) != broadcast)
    }

    fun accepts(peer: InetAddress): Boolean {
        if (peer !is Inet4Address || !peer.isSiteLocalAddress || peer == address) return false
        val value = number(peer)
        return value and mask == network && value != network && value != broadcast
    }

    private fun number(ip: Inet4Address) = ip.address.fold(0) { value, byte -> (value shl 8) or (byte.toInt() and 255) }

    companion object {
        fun parse(text: String): Inet4Address? {
            if (text.length !in 7..15) return null
            val parts = text.split('.')
            if (parts.size != 4) return null
            val bytes = ByteArray(4)
            for ((index, part) in parts.withIndex()) {
                if (part.isEmpty() || part.length > 3 || part.length > 1 && part[0] == '0' || !part.all { it in '0'..'9' }) return null
                val value = part.toInt()
                if (value > 255) return null
                bytes[index] = value.toByte()
            }
            return (InetAddress.getByAddress(bytes) as Inet4Address).takeIf { it.isSiteLocalAddress }
        }
    }
}
