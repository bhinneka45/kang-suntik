package com.bhinneka.kangsuntik.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.util.Log
import com.bhinneka.kangsuntik.data.ProfileStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val TAG = "KS/Boot"

/**
 * Optionally restarts the tunnel after a reboot, but only if:
 *  1. the user has "Auto Reconnect" enabled for the saved profile, and
 *  2. this app has already been granted VPN consent before (VpnService.prepare()
 *     returns null) - we never try to silently acquire VPN consent for the
 *     first time from a broadcast receiver, since Android requires that to
 *     go through a foreground user interaction.
 */
class BootReconnectReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val profile = ProfileStore(context.applicationContext).profileFlow.first()
                val alreadyConsented = VpnService.prepare(context) == null
                if (profile.autoReconnect && alreadyConsented && profile.sshHost.isNotBlank()) {
                    val serviceIntent = Intent(context, KangSuntikVpnService::class.java)
                        .setAction(KangSuntikVpnService.ACTION_START)
                    context.startForegroundService(serviceIntent)
                } else {
                    Log.i(TAG, "skipping auto-start after boot (consent=$alreadyConsented, autoReconnect=${profile.autoReconnect})")
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
