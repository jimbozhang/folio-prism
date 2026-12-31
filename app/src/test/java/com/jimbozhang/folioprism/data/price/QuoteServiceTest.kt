package com.jimbozhang.folioprism.data.price

import com.jimbozhang.folioprism.domain.CASH_CNY
import com.jimbozhang.folioprism.domain.CASH_USD
import com.jimbozhang.folioprism.domain.FUND
import com.jimbozhang.folioprism.domain.GOLD
import com.jimbozhang.folioprism.domain.INST_A
import com.jimbozhang.folioprism.domain.INST_B
import com.jimbozhang.folioprism.domain.US_EQ
import com.jimbozhang.folioprism.domain.assertDecimal
import com.jimbozhang.folioprism.domain.calc.PositionKey
import com.jimbozhang.folioprism.domain.cashInstrument
import com.jimbozhang.folioprism.domain.model.CategoryIds
import com.jimbozhang.folioprism.domain.model.GoldSettings
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.domain.model.QuoteConfig
import com.jimbozhang.folioprism.domain.model.QuoteMode
import com.jimbozhang.folioprism.domain.model.instrument
import com.jimbozhang.folioprism.domain.money.bd
import com.jimbozhang.folioprism.domain.opening
import com.jimbozhang.folioprism.domain.portfolio
import com.jimbozhang.folioprism.domain.quote.FxCache
import com.jimbozhang.folioprism.domain.quote.QuoteCache
import com.jimbozhang.folioprism.domain.quote.QuoteCacheEntry
import com.jimbozhang.folioprism.domain.quote.QuoteFailureKind
import com.jimbozhang.folioprism.domain.quotedInstrument
import com.jimbozhang.folioprism.domain.ref
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QuoteServiceTest {

  private val fxJson = """{"rates":{"CNY":7.0,"HKD":7.8}}"""
  private val fxJsonStamped =
      """{"rates":{"CNY":7.0,"HKD":7.8},"time_last_update_unix":1797292951,"time_next_update_unix":1797380621}"""
  private val fundJson =
      """{"Success":true,"Datas":[{"FCODE":"008163","SHORTNAME":"Fund","NAV":"1.0791","NEWPRICE":null,"PDATE":"2026-11-11"}]}"""
  private val etfJson =
      """{"data":{"sh513500":{"qt":{"sh513500":["1","ETF","513500","2.65","2.60","2.55"]}}}}"""
  private val usJson =
      """{"data":{"usVOO":{"qt":{"usVOO":["real","VOO","VOO.AM","698.86"]},"pandata":{"last":"700.50","tag":"after","time":"2026-11-12 16:00"}}}}"""
  private val goldSgeJson = """{"data":{"f43":87298,"f59":2,"f58":"黄金9999"}}"""
  private val goldXauJson = """{"price":2000}"""

  private class FakeFetcher(private val handler: (String) -> String?) : HttpFetcher {
    val requests = mutableListOf<String>()

    override suspend fun get(url: String): String {
      requests += url
      return handler(url) ?: error("no fake response for $url")
    }
  }

  private fun allData(
      goldSource: String = "AU9999"
  ): Pair<PortfolioData, Map<PositionKey, BigDecimal>> {
    val instruments =
        listOf(
            cashInstrument(CASH_CNY, "CNY"),
            cashInstrument(CASH_USD, "USD"),
            cashInstrument("ins_cash_hkd", "HKD"),
            quotedInstrument(FUND, CategoryIds.GROWTH, code = "008163"),
            quotedInstrument(US_EQ, CategoryIds.US_EQUITY, currency = "USD", code = "VOO"),
            quotedInstrument("etf", CategoryIds.US_EQUITY, code = "513500"),
            quotedInstrument(GOLD, CategoryIds.GOLD, code = "AU9999"),
        )
    val data =
        portfolio(instruments = instruments).let {
          it.copy(settings = it.settings.copy(gold = GoldSettings(defaultSource = goldSource)))
        }
    val positions =
        mapOf(
            PositionKey(INST_A, CASH_CNY) to bd("1000"),
            PositionKey(INST_A, CASH_USD) to bd("100"),
            PositionKey(INST_A, "ins_cash_hkd") to bd("100"),
            PositionKey(INST_A, FUND) to bd("10"),
            PositionKey(INST_A, US_EQ) to bd("2"),
            PositionKey(INST_A, "etf") to bd("5"),
            PositionKey(INST_A, GOLD) to bd("3"),
        )
    return data to positions
  }

  @get:Rule val tempFolder = TemporaryFolder()

  /** Wednesday 2026-11-11 20:00 Beijing: the fund NAV has published and the CN market is closed. */
  private val wednesdayNightIso = "2026-11-11T20:00:00+08:00"
  private val wednesdayNight = ZonedDateTime.parse(wednesdayNightIso)

  private fun cachedFundEntry(updateTime: String = "2026-11-11", route: String = "FundBatch") =
      QuoteCacheEntry(
          price = "1.0791",
          currency = "CNY",
          name = "Fund",
          updateTime = updateTime,
          source = "eastmoney fundmobapi (batch)",
          route = route,
          fetchedAt = wednesdayNightIso,
      )

  private fun fetcherFor(
      fx: String? = fxJson,
      fund: String? = fundJson,
      etf: String = etfJson,
      us: String = usJson,
      goldSge: String = goldSgeJson,
      goldXau: String = goldXauJson,
  ): FakeFetcher = FakeFetcher { url ->
    when {
      url.contains("open.er-api.com") -> fx
      url.contains("fundmobapi.eastmoney.com") -> fund
      url.contains("param=sh513500") -> etf
      url.contains("param=usVOO") -> us
      url.contains("secid=118.AU9999") -> goldSge
      url.contains("gold-api.com/price/XAU") -> goldXau
      else -> null
    }
  }

  @Test
  fun fetchesAllPrimarySources() = runBlocking {
    val (data, positions) = allData()
    val fetcher = fetcherFor()
    val snapshot = QuoteService(fetcher, now = { "now" }).fetch(data, positions)

    assertTrue(snapshot.failures.isEmpty())
    assertDecimal("1.0791", snapshot.quotes[FUND]?.price)
    assertDecimal("2.65", snapshot.quotes["etf"]?.price)
    assertDecimal("700.50", snapshot.quotes[US_EQ]?.price)
    assertDecimal("872.98", snapshot.quotes[GOLD]?.price)
    assertDecimal("7.0", snapshot.fxRates["USD"])
    assertDecimal("0.8974", snapshot.fxRates["HKD"])
  }

  @Test
  fun extraInstrumentWithoutPositionIsQuoted() = runBlocking {
    // A newly added fund has no position yet, but the transfer editor
    // needs its price before the first transaction exists.
    val fund = quotedInstrument(FUND, CategoryIds.GROWTH, code = "008163")
    val data = portfolio(instruments = listOf(cashInstrument(CASH_CNY, "CNY"), fund))
    val fetcher = fetcherFor()
    val snapshot =
        QuoteService(fetcher, now = { "now" })
            .fetch(data, emptyMap(), extraInstruments = listOf(fund))

    assertTrue(snapshot.failures.isEmpty())
    assertDecimal("1.0791", snapshot.quotes[FUND]?.price)
    assertTrue(fetcher.requests.any { it.contains("Fcodes=008163") })
  }

  @Test
  fun fxCoversCurrenciesOnlyHeldInThePast() = runBlocking {
    // HKD cash was held earlier (opening event) but the position is closed
    // now; the history chart still needs the HKD rate for those dates.
    val data =
        portfolio(
            instruments =
                listOf(cashInstrument(CASH_USD, "USD"), cashInstrument("ins_cash_hkd", "HKD")),
            events = listOf(opening(ref(INST_A, "ins_cash_hkd"), amount = "1000")),
        )
    val positions = mapOf(PositionKey(INST_A, CASH_USD) to bd("100"))
    val snapshot = QuoteService(fetcherFor(), now = { "now" }).fetch(data, positions)

    assertTrue(snapshot.failures.isEmpty())
    assertDecimal("7.0", snapshot.fxRates["USD"])
    assertDecimal("0.8974", snapshot.fxRates["HKD"])
  }

  @Test
  fun fundBatchMissingCodeProducesFailure() = runBlocking {
    val (data, positions) = allData()
    val emptyFund = """{"Success":true,"Datas":[]}"""
    val snapshot =
        QuoteService(fetcherFor(fund = emptyFund), now = { "now" }).fetch(data, positions)

    assertEquals(1, snapshot.failures.size)
    assertEquals(QuoteFailureKind.PRICE, snapshot.failures.single().kind)
    assertEquals(FUND, snapshot.failures.single().instrumentId)
  }

  @Test
  fun fundBatchSuccessFalseProducesFailure() = runBlocking {
    val (data, positions) = allData()
    val badFund = """{"Success":false}"""
    val snapshot = QuoteService(fetcherFor(fund = badFund), now = { "now" }).fetch(data, positions)

    assertTrue(
        snapshot.failures.any { it.instrumentId == FUND && it.kind == QuoteFailureKind.PRICE }
    )
  }

  @Test
  fun fundBatchFailureFallsBackToPerCodeRequests() = runBlocking {
    val fund2 = quotedInstrument("fund2", CategoryIds.GROWTH, code = "022459")
    val data =
        portfolio(
            instruments =
                listOf(
                    cashInstrument(CASH_CNY, "CNY"),
                    quotedInstrument(FUND, CategoryIds.GROWTH, code = "008163"),
                    fund2,
                )
        )
    val positions =
        mapOf(PositionKey(INST_A, FUND) to bd("10"), PositionKey(INST_A, "fund2") to bd("5"))
    val fund2Json =
        """{"Success":true,"Datas":[{"FCODE":"022459","SHORTNAME":"Fund2","NAV":"0.9","NEWPRICE":null,"PDATE":"2026-11-11"}]}"""
    val fetcher = FakeFetcher { url ->
      when {
        !url.contains("fundmobapi.eastmoney.com") -> error("unexpected url $url")
        url.substringAfter("Fcodes=").contains(",") -> error("HTTP 500 for $url")
        url.contains("Fcodes=008163") -> fundJson
        url.contains("Fcodes=022459") -> fund2Json
        else -> error("unexpected fund url $url")
      }
    }
    val snapshot = QuoteService(fetcher, now = { "now" }).fetch(data, positions)

    assertTrue(snapshot.failures.isEmpty())
    assertDecimal("1.0791", snapshot.quotes[FUND]?.price)
    assertDecimal("0.9", snapshot.quotes["fund2"]?.price)
    assertTrue(
        snapshot.logs.any { it.contains("fund batch failed") && it.contains("recovered 2") }
    )
  }

  @Test
  fun fundBatchFailureKeepsRecoveredQuotesAndFailsTheRest() = runBlocking {
    val fund2 = quotedInstrument("fund2", CategoryIds.GROWTH, code = "022459")
    val data =
        portfolio(
            instruments =
                listOf(
                    cashInstrument(CASH_CNY, "CNY"),
                    quotedInstrument(FUND, CategoryIds.GROWTH, code = "008163"),
                    fund2,
                )
        )
    val positions =
        mapOf(PositionKey(INST_A, FUND) to bd("10"), PositionKey(INST_A, "fund2") to bd("5"))
    val fetcher = FakeFetcher { url ->
      when {
        !url.contains("fundmobapi.eastmoney.com") -> error("unexpected url $url")
        url.substringAfter("Fcodes=").contains(",") -> error("HTTP 500 for $url")
        url.contains("Fcodes=008163") -> fundJson
        else -> error("HTTP 500 for $url")
      }
    }
    val snapshot = QuoteService(fetcher, now = { "now" }).fetch(data, positions)

    assertDecimal("1.0791", snapshot.quotes[FUND]?.price)
    assertTrue(snapshot.failures.any { it.instrumentId == "fund2" && it.kind == QuoteFailureKind.PRICE })
    assertTrue(
        snapshot.logs.any { it.contains("per-code retry recovered 1, failed: 022459") }
    )
  }

  @Test
  fun fxFailureIsReported() = runBlocking {
    val data = portfolio(instruments = listOf(cashInstrument(CASH_USD, "USD")))
    val positions = mapOf(PositionKey(INST_A, CASH_USD) to bd("100"))
    val fetcher = FakeFetcher { error("network down") }
    val snapshot = QuoteService(fetcher, now = { "now" }).fetch(data, positions)

    assertEquals(1, snapshot.failures.size)
    assertEquals(QuoteFailureKind.FX, snapshot.failures.single().kind)
    assertTrue(snapshot.failureMessage().contains("USD"))
  }

  @Test
  fun xauUsesUsdCnyConversion() = runBlocking {
    val (data, positions) = allData(goldSource = "XAU")
    val snapshot = QuoteService(fetcherFor(), now = { "now" }).fetch(data, positions)

    assertTrue(snapshot.failures.isEmpty())
    val expected =
        bd("2000")
            .divide(bd("31.1035"), 10, RoundingMode.HALF_UP)
            .multiply(bd("7.0"))
            .setScale(4, RoundingMode.HALF_UP)
    assertDecimal(expected.toPlainString(), snapshot.quotes[GOLD]?.price)
  }

  @Test
  fun manualQuoteIsUsedWithoutNetwork() = runBlocking {
    val manualInstrument =
        quotedInstrument("manual", CategoryIds.GROWTH, code = "IPFD2333")
            .copy(quote = QuoteConfig(mode = QuoteMode.MANUAL, manualPrice = bd("97.82")))
    val data = portfolio(instruments = listOf(manualInstrument))
    val positions = mapOf(PositionKey(INST_A, "manual") to bd("1"))
    val fetcher = FakeFetcher { error("should not request $it") }
    val snapshot = QuoteService(fetcher, now = { "now" }).fetch(data, positions)

    assertTrue(snapshot.failures.isEmpty())
    assertDecimal("97.82", snapshot.quotes["manual"]?.price)
    assertTrue(fetcher.requests.isEmpty())
  }

  @Test
  fun missingManualPriceProducesFailure() = runBlocking {
    val manualInstrument =
        quotedInstrument("manual", CategoryIds.GROWTH, code = "IPFD2333")
            .copy(quote = QuoteConfig(mode = QuoteMode.MANUAL, manualPrice = null))
    val data = portfolio(instruments = listOf(manualInstrument))
    val positions = mapOf(PositionKey(INST_A, "manual") to bd("1"))
    val snapshot = QuoteService(FakeFetcher { null }, now = { "now" }).fetch(data, positions)

    assertEquals(QuoteFailureKind.MANUAL_PRICE_MISSING, snapshot.failures.single().kind)
  }

  @Test
  fun zeroQuantityNeedsNoQuote() = runBlocking {
    val (data, _) = allData()
    val fetcher = FakeFetcher { error("should not request $it") }
    val snapshot =
        QuoteService(fetcher, now = { "now" })
            .fetch(data, mapOf(PositionKey(INST_A, FUND) to BigDecimal.ZERO))

    assertTrue(snapshot.failures.isEmpty())
    assertTrue(snapshot.quotes.isEmpty())
    assertTrue(fetcher.requests.isEmpty())
  }

  @Test
  fun sameInstrumentInTwoInstitutionsFetchesOnce() = runBlocking {
    val data =
        portfolio(instruments = listOf(quotedInstrument(FUND, CategoryIds.GROWTH, code = "008163")))
    val positions =
        mapOf(PositionKey(INST_A, FUND) to bd("10"), PositionKey(INST_B, FUND) to bd("20"))
    val fetcher = fetcherFor()
    val snapshot = QuoteService(fetcher, now = { "now" }).fetch(data, positions)

    assertTrue(snapshot.failures.isEmpty())
    assertDecimal("1.0791", snapshot.quotes[FUND]?.price)
    assertEquals(1, fetcher.requests.count { it.contains("fundmobapi") })
  }

  @Test
  fun failureCarriesAllHoldingInstitutions() = runBlocking {
    val data =
        portfolio(instruments = listOf(quotedInstrument(FUND, CategoryIds.GROWTH, code = "008163")))
    val positions =
        mapOf(PositionKey(INST_A, FUND) to bd("10"), PositionKey(INST_B, FUND) to bd("20"))
    val snapshot =
        QuoteService(fetcherFor(fund = """{"Success":false}"""), now = { "now" })
            .fetch(data, positions)

    val failure = snapshot.failures.single()
    assertTrue(failure.institutionIds.containsAll(listOf(INST_A, INST_B)))
  }

  @Test
  fun lookupNameReturnsFundShortName() = runBlocking {
    val fund = quotedInstrument("f", CategoryIds.GROWTH, code = "008163")
    val fetcher = fetcherFor()
    val name = QuoteService(fetcher, now = { "now" }).lookupName(fund, "XAU")

    assertEquals("Fund", name)
    assertTrue(fetcher.requests.any { it.contains("fundmobapi") })
  }

  @Test
  fun lookupNameReturnsEtfName() = runBlocking {
    val etf = quotedInstrument("etf", CategoryIds.US_EQUITY, code = "513500")
    val name = QuoteService(fetcherFor(), now = { "now" }).lookupName(etf, "XAU")

    assertEquals("ETF", name)
  }

  @Test
  fun lookupNameReturnsUsTickerName() = runBlocking {
    val us = quotedInstrument("us", CategoryIds.US_EQUITY, code = "VOO")
    val name = QuoteService(fetcherFor(), now = { "now" }).lookupName(us, "XAU")

    assertEquals("VOO", name)
  }

  @Test
  fun lookupNameReturnsStaticGoldNameWithoutNetwork() = runBlocking {
    val gold = quotedInstrument("g", CategoryIds.GOLD, code = "AU9999")
    val fetcher = FakeFetcher { error("no network expected for $it") }
    val service = QuoteService(fetcher, now = { "now" })

    assertEquals("AU9999", service.lookupName(gold, "AU9999"))
    assertEquals("XAU", service.lookupName(gold, "XAU"))
    assertTrue(fetcher.requests.isEmpty())
  }

  @Test
  fun lookupNameReturnsNullForUnknownFundCode() = runBlocking {
    val fund = quotedInstrument("f", CategoryIds.GROWTH, code = "999999")
    val name =
        QuoteService(fetcherFor(fund = """{"Success":true,"Datas":[]}"""), now = { "now" })
            .lookupName(fund, "XAU")

    assertNull(name)
  }

  @Test
  fun lookupNameReturnsNullOnNetworkFailure() = runBlocking {
    val fund = quotedInstrument("f", CategoryIds.GROWTH, code = "008163")
    val name =
        QuoteService(FakeFetcher { error("network down") }, now = { "now" }).lookupName(fund, "XAU")

    assertNull(name)
  }

  @Test
  fun lookupNameIsNotAttemptedForManualOrCashInstruments() = runBlocking {
    val fetcher = FakeFetcher { error("should not request $it") }
    val service = QuoteService(fetcher, now = { "now" })
    val manual =
        quotedInstrument("m", CategoryIds.GROWTH, code = "008163")
            .copy(quote = QuoteConfig(mode = QuoteMode.MANUAL, manualPrice = bd("1")))
    val cash = cashInstrument("cash", "CNY")

    assertNull(service.lookupName(manual, "XAU"))
    assertNull(service.lookupName(cash, "XAU"))
    assertTrue(fetcher.requests.isEmpty())
  }

  @Test
  fun frozenQuotesSkipNetworkOnSecondFetch() = runBlocking {
    val (data, positions) = allData()
    val store = QuoteCacheStore(File(tempFolder.root, "frozen.json"))
    fun service(fetcher: FakeFetcher) =
        QuoteService(
            fetcher,
            now = { wednesdayNightIso },
            cacheStore = store,
            scheduleNow = { wednesdayNight },
        )

    val fetcher1 = fetcherFor()
    val first = service(fetcher1).fetch(data, positions)
    assertTrue(first.failures.isEmpty())

    // Only the frozen sources are cached: the fund NAV and the CN ETF quote. US, gold and cash
    // never enter the cache. The FX rates are stored too, but this fixture carries no validity
    // stamps, so they are never reusable.
    val cached = store.load()
    assertEquals(setOf(FUND, "etf"), cached.entries.keys)
    assertEquals("1.0791", cached.entries[FUND]!!.price)
    assertEquals("2026-11-11", cached.entries[FUND]!!.updateTime)
    assertEquals(wednesdayNightIso, cached.entries[FUND]!!.fetchedAt)

    // Second fetch in the same frozen window: no requests for the fund batch or the ETF, but
    // US, FX and gold are still fetched, and the reused quotes carry the cached values.
    val fetcher2 = fetcherFor()
    val second = service(fetcher2).fetch(data, positions)
    assertTrue(second.failures.isEmpty())
    assertFalse(fetcher2.requests.any { it.contains("fundmobapi") })
    assertFalse(fetcher2.requests.any { it.contains("param=sh513500") })
    assertTrue(fetcher2.requests.any { it.contains("param=usVOO") })
    assertTrue(fetcher2.requests.any { it.contains("open.er-api.com") })
    assertTrue(fetcher2.requests.any { it.contains("secid=118.AU9999") })
    assertDecimal("1.0791", second.quotes[FUND]?.price)
    assertDecimal("2.65", second.quotes["etf"]?.price)
    assertTrue(second.logs.any { it == "fund cached: 008163" })
    assertTrue(second.logs.any { it == "quote cached: 513500 (tencent sh513500)" })
    // Nothing fresh was fetched, so the cache file is untouched: the original fetchedAt stays.
    assertEquals(wednesdayNightIso, store.load().entries[FUND]!!.fetchedAt)
  }

  @Test
  fun fxWithinPublisherWindowIsReused() = runBlocking {
    val (data, positions) = allData()
    val store = QuoteCacheStore(File(tempFolder.root, "fx-window.json"))
    store.save(
        QuoteCache(
            fx =
                FxCache(
                    rates = mapOf("USD" to "7.1", "HKD" to "0.9"),
                    lastUpdateUnix = wednesdayNight.toEpochSecond() - 3600,
                    nextUpdateUnix = wednesdayNight.toEpochSecond() + 3600,
                    fetchedAt = wednesdayNightIso,
                )
        )
    )
    // fx = null: any er-api request would fail the fetch, proving the request is skipped.
    val fetcher = fetcherFor(fx = null)
    val snapshot =
        QuoteService(
                fetcher,
                now = { wednesdayNightIso },
                cacheStore = store,
                scheduleNow = { wednesdayNight },
            )
            .fetch(data, positions)

    assertTrue(snapshot.failures.isEmpty())
    assertTrue(fetcher.requests.none { it.contains("open.er-api.com") })
    assertDecimal("7.1", snapshot.fxRates["USD"])
    assertDecimal("0.9", snapshot.fxRates["HKD"])
    assertTrue(snapshot.logs.any { it == "fx cached: HKD,USD" })
  }

  @Test
  fun expiredFxWindowIsRefetched() = runBlocking {
    val data = portfolio(instruments = listOf(cashInstrument(CASH_USD, "USD")))
    val positions = mapOf(PositionKey(INST_A, CASH_USD) to bd("100"))
    val store = QuoteCacheStore(File(tempFolder.root, "fx-expired.json"))
    store.save(
        QuoteCache(
            fx =
                FxCache(
                    rates = mapOf("USD" to "7.1"),
                    nextUpdateUnix = wednesdayNight.toEpochSecond() - 1,
                    fetchedAt = wednesdayNightIso,
                )
        )
    )
    val fetcher = fetcherFor(fx = fxJsonStamped)
    val snapshot =
        QuoteService(
                fetcher,
                now = { wednesdayNightIso },
                cacheStore = store,
                scheduleNow = { wednesdayNight },
            )
            .fetch(data, positions)

    assertTrue(snapshot.failures.isEmpty())
    assertTrue(fetcher.requests.any { it.contains("open.er-api.com") })
    // The fresh rates win over the expired cached ones, and the cache holds the new stamps.
    assertDecimal("7.0", snapshot.fxRates["USD"])
    val cached = store.load()
    assertEquals(1797380621L, cached.fx!!.nextUpdateUnix)
    assertEquals("7.0", cached.fx!!.rates["USD"])
  }

  @Test
  fun forceRefreshRefetchesFxWithinWindow() = runBlocking {
    val data = portfolio(instruments = listOf(cashInstrument(CASH_USD, "USD")))
    val positions = mapOf(PositionKey(INST_A, CASH_USD) to bd("100"))
    val store = QuoteCacheStore(File(tempFolder.root, "fx-force.json"))
    store.save(
        QuoteCache(
            fx =
                FxCache(
                    rates = mapOf("USD" to "7.1"),
                    nextUpdateUnix = wednesdayNight.toEpochSecond() + 3600,
                    fetchedAt = wednesdayNightIso,
                )
        )
    )
    val fetcher = fetcherFor()
    val snapshot =
        QuoteService(
                fetcher,
                now = { wednesdayNightIso },
                cacheStore = store,
                scheduleNow = { wednesdayNight },
            )
            .fetch(data, positions, force = true)

    assertTrue(snapshot.failures.isEmpty())
    assertTrue(fetcher.requests.any { it.contains("open.er-api.com") })
    assertDecimal("7.0", snapshot.fxRates["USD"])
  }

  @Test
  fun xauConvertsWithReusedFx() = runBlocking {
    val (data, positions) = allData(goldSource = "XAU")
    val store = QuoteCacheStore(File(tempFolder.root, "fx-xau.json"))
    store.save(
        QuoteCache(
            fx =
                FxCache(
                    rates = mapOf("USD" to "7.1", "HKD" to "0.9"),
                    nextUpdateUnix = wednesdayNight.toEpochSecond() + 3600,
                    fetchedAt = wednesdayNightIso,
                )
        )
    )
    val fetcher = fetcherFor(fx = null)
    val snapshot =
        QuoteService(
                fetcher,
                now = { wednesdayNightIso },
                cacheStore = store,
                scheduleNow = { wednesdayNight },
            )
            .fetch(data, positions)

    assertTrue(snapshot.failures.isEmpty())
    assertTrue(fetcher.requests.none { it.contains("open.er-api.com") })
    assertTrue(fetcher.requests.any { it.contains("gold-api.com/price/XAU") })
    val expected =
        bd("2000")
            .divide(bd("31.1035"), 10, RoundingMode.HALF_UP)
            .multiply(bd("7.1"))
            .setScale(4, RoundingMode.HALF_UP)
    assertDecimal(expected.toPlainString(), snapshot.quotes[GOLD]?.price)
  }

  @Test
  fun fxFailureLeavesXauWithoutRate() = runBlocking {
    val data =
        portfolio(
            instruments =
                listOf(
                    cashInstrument(CASH_USD, "USD"),
                    quotedInstrument(GOLD, CategoryIds.GOLD, code = "AU9999"),
                )
        )
    val positions =
        mapOf(PositionKey(INST_A, CASH_USD) to bd("100"), PositionKey(INST_A, GOLD) to bd("1"))
    val fetcher = FakeFetcher { url ->
      when {
        url.contains("open.er-api.com") -> error("fx down")
        url.contains("gold-api.com/price/XAU") -> goldXauJson
        else -> null
      }
    }
    val snapshot = QuoteService(fetcher, now = { "now" }).fetch(data, positions)

    assertEquals(1, snapshot.failures.count { it.kind == QuoteFailureKind.FX })
    val goldFailure = snapshot.failures.single { it.kind == QuoteFailureKind.GOLD }
    assertEquals("缺少 USD/CNY 汇率", goldFailure.message)
  }

  @Test
  fun forceRefreshRefetchesFrozenQuotes() = runBlocking {
    val (data, positions) = allData()
    val store = QuoteCacheStore(File(tempFolder.root, "force.json"))
    fun service(fetcher: FakeFetcher) =
        QuoteService(
            fetcher,
            now = { wednesdayNightIso },
            cacheStore = store,
            scheduleNow = { wednesdayNight },
        )

    service(fetcherFor()).fetch(data, positions)
    val fetcher = fetcherFor()
    val snapshot = service(fetcher).fetch(data, positions, force = true)

    assertTrue(snapshot.failures.isEmpty())
    assertTrue(fetcher.requests.any { it.contains("fundmobapi") })
    assertTrue(fetcher.requests.any { it.contains("param=sh513500") })
  }

  @Test
  fun staleFundNavIsRefetchedAfterPublication() = runBlocking {
    val (data, positions) = allData()
    val store = QuoteCacheStore(File(tempFolder.root, "stale.json"))
    // The cache holds yesterday's NAV; today's has published at 19:30.
    store.save(QuoteCache(entries = mapOf(FUND to cachedFundEntry(updateTime = "2026-11-10"))))
    val fetcher = fetcherFor()
    val snapshot =
        QuoteService(
                fetcher,
                now = { wednesdayNightIso },
                cacheStore = store,
                scheduleNow = { wednesdayNight },
            )
            .fetch(data, positions)

    assertTrue(snapshot.failures.isEmpty())
    assertTrue(fetcher.requests.any { it.contains("fundmobapi") })
    // The fresh NAV wins over the stale cached one.
    assertDecimal("1.0791", snapshot.quotes[FUND]?.price)
  }

  @Test
  fun earlyPublishedFundEntryIsReusedBeforeTheCutoff() = runBlocking {
    val data =
        portfolio(instruments = listOf(quotedInstrument(FUND, CategoryIds.GROWTH, code = "008163")))
    val positions = mapOf(PositionKey(INST_A, FUND) to bd("10"))
    val store = QuoteCacheStore(File(tempFolder.root, "early.json"))
    // The fund published today's NAV early and the entry was cached with it; it is now 18:00,
    // before the 19:30 cutoff that would normally expect yesterday's NAV. The entry is still the
    // freshest holder, so the batch must not run (fund = null would fail the fetch if it did).
    store.save(QuoteCache(entries = mapOf(FUND to cachedFundEntry())))
    val fetcher = fetcherFor(fund = null)
    val snapshot =
        QuoteService(
                fetcher,
                now = { "2026-11-11T18:00:00+08:00" },
                cacheStore = store,
                scheduleNow = { ZonedDateTime.parse("2026-11-11T18:00:00+08:00") },
            )
            .fetch(data, positions)

    assertTrue(snapshot.failures.isEmpty())
    assertTrue(fetcher.requests.none { it.contains("fundmobapi") })
    assertDecimal("1.0791", snapshot.quotes[FUND]?.price)
  }

  @Test
  fun fundBatchFailureKeepsReusableCacheEntry() = runBlocking {
    val data =
        portfolio(
            instruments =
                listOf(
                    quotedInstrument(FUND, CategoryIds.GROWTH, code = "008163"),
                    quotedInstrument("fund2", CategoryIds.GROWTH, code = "008164"),
                )
        )
    val positions =
        mapOf(PositionKey(INST_A, FUND) to bd("10"), PositionKey(INST_A, "fund2") to bd("5"))
    val store = QuoteCacheStore(File(tempFolder.root, "partial-failure.json"))
    store.save(QuoteCache(entries = mapOf(FUND to cachedFundEntry())))
    val fetcher = fetcherFor(fund = null)
    val snapshot =
        QuoteService(
                fetcher,
                // No retry: this test is about cache reuse on batch failure, not retries.
                retryCount = 0,
                now = { wednesdayNightIso },
                cacheStore = store,
                scheduleNow = { wednesdayNight },
            )
            .fetch(data, positions)

    // The reusable fund keeps its cached quote even though the batch failed; only the
    // non-reusable fund fails, and the batch is requested for that code alone.
    assertDecimal("1.0791", snapshot.quotes[FUND]?.price)
    assertEquals(listOf("fund2"), snapshot.failures.map { it.instrumentId })
    val batchRequests = fetcher.requests.filter { it.contains("fundmobapi") }
    assertEquals(1, batchRequests.size)
    assertTrue(batchRequests.single().contains("Fcodes=008164"))
  }

  @Test
  fun cacheEntryWithDifferentRouteIsNotReused() = runBlocking {
    val data =
        portfolio(instruments = listOf(quotedInstrument(FUND, CategoryIds.GROWTH, code = "008163")))
    val positions = mapOf(PositionKey(INST_A, FUND) to bd("10"))
    val store = QuoteCacheStore(File(tempFolder.root, "route-change.json"))
    // The entry was cached under another route (the instrument's source changed since).
    store.save(QuoteCache(entries = mapOf(FUND to cachedFundEntry(route = "TencentEtf"))))
    val fetcher = fetcherFor()
    QuoteService(
            fetcher,
            now = { wednesdayNightIso },
            cacheStore = store,
            scheduleNow = { wednesdayNight },
        )
        .fetch(data, positions)

    assertTrue(fetcher.requests.any { it.contains("fundmobapi") })
  }

  @Test
  fun corruptedCacheEntryIsNotReused() = runBlocking {
    val data =
        portfolio(instruments = listOf(quotedInstrument(FUND, CategoryIds.GROWTH, code = "008163")))
    val positions = mapOf(PositionKey(INST_A, FUND) to bd("10"))
    val store = QuoteCacheStore(File(tempFolder.root, "corrupt-entry.json"))
    store.save(QuoteCache(entries = mapOf(FUND to cachedFundEntry().copy(price = "not-a-number"))))
    val fetcher = fetcherFor()
    QuoteService(
            fetcher,
            now = { wednesdayNightIso },
            cacheStore = store,
            scheduleNow = { wednesdayNight },
        )
        .fetch(data, positions)

    assertTrue(fetcher.requests.any { it.contains("fundmobapi") })
  }

  @Test
  fun partialFetchMergesWithoutDroppingOtherEntries() = runBlocking {
    val (data, _) = allData()
    val store = QuoteCacheStore(File(tempFolder.root, "merge.json"))
    val fundEntry = cachedFundEntry()
    // Seed only the fund entry, as an earlier full fetch would have cached it.
    store.save(QuoteCache(updatedAt = wednesdayNightIso, entries = mapOf(FUND to fundEntry)))

    // A partial fetch (transfer-editor pre-quote for a newly added instrument) must merge into
    // the cache, not replace it.
    val etf = data.instrument("etf") ?: error("missing fixture instrument")
    val snapshot =
        QuoteService(
                fetcherFor(),
                now = { wednesdayNightIso },
                cacheStore = store,
                scheduleNow = { wednesdayNight },
            )
            .fetch(data, emptyMap(), extraInstruments = listOf(etf))
    assertTrue(snapshot.failures.isEmpty())

    val merged = store.load()
    assertEquals(setOf(FUND, "etf"), merged.entries.keys)
    assertEquals(fundEntry, merged.entries[FUND])
    assertEquals("2.65", merged.entries["etf"]!!.price)
  }
}

private fun com.jimbozhang.folioprism.domain.quote.QuoteSnapshot.failureMessage(): String =
    failures.joinToString {
      it.instrumentName ?: it.message
    }
