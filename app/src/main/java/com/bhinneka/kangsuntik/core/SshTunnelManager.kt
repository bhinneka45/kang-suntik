package com.bhinneka.kangsuntik.core

import com.bhinneka.kangsuntik.data.TunnelProfile
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Factory
import net.schmizz.sshj.connection.channel.direct.DirectConnection
import net.schmizz.sshj.transport.compression.NoneCompression
import net.schmizz.sshj.transport.verification.PromiscuousVerifier
import java.io.Closeable
import java.util.concurrent.TimeUnit

sealed class TunnelState {
    object Idle : TunnelState()
    object Connecting : TunnelState()
    object Connected : TunnelState()
    data class Failed(val reason: String) : TunnelState()
    object Disconnected : TunnelState()
}

/**
 * Owns a single SSH connection and hands out `direct-tcpip` channels for it.
 * Everything here is plain SSHJ - no reflection, no bundled native code - so
 * it behaves the same in a debug build as it will in release.
 */
class SshTunnelManager(private val profile: TunnelProfile) : Closeable {

    @Volatile
    private var client: SSHClient? = null

    val isConnected: Boolean
        get() = client?.isConnected == true && client?.isAuthenticated == true

    /** Connects and authenticates. Throws on any failure; caller decides
     *  whether/when to retry (see [com.bhinneka.kangsuntik.service.ReconnectWatchdog]). */
    @Throws(Exception::class)
    fun connect() {
        val config = DefaultConfig()
        val ssh = SSHClient(config)
        ssh.addHostKeyVerifier(PromiscuousVerifier()) // bug-host tunnels rarely expose a stable key
        ssh.connectTimeout = 15_000
        ssh.timeout = 20_000

        if (profile.usePayload && profile.sshHost.isNotBlank()) {
            val front = if (profile.frontHost.isNotBlank()) profile.frontHost else profile.sshHost
            val frontPort = if (profile.frontPort > 0) profile.frontPort else profile.sshPort
            val payloadLines = PayloadTemplate.expand(
                template = profile.payloadTemplate,
                realHost = profile.sshHost,
                realPort = profile.sshPort,
            )
            ssh.setSocketFactory(PayloadSocketFactory(payloadLines, front, frontPort))
        }

        if (!profile.sshCompression) {
            // DefaultConfig advertises zlib(@openssh.com) ahead of "none";
            // restrict the list to "none" so compression is never negotiated.
            config.compressionFactories = listOf(
                object : Factory.Named<net.schmizz.sshj.transport.compression.Compression> {
                    override fun create() = NoneCompression()
                    override fun getName() = "none"
                },
            )
        }

        ssh.connect(profile.sshHost, profile.sshPort)
        try {
            ssh.authPassword(profile.sshUser, profile.sshPassword)
        } catch (t: Throwable) {
            ssh.disconnect()
            throw t
        }

        ssh.connection.keepAlive.keepAliveInterval = 15
        client = ssh
    }

    /** Opens a `direct-tcpip` channel to [host]:[port] through the active
     *  SSH session and returns it as a plain [Socket]-like pair of streams
     *  wrapped by the caller (see [com.bhinneka.kangsuntik.core.Socks5Server]). */
    @Throws(Exception::class)
    fun openDirectChannel(host: String, port: Int): DirectConnection {
        val ssh = client ?: error("SSH not connected")
        return ssh.newDirectConnection(host, port)
    }

    /** Blocks the calling thread (meant to be a dedicated service thread)
     *  until the session drops or [timeoutMs] elapses. SSHJ doesn't expose a
     *  blocking "wait forever" primitive beyond the transport thread, so we
     *  poll [isConnected] lightly instead. */
    fun waitForDisconnect(timeoutMs: Long = Long.MAX_VALUE) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (isConnected && System.currentTimeMillis() < deadline) {
            TimeUnit.MILLISECONDS.sleep(500)
        }
    }

    override fun close() {
        try {
            client?.disconnect()
        } catch (_: Exception) {
        }
        client = null
    }
}
