package com.bhinneka.kangsuntik.data

/**
 * Everything needed to establish one tunnel. This is the "profile" the user
 * edits on the home screen - intentionally a flatter, smaller set of knobs
 * than HTTP Injector exposes; see README for what was deliberately left out
 * of this first version (V2Ray, SlowDNS, Psiphon, root-only network tools).
 */
data class TunnelProfile(
    /** e.g. "example.com:22" or "1.2.3.4:443" - the real SSH endpoint. */
    val sshHost: String = "",
    val sshPort: Int = 22,
    val sshUser: String = "",
    val sshPassword: String = "",

    /** If true, [payloadTemplate] is sent before the SSH handshake starts. */
    val usePayload: Boolean = false,
    val payloadTemplate: String = DEFAULT_PAYLOAD,

    /**
     * Host:port the payload is actually sent to first (the "bug"/front
     * server). When blank, the payload is sent straight to [sshHost]:[sshPort].
     */
    val frontHost: String = "",
    val frontPort: Int = 0,

    val sshCompression: Boolean = true,

    /** Keep a partial wakelock while connected so Doze doesn't stall it. */
    val wakeLock: Boolean = true,

    /** Reconnect automatically after an unexpected drop. */
    val autoReconnect: Boolean = true,

    /** Route all device traffic through the tunnel (VpnService) vs. just
     *  exposing a local SOCKS5 proxy for apps that support it. */
    val vpnMode: Boolean = true,

    val dnsServer: String = "1.1.1.1",

    val localSocksPort: Int = 10808,
) {
    companion object {
        const val DEFAULT_PAYLOAD =
            "GET / HTTP/1.1[crlf]Host: [host][crlf]Upgrade: websocket[crlf][crlf]"
    }
}
