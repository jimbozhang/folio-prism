package com.jimbozhang.folioprism.data.history

import com.jimbozhang.folioprism.domain.history.PriceHistoryData
import com.jimbozhang.folioprism.domain.history.PriceSeries
import java.io.File
import java.math.BigDecimal
import java.nio.file.Files
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceHistoryRepositoryTest {

  private fun tempRepo(): Pair<PriceHistoryRepository, File> {
    val dir = Files.createTempDirectory("price-history").toFile()
    val file = File(dir, "price-history.json")
    return PriceHistoryRepository(file) to file
  }

  @Test
  fun `save writes indented json like the main data file`() = runBlocking {
    val (repo, file) = tempRepo()
    repo.save(PriceHistoryData())
    val text = file.readText(Charsets.UTF_8)
    // Same layout as the app-written folio-prism.json: pretty print with the
    // default four-space indent, one field per line.
    assertTrue(text.contains("\n    \"schemaVersion\": 1"))
    assertTrue(text.startsWith("{\n"))
  }

  @Test
  fun `compact files from older versions still load`() = runBlocking {
    val (repo, file) = tempRepo()
    file.writeText("""{"schemaVersion":1,"updatedAt":"","quotes":{}}""", Charsets.UTF_8)
    val loaded = repo.load()
    assertEquals(1, loaded.schemaVersion)
    assertTrue(loaded.quotes.isEmpty())
  }

  /**
   * A series without failures must not carry a wall of explicit nulls: unset optional fields are
   * omitted from the written file. Files written by older versions with explicit nulls still decode
   * into the same state.
   */
  @Test
  fun `unset failure fields are omitted and explicit nulls still load`() = runBlocking {
    val (repo, file) = tempRepo()
    repo.save(
        PriceHistoryData(
            quotes = mapOf("ins_a" to PriceSeries(auto = mapOf("2026-01-01" to "1.0")))
        )
    )
    val text = file.readText(Charsets.UTF_8)
    assertFalse(text.contains("failedSource"))
    assertFalse(text.contains("failedReason"))
    assertFalse(text.contains("retryUntilMs"))
    assertFalse(text.contains("lastFailedAtMs"))
    assertTrue(text.contains("\"1.0\""))

    // An older file with the fields present as nulls decodes unchanged.
    val (repo2, file2) = tempRepo()
    file2.writeText(
        """
        {"schemaVersion":1,"updatedAt":"","quotes":{"ins_a":{"auto":{"2026-01-01":"1.0"},
        "manual":{},"lastAutoFetchAt":null,"source":null,"retryUntilMs":null,
        "lastFailedAtMs":null,"failedSource":null,"failedReason":null}}}
        """
            .trimIndent(),
        Charsets.UTF_8,
    )
    val loaded = repo2.load()
    assertEquals("1.0", loaded.quotes["ins_a"]?.auto?.get("2026-01-01"))
    assertNull(loaded.quotes["ins_a"]?.failedSource)
    assertNull(loaded.quotes["ins_a"]?.failedReason)
  }

  /** The pre-rename price-cache.json is renamed into place on the first load. */
  @Test
  fun `legacy cache file is migrated once`() = runBlocking {
    val dir = Files.createTempDirectory("price-history-migrate").toFile()
    val file = File(dir, "price-history.json")
    val legacy = File(dir, "price-cache.json")
    legacy.writeText(
        """{"schemaVersion":1,"updatedAt":"t","quotes":{"ins_fund":{"auto":{"2026-01-02":"1.3"}}}}""",
        Charsets.UTF_8,
    )
    val repo = PriceHistoryRepository(file)

    val loaded = repo.load()

    assertEquals("1.3", loaded.quotes["ins_fund"]?.auto?.get("2026-01-02"))
    assertTrue(file.exists())
    assertFalse(legacy.exists())
    // The second load does not touch the legacy name again.
    val again = repo.load()
    assertEquals("1.3", again.quotes["ins_fund"]?.auto?.get("2026-01-02"))
  }

  /** An existing new file wins: the legacy file is never read or removed then. */
  @Test
  fun `migration does not overwrite an existing new file`() = runBlocking {
    val dir = Files.createTempDirectory("price-history-keep").toFile()
    val file = File(dir, "price-history.json")
    val legacy = File(dir, "price-cache.json")
    file.writeText("""{"schemaVersion":1,"updatedAt":"","quotes":{}}""", Charsets.UTF_8)
    legacy.writeText(
        """{"schemaVersion":1,"updatedAt":"old","quotes":{"x":{"auto":{}}}}""",
        Charsets.UTF_8,
    )
    val repo = PriceHistoryRepository(file)

    val loaded = repo.load()

    assertTrue(loaded.quotes.isEmpty())
    assertTrue(legacy.exists())
  }

  /** raw() backs the web download: null before the first save, file text after. */
  @Test
  fun `raw reflects the file on disk`() = runBlocking {
    val (repo, file) = tempRepo()
    assertNull(repo.raw())
    file.writeText("hello", Charsets.UTF_8)
    assertEquals("hello", repo.raw())
  }

  /** mergeSeries folds fetched prices into the auto map and keeps manual entries untouched. */
  @Test
  fun `merge series keeps manual entries and stamps fetch info`() = runBlocking {
    val repo = tempRepo().first
    val history =
        PriceHistoryData(
            quotes =
                mapOf(
                    "ins_fund" to
                        PriceSeries(
                            auto = linkedMapOf("2026-01-01" to "1.2"),
                            manual = linkedMapOf("2026-01-05" to "9.9"),
                        )
                )
        )

    val merged =
        repo.mergeSeries(
            history,
            "ins_fund",
            mapOf(
                LocalDate.of(2026, 1, 2) to BigDecimal("1.3"),
                // A refetched date overwrites the auto value.
                LocalDate.of(2026, 1, 1) to BigDecimal("1.25"),
            ),
            source = "tencent kline (sh513500)",
            fetchedAt = "fetched",
        )

    val series = merged.quotes.getValue("ins_fund")
    assertEquals("1.25", series.auto["2026-01-01"])
    assertEquals("1.3", series.auto["2026-01-02"])
    assertEquals("9.9", series.manual["2026-01-05"])
    assertEquals("tencent kline (sh513500)", series.source)
    assertEquals("fetched", series.lastAutoFetchAt)
  }

  /** Empty price maps leave the history untouched (no pointless fetch stamping). */
  @Test
  fun `merge with empty prices is a no-op`() {
    val repo = tempRepo().first
    val history = PriceHistoryData(quotes = mapOf("ins_fund" to PriceSeries()))
    assertEquals(history, repo.mergeSeries(history, "ins_fund", emptyMap(), "src"))
  }
}
