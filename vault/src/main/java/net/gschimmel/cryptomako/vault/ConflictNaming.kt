package net.gschimmel.cryptomako.vault

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

internal object ConflictNaming {
    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HHmm")

    fun conflictName(name: String, device: String, at: LocalDateTime, n: Int): String {
        var tag = "Conflict from ${DeviceName.clean(device)} ${at.format(STAMP)}"
        if (n > 1) tag += " $n"
        val (base, ext) = splitExt(name)
        return "$base ($tag)$ext"
    }

    fun numberedName(name: String, n: Int): String {
        val (base, ext) = splitExt(name)
        return "$base $n$ext"
    }

    private fun splitExt(name: String): Pair<String, String> {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return name to ""
        return name.substring(0, dot) to name.substring(dot)
    }
}