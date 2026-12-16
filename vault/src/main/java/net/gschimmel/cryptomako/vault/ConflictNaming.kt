package net.gschimmel.cryptomako.vault

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

object ConflictNaming {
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

    /**
     * Picks [cleartextName] or `name 2.ext`, `name 3.ext`, … when names in [taken] collide
     * (same rule as CryptoMako Trash moves).
     */
    fun uniqueNameInFolder(cleartextName: String, taken: Set<String>): String {
        if (!taken.contains(cleartextName)) return cleartextName
        var n = 2
        while (true) {
            val candidate = numberedName(cleartextName, n++)
            if (!taken.contains(candidate)) return candidate
        }
    }

    private fun splitExt(name: String): Pair<String, String> {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return name to ""
        return name.substring(0, dot) to name.substring(dot)
    }
}