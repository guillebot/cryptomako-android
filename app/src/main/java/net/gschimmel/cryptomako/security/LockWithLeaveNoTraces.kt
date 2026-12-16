package net.gschimmel.cryptomako.security

import android.content.Context
import kotlinx.coroutines.delay
import net.gschimmel.cryptomako.backup.LockVault
import net.gschimmel.cryptomako.remote.RemoteChangeWatcher
import net.gschimmel.cryptomako.settings.LeaveNoTraces

object LockWithLeaveNoTraces {

    suspend fun waitForPendingUploads(maxSeconds: Int = LeaveNoTraces.MANUAL_UPLOAD_WAIT_SECONDS) {
        val deadline = System.currentTimeMillis() + maxSeconds * 1000L
        while (PendingUploads.count() > 0 && System.currentTimeMillis() < deadline) {
            delay(200)
        }
    }

    fun lockAndErase(context: Context, vaultKey: String) {
        RemoteChangeWatcher.onVaultLocked()
        LockVault.perform(context)
        LeaveNoTracesEraser.erase(context, vaultKey)
    }
}