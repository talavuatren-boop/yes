package com.example.account

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ui.theme.StudioTheme

/**
 * Self-contained UI panel for the hardware-backed Device-Local Owner Vault.
 * Explicitly scoped to THIS device only — never elevates Firebase/Firestore permissions.
 */
@Composable
fun LocalOwnerVaultCard(
    onNotify: (String) -> Unit
) {
    val c = StudioTheme.colors
    val context = LocalContext.current
    val vault = remember(context) { LocalOwnerVault(context) }

    var configured by remember { mutableStateOf(vault.isConfigured()) }
    var unlockedSettings by remember { mutableStateOf<LocalOwnerSettings?>(null) }
    var pinInput by remember { mutableStateOf("") }
    var confirmPinInput by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    var showChangePin by remember { mutableStateOf(false) }
    var oldPinInput by remember { mutableStateOf("") }
    var newPinInput by remember { mutableStateOf("") }
    var showResetConfirm by remember { mutableStateOf(false) }

    val osAuthLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            when (val res = vault.unlockAfterOsCredential()) {
                is LocalVaultUnlockResult.Success -> {
                    unlockedSettings = res.settings
                    statusText = null
                    isError = false
                    onNotify("Local Owner Vault unlocked.")
                }
                is LocalVaultUnlockResult.Error -> {
                    statusText = res.message
                    isError = true
                }
                else -> Unit
            }
        }
    }

    Surface(
        color = c.surface,
        border = BorderStroke(
            1.dp,
            if (unlockedSettings != null) c.success.copy(alpha = 0.65f) else c.secondary.copy(alpha = 0.45f)
        ),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("local_owner_vault_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (unlockedSettings != null) Icons.Outlined.LockOpen else Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = if (unlockedSettings != null) c.success else c.secondary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Local Owner Vault (This Device Only)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary
                    )
                    Text(
                        text = "Encrypted with Android Keystore (AES-256-GCM) · PBKDF2 PIN",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted
                    )
                }
            }

            Text(
                text = "Protects local owner controls on your phone without touching Firebase. Never grants access to other users' cloud accounts or data.",
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary
            )

            statusText?.let { msg ->
                Surface(
                    color = (if (isError) c.error else c.success).copy(alpha = 0.14f),
                    border = BorderStroke(0.8.dp, (if (isError) c.error else c.success).copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isError) c.error else c.success,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            when {
                !configured -> {
                    // First-run setup (zero hardcoded credentials)
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it.take(32) },
                        label = { Text("Create Local PIN / Passcode (min 6 chars)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("local_vault_setup_pin_input")
                    )
                    OutlinedTextField(
                        value = confirmPinInput,
                        onValueChange = { confirmPinInput = it.take(32) },
                        label = { Text("Confirm PIN / Passcode") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("local_vault_confirm_pin_input")
                    )
                    Button(
                        onClick = {
                            if (pinInput != confirmPinInput) {
                                statusText = "PIN entries do not match."
                                isError = true
                                return@Button
                            }
                            vault.setupPin(pinInput)
                                .onSuccess { settings ->
                                    configured = true
                                    unlockedSettings = settings
                                    pinInput = ""
                                    confirmPinInput = ""
                                    statusText = "Vault created & encrypted in Android Keystore."
                                    isError = false
                                    onNotify("Local Owner Vault created.")
                                }
                                .onFailure { err ->
                                    statusText = err.message ?: "Unable to create vault."
                                    isError = true
                                }
                        },
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("local_vault_create_button")
                    ) {
                        Icon(Icons.Outlined.Security, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Create Encrypted Local Vault")
                    }
                }

                unlockedSettings == null -> {
                    // Locked state
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it.take(32) },
                        label = { Text("Enter Local Owner PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("local_vault_unlock_pin_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                val res = vault.unlockWithPin(pinInput)
                                pinInput = ""
                                when (res) {
                                    is LocalVaultUnlockResult.Success -> {
                                        unlockedSettings = res.settings
                                        statusText = null
                                        isError = false
                                    }
                                    is LocalVaultUnlockResult.InvalidPin -> {
                                        statusText = "Wrong PIN. ${res.remainingAttempts} attempt(s) remaining before lockout."
                                        isError = true
                                    }
                                    is LocalVaultUnlockResult.LockedOut -> {
                                        statusText = "Too many attempts. Locked for ${res.retryAfterSeconds}s."
                                        isError = true
                                    }
                                    is LocalVaultUnlockResult.Error -> {
                                        statusText = res.message
                                        isError = true
                                    }
                                    LocalVaultUnlockResult.NotConfigured -> configured = false
                                }
                            },
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("local_vault_unlock_button")
                        ) {
                            Text("Unlock")
                        }
                        if (vault.isDeviceScreenLockAvailable()) {
                            OutlinedButton(
                                onClick = {
                                    vault.createDeviceCredentialIntent()?.let { osAuthLauncher.launch(it) }
                                },
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("local_vault_os_unlock_button")
                            ) {
                                Icon(Icons.Outlined.Fingerprint, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Device Lock", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    TextButton(
                        onClick = { showResetConfirm = true },
                        modifier = Modifier.testTag("local_vault_reset_trigger")
                    ) {
                        Text("Forgot PIN? Wipe Local Vault", color = c.textMuted, style = MaterialTheme.typography.labelSmall)
                    }
                }

                else -> {
                    // Unlocked state
                    val cur = unlockedSettings ?: LocalOwnerSettings()
                    VaultSwitchRow(
                        label = "Diagnostics Overlay (Local)",
                        subtitle = "Show local performance telemetry inside tools",
                        checked = cur.diagnosticsHudEnabled,
                        onCheckedChange = { v ->
                            val next = cur.copy(diagnosticsHudEnabled = v)
                            unlockedSettings = next
                            vault.updateSettings(next)
                        }
                    )
                    VaultSwitchRow(
                        label = "Experimental OMR Controls (Local)",
                        subtitle = "Expose beta OMR parameters on this phone",
                        checked = cur.experimentalOmrControlsEnabled,
                        onCheckedChange = { v ->
                            val next = cur.copy(experimentalOmrControlsEnabled = v)
                            unlockedSettings = next
                            vault.updateSettings(next)
                        }
                    )
                    VaultSwitchRow(
                        label = "Local Feature Sandbox",
                        subtitle = "Device-only test flag (never changes cloud tier)",
                        checked = cur.localFeatureSandboxEnabled,
                        onCheckedChange = { v ->
                            val next = cur.copy(localFeatureSandboxEnabled = v)
                            unlockedSettings = next
                            vault.updateSettings(next)
                        }
                    )
                    OutlinedTextField(
                        value = cur.privateNote,
                        onValueChange = { txt ->
                            val next = cur.copy(privateNote = txt.take(500))
                            unlockedSettings = next
                            vault.updateSettings(next)
                        },
                        label = { Text("Encrypted Private Note") },
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("local_vault_note_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                unlockedSettings = null
                                showChangePin = false
                                statusText = "Vault locked."
                                isError = false
                            },
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("local_vault_lock_button")
                        ) {
                            Icon(Icons.Outlined.Lock, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Lock Now")
                        }
                        OutlinedButton(
                            onClick = { showChangePin = !showChangePin },
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("local_vault_change_pin_toggle")
                        ) {
                            Text("Change PIN")
                        }
                    }

                    if (showChangePin) {
                        HorizontalDivider(color = c.border.copy(alpha = 0.6f))
                        OutlinedTextField(
                            value = oldPinInput,
                            onValueChange = { oldPinInput = it.take(32) },
                            label = { Text("Current PIN") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = newPinInput,
                            onValueChange = { newPinInput = it.take(32) },
                            label = { Text("New PIN (min 6 chars)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                vault.changePin(oldPinInput, newPinInput)
                                    .onSuccess {
                                        oldPinInput = ""
                                        newPinInput = ""
                                        showChangePin = false
                                        statusText = "PIN updated and re-encrypted."
                                        isError = false
                                    }
                                    .onFailure { err ->
                                        statusText = err.message ?: "Unable to change PIN."
                                        isError = true
                                    }
                            },
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Save New PIN")
                        }
                    }
                }
            }
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("Wipe Local Owner Vault?") },
            text = {
                Text("This permanently erases your local PIN and encrypted local owner notes/settings on this phone. It does not affect your Google account or Firebase data.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vault.wipeVault()
                        configured = false
                        unlockedSettings = null
                        pinInput = ""
                        confirmPinInput = ""
                        showResetConfirm = false
                        statusText = "Local vault wiped."
                        isError = false
                    }
                ) {
                    Text("Wipe", color = c.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun VaultSwitchRow(
    label: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val c = StudioTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = c.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
