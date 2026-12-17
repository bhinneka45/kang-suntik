package com.bhinneka.kangsuntik.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.bhinneka.kangsuntik.R
import com.bhinneka.kangsuntik.core.SshTunnelManager
import com.bhinneka.kangsuntik.core.Socks5Server
import com.bhinneka.kangsuntik.core.TunnelState
import com.bhinneka.kangsuntik.data.ProfileStore
import com.bhinneka.kangsuntik.data.TunnelProfile
import com.bhinneka.kangsuntik.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "KS/VpnService"
private const val CHANNEL_ID = "kang_suntik_tunnel"
private const val NOTIF_ID = 1

class KangSuntikVpnService : VpnService() {

    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private var tunnelJob: Job? = null

    private var wakeLock: PowerManager.WakeLock? = null
    private var tunFd: ParcelFileDescriptor? = null
    private var relay: TunRelay? = null
    private var socksServer: Socks5Server? = null
    private var sshManager: SshTunnelManager? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTunnel()
                return START_NOT_STICKY
            }
            else -> {
                // ServiceCompat handles the pre-29 (plain startForeground) and
                // 34+ (type-qualified) cases for us.
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ID,
                    buildNotification(connecting = true),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
                startTunnel()
            }
        }
        return START_STICKY
    }

    private fun startTunnel() {
        if (tunnelJob?.isActive == true) return
        _state.value = TunnelState.Connecting

        tunnelJob = scope.launch {
            val profile = ProfileStore(applicationContext).profileFlow.first()
            var firstAttempt = true
            while (isActive) {
                try {
                    if (!firstAttempt) {
                        _state.value = TunnelState.Connecting
                        updateNotification(connecting = true)
                    }
                    firstAttempt = false
                    runSession(profile)
                    // runSession only returns once the session has dropped
                } catch (e: Exception) {
                    Log.w(TAG, "tunnel session ended: ${e.message}")
                }

                teardownSession()

                if (!profile.autoReconnect) {
                    _state.value = TunnelState.Disconnected
                    stopSelf()
                    return@launch
                }
                _state.value = TunnelState.Failed(reason = "Terputus, menyambung ulang…")
                delay(RECONNECT_DELAY_MS)
            }
        }
    }

    private suspend fun runSession(profile: TunnelProfile) {
        acquireWakeLockIfNeeded(profile)

        val ssh = SshTunnelManager(profile)
        sshManager = ssh
        ssh.connect()

        val socks = Socks5Server(profile.localSocksPort, ssh)
        socks.start()
        socksServer = socks

        if (profile.vpnMode) {
            val fd = establishTun(profile) ?: throw IllegalStateException("VPN permission not granted")
            tunFd = fd
            val r = TunRelay(fd, profile.localSocksPort)
            r.start()
            relay = r
        }

        _state.value = TunnelState.Connected
        updateNotification(connecting = false)

        // Block this coroutine on the IO dispatcher until the SSH session drops.
        ssh.waitForDisconnect()
    }

    private fun establishTun(profile: TunnelProfile): ParcelFileDescriptor? {
        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(1500)
            .addAddress("10.10.10.2", 30)
            .addRoute("0.0.0.0", 0)
            .addDnsServer(profile.dnsServer.ifBlank { "1.1.1.1" })

        return builder.establish()
    }

    private fun teardownSession() {
        relay?.stop()
        relay = null
        try { tunFd?.close() } catch (_: Exception) {}
        tunFd = null
        socksServer?.stop()
        socksServer = null
        sshManager?.close()
        sshManager = null
    }

    private fun stopTunnel() {
        tunnelJob?.cancel()
        teardownSession()
        releaseWakeLock()
        _state.value = TunnelState.Disconnected
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun acquireWakeLockIfNeeded(profile: TunnelProfile) {
        if (!profile.wakeLock || wakeLock != null) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KangSuntik:tunnel").apply {
            setReferenceCounted(false)
            acquire(12 * 60 * 60 * 1000L) // safety cap: 12h, renewed each reconnect
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        tunnelJob?.cancel()
        teardownSession()
        releaseWakeLock()
        _state.value = TunnelState.Disconnected
        super.onDestroy()
    }

    override fun onRevoke() {
        stopTunnel()
        super.onRevoke()
    }

    // --- Notification ---------------------------------------------------

    private fun buildNotification(connecting: Boolean): Notification {
        ensureChannel()
        val openAppIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this, 0, Intent(this, KangSuntikVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(
                getString(if (connecting) R.string.notif_connecting else R.string.notif_connected),
            )
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.notif_stop), stopIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updateNotification(connecting: Boolean) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(connecting))
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_tunnel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    companion object {
        const val ACTION_START = "com.bhinneka.kangsuntik.action.START"
        const val ACTION_STOP = "com.bhinneka.kangsuntik.action.STOP"
        private const val RECONNECT_DELAY_MS = 3_000L

        private val _state = MutableStateFlow<TunnelState>(TunnelState.Idle)
        val state: StateFlow<TunnelState> = _state
    }
}
