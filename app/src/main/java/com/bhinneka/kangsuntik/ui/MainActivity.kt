package com.bhinneka.kangsuntik.ui

import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bhinneka.kangsuntik.core.TunnelState
import com.bhinneka.kangsuntik.data.ProfileStore
import com.bhinneka.kangsuntik.data.TunnelProfile
import com.bhinneka.kangsuntik.service.KangSuntikVpnService
import com.bhinneka.kangsuntik.ui.theme.KangSuntikTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var profileStore: ProfileStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        profileStore = ProfileStore(applicationContext)

        setContent {
            KangSuntikTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    HomeScreen(
                        profileStore = profileStore,
                        onConnectRequested = ::startTunnel,
                        onDisconnectRequested = ::stopTunnel,
                    )
                }
            }
        }
    }

    private var pendingProfile: TunnelProfile? = null

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            launchService()
        }
    }

    private fun startTunnel(profile: TunnelProfile) {
        pendingProfile = profile
        if (profile.vpnMode) {
            val prepareIntent = VpnService.prepare(this)
            if (prepareIntent != null) {
                vpnPermissionLauncher.launch(prepareIntent)
                return
            }
        }
        launchService()
    }

    private fun launchService() {
        val intent = Intent(this, KangSuntikVpnService::class.java)
            .setAction(KangSuntikVpnService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    private fun stopTunnel() {
        val intent = Intent(this, KangSuntikVpnService::class.java)
            .setAction(KangSuntikVpnService.ACTION_STOP)
        startService(intent)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(
    profileStore: ProfileStore,
    onConnectRequested: (TunnelProfile) -> Unit,
    onDisconnectRequested: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val profile by profileStore.profileFlow.collectAsState(initial = TunnelProfile())
    val tunnelState by KangSuntikVpnService.state.collectAsState()
    var showPayloadEditor by remember { mutableStateOf(false) }

    fun update(block: (TunnelProfile) -> TunnelProfile) {
        val next = block(profile)
        scope.launch { profileStore.save(next) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kang Suntik", fontWeight = FontWeight.Bold) },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StatusCard(state = tunnelState)

            SectionCard(title = "Server SSH") {
                LabeledField(
                    label = "Host",
                    value = profile.sshHost,
                    onValueChange = { v -> update { it.copy(sshHost = v) } },
                    placeholder = "contoh: id2.example.net",
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LabeledField(
                        label = "Port",
                        value = profile.sshPort.toString(),
                        onValueChange = { v -> update { it.copy(sshPort = v.toIntOrNull() ?: it.sshPort) } },
                        modifier = Modifier.width(100.dp),
                    )
                    LabeledField(
                        label = "Username",
                        value = profile.sshUser,
                        onValueChange = { v -> update { it.copy(sshUser = v) } },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                LabeledField(
                    label = "Password",
                    value = profile.sshPassword,
                    onValueChange = { v -> update { it.copy(sshPassword = v) } },
                    isPassword = true,
                )
            }

            SectionCard(title = "Payload") {
                ToggleRow(
                    label = "Use Payload",
                    checked = profile.usePayload,
                    onCheckedChange = { v -> update { it.copy(usePayload = v) } },
                )
                if (profile.usePayload) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { showPayloadEditor = true }) {
                        Icon(Icons.Default.Settings, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Edit payload & front server")
                    }
                }
            }

            SectionCard(title = "Jaringan") {
                ToggleRow(
                    label = "SSH Compress",
                    checked = profile.sshCompression,
                    onCheckedChange = { v -> update { it.copy(sshCompression = v) } },
                )
                Divider(modifier = Modifier.padding(vertical = 8.dp))
                ToggleRow(
                    label = "Mode VPN (semua trafik)",
                    sub = "Mati = cuma buka proxy SOCKS5 lokal di 127.0.0.1:${profile.localSocksPort}",
                    checked = profile.vpnMode,
                    onCheckedChange = { v -> update { it.copy(vpnMode = v) } },
                )
                Divider(modifier = Modifier.padding(vertical = 8.dp))
                ToggleRow(
                    label = "WakeLock",
                    sub = "Cegah koneksi diputus saat layar mati",
                    checked = profile.wakeLock,
                    onCheckedChange = { v -> update { it.copy(wakeLock = v) } },
                )
                Divider(modifier = Modifier.padding(vertical = 8.dp))
                ToggleRow(
                    label = "Auto Reconnect",
                    checked = profile.autoReconnect,
                    onCheckedChange = { v -> update { it.copy(autoReconnect = v) } },
                )
            }

            val isBusy = tunnelState is TunnelState.Connecting
            val isOn = tunnelState is TunnelState.Connected || isBusy
            Button(
                onClick = {
                    if (isOn) onDisconnectRequested() else onConnectRequested(profile)
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Icon(Icons.Default.PowerSettingsNew, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (isOn) "PUTUSKAN" else "SAMBUNGKAN")
            }

            Spacer(Modifier.height(8.dp))
        }
    }

    if (showPayloadEditor) {
        PayloadEditorDialog(
            profile = profile,
            onDismiss = { showPayloadEditor = false },
            onSave = { next -> update { next } },
        )
    }
}

@Composable
private fun StatusCard(state: TunnelState) {
    val (label, color) = when (state) {
        is TunnelState.Idle -> "Belum terhubung" to MaterialTheme.colorScheme.onSurfaceVariant
        is TunnelState.Connecting -> "Menyambungkan…" to MaterialTheme.colorScheme.secondary
        is TunnelState.Connected -> "Terhubung" to MaterialTheme.colorScheme.primary
        is TunnelState.Failed -> state.reason to MaterialTheme.colorScheme.error
        is TunnelState.Disconnected -> "Terputus" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Status", modifier = Modifier.weight(1f))
            Text(label, color = color, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(title, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 12.dp))
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    sub: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label)
            if (sub != null) {
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun LabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    isPassword: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = true,
        visualTransformation = if (isPassword) {
            androidx.compose.ui.text.input.PasswordVisualTransformation()
        } else {
            androidx.compose.ui.text.input.VisualTransformation.None
        },
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun PayloadEditorDialog(
    profile: TunnelProfile,
    onDismiss: () -> Unit,
    onSave: (TunnelProfile) -> Unit,
) {
    var template by remember { mutableStateOf(profile.payloadTemplate) }
    var frontHost by remember { mutableStateOf(profile.frontHost) }
    var frontPort by remember { mutableStateOf(if (profile.frontPort > 0) profile.frontPort.toString() else "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Payload") },
        text = {
            Column {
                Text(
                    "Pakai [host], [crlf], [split] seperti biasa. Payload dikirim ke " +
                        "\"front server\" di bawah sebelum handshake SSH ke server asli dimulai.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = template,
                    onValueChange = { template = it },
                    label = { Text("Payload") },
                    modifier = Modifier.fillMaxWidth().height(160.dp),
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = frontHost,
                        onValueChange = { frontHost = it },
                        label = { Text("Front host") },
                        placeholder = { Text("kosongkan = pakai host SSH") },
                        modifier = Modifier.weight(2f),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = frontPort,
                        onValueChange = { frontPort = it.filter(Char::isDigit) },
                        label = { Text("Port") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    profile.copy(
                        payloadTemplate = template,
                        frontHost = frontHost,
                        frontPort = frontPort.toIntOrNull() ?: 0,
                    ),
                )
                onDismiss()
            }) { Text("Simpan") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        },
    )
}
