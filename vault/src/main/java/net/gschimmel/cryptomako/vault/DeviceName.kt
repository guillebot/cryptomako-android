package net.gschimmel.cryptomako.vault

/**
 * Device label for conflict-copy filenames. Android callers pass
 * [android.os.Build.MODEL] (and optionally manufacturer) from the app layer.
 */
object DeviceName {
    fun clean(device: String): String {
        val d = device.trim().replace("/", "").replace(":", "")
        return d.ifEmpty { "unknown device" }
    }

    /** JVM tests and headless backup without Android context. */
    @JvmStatic
    fun forTests(): String = "Android Test Device"
}