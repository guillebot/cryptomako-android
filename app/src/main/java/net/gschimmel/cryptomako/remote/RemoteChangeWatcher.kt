package net.gschimmel.cryptomako.remote

import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.gschimmel.cryptomako.backup.BackupWorker
import net.gschimmel.cryptomako.backup.VaultSessionHolder
import net.gschimmel.cryptomako.vault.VaultSession
import net.gschimmel.cryptomako.vault.remote.RemoteChangeScheduler
import net.gschimmel.cryptomako.vault.remote.RemotePollPolicy

/**
 * Polls the open vault for remote listing changes while the app is foregrounded
 * (or Backup Sync WorkManager is running). Stops wakeups when backgrounded.
 */
object RemoteChangeWatcher : DefaultLifecycleObserver {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val scheduler = RemoteChangeScheduler()

    @Volatile
    private var appInForeground = false

    @Volatile
    private var consecutiveFailures = 0

    private var pollJob: Job? = null
    private lateinit var appContext: Context

    val remoteChanged: Boolean
        get() = scheduler.remoteChanged

    fun install(context: Context) {
        appContext = context.applicationContext
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        appInForeground = true
        maybeStartPolling(forceSoon = false)
    }

    override fun onStop(owner: LifecycleOwner) {
        appInForeground = false
        pollJob?.cancel()
        pollJob = null
    }

    fun onVaultUnlocked(session: VaultSession) {
        scheduler.captureBaseline(session.remoteListingFingerprint(), System.currentTimeMillis())
        consecutiveFailures = 0
        maybeStartPolling(forceSoon = true)
    }

    fun onVaultLocked() {
        pollJob?.cancel()
        pollJob = null
        scheduler.clear()
        consecutiveFailures = 0
    }

    fun acknowledgeRefresh(session: VaultSession) {
        scheduler.captureBaseline(session.remoteListingFingerprint(), System.currentTimeMillis())
        consecutiveFailures = 0
    }

    fun noteUserActivity() {
        scheduler.policy.noteActivity()
    }

    private fun maybeStartPolling(forceSoon: Boolean) {
        if (VaultSessionHolder.session == null) return
        if (pollJob?.isActive == true) {
            if (forceSoon) {
                scope.launch {
                    runOnePass(force = true)
                }
            }
            return
        }
        pollJob = scope.launch {
            if (forceSoon) {
                runOnePass(force = true)
            }
            while (isActive && VaultSessionHolder.session != null) {
                val session = VaultSessionHolder.session ?: break
                val backupActive = isBackupSyncRunning()
                val suspended = isSuspended(backupActive)
                val wait = scheduler.delayMillis(
                    vaultLocked = false,
                    treatAsOffline = consecutiveFailures > 0,
                    appInForeground = appInForeground,
                    backupSyncActive = backupActive,
                )
                if (wait == Long.MAX_VALUE) break
                delay(wait)
                runOnePass(force = false)
            }
        }
    }

    private suspend fun runOnePass(force: Boolean) {
        val session = VaultSessionHolder.session ?: return
        val backupActive = isBackupSyncRunning()
        val suspended = isSuspended(backupActive)
        val result = scheduler.runPassIfDue(
            nowMillis = System.currentTimeMillis(),
            force = force,
            suspended = suspended,
        ) {
            session.remoteListingFingerprint()
        }
        when (result?.outcome) {
            RemotePollPolicy.Outcome.FAILED -> consecutiveFailures++
            RemotePollPolicy.Outcome.CHANGED,
            RemotePollPolicy.Outcome.UNCHANGED,
            -> consecutiveFailures = 0
            null -> {}
        }
    }

    private fun isSuspended(backupActive: Boolean): Boolean {
        if (VaultSessionHolder.session == null) return true
        return !appInForeground && !backupActive
    }

    private fun isBackupSyncRunning(): Boolean {
        if (!::appContext.isInitialized) return false
        val wm = WorkManager.getInstance(appContext)
        val names = BackupWorker.lockCancelWorkNames()
        return names.any { name ->
            wm.getWorkInfosForUniqueWork(name).get().any {
                it.state == WorkInfo.State.RUNNING
            }
        }
    }
}