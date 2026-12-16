package net.gschimmel.cryptomako.store

/**
 * S3-style upload precondition. [ifNoneMatch] maps to `If-None-Match: *` (create-only).
 * [ifMatch] maps to `If-Match` on updates.
 */
data class PutCondition(
    val ifMatch: String? = null,
    val ifNoneMatch: Boolean = false,
) {
    init {
        require(!(ifNoneMatch && ifMatch != null)) {
            "If-None-Match and If-Match are mutually exclusive"
        }
    }

    companion object {
        val NONE = PutCondition()
        val CREATE_ONLY = PutCondition(ifNoneMatch = true)
    }
}