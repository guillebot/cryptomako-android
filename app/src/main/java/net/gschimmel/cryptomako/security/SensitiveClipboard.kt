package net.gschimmel.cryptomako.security

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle

object SensitiveClipboard {
    private const val CLEAR_MS = 60_000L

    fun copy(context: Context, label: String, text: String) {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText(label, text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        cm.setPrimaryClip(clip)
        val copied = clip
        Handler(Looper.getMainLooper()).postDelayed({
            if (cm.primaryClip == copied) {
                cm.clearPrimaryClip()
            }
        }, CLEAR_MS)
    }
}