package net.gschimmel.cryptomako.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.gschimmel.cryptomako.s3.S3Config
import net.gschimmel.cryptomako.s3.S3ObjectStore
import net.gschimmel.cryptomako.security.LockWithLeaveNoTraces
import net.gschimmel.cryptomako.security.PendingUploads
import net.gschimmel.cryptomako.security.VaultLocalCache
import net.gschimmel.cryptomako.settings.LeaveNoTraces
import net.gschimmel.cryptomako.settings.VaultIdentity
import net.gschimmel.cryptomako.settings.VaultProfile
import net.gschimmel.cryptomako.settings.VaultProfilesStore
import net.gschimmel.cryptomako.settings.VaultSettings
import net.gschimmel.cryptomako.store.LocalFilesystemObjectStore
import net.gschimmel.cryptomako.store.ObjectStore
import net.gschimmel.cryptomako.vault.NodeKind
import net.gschimmel.cryptomako.vault.VaultException
import net.gschimmel.cryptomako.vault.VaultNode
import net.gschimmel.cryptomako.vault.VaultSession
import net.gschimmel.cryptomako.backup.BackupPreferences
import net.gschimmel.cryptomako.backup.BackupWorker
import net.gschimmel.cryptomako.backup.LockVault
import net.gschimmel.cryptomako.backup.VaultSessionHolder
import net.gschimmel.cryptomako.remote.RemoteChangeWatcher
import java.io.File
import java.nio.charset.StandardCharsets

private enum class Screen { VaultList, AddVault, Unlock, Browser, Backup, About }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CryptoMakoApp() {
    val context = LocalContext.current
    val profilesStore = remember { VaultProfilesStore(context) }
    var profiles by remember { mutableStateOf(profilesStore.loadProfiles()) }
    fun refreshProfiles() {
        profiles = profilesStore.loadProfiles()
    }

    val heldSession = remember { VaultSessionHolder.session }
    var screen by remember {
        mutableStateOf(if (heldSession != null) Screen.Browser else Screen.VaultList)
    }
    var activeProfile by remember { mutableStateOf<VaultProfile?>(profiles.firstOrNull()) }
    var storageMode by remember { mutableStateOf(VaultSettings.StorageMode.S3) }
    var vaultPath by remember { mutableStateOf("") }
    var endpoint by remember { mutableStateOf("") }
    var region by remember { mutableStateOf("us-east-1") }
    var bucket by remember { mutableStateOf("") }
    var prefix by remember { mutableStateOf("") }
    var accessKey by remember { mutableStateOf("") }
    var secretKey by remember { mutableStateOf("") }
    var pathStyle by remember { mutableStateOf(true) }
    var leaveNoTracesWhenLocked by remember { mutableStateOf(false) }
    var showLockEraseDialog by remember { mutableStateOf(false) }

    var passphrase by remember { mutableStateOf("") }

