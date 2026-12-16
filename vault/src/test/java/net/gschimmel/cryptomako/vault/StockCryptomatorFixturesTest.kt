package net.gschimmel.cryptomako.vault

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.StandardCharsets

/** Guards parity with monorepo `linux/internal/vault/stock_test.go` stock file contents. */
class StockCryptomatorFixturesTest {

    @Test
    fun cafeResumeContentMatchesStockMakeJava() {
        val cafe = StockCryptomatorFixtures.files.first { it.first.endsWith("résumé.txt") }
        assertEquals("accents\n", String(cafe.second, StandardCharsets.UTF_8))
    }
}