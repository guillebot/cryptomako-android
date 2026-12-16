package net.gschimmel.cryptomako.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import net.gschimmel.cryptomako.settings.VaultProfile
import net.gschimmel.cryptomako.settings.VaultSettings

@Composable
fun VaultListPane(
    profiles: List<VaultProfile>,
    onAddVault: () -> Unit,
    onUnlock: (VaultProfile) -> Unit,
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Vaults", style = MaterialTheme.typography.titleMedium)
        Text(
            "Add a vault manually or import one with Scan vault QR / Paste payload.",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(onClick = onAddVault, modifier = Modifier.fillMaxWidth()) { Text("Add vault…") }
        if (profiles.isEmpty()) {
            Text("No vaults yet.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(profiles, key = { it.id }) { profile ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(profile.name, style = MaterialTheme.typography.titleSmall)
                            Text(locationLine(profile.settings), style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { onUnlock(profile) }) { Text("Unlock") }
                                if (profile.settings.storageMode == VaultSettings.StorageMode.S3) {
                                    TextButton(
                                        onClick = {
                                            context.startActivity(
                                                Intent(context, ShareVaultActivity::class.java)
                                                    .putExtra(ShareVaultActivity.EXTRA_VAULT_ID, profile.id),
                                            )
                                        },
                                    ) { Text("Share vault…") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun locationLine(settings: VaultSettings): String =
    if (settings.isLocal) {
        settings.localVaultPath
    } else {
        val host = settings.endpoint
        "${settings.bucket}${settings.normalizedPrefix.let { if (it.isEmpty()) "" else " / $it" }} · $host"
    }