package net.gschimmel.cryptomako.vault

import org.junit.Assert.assertEquals
import org.junit.Test

class ConflictNamingTest {

    @Test
    fun numberedNameFormat() {
        assertEquals("a 2.txt", ConflictNaming.numberedName("a.txt", 2))
        assertEquals("README 3", ConflictNaming.numberedName("README", 3))
    }

    @Test
    fun uniqueNameInFolderSkipsTaken() {
        val taken = setOf("doc.txt", "doc 2.txt")
        assertEquals("doc.txt", ConflictNaming.uniqueNameInFolder("doc.txt", emptySet()))
        assertEquals("doc 2.txt", ConflictNaming.uniqueNameInFolder("doc.txt", setOf("doc.txt")))
        assertEquals("doc 3.txt", ConflictNaming.uniqueNameInFolder("doc.txt", taken))
    }
}