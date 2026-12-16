package net.gschimmel.cryptomako

import android.app.Application
import net.gschimmel.cryptomako.remote.RemoteChangeWatcher

class CryptoMakoApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        RemoteChangeWatcher.install(this)
    }
}