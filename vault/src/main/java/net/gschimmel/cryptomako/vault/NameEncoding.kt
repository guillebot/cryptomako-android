package net.gschimmel.cryptomako.vault

/**
 * Cryptomator encrypted filename spellings: writers use padded base64url; readers
 * accept padded and unpadded (legacy CryptoMako / Windows before 1.2.7).
 */
internal object NameEncoding {
    fun padBase64Url(bare: String): String {
        return when (bare.length % 4) {
            2 -> "$bare=="
            3 -> "$bare="
            else -> bare
        }
    }

    /** Other spelling of a `<name>.c9r` object key, or empty when identical. */
    fun twinKey(key: String): String {
        if (!key.endsWith(DirLayout.FILE_SUFFIX)) return ""
        val slash = key.lastIndexOf('/')
        val dir = if (slash >= 0) key.substring(0, slash + 1) else ""
        val file = if (slash >= 0) key.substring(slash + 1) else key
        val bare = file.removeSuffix(DirLayout.FILE_SUFFIX)
        val other = if (bare.endsWith("=")) {
            bare.trimEnd('=')
        } else {
            padBase64Url(bare)
        }
        if (other == bare) return ""
        return dir + other + DirLayout.FILE_SUFFIX
    }

    /** Unpadded .c9s folder contents key for a padded shortened folder, if different. */
    fun unpaddedC9sContentsKey(paddedFolderPrefix: String): String? {
        val folder = paddedFolderPrefix.trimEnd('/')
        val slash = folder.lastIndexOf('/')
        if (slash < 0) return null
        val hash = folder.substring(slash + 1).removeSuffix(DirLayout.SHORT_SUFFIX)
        val bare = hash.trimEnd('=')
        if (bare == hash) return null
        return "${folder.substring(0, slash + 1)}$bare${DirLayout.SHORT_SUFFIX}/${DirLayout.CONTENTS_FILE}"
    }
}