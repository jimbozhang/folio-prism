package com.jimbozhang.folioprism.data.history

import com.jimbozhang.folioprism.data.price.HttpFetcher
import com.jimbozhang.folioprism.domain.CASH_CNY
import com.jimbozhang.folioprism.domain.CASH_USD
import com.jimbozhang.folioprism.domain.FUND
import com.jimbozhang.folioprism.domain.GOLD
import com.jimbozhang.folioprism.domain.INST_A
import com.jimbozhang.folioprism.domain.US_EQ
import com.jimbozhang.folioprism.domain.assertDecimal
import com.jimbozhang.folioprism.domain.cashInstrument
import com.jimbozhang.folioprism.domain.history.PriceHistoryData
import com.jimbozhang.folioprism.domain.history.PriceSeries
import com.jimbozhang.folioprism.domain.model.CategoryIds
import com.jimbozhang.folioprism.domain.model.QuoteConfig
import com.jimbozhang.folioprism.domain.model.QuoteMode
import com.jimbozhang.folioprism.domain.money.bd
import com.jimbozhang.folioprism.domain.opening
import com.jimbozhang.folioprism.domain.portfolio
import com.jimbozhang.folioprism.domain.quotedInstrument
import com.jimbozhang.folioprism.domain.ref
import com.jimbozhang.folioprism.domain.transfer
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoricalPriceServiceTest {

  private val fundJs =
      """var fS_name="Fund";var Data_netWorthTrend = [{"x":1767225600000,"y":1.2},{"x":1767312000000,"y":1.3}];var x=1;"""
  private val usJson = """var x=([{"d":"2026-01-01","c":"100"},{"d":"2026-01-02","c":"101"}]);"""
  private val goldJson =
      """var _AU0=([{"d":"2026-01-01","c":"900"},{"d":"2026-01-02","c":"901"}]);"""

  private class FakeFetcher(private val handler: (String) -> String?) : HttpFetcher {
    var requestCount = 0
      private set

    val urls = mutableListOf<String>()

    override suspend fun get(url: String): String {
      requestCount++
      urls += url
      return handler(url) ?: error("no fake response for $url")
    }
  }

  /**
   * Answers any ranged tencent kline request with a close for every calendar day in the requested
   * range, so coverage checks pass for whatever window was asked for. A no-range (fallback) URL
   * does not match and therefore fails.
   */
  private fun tencentEveryDayResponse(url: String, key: String = "sh513500"): String? {
    val match = Regex("day,([^,]+),([^,]+),").find(url) ?: return null
    val from = LocalDate.parse(match.groupValues[1])
    val to = LocalDate.parse(match.groupValues[2])
    val rows =
        generateSequence(from) { it.plusDays(1) }
            .takeWhile { !it.isAfter(to) }
            .joinToString(",") { day ->
              "[\"${day}\",\"1.0\",\"${day.dayOfMonth}.5\",\"1.0\",\"1.0\",\"1\"]"
            }
    return """{"data":{"$key":{"qfqday":[$rows]}}}"""
  }

  private fun newRepo(name: String): Pair<File, PriceHistoryRepository> {
    val dir = Files.createTempDirectory(name).toFile()
    return dir to PriceHistoryRepository(File(dir, "price-history.json"))
  }

  /** The holding windows are the quantity-positive intervals; a repurchase gap is not one. */
  @Test
  fun lifecycleWindowsDeriveHoldingPeriodsAndSkipRepurchaseGaps() = runBlocking {
    val data =
        portfolio(
            instruments =
                listOf(
                    quotedInstrument("etf", CategoryIds.US_EQUITY, code = "513500"),
                    cashInstrument(CASH_CNY, "CNY"),
                ),
            events =
                listOf(
                    opening(
                        ref(INST_A, "etf"),
                        quantity = "10",
                        date = "2025-06-01T00:00:00+08:00",
                    ),
                    transfer(
                        ref(INST_A, "etf"),
                        ref(INST_A, CASH_CNY),
                        fromQuantity = "10",
                        toQuantity = "2000",
                        date = "2026-01-10T00:00:00+08:00",
                    ),
                    opening(
                        ref(INST_A, "etf"),
                        quantity = "5",
                        date = "2026-03-01T00:00:00+08:00",
                    ),
                ),
        )
    val (dir, repo) = newRepo("history-windows")
    val service = HistoricalPriceService(FakeFetcher { null }, repo, now = { "now" })

    val windows = service.lifecycleWindows(data, LocalDate.of(2026, 6, 1))

    assertEquals(
        listOf(
            LifecycleWindow(LocalDate.of(2025, 6, 1), LocalDate.of(2026, 1, 10)),
            LifecycleWindow(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 6, 1)),
        ),
        windows["etf"],
    )

    dir.deleteRecursively()
    Unit
  }

  /** Every routable source is maintained up to today; cash is never fetched. */
  @Test
  fun maintainsAllSupportedSources() = runBlocking {
    val data =
        portfolio(
            instruments =
                listOf(
                    cashInstrument(CASH_USD, "USD"),
                    quotedInstrument(FUND, CategoryIds.GROWTH, code = "008163"),
                    quotedInstrument("etf", CategoryIds.US_EQUITY, code = "513500"),
                    quotedInstrument(US_EQ, CategoryIds.US_EQUITY, currency = "USD", code = "VOO"),
                    quotedInstrument(GOLD, CategoryIds.GOLD, code = "AU9999"),
                ),
            events =
                listOf(
                    opening(
                        ref(INST_A, FUND),
                        quantity = "10",
                        date = "2026-01-01T00:00:00+08:00",
                    ),
                    opening(
                        ref(INST_A, "etf"),
                        quantity = "10",
                        date = "2026-01-01T00:00:00+08:00",
                    ),
                    opening(
                        ref(INST_A, US_EQ),
                        quantity = "1",
                        date = "2026-01-01T00:00:00+08:00",
                    ),
                    opening(
                        ref(INST_A, GOLD),
                        quantity = "1",
                        date = "2026-01-01T00:00:00+08:00",
                    ),
                    opening(
                        ref(INST_A, CASH_USD),
                        amount = "100",
                        date = "2026-01-01T00:00:00+08:00",
                    ),
                ),
        )
    val fetcher = FakeFetcher { url ->
      when {
        url.contains("pingzhongdata/008163") -> fundJs
        url.contains("param=sh513500") -> tencentEveryDayResponse(url)
        url.contains("US_MinKService.getDailyK") -> usJson
        url.contains("InnerFuturesNewService.getDailyKLine") -> goldJson
        else -> null
      }
    }
    val (dir, repo) = newRepo("history-maintain")
    val service = HistoricalPriceService(fetcher, repo, now = { "now" })
    val today = LocalDate.of(2026, 1, 3) // Saturday: the end check accepts Friday closes.

    val result = service.maintain(data, today)

    assertTrue(result.logs.any { it.contains("history ok: 008163") })
    assertTrue(result.logs.any { it.contains("history ok: 513500") })
    assertTrue(result.logs.any { it.contains("history ok: VOO") })
    assertTrue(result.logs.any { it.contains("history ok: AU9999") })
    // Cash is routed away silently: no fetch, no log, no stored series.
    assertTrue(result.logs.none { it.contains("history") && it.contains("USD") })
    assertNull(result.history.quotes[CASH_USD])
    assertDecimal("1.2", result.history.quotes[FUND]?.auto?.get("2026-01-01")?.let(::bd))
    assertDecimal("2.5", result.history.quotes["etf"]?.auto?.get("2026-01-02")?.let(::bd))
    assertDecimal("101", result.history.quotes[US_EQ]?.auto?.get("2026-01-02")?.let(::bd))
    assertDecimal("901", result.history.quotes[GOLD]?.auto?.get("2026-01-02")?.let(::bd))

    // A second run over the same day costs nothing: every window is covered.
    val requestsAfterFirst = fetcher.requestCount
    val second = service.maintain(data, today)
    assertTrue(second.logs.any { it.contains("history complete: 008163") })
    assertTrue(second.logs.any { it.contains("history complete: 513500") })
    assertTrue(second.logs.any { it.contains("history complete: VOO") })
    assertTrue(second.logs.any { it.contains("history complete: AU9999") })
    assertEquals(requestsAfterFirst, fetcher.requestCount)

    dir.deleteRecursively()
    Unit
  }

  @Test
  fun explicitFundSourceUsesFundHistoryEvenForBondCategory() = runBlocking {
    // A bond-category fund quoted from the fund API must fetch fund
    // history; the exchange kline source has no data for it.
    val bondFund =
        quotedInstrument("bondfund", CategoryIds.CN_BOND, code = "006961")
            .copy(quote = QuoteConfig(mode = QuoteMode.AUTO, source = "fund"))
    val data =
        portfolio(
            instruments = listOf(bondFund),
            events =
                listOf(
                    opening(
                        ref(INST_A, "bondfund"),
                        quantity = "10",
                        date = "2026-01-01T00:00:00+08:00",
                    )
                ),
        )
    val fetcher = FakeFetcher { url ->
      when {
        url.contains("pingzhongdata/006961") -> fundJs
        else -> null
      }
    }
    val (dir, repo) = newRepo("history-bondfund")
    val service = HistoricalPriceService(fetcher, repo, now = { "now" })

    val result = service.maintain(data, LocalDate.of(2026, 1, 3))

    assertTrue(result.logs.any { it.contains("history ok: 006961") })
    assertTrue(result.logs.none { it.contains("history failed: 006961") })
    assertDecimal("1.2", result.history.quotes["bondfund"]?.auto?.get("2026-01-01")?.let(::bd))

    dir.deleteRecursively()
    Unit
  }

  /** The gap between a close and a repurchase is never fetched. */
  @Test
  fun closeAndRepurchaseSkipsTheGap() = runBlocking {
    val data =
        portfolio(
            instruments =
                listOf(
                    quotedInstrument("etf", CategoryIds.US_EQUITY, code = "513500"),
                    cashInstrument(CASH_CNY, "CNY"),
                ),
            events =
                listOf(
                    opening(
                        ref(INST_A, "etf"),
                        quantity = "10",
                        date = "2025-06-01T00:00:00+08:00",
                    ),
                    transfer(
                        ref(INST_A, "etf"),
                        ref(INST_A, CASH_CNY),
                        fromQuantity = "10",
                        toQuantity = "2000",
                        date = "2026-01-10T00:00:00+08:00",
                    ),
                    opening(
                        ref(INST_A, "etf"),
                        quantity = "5",
                        date = "2026-03-01T00:00:00+08:00",
                    ),
                ),
        )
    val fetcher = FakeFetcher { url -> tencentEveryDayResponse(url) }
    val (dir, repo) = newRepo("history-gap")
    val service = HistoricalPriceService(fetcher, repo, now = { "now" })

    val result = service.maintain(data, LocalDate.of(2026, 3, 5))

    // One request per holding window, none for the 2026-01-11..2026-02-28 gap.
    assertEquals(2, fetcher.requestCount)
    assertTrue(fetcher.urls.any { it.contains("day,2025-06-01,2026-01-10,") })
    assertTrue(fetcher.urls.any { it.contains("day,2026-03-01,2026-03-05,") })
    assertTrue(fetcher.urls.none { it.contains("2026-02-") })
    assertEquals(2, result.logs.count { it.contains("history ok: 513500") })

    dir.deleteRecursively()
    Unit
  }

  /**
   * A stored series that covers the window costs nothing, even when "today" is a weekend: the end
   * check walks back to the last weekday, so a Friday close satisfies a Sunday maintenance.
   */
  @Test
  fun coveredWindowNotRefetchedEvenOnWeekend() = runBlocking {
    val data =
        portfolio(
            instruments = listOf(quotedInstrument(FUND, CategoryIds.GROWTH, code = "008163")),
            events =
                listOf(
                    opening(
                        ref(INST_A, FUND),
                        quantity = "10",
                        date = "2025-06-01T00:00:00+08:00",
                    )
                ),
        )
    val fetcher = FakeFetcher { null }
    val (dir, repo) = newRepo("history-covered")
    repo.save(
        PriceHistoryData(
            quotes =
                mapOf(
                    FUND to
                        PriceSeries(
                            auto =
                                linkedMapOf(
                                    "2025-05-30" to "1.10",
                                    "2026-11-20" to "1.14",
                                )
                        )
                )
        )
    )
    val service = HistoricalPriceService(fetcher, repo, now = { "now" })

    // 2026-11-22 is a Sunday; the Friday 11-20 close covers the window end.
    val result = service.maintain(data, LocalDate.of(2026, 11, 22))

    assertTrue(result.logs.any { it.contains("history complete: 008163") })
    assertEquals(0, fetcher.requestCount)

    dir.deleteRecursively()
    Unit
  }

  /**
   * A failed fetch must back off: a second maintenance inside the window issues no new request;
   * after the window elapses it retries; a repeated failure arms a persisted escalating window; and
   * a successful fetch clears the records so the instrument behaves normally again.
   */
  @Test
  fun failedFetchBacksOffUntilWindowElapses() = runBlocking {
    val data =
        portfolio(
            instruments = listOf(quotedInstrument("etf", CategoryIds.US_EQUITY, code = "513500")),
            events =
                listOf(
                    opening(
                        ref(INST_A, "etf"),
                        quantity = "10",
                        date = "2025-06-01T00:00:00+08:00",
                    )
                ),
        )
    var respond = false
    val fetcher = FakeFetcher { url -> if (!respond) null else tencentEveryDayResponse(url) }
    val (dir, repo) = newRepo("history-backoff")
    var nowMs = 0L
    val service =
        HistoricalPriceService(
            fetcher,
            repo,
            retryCount = 0,
            now = { "now" },
            failureBackoffMs = 60_000L,
            // Tiny persisted window: the repeated failure below arms one, and
            // the success is allowed to outrun it within the test.
            retryBaseMs = 1_000L,
            clockMs = { nowMs },
        )
    val today = LocalDate.of(2026, 1, 31)

    // A failed tencent fetch costs 2 requests: one ranged segment plus the
    // no-range fallback.
    val first = service.maintain(data, today)
    assertTrue(first.logs.any { it.contains("history failed: 513500") })
    assertEquals(2, fetcher.requestCount)

    // Inside the backoff window: no new request is made.
    val second = service.maintain(data, today)
    assertTrue(second.logs.any { it.contains("history backoff: 513500") })
    assertEquals(2, fetcher.requestCount)

    // After the in-memory window elapses: it retries and fails again. The
    // repeated failure also arms a persisted window (1s in this test).
    nowMs += 60_000L
    val third = service.maintain(data, today)
    assertTrue(third.logs.any { it.contains("history failed: 513500") })
    assertEquals(4, fetcher.requestCount)
    assertEquals("61000", third.history.quotes["etf"]?.retryUntilMs)

    // A successful fetch clears both records: wait out the windows, then the
    // fetch succeeds and covers everything.
    respond = true
    nowMs += 60_000L
    val fourth = service.maintain(data, today)
    assertTrue(fourth.logs.any { it.contains("history ok: 513500") })
    assertEquals(5, fetcher.requestCount)
    assertNull(fourth.history.quotes["etf"]?.retryUntilMs)
    assertNull(fourth.history.quotes["etf"]?.lastFailedAtMs)

    dir.deleteRecursively()
    Unit
  }

  /**
   * A user-triggered refresh must probe even inside a persisted retry window armed by an earlier
   * failure: maintain(force = true) bypasses the backoff, fetches, and clears the whole failure
   * record — including the persisted failedReason. Normal maintenance inside the same window is
   * still skipped.
   */
  @Test
  fun forcedMaintenanceBypassesPersistedBackoff() = runBlocking {
    val data =
        portfolio(
            instruments = listOf(quotedInstrument("etf", CategoryIds.US_EQUITY, code = "513500")),
            events =
                listOf(
                    opening(
                        ref(INST_A, "etf"),
                        quantity = "10",
                        date = "2025-06-01T00:00:00+08:00",
                    )
                ),
        )
    var respond = false
    val fetcher = FakeFetcher { url -> if (!respond) null else tencentEveryDayResponse(url) }
    val (dir, repo) = newRepo("history-force")
    var nowMs = 0L
    val service =
        HistoricalPriceService(
            fetcher,
            repo,
            retryCount = 0,
            now = { "now" },
            failureBackoffMs = 60_000L,
            // A long persisted window so it outlives the in-memory backoff:
            // the skip below can only be explained by the persisted record.
            retryBaseMs = 200_000L,
            clockMs = { nowMs },
        )
    val today = LocalDate.of(2026, 1, 31)

    // Fail twice; the repeated failure arms the persisted window and the
    // reason is persisted alongside it.
    val first = service.maintain(data, today)
    assertTrue(first.history.quotes["etf"]?.failedReason?.contains("no fake response") == true)
    nowMs += 60_000L
    val second = service.maintain(data, today)
    assertEquals("260000", second.history.quotes["etf"]?.retryUntilMs)
    val afterFailures = fetcher.requestCount

    // Past the in-memory backoff but inside the persisted window: normal
    // maintenance still skips the instrument.
    nowMs += 70_000L
    respond = true
    val skipped = service.maintain(data, today)
    assertTrue(skipped.logs.any { it.contains("history backoff: 513500") })
    assertEquals(afterFailures, fetcher.requestCount)

    // The forced run probes anyway, succeeds, and clears every failure marker.
    val forced = service.maintain(data, today, force = true)
    assertTrue(forced.logs.any { it.contains("history ok: 513500") })
    assertEquals(afterFailures + 1, fetcher.requestCount)
    assertNull(forced.history.quotes["etf"]?.retryUntilMs)
    assertNull(forced.history.quotes["etf"]?.lastFailedAtMs)
    assertNull(forced.history.quotes["etf"]?.failedReason)

    dir.deleteRecursively()
    Unit
  }

  /**
   * A source that answers but has no data near the window end (e.g. a delisted instrument) is
   * treated like a failure for backoff purposes: the first incomplete fetch records without arming
   * a window, the retry still fails and arms the escalating window, and inside the window no
   * request is made.
   */
  @Test
  fun incompleteSourceEscalatesLikeAFailure() = runBlocking {
    val data =
        portfolio(
            instruments = listOf(quotedInstrument("etf", CategoryIds.US_EQUITY, code = "513500")),
            events =
                listOf(
                    opening(
                        ref(INST_A, "etf"),
                        quantity = "10",
                        date = "2026-01-01T00:00:00+08:00",
                    )
                ),
        )
    // The source only ever answers with closes up to 2026-01-10, far before
    // the window end (a stale/delisted instrument).
    val rows =
        (2..10).joinToString(",") { day ->
          """["2026-01-${day}","1.0","${day}.5","1.0","1.0","1"]"""
        }
    val fetcher = FakeFetcher { """{"data":{"sh513500":{"qfqday":[$rows]}}}""" }
    val (dir, repo) = newRepo("history-incomplete")
    var nowMs = 0L
    val service =
        HistoricalPriceService(
            fetcher,
            repo,
            retryCount = 0,
            now = { "now" },
            failureBackoffMs = 60_000L,
            retryBaseMs = 1_000L,
            clockMs = { nowMs },
        )
    val today = LocalDate.of(2026, 1, 31)

    val first = service.maintain(data, today)
    assertTrue(first.logs.any { it.contains("history incomplete: 513500 (data ends 2026-01-10)") })
    assertEquals(1, fetcher.requestCount)

    // The first record arms no window: after the in-memory backoff the next
    // start retries once, still incomplete, and arms the persisted window.
    nowMs += 60_000L
    val second = service.maintain(data, today)
    assertTrue(second.logs.any { it.contains("history incomplete: 513500") })
    assertEquals(2, fetcher.requestCount)
    assertEquals("61000", second.history.quotes["etf"]?.retryUntilMs)

    // Inside the armed window: no request is made.
    val third = service.maintain(data, today)
    assertTrue(third.logs.any { it.contains("history backoff: 513500") })
    assertEquals(2, fetcher.requestCount)

    dir.deleteRecursively()
    Unit
  }

  /**
   * Failures persist with the history file: each fresh service instance simulates an app start; the
   * retry window escalates (doubling, capped) while failures continue across restarts, and a later
   * successful fetch clears the records so the instrument behaves normally again.
   */
  @Test
  fun failedSourceBackoffSurvivesRestartAndEscalates() = runBlocking {
    val data =
        portfolio(
            instruments = listOf(quotedInstrument("etf", CategoryIds.US_EQUITY, code = "513500")),
            events =
                listOf(
                    opening(
                        ref(INST_A, "etf"),
                        quantity = "10",
                        date = "2025-06-01T00:00:00+08:00",
                    )
                ),
        )
    var respond = false
    val fetcher = FakeFetcher { url -> if (!respond) null else tencentEveryDayResponse(url) }
    val (dir, repo) = newRepo("history-restart")
    var nowMs = 0L
    // A fresh service per "app start": in-memory state is wiped, only the
    // history file survives.
    val newService = {
      HistoricalPriceService(
          fetcher,
          repo,
          retryCount = 0,
          now = { "now" },
          failureBackoffMs = 60_000L,
          retryBaseMs = 3_600_000L,
          clockMs = { nowMs },
      )
    }
    val today = LocalDate.of(2026, 1, 31)

    // Start 1: the fetch fails; the failure is recorded, but no window yet,
    // so the next start still retries once.
    val first = newService().maintain(data, today)
    assertTrue(first.logs.any { it.contains("history failed: 513500") })
    assertEquals(2, fetcher.requestCount)

    // Start 2 after the in-memory window: it retries, fails again, and the
    // repeated failure arms a persisted window (3h in this test) that
    // survives further restarts.
    nowMs += 60_000L
    val second = newService().maintain(data, today)
    assertTrue(second.logs.any { it.contains("history failed: 513500") })
    assertEquals(4, fetcher.requestCount)
    assertEquals("3660000", second.history.quotes["etf"]?.retryUntilMs)

    // Start 3 inside the window: no request.
    val third = newService().maintain(data, today)
    assertTrue(third.logs.any { it.contains("history backoff: 513500") })
    assertEquals(4, fetcher.requestCount)

    // After the window elapses: one more probe, still failing, and the
    // window escalates (3h -> 6h in this test).
    nowMs += 3_600_000L
    val fourth = newService().maintain(data, today)
    assertTrue(fourth.logs.any { it.contains("history failed: 513500") })
    assertEquals(6, fetcher.requestCount)
    assertEquals("10860000", fourth.history.quotes["etf"]?.retryUntilMs)

    // The source recovers: the fetch succeeds, covers the windows, and the
    // failure records are cleared.
    respond = true
    nowMs += 7_200_000L
    val fifth = newService().maintain(data, today)
    assertTrue(fifth.logs.any { it.contains("history ok: 513500") })
    assertEquals(7, fetcher.requestCount)
    assertNull(fifth.history.quotes["etf"]?.retryUntilMs)
    assertNull(fifth.history.quotes["etf"]?.lastFailedAtMs)

    // The next start sees full coverage and issues no requests.
    val sixth = newService().maintain(data, today)
    assertTrue(sixth.logs.any { it.contains("history complete: 513500") })
    assertEquals(7, fetcher.requestCount)

    dir.deleteRecursively()
    Unit
  }

  /**
   * Tencent answers at most ~640 bars per request, so long windows are split into 2-year segments.
   */
  @Test
  fun tencentFetchSplitsLongWindowsIntoSegments() = runBlocking {
    val data =
        portfolio(
            instruments = listOf(quotedInstrument("etf", CategoryIds.US_EQUITY, code = "513500")),
            events =
                listOf(
                    opening(
                        ref(INST_A, "etf"),
                        quantity = "10",
                        date = "2020-01-01T00:00:00+08:00",
                    )
                ),
        )
    val fetcher = FakeFetcher { url -> tencentEveryDayResponse(url) }
    val (dir, repo) = newRepo("history-segments")
    val service = HistoricalPriceService(fetcher, repo, now = { "now" })

    val result = service.maintain(data, LocalDate.of(2026, 1, 3))

    assertTrue(result.logs.any { it.contains("history ok: 513500") })
    // 2020-01-01..2026-01-03 splits into four 2-year-calendar segments.
    assertEquals(4, fetcher.requestCount)
    assertTrue(fetcher.urls.any { it.contains("day,2020-01-01,2021-12-31,") })
    assertTrue(fetcher.urls.any { it.contains("day,2022-01-01,2023-12-31,") })
    assertTrue(fetcher.urls.any { it.contains("day,2024-01-01,2025-12-31,") })
    assertTrue(fetcher.urls.any { it.contains("day,2026-01-01,2026-01-03,") })
    // All requests were ranged: the no-range fallback was not needed.
    val ranged = Regex("day,\\d{4}-\\d{2}-\\d{2},\\d{4}-\\d{2}-\\d{2},")
    assertEquals(4, fetcher.urls.count { ranged.containsMatchIn(it) })
    assertDecimal("1.5", result.history.quotes["etf"]?.auto?.get("2020-01-01")?.let(::bd))

    dir.deleteRecursively()
    Unit
  }

  /** Cash is routed away silently; manual and unroutable instruments are skipped with a log. */
  @Test
  fun manualAndUnknownInstrumentsAreSkipped() = runBlocking {
    val data =
        portfolio(
            instruments =
                listOf(
                    quotedInstrument("mfund", CategoryIds.GROWTH, code = "008163")
                        .copy(quote = QuoteConfig(mode = QuoteMode.MANUAL, source = "manual")),
                    quotedInstrument("weird", CategoryIds.GROWTH, code = "ABC123"),
                ),
            events =
                listOf(
                    opening(
                        ref(INST_A, "mfund"),
                        quantity = "10",
                        date = "2026-01-01T00:00:00+08:00",
                    ),
                    opening(
                        ref(INST_A, "weird"),
                        quantity = "1",
                        date = "2026-01-01T00:00:00+08:00",
                    ),
                ),
        )
    val fetcher = FakeFetcher { null }
    val (dir, repo) = newRepo("history-skipped")
    val service = HistoricalPriceService(fetcher, repo, now = { "now" })

    val result = service.maintain(data, LocalDate.of(2026, 1, 3))

    assertTrue(result.logs.any { it.contains("history skipped (manual): 008163") })
    assertTrue(result.logs.any { it.contains("history skipped (unknown source): ABC123") })
    assertEquals(0, fetcher.requestCount)
    assertTrue(result.history.quotes.isEmpty())

    dir.deleteRecursively()
    Unit
  }

  /**
   * A web upload (or any external write) replaces the file; [HistoricalPriceService.invalidate]
   * makes the next snapshot re-read it instead of serving the stale in-memory copy.
   */
  @Test
  fun invalidateMakesSnapshotRereadTheFile() = runBlocking {
    val (dir, repo) = newRepo("history-invalidate")
    val service = HistoricalPriceService(FakeFetcher { null }, repo, now = { "now" })
    repo.save(
        PriceHistoryData(
            quotes = mapOf(FUND to PriceSeries(auto = linkedMapOf("2026-01-02" to "1.3")))
        )
    )
    assertEquals("1.3", service.snapshot().quotes[FUND]?.auto?.get("2026-01-02"))

    // An external writer replaces the file.
    repo.save(
        PriceHistoryData(
            quotes = mapOf(FUND to PriceSeries(auto = linkedMapOf("2026-01-02" to "9.9")))
        )
    )
    // Without invalidation the in-memory copy is still served.
    assertEquals("1.3", service.snapshot().quotes[FUND]?.auto?.get("2026-01-02"))

    service.invalidate()
    assertEquals("9.9", service.snapshot().quotes[FUND]?.auto?.get("2026-01-02"))

    dir.deleteRecursively()
    Unit
  }

  private val bondKlineJson =
      """{"rc":0,"data":{"code":"019838","name":"26特国03","klines":["2026-01-01,106.800,107.000,107.100,106.700,900,96300,0.28,0.09,0.10,0.01","2026-01-02,107.000,107.100,107.200,106.900,1000,107100,0.28,0.09,0.10,0.01","2026-01-03,107.100,107.300,107.400,107.000,800,85840,0.37,0.19,0.20,0.00"]}}"""

  private fun bondPortfolio() =
      portfolio(
          instruments =
              listOf(
                  quotedInstrument("bond", CategoryIds.CN_BOND, code = "019838")
                      .copy(quote = QuoteConfig(mode = QuoteMode.AUTO, source = "bond"))
              ),
          events =
              listOf(
                  opening(
                      ref(INST_A, "bond"),
                      quantity = "10",
                      date = "2026-01-01T00:00:00+08:00",
                  )
              ),
      )

  /**
   * A bond-quoted instrument must use Eastmoney's stock kline: Tencent's kline has almost no
   * history coverage for exchange bonds, which left bond curves interpolated from transaction
   * prices.
   */
  @Test
  fun bondSourceUsesEastMoneyKline() = runBlocking {
    val fetcher = FakeFetcher { url ->
      when {
        url.contains("push2his.eastmoney.com") && url.contains("secid=1.019838") -> bondKlineJson
        else -> null
      }
    }
    val (dir, repo) = newRepo("history-bond")
    val service = HistoricalPriceService(fetcher, repo, retryCount = 0, now = { "now" })

    val result = service.maintain(bondPortfolio(), LocalDate.of(2026, 1, 3))

    assertTrue(result.logs.any { it.contains("history ok: 019838") })
    // The close column (third field of each kline row) is what gets stored.
    assertDecimal("107.000", result.history.quotes["bond"]?.auto?.get("2026-01-01")?.let(::bd))
    assertDecimal("107.100", result.history.quotes["bond"]?.auto?.get("2026-01-02")?.let(::bd))
    assertDecimal("107.300", result.history.quotes["bond"]?.auto?.get("2026-01-03")?.let(::bd))

    dir.deleteRecursively()
    Unit
  }

  /** When Eastmoney is unreachable for the bond, the tencent kline is the fallback. */
  @Test
  fun bondFallsBackToTencentKlineWhenEastMoneyFails() = runBlocking {
    val fetcher = FakeFetcher { url ->
      when {
        url.contains("push2his.eastmoney.com") -> null
        url.contains("param=sh019838") ->
            """{"data":{"sh019838":{"qfqday":[["2026-01-01","106.9","107.0","107.1","106.8","100"],["2026-01-02","107.0","107.5","107.6","106.9","100"],["2026-01-03","107.4","107.6","107.7","107.3","100"]]}}}"""
        else -> null
      }
    }
    val (dir, repo) = newRepo("history-bond-fallback")
    val service = HistoricalPriceService(fetcher, repo, retryCount = 0, now = { "now" })

    val result = service.maintain(bondPortfolio(), LocalDate.of(2026, 1, 3))

    assertTrue(result.logs.any { it.contains("history ok: 019838") })
    assertDecimal("107.5", result.history.quotes["bond"]?.auto?.get("2026-01-02")?.let(::bd))

    dir.deleteRecursively()
    Unit
  }

  /**
   * Real data often carries no explicit quote source. A bond-category code without one must still
   * reach the eastmoney kline: the old fallback sent it to tencent, whose kline has almost no
   * history for exchange bonds, leaving the curve interpolated from transaction prices.
   */
  @Test
  fun bondCategoryWithoutExplicitSourceUsesEastMoneyKline() = runBlocking {
    val data =
        portfolio(
            instruments = listOf(quotedInstrument("bond", CategoryIds.CN_BOND, code = "019838")),
            events =
                listOf(
                    opening(
                        ref(INST_A, "bond"),
                        quantity = "10",
                        date = "2026-01-01T00:00:00+08:00",
                    )
                ),
        )
    val fetcher = FakeFetcher { url ->
      when {
        url.contains("push2his.eastmoney.com") && url.contains("secid=1.019838") -> bondKlineJson
        else -> null
      }
    }
    val (dir, repo) = newRepo("history-bond-no-source")
    val service = HistoricalPriceService(fetcher, repo, retryCount = 0, now = { "now" })

    val result = service.maintain(data, LocalDate.of(2026, 1, 3))

    assertTrue(result.logs.any { it.contains("history ok: 019838") })
    assertDecimal("107.000", result.history.quotes["bond"]?.auto?.get("2026-01-01")?.let(::bd))
    // The tencent kline was never consulted.
    assertTrue(fetcher.urls.none { it.contains("param=") })

    dir.deleteRecursively()
    Unit
  }

  /**
   * An OTC bond fund (no exchange listing) in the bond category: the eastmoney kline comes back
   * empty for its code, so the fetch chain falls through to the fund NAV instead of the sparse
   * tencent last resort.
   */
  @Test
  fun otcBondFundFallsBackToFundNavWhenKlineEmpty() = runBlocking {
    val data =
        portfolio(
            instruments = listOf(quotedInstrument("otcbond", CategoryIds.CN_BOND, code = "006961")),
            events =
                listOf(
                    opening(
                        ref(INST_A, "otcbond"),
                        quantity = "10",
                        date = "2026-01-01T00:00:00+08:00",
                    )
                ),
        )
    val fetcher = FakeFetcher { url ->
      when {
        // A well-formed answer with no rows: the code has no exchange listing.
        url.contains("push2his.eastmoney.com") -> """{"data":null}"""
        url.contains("pingzhongdata/006961") -> fundJs
        else -> null
      }
    }
    val (dir, repo) = newRepo("history-otcbond")
    val service = HistoricalPriceService(fetcher, repo, retryCount = 0, now = { "now" })

    val result = service.maintain(data, LocalDate.of(2026, 1, 3))

    assertTrue(result.logs.any { it.contains("history ok: 006961") })
    assertDecimal("1.2", result.history.quotes["otcbond"]?.auto?.get("2026-01-01")?.let(::bd))
    // The kline was tried first and came back empty; the tencent last resort was not needed.
    assertTrue(fetcher.urls.any { it.contains("push2his.eastmoney.com") })
    assertTrue(fetcher.urls.none { it.contains("param=") })

    dir.deleteRecursively()
    Unit
  }

  /**
   * A network failure at Eastmoney must never fall through to the fund API: fund code 019838 is an
   * unrelated instrument whose NAV (~2.2) would corrupt the bond series (~107), and the wrong
   * series would then pass the coverage check and never be refetched. The chain goes straight to
   * the tencent kline instead.
   */
  @Test
  fun bondNetworkFailureDoesNotBookUnrelatedFundNav() = runBlocking {
    val data =
        portfolio(
            instruments = listOf(quotedInstrument("bond", CategoryIds.CN_BOND, code = "019838")),
            events =
                listOf(
                    opening(
                        ref(INST_A, "bond"),
                        quantity = "10",
                        date = "2026-01-01T00:00:00+08:00",
                    )
                ),
        )
    val fetcher = FakeFetcher { url ->
      when {
        // Null makes FakeFetcher throw: the kline source is unreachable, not empty.
        url.contains("push2his.eastmoney.com") -> null
        // A colliding fund would answer with its own NAV; it must never be asked.
        url.contains("pingzhongdata/019838") -> fundJs
        url.contains("param=sh019838") ->
            """{"data":{"sh019838":{"qfqday":[["2026-01-01","106.9","107.0","107.1","106.8","100"],["2026-01-02","107.0","107.5","107.6","106.9","100"],["2026-01-03","107.4","107.6","107.7","107.3","100"]]}}}"""
        else -> null
      }
    }
    val (dir, repo) = newRepo("history-bond-netfail")
    val service = HistoricalPriceService(fetcher, repo, retryCount = 0, now = { "now" })

    val result = service.maintain(data, LocalDate.of(2026, 1, 3))

    assertTrue(result.logs.any { it.contains("history ok: 019838") })
    // The tencent bond scale, not the fund NAV.
    assertDecimal("107.5", result.history.quotes["bond"]?.auto?.get("2026-01-02")?.let(::bd))
    assertTrue(fetcher.urls.none { it.contains("pingzhongdata") })

    dir.deleteRecursively()
    Unit
  }

  /**
   * A persisted retry window only suppresses retries for the route that armed it. Records from the
   * old tencent routing of bond codes — unlabelled, as older app versions wrote them, or labelled
   * TENCENT — must not block a fetch that now goes to eastmoney.
   */
  @Test
  fun staleFailureRecordsDoNotBlockRetargetedRoute() = runBlocking {
    val data =
        portfolio(
            instruments =
                listOf(
                    quotedInstrument("legacy", CategoryIds.CN_BOND, code = "019838"),
                    quotedInstrument("retargeted", CategoryIds.CN_BOND, code = "019837"),
                ),
            events =
                listOf(
                    opening(
                        ref(INST_A, "legacy"),
                        quantity = "10",
                        date = "2026-01-01T00:00:00+08:00",
                    ),
                    opening(
                        ref(INST_A, "retargeted"),
                        quantity = "10",
                        date = "2026-01-01T00:00:00+08:00",
                    ),
                ),
        )
    val farFuture = "9999999999999"
    val (dir, repo) = newRepo("history-stale-record")
    repo.save(
        PriceHistoryData(
            quotes =
                mapOf(
                    // An older-version record: a window armed by the tencent routing, unlabelled.
                    "legacy" to
                        PriceSeries(
                            source = "tencent kline (sh019838)",
                            lastFailedAtMs = "1",
                            retryUntilMs = farFuture,
                        ),
                    // A labelled record from a route that no longer applies.
                    "retargeted" to
                        PriceSeries(
                            source = "tencent kline (sh019837)",
                            lastFailedAtMs = "1",
                            retryUntilMs = farFuture,
                            failedSource = "TENCENT",
                        ),
                )
        )
    )
    val fetcher = FakeFetcher { url ->
      when {
        url.contains("push2his.eastmoney.com") -> bondKlineJson
        else -> null
      }
    }
    val service = HistoricalPriceService(fetcher, repo, retryCount = 0, now = { "now" })

    val result = service.maintain(data, LocalDate.of(2026, 1, 3))

    assertTrue(result.logs.any { it.contains("history ok: 019838") })
    assertTrue(result.logs.any { it.contains("history ok: 019837") })
    assertTrue(result.logs.none { it.contains("history backoff") })
    // Full coverage replaced the stale records: nothing is armed anymore.
    assertNull(result.history.quotes["legacy"]?.retryUntilMs)
    assertNull(result.history.quotes["legacy"]?.failedSource)
    assertNull(result.history.quotes["retargeted"]?.retryUntilMs)
    assertNull(result.history.quotes["retargeted"]?.failedSource)

    dir.deleteRecursively()
    Unit
  }
}
