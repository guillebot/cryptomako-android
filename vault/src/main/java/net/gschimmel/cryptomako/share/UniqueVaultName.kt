package net.gschimmel.cryptomako.share

object UniqueVaultName {
    /**
     * If [desired] is already taken (case-insensitive), returns "Name 2", "Name 3", …
     */
    fun allocate(desired: String, existingNames: Collection<String>): String {
        val taken = existingNames.map { it.lowercase() }.toSet()
        val base = desired.trim().ifEmpty { "Vault" }
        if (base.lowercase() !in taken) return base
        var n = 2
        while ("$base $n".lowercase() in taken) {
            n++
        }
        return "$base $n"
    }
}