    fun applyProfile(profile: VaultProfile) {
        activeProfile = profile
        val s = profile.settings
        storageMode = s.storageMode
        vaultPath = s.localVaultPath
        endpoint = s.endpoint
        region = s.region
        bucket = s.bucket
        prefix = s.prefix
        accessKey = s.accessKey
        pathStyle = s.pathStyle
        leaveNoTracesWhenLocked = s.leaveNoTracesWhenLocked
        secretKey = String(profilesStore.loadSecretKey(profile.id))
        passphrase = String(profilesStore.loadVaultPassword(profile.id))
    }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf(heldSession) }
    var nodes by remember { mutableStateOf<List<VaultNode>>(emptyList()) }
    var recursivePaths by remember { mutableStateOf<List<String>>(emptyList()) }
    var currentDirId by remember { mutableStateOf(VaultSession.ROOT_DIR_ID) }
    var breadcrumb by remember { mutableStateOf(listOf("" to VaultSession.ROOT_DIR_ID)) }
    var downloadPreview by remember { mutableStateOf<String?>(null) }
    var uploadName by remember { mutableStateOf("android-upload.txt") }
    var uploadBody by remember { mutableStateOf("hello from CryptoMako Android") }
    var remoteChanged by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun connectionSettings(): VaultSettings = VaultSettings(
        storageMode = storageMode,
        endpoint = endpoint.trim(),
        region = region.trim().ifEmpty { "us-east-1" },
        bucket = bucket.trim(),
        prefix = prefix.trim(),
        accessKey = accessKey.trim(),
        localVaultPath = vaultPath.trim(),
        autoReconnect = false,
        pathStyle = pathStyle,
        leaveNoTracesWhenLocked = leaveNoTracesWhenLocked,
    )

    val vaultKey = remember(
        activeProfile?.id,
        storageMode,
        vaultPath,
        endpoint,
        bucket,
        prefix,
        leaveNoTracesWhenLocked,
    ) { VaultIdentity.key(connectionSettings()) }

    val vaultLocalCache = remember(vaultKey) { VaultLocalCache(context, vaultKey) }

    fun persistActiveProfile() {
        val id = activeProfile?.id ?: return
        val updated = activeProfile!!.copy(settings = connectionSettings())
        activeProfile = updated
        val list = profilesStore.loadProfiles().map { if (it.id == id) updated else it }
        profilesStore.saveProfiles(list)
        refreshProfiles()
        if (secretKey.isNotEmpty()) {
            profilesStore.saveSecretKey(id, secretKey.toCharArray())
        }
    }

    fun buildStore(): ObjectStore = when (storageMode) {
        VaultSettings.StorageMode.LOCAL -> LocalFilesystemObjectStore(File(vaultPath.trim()))
        VaultSettings.StorageMode.S3 -> S3ObjectStore(
            S3Config(
                endpoint = endpoint.trim(),
                region = region.trim().ifEmpty { "us-east-1" },
                bucket = bucket.trim(),
                prefix = prefix.trim(),
                accessKey = accessKey.trim(),
                secretKey = secretKey.toCharArray(),
                pathStyle = pathStyle,
            ),
        )
    }

    fun vaultPrefix(): String =
        if (storageMode == VaultSettings.StorageMode.S3) prefix.trim() else ""

    fun clearSessionUi() {
        session = null
        nodes = emptyList()
        recursivePaths = emptyList()
        passphrase = ""
        downloadPreview = null
        currentDirId = VaultSession.ROOT_DIR_ID
        breadcrumb = listOf("" to VaultSession.ROOT_DIR_ID)
        screen = Screen.VaultList
        status = null
        remoteChanged = false
    }

    fun lockVault() {
        RemoteChangeWatcher.onVaultLocked()
        LockVault.perform(context)
        clearSessionUi()
    }

    fun performLockAndErase() {
        busy = true
        scope.launch {
            LockWithLeaveNoTraces.waitForPendingUploads()
            withContext(Dispatchers.IO) {
                LockWithLeaveNoTraces.lockAndErase(context, vaultKey)
            }
            busy = false
            clearSessionUi()
            status = "Vault locked and local copies erased"
        }
    }

    fun requestLock() {
        if (leaveNoTracesWhenLocked && session != null) {
            showLockEraseDialog = true
        } else {
            lockVault()
        }
    }

    LaunchedEffect(session) {
        if (session != null) {
            while (true) {
                remoteChanged = RemoteChangeWatcher.remoteChanged
                kotlinx.coroutines.delay(2_000)
            }
        } else {
            remoteChanged = false
        }
    }

    LaunchedEffect(heldSession) {
        val s = heldSession ?: return@LaunchedEffect
        RemoteChangeWatcher.onVaultUnlocked(s)
        val result = withContext(Dispatchers.IO) {
            runCatching { s.list() to s.listRecursive() }
        }
        result.onSuccess { (root, all) ->
            nodes = root
            recursivePaths = all
        }.onFailure {
            LockVault.perform(context)
            session = null
            screen = Screen.VaultList
            error = "Session restore failed"
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("CryptoMako") },
                actions = {
                    if (session != null) {
                        TextButton(onClick = { screen = Screen.Backup }) { Text("Backup") }
                        TextButton(onClick = { screen = Screen.About }) { Text("About") }
                        TextButton(onClick = { requestLock() }) { Text("Lock") }
                    } else if (screen != Screen.About) {
                        TextButton(onClick = { screen = Screen.About }) { Text("About") }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (screen) {
                Screen.VaultList -> VaultListPane(
                    profiles = profiles,
                    onAddVault = {
                        error = null
                        screen = Screen.AddVault
                    },
                    onUnlock = { profile ->
                        error = null
                        applyProfile(profile)
                        screen = Screen.Unlock
                    },
                )

                Screen.AddVault -> AddVaultPane(
                    store = profilesStore,
                    existingNames = profiles.map { it.name },
                    onImportDone = { profile ->
                        refreshProfiles()
                        screen = Screen.VaultList
                        status = "Imported ${profile.name}"
                    },
                    onManualDone = { profile, secret, password ->
                        profilesStore.addProfile(profile)
                        if (secret.isNotEmpty()) profilesStore.saveSecretKey(profile.id, secret)
                        profilesStore.saveVaultPassword(profile.id, password)
                        refreshProfiles()
                        screen = Screen.VaultList
                        status = "Added ${profile.name}"
                    },
                    onCancel = { screen = Screen.VaultList },
                )

                Screen.Unlock -> {
                    val name = activeProfile?.name ?: "Vault"
                    Text("Unlock $name", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (storageMode == VaultSettings.StorageMode.LOCAL) vaultPath
                        else "$endpoint / $bucket / ${prefix.ifEmpty { "(root)" }}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = { Text("Passphrase") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    FilterChip(
                        selected = leaveNoTracesWhenLocked,
                        onClick = { leaveNoTracesWhenLocked = !leaveNoTracesWhenLocked },
                        label = { Text(LeaveNoTraces.SETTING_TITLE) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "When enabled, Lock and Erase waits for uploads, then wipes this vault's " +
                            "data on this device (off by default).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(
                        enabled = !busy && passphrase.isNotEmpty(),
                        onClick = {
                            busy = true
                            error = null
                            status = null
                            when (storageMode) {
                                VaultSettings.StorageMode.LOCAL -> {
                                    val dir = File(vaultPath.trim())
                                    if (!dir.isDirectory) {
                                        busy = false
                                        error = "Path is not a directory"
                                        return@Button
                                    }
                                    if (!File(dir, "vault.cryptomator").isFile) {
                                        busy = false
                                        error = "vault.cryptomator not found"
                                        return@Button
                                    }
                                }
                                VaultSettings.StorageMode.S3 -> {
                                    if (!endpoint.trim().startsWith("https://")) {
                                        busy = false
                                        error = "Endpoint must be HTTPS"
                                        return@Button
                                    }
                                    if (bucket.isBlank() || accessKey.isBlank() || secretKey.isBlank()) {
                                        busy = false
                                        error = "bucket, accessKey, and secretKey are required"
                                        return@Button
                                    }
                                }
                            }
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching {
                                        persistActiveProfile()
                                        activeProfile?.id?.let { id ->
                                            profilesStore.saveVaultPassword(id, passphrase.toCharArray())
                                        }
                                        val store = buildStore()
                                        val s = VaultSession.unlock(store, passphrase, vaultPrefix())
                                        Triple(s, s.list(), s.listRecursive())
                                    }
                                }
                                busy = false
                                result.onSuccess { (s, root, all) ->
                                    session = s
                                    VaultSessionHolder.set(s)
                                    // Lock cancelled periodic schedule; restore if user left it enabled.
                                    if (BackupPreferences(context).periodicEnabled) {
                                        BackupWorker.setPeriodicEnabled(context, true)
                                    }
                                    nodes = root
                                    recursivePaths = all
                                    currentDirId = VaultSession.ROOT_DIR_ID
                                    breadcrumb = listOf("" to VaultSession.ROOT_DIR_ID)
                                    passphrase = ""
                                    RemoteChangeWatcher.onVaultUnlocked(s)
                                    screen = Screen.Browser
                                }.onFailure { e ->
                                    error = when (e) {
                                        is VaultException.UnsupportedFormat ->
                                            "Unsupported format ${e.format} (require 8)"
                                        is VaultException -> e.message ?: "Unlock failed"
                                        else -> e.message ?: "Unlock failed"
                                    }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (busy) "Unlocking…" else "Unlock") }
                    TextButton(onClick = { screen = Screen.VaultList }) { Text("Back to vaults") }
                }

                Screen.Browser -> BrowserPane(
                    session = session,
                    nodes = nodes,
                    recursivePaths = recursivePaths,
                    breadcrumb = breadcrumb,
                    downloadPreview = downloadPreview,
                    uploadName = uploadName,
                    uploadBody = uploadBody,
                    busy = busy,
                    remoteChanged = remoteChanged,
                    onRefreshListing = {
                        val s = session ?: return@BrowserPane
                        busy = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching { s.list(currentDirId) to s.listRecursive() }
                            }
                            busy = false
                            result.onSuccess { (root, all) ->
                                nodes = root
                                recursivePaths = all
                                RemoteChangeWatcher.acknowledgeRefresh(s)
                                remoteChanged = false
                                status = "Listing refreshed"
                            }.onFailure { e ->
                                error = e.message ?: "Refresh failed"
                            }
                        }
                    },
                    onBreadcrumb = { index, id ->
                        currentDirId = id
                        breadcrumb = breadcrumb.take(index + 1)
                        session?.let { nodes = it.list(id) }
                    },
                    onOpenDir = { node ->
                        val childId = node.dirId ?: return@BrowserPane
                        currentDirId = childId
                        breadcrumb = breadcrumb + (node.cleartextName to childId)
                        session?.let { nodes = it.list(childId) }
                    },
                    onDownload = { node ->
                        busy = true
                        error = null
                        status = null
                        downloadPreview = null
                        scope.launch {
                            val parentPath = breadcrumb.drop(1).joinToString("/") { it.first }
                            val result = withContext(Dispatchers.IO) {
                                runCatching {
                                    val bytes = session!!.downloadCleartext(node)
                                    vaultLocalCache.writeDecrypted(parentPath, node, bytes)
                                    bytes
                                }
                            }
                            busy = false
                            result.onSuccess { bytes ->
                                val preview = String(bytes, StandardCharsets.UTF_8).take(512)
                                downloadPreview =
                                    "Downloaded ${node.cleartextName} (${bytes.size} bytes)\n$preview"
                                status = "Download OK: ${node.cleartextName}"
                            }.onFailure { e ->
                                error = e.message ?: "Download failed"
                            }
                        }
                    },
                    onUploadName = { uploadName = it },
                    onUploadBody = { uploadBody = it },
                    onUpload = {
                        busy = true
                        error = null
                        status = null
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching {
                                    val node = PendingUploads.track {
                                        session!!.uploadCleartextFile(
                                            parentDirId = currentDirId,
                                            cleartextName = uploadName.trim(),
                                            contents = uploadBody.toByteArray(StandardCharsets.UTF_8),
                                        )
                                    }
                                    Triple(node, session!!.list(currentDirId), session!!.listRecursive())
                                }
                            }
                            busy = false
                            result.onSuccess { (node, root, all) ->
                                nodes = root
                                recursivePaths = all
                                status = "Upload OK: ${node.cleartextName} → ${node.ciphertextKey}"
                            }.onFailure { e ->
                                error = e.message ?: "Upload failed"
                            }
                        }
                    },
                )

                Screen.Backup -> {
                    BackupPane(session = session)
                    TextButton(onClick = { screen = Screen.Browser }) { Text("Back to browser") }
                }

                Screen.About -> {
                    AboutPane()
                    TextButton(
                        onClick = {
                            screen = if (session != null) Screen.Browser else Screen.VaultList
                        },
                    ) { Text("Back") }
                }
            }

            if (busy) CircularProgressIndicator()
            status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }

    if (showLockEraseDialog) {
        AlertDialog(
            onDismissRequest = { showLockEraseDialog = false },
            title = { Text(LeaveNoTraces.SETTING_TITLE) },
            text = {
                Text(
                    buildString {
                        appendLine(
                            "Waits up to ${LeaveNoTraces.MANUAL_UPLOAD_WAIT_SECONDS}s for uploads, " +
                                "then erases this vault's data on this device:",
                        )
                        LeaveNoTraces.ERASED_ITEMS.forEach { appendLine("• $it") }
                        appendLine("Nothing is deleted from remote storage.")
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLockEraseDialog = false
                        performLockAndErase()
                    },
                ) { Text("Lock and Erase") }
            },
            dismissButton = {
                TextButton(onClick = { showLockEraseDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun BrowserPane(
    session: VaultSession?,
    nodes: List<VaultNode>,
    recursivePaths: List<String>,
    breadcrumb: List<Pair<String, String>>,
    downloadPreview: String?,
    uploadName: String,
    uploadBody: String,
    busy: Boolean,
    remoteChanged: Boolean,
    onRefreshListing: () -> Unit,
    onBreadcrumb: (Int, String) -> Unit,
    onOpenDir: (VaultNode) -> Unit,
    onDownload: (VaultNode) -> Unit,
    onUploadName: (String) -> Unit,
    onUploadBody: (String) -> Unit,
    onUpload: () -> Unit,
) {
    Text(
        "Format ${session?.config?.format} · ${session?.config?.cipherCombo}",
        style = MaterialTheme.typography.bodySmall,
    )
    if (remoteChanged) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.padding(12.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "Remote changed — refresh listing",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onRefreshListing, enabled = !busy) {
                    Text("Refresh")
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        breadcrumb.forEachIndexed { index, (name, id) ->
            val label = if (index == 0) "/" else name
            Text(
                text = label,
                modifier = Modifier.clickable { onBreadcrumb(index, id) },
                color = MaterialTheme.colorScheme.primary,
            )
            if (index < breadcrumb.lastIndex) Text("›")
        }
    }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 8.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    ) {
        items(nodes, key = { "${it.kind}:${it.cipherName}:${it.dirId}" }) { node ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        when (node.kind) {
                            NodeKind.DIRECTORY -> onOpenDir(node)
                            NodeKind.FILE -> onDownload(node)
                            NodeKind.SYMLINK -> Unit
                        }
                    },
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        when (node.kind) {
                            NodeKind.DIRECTORY -> "📁 ${node.cleartextName}/"
                            NodeKind.SYMLINK -> "🔗 ${node.cleartextName}"
                            NodeKind.FILE -> "📄 ${node.cleartextName}  (tap to download)"
                        },
                    )
                    node.size?.let {
                        Text("$it bytes ciphertext", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    downloadPreview?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    Text("Upload small cleartext file", style = MaterialTheme.typography.titleSmall)
    OutlinedTextField(value = uploadName, onValueChange = onUploadName, label = { Text("filename") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
    OutlinedTextField(value = uploadBody, onValueChange = onUploadBody, label = { Text("contents") }, modifier = Modifier.fillMaxWidth())
    Button(
        enabled = !busy && session != null && uploadName.isNotBlank(),
        onClick = onUpload,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(if (busy) "Working…" else "Upload") }
    Text("Recursive listing", style = MaterialTheme.typography.titleSmall)
    LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items(recursivePaths) { path ->
            Text(path, style = MaterialTheme.typography.bodySmall)
        }
    }
}
