package net.gschimmel.cryptomako

import android.app.Application
import net.gschimmel.cryptomako.remote.RemoteChangeWatcher
import net.gschimmel.cryptomako.security.LeaveNoTracesEraser
import net.gschimmel.cryptomako.settings.LeaveNoTraces
import net.gschimmel.cryptomako.settings.SettingsStore
import net.gschimmel.cryptomako.settings.VaultIdentity

class CryptoMakoApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        RemoteChangeWatcher.install(this)
        val settings = SettingsStore(this).load()
        if (settings.leaveNoTracesWhenLocked && settings.isComplete) {
            LeaveNoTracesEraser.erase(this, VaultIdentity.key(settings))
        }
    }
}