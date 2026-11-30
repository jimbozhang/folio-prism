package com.jimbozhang.folioprism.data.web

import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.domain.quote.Quote
import com.jimbozhang.folioprism.domain.quote.QuoteSnapshot
import java.math.BigDecimal
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebQuoteStoreTest {

  private val snapshot =
      QuoteSnapshot(
          quotes =
              mapOf(
                  "voo" to
                      Quote(
                          instrumentId = "voo",
                          price = BigDecimal("650.71"),
                          currency = "USD",
                          name = "VOO",
                          updateTime = "2026-11-30T10:00:00+08:00",
                          source = "test",
                      )
              ),
          fxRates = mapOf("USD" to BigDecimal("7.2")),
      )

  @Test
  fun servesThePhoneSnapshotWithoutFetching() {
    val store =
        WebQuoteStore(
            snapshotProvider = { snapshot },
            fetchedAtProvider = { "2026-11-30T10:00:00+08:00" },
        )
    val served = runBlocking { store.ensure(PortfolioData()) }
    assertEquals(snapshot, served)
    assertEquals("2026-11-30T10:00:00+08:00", store.fetchedAt())
  }

  @Test
  fun missingSnapshotExplainsWherePricesComeFrom() {
    val store = WebQuoteStore(snapshotProvider = { null }, fetchedAtProvider = { null })
    val served = runBlocking { store.ensure(PortfolioData()) }
    assertTrue(served.quotes.isEmpty())
    assertEquals(1, served.failures.size)
    assertTrue(served.failures.first().message.contains("手机端"))
    assertNull(store.fetchedAt())
  }
}
