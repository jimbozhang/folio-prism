package com.jimbozhang.folioprism.data.price

import com.jimbozhang.folioprism.domain.quote.FxCache
import com.jimbozhang.folioprism.domain.quote.QuoteCache
import com.jimbozhang.folioprism.domain.quote.QuoteCacheEntry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QuoteCacheStoreTest {

  @get:Rule val tempFolder = TemporaryFolder()

  private fun entry(price: String) =
      QuoteCacheEntry(
          price = price,
          currency = "CNY",
          name = "Fund",
          updateTime = "2026-12-15",
          source = "eastmoney fundmobapi (batch)",
          route = "FundBatch",
          fetchedAt = "2026-12-15T20:00:00+08:00",
      )

  @Test
  fun missingFileLoadsEmptyCache() = runBlocking {
    val store = QuoteCacheStore(File(tempFolder.root, "absent.json"))
    assertEquals(QuoteCache(), store.load())
  }

  @Test
  fun corruptFileLoadsEmptyCache() = runBlocking {
    val file = File(tempFolder.root, "corrupt.json")
    file.writeText("{ not json")
    assertEquals(QuoteCache(), QuoteCacheStore(file).load())
  }

  @Test
  fun saveLoadRoundTripKeepsEntries() = runBlocking {
    val file = File(tempFolder.root, "roundtrip.json")
    val cache =
        QuoteCache(
            updatedAt = "2026-12-15T20:00:00+08:00",
            entries = mapOf("a" to entry("1.5"), "b" to entry("2.5")),
        )
    QuoteCacheStore(file).save(cache)
    assertEquals(cache, QuoteCacheStore(file).load())
  }

  @Test
  fun saveLoadRoundTripKeepsFxWindow() = runBlocking {
    val file = File(tempFolder.root, "fx-roundtrip.json")
    val cache =
        QuoteCache(
            updatedAt = "2026-12-15T20:00:00+08:00",
            fx =
                FxCache(
                    rates = mapOf("USD" to "7.1234", "HKD" to "0.9133"),
                    lastUpdateUnix = 1797292951L,
                    nextUpdateUnix = 1797380621L,
                    fetchedAt = "2026-12-15T20:00:00+08:00",
                ),
            entries = mapOf("a" to entry("1.5")),
        )
    QuoteCacheStore(file).save(cache)
    assertEquals(cache, QuoteCacheStore(file).load())
  }

  @Test
  fun savedFileIsHumanReadableAndLeavesNoTempFile() = runBlocking {
    val file = File(tempFolder.root, "pretty.json")
    QuoteCacheStore(file)
        .save(
            QuoteCache(
                updatedAt = "2026-12-15T20:00:00+08:00",
                entries = mapOf("a" to entry("1.5")),
            )
        )

    val text = file.readText()
    assertTrue(text.contains("\n"))
    assertTrue(text.contains("\"schemaVersion\": 1"))
    assertFalse(File(tempFolder.root, "pretty.json.tmp").exists())
  }

  @Test
  fun saveReplacesPreviousContent() = runBlocking {
    val file = File(tempFolder.root, "replace.json")
    val store = QuoteCacheStore(file)
    store.save(
        QuoteCache(updatedAt = "1", entries = mapOf("a" to entry("1.5"), "b" to entry("2.5")))
    )
    store.save(QuoteCache(updatedAt = "2", entries = mapOf("a" to entry("1.75"))))

    assertEquals(QuoteCache(updatedAt = "2", entries = mapOf("a" to entry("1.75"))), store.load())
  }
}
