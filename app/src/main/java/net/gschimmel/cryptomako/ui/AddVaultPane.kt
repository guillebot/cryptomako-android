package net.gschimmel.cryptomako.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import net.gschimmel.cryptomako.settings.VaultProfile
import net.gschimmel.cryptomako.settings.VaultProfilesStore
import net.gschimmel.cryptomako.settings.VaultSettings
import net.gschimmel.cryptomako.share.UniqueVaultName
import net.gschimmel.cryptomako.share.VaultShareException
import net.gschimmel.cryptomako.vaultimport.VaultImport
import java.util.UUID

enum class AddVaultMode { MANUAL, PASTE }

@Composable
fun AddVaultPane(
    store: VaultProfilesStore,
    existingNames: List<String>,
    onImportDone: (VaultProfile) -> Unit,
    onManualDone: (VaultProfile, CharArray, CharArray) -> Unit,
    onCancel: () -> Unit,
) {
    var mode by remember { mutableStateOf(AddVaultMode.MANUAL) }
    var scanError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scanLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val payload = result.data?.getStringExtra(VaultQrScanActivity.EXTRA_PAYLOAD)
            if (!payload.isNullOrBlank()) {
                try {
                    onImportDone(VaultImport.importPayload(payload, store))
                } catch (e: VaultShareException) {
                    scanError = e.message
                } catch (e: Exception) {
                    scanError = e.message ?: "Import failed"
                }
            }
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Add vault", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = mode == AddVaultMode.MANUAL,
                onClick = { mode = AddVaultMode.MANUAL },
                label = { Text("Manual") },
            )
            FilterChip(
                selected = mode == AddVaultMode.PASTE,
                onClick = { mode = AddVaultMode.PASTE },
                label = { Text("Paste payload") },
            )
        }
        Button(
            onClick = {
                scanError = null
                scanLauncher.launch(Intent(context, VaultQrScanActivity::class.java))
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Scan vault QR") }
        scanError?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        when (mode) {
            AddVaultMode.PASTE -> PasteImportSection(store, onImportDone)
            AddVaultMode.MANUAL -> ManualVaultSection(existingNames, onManualDone)
        }
        TextButton(onClick = onCancel) { Text("Cancel") }
    }
}

@Composable
private fun PasteImportSection(store: VaultProfilesStore, onImportDone: (VaultProfile) -> Unit) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            error = null
        },
        label = { Text("cryptomako-vault:1:…") },
        modifier = Modifier.fillMaxWidth(),
    )
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(
        onClick = {
            try {
                onImportDone(VaultImport.importPayload(text, store))
            } catch (e: VaultShareException) {
                error = e.message
            } catch (e: Exception) {
                error = e.message ?: "Import failed"
            }
        },
        enabled = text.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Import vault") }
}

@Composable
private fun ManualVaultSection(
    existingNames: List<String>,
    onDone: (VaultProfile, CharArray, CharArray) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var storageMode by remember { mutableStateOf(VaultSettings.StorageMode.S3) }
    var vaultPath by remember { mutableStateOf("") }
    var endpoint by remember { mutableStateOf("") }
    var region by remember { mutableStateOf("us-east-1") }
    var bucket by remember { mutableStateOf("") }
    var prefix by remember { mutableStateOf("") }
    var accessKey by remember { mutableStateOf("") }
    var secretKey by remember { mutableStateOf("") }
    var vaultPassword by remember { mutableStateOf("") }
    var pathStyle by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text("Name") },
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = storageMode == VaultSettings.StorageMode.LOCAL,
            onClick = { storageMode = VaultSettings.StorageMode.LOCAL },
            label = { Text("Local") },
        )
        FilterChip(
            selected = storageMode == VaultSettings.StorageMode.S3,
            onClick = { storageMode = VaultSettings.StorageMode.S3 },
            label = { Text("S3") },
        )
    }
    if (storageMode == VaultSettings.StorageMode.LOCAL) {
        OutlinedTextField(
            value = vaultPath,
            onValueChange = { vaultPath = it },
            label = { Text("localVaultPath") },
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        OutlinedTextField(value = endpoint, onValueChange = { endpoint = it }, label = { Text("endpoint") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = region, onValueChange = { region = it }, label = { Text("region") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = bucket, onValueChange = { bucket = it }, label = { Text("bucket") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = prefix, onValueChange = { prefix = it }, label = { Text("prefix") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = accessKey, onValueChange = { accessKey = it }, label = { Text("accessKey") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            value = secretKey,
            onValueChange = { secretKey = it },
            label = { Text("secretKey") },
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = pathStyle, onClick = { pathStyle = true }, label = { Text("pathStyle") })
            FilterChip(selected = !pathStyle, onClick = { pathStyle = false }, label = { Text("virtual-hosted") })
        }
    }
    OutlinedTextField(
        value = vaultPassword,
        onValueChange = { vaultPassword = it },
        label = { Text("Vault password (stored encrypted)") },
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
    )
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(
        onClick = {
            val settings = VaultSettings(
                storageMode = storageMode,
                endpoint = endpoint.trim(),
                region = region.trim().ifEmpty { "us-east-1" },
                bucket = bucket.trim(),
                prefix = prefix.trim(),
                accessKey = accessKey.trim(),
                localVaultPath = vaultPath.trim(),
                pathStyle = pathStyle,
            )
            if (name.isBlank()) {
                error = "Name required"
                return@Button
            }
            if (!settings.isComplete) {
                error = "Complete connection settings"
                return@Button
            }
            if (vaultPassword.isEmpty()) {
                error = "Vault password required"
                return@Button
            }
            if (settings.storageMode == VaultSettings.StorageMode.S3 && secretKey.isEmpty()) {
                error = "secretKey required for S3"
                return@Button
            }
            val unique = UniqueVaultName.allocate(name.trim(), existingNames)
            val profile = VaultProfile(id = UUID.randomUUID().toString(), name = unique, settings = settings)
            onDone(profile, secretKey.toCharArray(), vaultPassword.toCharArray())
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Save vault") }
}