package com.guturner.longbox.android

import java.net.Inet4Address
import java.net.InetAddress

/**
 * Whether reaching [host] is what Android 17 calls using the local network, which needs a permission of its own: a home
 * server by its LAN address, or by a name that leads to one. Tailscale's addresses (100.64.0.0/10) count too: Android lists
 * them, though it lets some VPNs through (FIX-103).
 */
internal fun isOnLocalNetwork(
    host: String,
    resolve: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
): Boolean {
    if (host.endsWith(".local")) return true
    // A name that leads nowhere right now, such as while away from home, says nothing either way.
    val addresses = runCatching { resolve(host) }.getOrDefault(emptyList())
    return addresses.any { it.isSiteLocalAddress || it.isLinkLocalAddress || it.isCarrierGradeNat() || it.isUniqueLocal() }
}

/** 100.64.0.0/10. */
private fun InetAddress.isCarrierGradeNat(): Boolean = this is Inet4Address && address[0] == 100.toByte() && (address[1].toInt() and 0xC0) == 0x40

/** fc00::/7, IPv6's private addresses. */
private fun InetAddress.isUniqueLocal(): Boolean = this !is Inet4Address && (address[0].toInt() and 0xFE) == 0xFC
