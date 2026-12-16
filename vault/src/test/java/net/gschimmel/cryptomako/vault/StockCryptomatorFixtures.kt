package net.gschimmel.cryptomako.vault

import java.nio.charset.StandardCharsets

/**
 * Expected tree for [fixtures/interop/cryptomator](https://github.com/guillebot/cryptomako) as
 * built by stock Cryptomator (`Make.java` / cryptofs 2.13.0). Differs from [GoldenFixtures] (CryptoMako
 * golden tree); matches Linux `stockFiles` and Swift `StockCryptomatorVaultTests`.
 */
object StockCryptomatorFixtures {
    private val longFileLeaf = "long-name-".repeat(18) + "end.txt"
    val longDirLeaf: String = "long-dir-".repeat(20) + "end"

    val files: List<Pair<String, ByteArray>> = listOf(
        "/hello.txt" to "hello cryptomako\n".toByteArray(StandardCharsets.UTF_8),
        "/café résumé.txt" to "accents\n".toByteArray(StandardCharsets.UTF_8),
        "/notes/todo.md" to "buy milk\nwalk the dog\n".toByteArray(StandardCharsets.UTF_8),
        "/$longFileLeaf" to "long\n".toByteArray(StandardCharsets.UTF_8),
        "/empty.txt" to byteArrayOf(),
    )

    val directoryPaths: List<String> = listOf(
        "/notes/deeper",
        "/$longDirLeaf",
    )
}