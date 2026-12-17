package com.bhinneka.kangsuntik.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "kang_suntik_profile")

/** Persists the single active [TunnelProfile]. Multi-profile support is a
 *  natural follow-up but out of scope for this first pass. */
class ProfileStore(private val context: Context) {

    private object Keys {
        val SSH_HOST = stringPreferencesKey("ssh_host")
        val SSH_PORT = intPreferencesKey("ssh_port")
        val SSH_USER = stringPreferencesKey("ssh_user")
        val SSH_PASSWORD = stringPreferencesKey("ssh_password")
        val USE_PAYLOAD = booleanPreferencesKey("use_payload")
        val PAYLOAD_TEMPLATE = stringPreferencesKey("payload_template")
        val FRONT_HOST = stringPreferencesKey("front_host")
        val FRONT_PORT = intPreferencesKey("front_port")
        val SSH_COMPRESSION = booleanPreferencesKey("ssh_compression")
        val WAKE_LOCK = booleanPreferencesKey("wake_lock")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val VPN_MODE = booleanPreferencesKey("vpn_mode")
        val DNS_SERVER = stringPreferencesKey("dns_server")
        val LOCAL_SOCKS_PORT = intPreferencesKey("local_socks_port")
    }

    val profileFlow: Flow<TunnelProfile> = context.dataStore.data.map { p ->
        val defaults = TunnelProfile()
        TunnelProfile(
            sshHost = p[Keys.SSH_HOST] ?: defaults.sshHost,
            sshPort = p[Keys.SSH_PORT] ?: defaults.sshPort,
            sshUser = p[Keys.SSH_USER] ?: defaults.sshUser,
            sshPassword = p[Keys.SSH_PASSWORD] ?: defaults.sshPassword,
            usePayload = p[Keys.USE_PAYLOAD] ?: defaults.usePayload,
            payloadTemplate = p[Keys.PAYLOAD_TEMPLATE] ?: defaults.payloadTemplate,
            frontHost = p[Keys.FRONT_HOST] ?: defaults.frontHost,
            frontPort = p[Keys.FRONT_PORT] ?: defaults.frontPort,
            sshCompression = p[Keys.SSH_COMPRESSION] ?: defaults.sshCompression,
            wakeLock = p[Keys.WAKE_LOCK] ?: defaults.wakeLock,
            autoReconnect = p[Keys.AUTO_RECONNECT] ?: defaults.autoReconnect,
            vpnMode = p[Keys.VPN_MODE] ?: defaults.vpnMode,
            dnsServer = p[Keys.DNS_SERVER] ?: defaults.dnsServer,
            localSocksPort = p[Keys.LOCAL_SOCKS_PORT] ?: defaults.localSocksPort,
        )
    }

    suspend fun save(profile: TunnelProfile) {
        context.dataStore.edit { p ->
            p[Keys.SSH_HOST] = profile.sshHost
            p[Keys.SSH_PORT] = profile.sshPort
            p[Keys.SSH_USER] = profile.sshUser
            p[Keys.SSH_PASSWORD] = profile.sshPassword
            p[Keys.USE_PAYLOAD] = profile.usePayload
            p[Keys.PAYLOAD_TEMPLATE] = profile.payloadTemplate
            p[Keys.FRONT_HOST] = profile.frontHost
            p[Keys.FRONT_PORT] = profile.frontPort
            p[Keys.SSH_COMPRESSION] = profile.sshCompression
            p[Keys.WAKE_LOCK] = profile.wakeLock
            p[Keys.AUTO_RECONNECT] = profile.autoReconnect
            p[Keys.VPN_MODE] = profile.vpnMode
            p[Keys.DNS_SERVER] = profile.dnsServer
            p[Keys.LOCAL_SOCKS_PORT] = profile.localSocksPort
        }
    }
}
