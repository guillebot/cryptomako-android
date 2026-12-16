package net.gschimmel.cryptomako.ui

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import net.gschimmel.cryptomako.security.SensitiveClipboard
import net.gschimmel.cryptomako.security.VaultLockEvents
import net.gschimmel.cryptomako.settings.VaultProfilesStore
import net.gschimmel.cryptomako.settings.VaultSettings
import net.gschimmel.cryptomako.share.VaultShareCodec
import net.gschimmel.cryptomako.share.VaultSharePayload
import net.gschimmel.cryptomako.ui.theme.CryptoMakoTheme

class ShareVaultActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )
        val vaultId = intent.getStringExtra(EXTRA_VAULT_ID)
        if (vaultId.isNullOrBlank()) {
            finish()
            return
        }
        setContent {
            CryptoMakoTheme {
                ShareVaultScreen(vaultId = vaultId, onClose = { finish() })
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            finish()
        }
    }

    companion object {
        const val EXTRA_VAULT_ID = "vaultId"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareVaultScreen(vaultId: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val activity = context as FragmentActivity
    val store = remember { VaultProfilesStore(context) }
    val profile = remember(vaultId) { store.loadProfiles().firstOrNull { it.id == vaultId } }
    var authOk by remember { mutableStateOf(false) }
    var password by remember {
        mutableStateOf(String(store.loadVaultPassword(vaultId)))
    }

    DisposableEffect(Unit) {
        val remove = VaultLockEvents.addListener { onClose() }
        onDispose { remove() }
    }

    if (profile == null) {
        Text("Vault not found", modifier = Modifier.padding(16.dp))
        return
    }
    if (profile.settings.storageMode != VaultSettings.StorageMode.S3) {
        Text("Only S3 vaults can be shared with this format.", modifier = Modifier.padding(16.dp))
        return
    }

    val secretKey = remember(vaultId) { String(store.loadSecretKey(vaultId)) }
    val settings = profile.settings

    androidx.compose.runtime.LaunchedEffect(Unit) {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val can = BiometricManager.from(context).canAuthenticate(authenticators)
        if (can != BiometricManager.BIOMETRIC_SUCCESS) {
            onClose()
            return@LaunchedEffect
        }
        val executor = ContextCompat.getMainExecutor(context)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    authOk = true
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onClose()
                }

                override fun onAuthenticationFailed() = Unit
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Share vault")
            .setSubtitle(profile.name)
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    if (!authOk) {
        Scaffold(topBar = { TopAppBar(title = { Text("Share vault") }) }) { padding ->
            Column(Modifier.padding(padding).padding(16.dp)) {
                Text("Confirm with biometrics or device credentials…")
            }
        }
        return
    }

    val payloadString = remember(settings, secretKey, password) {
        if (password.isBlank() || secretKey.isBlank()) {
            null
        } else {
            runCatching {
                VaultShareCodec.encode(
                    VaultSharePayload(
                        name = profile.name,
                        endpoint = settings.endpoint,
                        region = settings.region,
                        bucket = settings.bucket,
                        prefix = settings.normalizedPrefix,
                        pathStyle = settings.pathStyle,
                        accessKeyId = settings.accessKey,
                        secretAccessKey = secretKey,
                        vaultPassword = password,
                    ),
                )
            }.getOrNull()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Share vault") },
                actions = {
                    TextButton(onClick = onClose) { Text("Close") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "Secrets appear below and in the QR. Clipboard copies clear after about 60 seconds.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (password.isBlank()) {
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Vault password") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            DetailRow("Name", profile.name, sensitive = false)
            DetailRow("Endpoint", settings.endpoint, sensitive = false)
            DetailRow("Region", settings.region, sensitive = false)
            DetailRow("Bucket", settings.bucket, sensitive = false)
            DetailRow("Prefix", settings.normalizedPrefix, sensitive = false)
            DetailRow("pathStyle", settings.pathStyle.toString(), sensitive = false)
            DetailRow("Access key ID", settings.accessKey, sensitive = true)
            DetailRow("Secret key", secretKey, sensitive = true)
            DetailRow("Vault password", password, sensitive = true)
            payloadString?.let { payload ->
                DetailRow("Full payload", payload, sensitive = true)
                val bmp = remember(payload) { QrCodeEncoder.encodeMatrix(payload, 512) }
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Vault QR code",
                    modifier = Modifier
                        .size(256.dp)
                        .padding(vertical = 8.dp),
                )
            } ?: Text("Enter the vault password to generate the share payload.")
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String, sensitive: Boolean) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(value, modifier = Modifier.weight(1f).padding(end = 8.dp))
            Button(
                onClick = {
                    SensitiveClipboard.copy(context, label, value)
                },
                enabled = value.isNotEmpty(),
            ) {
                Text(if (sensitive) "Copy" else "Copy")
            }
        }
    }
}