package com.jimbozhang.folioprism.data.price

import com.jimbozhang.folioprism.data.json.array
import com.jimbozhang.folioprism.data.json.decimal
import com.jimbozhang.folioprism.data.json.int
import com.jimbozhang.folioprism.data.json.obj
import com.jimbozhang.folioprism.data.json.string
import com.jimbozhang.folioprism.data.json.stringValue
import com.jimbozhang.folioprism.domain.calc.PositionKey
import com.jimbozhang.folioprism.domain.model.Instrument
import com.jimbozhang.folioprism.domain.model.InstrumentKind
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.domain.model.instrument
import com.jimbozhang.folioprism.domain.model.positionRefs
import com.jimbozhang.folioprism.domain.quote.FxCache
import com.jimbozhang.folioprism.domain.quote.Quote
import com.jimbozhang.folioprism.domain.quote.QuoteCache
import com.jimbozhang.folioprism.domain.quote.QuoteCacheEntry
import com.jimbozhang.folioprism.domain.quote.QuoteFailure
import com.jimbozhang.folioprism.domain.quote.QuoteFailureKind
import com.jimbozhang.folioprism.domain.quote.QuoteRoute
import com.jimbozhang.folioprism.domain.quote.QuoteRouter
import com.jimbozhang.folioprism.domain.quote.QuoteSnapshot
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/** FX rates are meaningful to 4 decimals; avoid carrying derived cross-rate scales. */
private const val FX_SCALE = 4

/** CNY-per-gram gold price is capped to 4 decimals so conversions do not inflate scales. */
private const val CNY_PRICE_SCALE = 4

class QuoteService(
    private val fetcher: HttpFetcher,
    private val retryCount: Int = 1,
    private val now: () -> String = { OffsetDateTime.now().toString() },
    private val cacheStore: QuoteCacheStore? = null,
    private val scheduleNow: () -> ZonedDateTime = { ZonedDateTime.now() },
) {
  private val json = Json { ignoreUnknownKeys = true }

  /**
   * Fetches quotes for the held positions plus any [extraInstruments] that have no position yet —
   * e.g. an instrument just added, whose price the transfer editor needs before the first
   * transaction exists.
   */
  suspend fun fetch(
      data: PortfolioData,
      positions: Map<PositionKey, BigDecimal>,
      extraInstruments: List<Instrument> = emptyList(),
      force: Boolean = false,
  ): QuoteSnapshot = coroutineScope {
    val startedAtMs = System.currentTimeMillis()
    val logs = mutableListOf<String>()
    val failures = mutableListOf<QuoteFailure>()
    val quotes = linkedMapOf<String, Quote>()
    val fxRates = linkedMapOf<String, BigDecimal>()

    val required = requiredInstruments(data, positions, logs).toMutableList()
    extraInstruments.forEach { instrument ->
      if (required.none { it.instrument.id == instrument.id }) {
        required += RequiredInstrument(instrument = instrument, institutionIds = emptyList())
      }
    }
    if (required.isEmpty()) {
      return@coroutineScope QuoteSnapshot(logs = logs)
    }

    val goldSource = data.settings.gold.defaultSource
    val routes = required.associate {
      it.instrument.id to QuoteRouter.route(it.instrument, goldSource)
    }

    val fxCurrencies = sortedSetOf<String>()
    required.forEach { req ->
      val currency = req.instrument.currency.uppercase()
      if (
          currency !in setOf("CNY", "CNH") &&
              (req.instrument.kind == InstrumentKind.CASH ||
                  req.instrument.kind == InstrumentKind.QUOTED)
      ) {
        fxCurrencies += currency
      }
    }
    if (
        required.any {
          it.instrument.code.equals("AU9999", ignoreCase = true) &&
              routes[it.instrument.id] == QuoteRoute.GoldXau
        }
    ) {
      fxCurrencies += "USD"
    }
    // The history chart values positions at past dates too, so a currency
    // that was held earlier must be converted even when the position has
    // since been closed.
    data.events.forEach { event ->
      event.positionRefs().forEach { ref ->
        val instrument = data.instrument(ref.instrumentId) ?: return@forEach
        val currency = instrument.currency.uppercase()
        if (currency !in setOf("CNY", "CNH")) {
          fxCurrencies += currency
        }
      }
    }

    // Reuse seeds: cached entries whose source's publication schedule proves the price has not
    // moved since the last fetch. [force] ignores the freeze rules entirely.
    val cache = cacheStore?.load() ?: QuoteCache()
    val scheduleMoment = scheduleNow()
    val reused = if (force) emptyMap() else reusableEntries(required, routes, cache, scheduleMoment)

    // FX reuse: open.er-api.com republishes the rates once a day and stamps every response with
    // its own validity window, so cached rates inside the window are byte-identical to a fresh
    // fetch and the request can be skipped. Every required currency must be covered; a window
    // that has elapsed (or [force]) falls through to the network.
    val cachedFxRates: Map<String, BigDecimal>? =
        if (force || fxCurrencies.isEmpty()) {
          null
        } else {
          val fx = cache.fx
          if (fx == null || !QuoteReuse.canReuseFx(fx, scheduleMoment)) {
            null
          } else {
            val parsed: Map<String, BigDecimal> =
                fx.rates
                    .mapNotNull { (code, raw) ->
                      runCatching { BigDecimal(raw) }.getOrNull()?.let { code to it }
                    }
                    .toMap()
            if (fxCurrencies.all { (parsed[it]?.signum() ?: 0) > 0 }) {
              fxCurrencies.associateWith { parsed.getValue(it) }
            } else {
              null
            }
          }
        }

    // Manual prices (no network) are collected separately and merged in the fixed order below.
    val manualQuotes = linkedMapOf<String, Quote>()
    val manualFailures = mutableListOf<QuoteFailure>()
    val manualLogs = mutableListOf<String>()
    required
        .filter { routes[it.instrument.id] == QuoteRoute.Manual }
        .forEach { req ->
          val price = req.instrument.quote.manualPrice
          if (price == null || price.signum() <= 0) {
            manualFailures +=
                failure(req, QuoteFailureKind.MANUAL_PRICE_MISSING, "manual", "未配置手工价格", now())
            manualLogs += "manual missing: ${req.instrument.code}"
          } else {
            manualQuotes[req.instrument.id] =
                Quote(
                    instrumentId = req.instrument.id,
                    price = price,
                    currency = req.instrument.currency,
                    name = req.instrument.name,
                    updateTime = "",
                    source = "manual",
                )
            manualLogs += "manual ok: ${req.instrument.code}"
          }
        }

    // Launch every network stage concurrently: FX, the fund batch, per-instrument quotes and
    // gold. Each stage returns a result fragment and never throws out of its async; the
    // fragments are merged below in a fixed order so the log lines stay deterministic.
    val fxDeferred =
        if (fxCurrencies.isNotEmpty() && cachedFxRates == null) {
          async { runCatching { fetchFx() } }
        } else {
          null
        }

    val funds = required.filter { routes[it.instrument.id] == QuoteRoute.FundBatch }
    val freshFunds = funds.filter { it.instrument.id !in reused }
    val fundDeferred =
        if (freshFunds.isNotEmpty()) {
          async { runCatching { fetchFundBatch(freshFunds.map { it.instrument.code }.distinct()) } }
        } else {
          null
        }

    val individual = required.filter {
      routes[it.instrument.id] == QuoteRoute.TencentEtf ||
          routes[it.instrument.id] == QuoteRoute.TencentUs ||
          routes[it.instrument.id] == QuoteRoute.TencentHk ||
          routes[it.instrument.id] is QuoteRoute.Unknown
    }
    val individualDeferreds =
        individual
            .filter { it.instrument.id !in reused }
            .map { req ->
              async {
                runCatching {
                  when (val route = routes[req.instrument.id]) {
                    QuoteRoute.TencentEtf -> fetchEtf(req.instrument)
                    QuoteRoute.TencentUs -> fetchUs(req.instrument)
                    QuoteRoute.TencentHk -> fetchHk(req.instrument)
                    is QuoteRoute.Unknown -> error("未知行情源: ${route.source}")
                    else -> error("unexpected route")
                  }
                } to req
              }
            }

    val goldDeferred = async { fetchGoldQuotes(required, routes) }

    // Await every stage, then merge the fragments in a fixed order.
    val fxResult = fxDeferred?.await()
    val fundResult = fundDeferred?.await()
    val individualResults = individualDeferreds.awaitAll()
    val goldFragments = goldDeferred.await()

    if (cachedFxRates != null) {
      fxRates.putAll(cachedFxRates)
      logs += "fx cached: ${fxCurrencies.joinToString(",")}"
    } else if (fxResult != null) {
      val rates = fxResult.getOrNull()?.rates
      if (rates != null) {
        fxCurrencies.forEach { currency ->
          val rate = rates[currency]
          if (rate == null) {
            failures += fxFailure(currency, "未返回该币种汇率", now())
            logs += "fx missing: $currency"
          } else {
            fxRates[currency] = rate
          }
        }
        if (failures.none { it.kind == QuoteFailureKind.FX }) {
          logs += "fx ok: ${fxCurrencies.joinToString(",")}"
        }
      } else {
        val message = fxResult.exceptionOrNull()?.message ?: "汇率请求失败"
        fxCurrencies.forEach { currency -> failures += fxFailure(currency, message, now()) }
        logs += "fx failed: $message"
      }
    }

    quotes.putAll(manualQuotes)
    failures += manualFailures
    logs += manualLogs

    // Funds: reusable entries keep their cached quote whether the batch ran for other codes or
    // failed outright.
    funds.forEach { req ->
      reused[req.instrument.id]?.let { entry ->
        quotes[req.instrument.id] = entry.toQuote(req.instrument.id)
        logs += "fund cached: ${req.instrument.code}"
      }
    }
    if (fundResult != null) {
      val batch = fundResult.getOrNull()
      if (batch != null) {
        batch.note?.let { logs += it }
        freshFunds.forEach { req ->
          val item = batch.quotes[req.instrument.code]
          if (item == null) {
            failures +=
                failure(
                    req,
                    QuoteFailureKind.PRICE,
                    "eastmoney fundmobapi",
                    batch.failureMessages[req.instrument.code] ?: "批量接口未返回该基金价格",
                    now(),
                )
            logs += "fund missing: ${req.instrument.code}"
          } else {
            quotes[req.instrument.id] =
                Quote(
                    instrumentId = req.instrument.id,
                    price = item.price,
                    currency = "CNY",
                    name = item.name,
                    updateTime = item.updateTime,
                    source = "eastmoney fundmobapi (batch)",
                )
            logs += "fund ok: ${req.instrument.code}"
          }
        }
      } else {
        val message = fundResult.exceptionOrNull()?.message ?: "基金批量请求失败"
        freshFunds.forEach {
          failures += failure(it, QuoteFailureKind.PRICE, "eastmoney fundmobapi", message, now())
        }
        logs += "fund batch failed: $message"
      }
    }

    // Individual quotes: cached entries first, then the freshly fetched ones.
    individual.forEach { req ->
      reused[req.instrument.id]?.let { entry ->
        quotes[req.instrument.id] = entry.toQuote(req.instrument.id)
        logs += "quote cached: ${req.instrument.code} (${entry.source})"
      }
    }
    individualResults.forEach { (result, req) ->
      result
          .onSuccess { quote ->
            quotes[req.instrument.id] = quote
            logs += "quote ok: ${req.instrument.code} (${quote.source})"
          }
          .onFailure { t ->
            val route = routes[req.instrument.id]
            failures +=
                failure(
                    req,
                    QuoteFailureKind.PRICE,
                    route?.let(::sourceLabel) ?: "unknown",
                    t.message ?: "行情请求失败",
                    now(),
                )
            logs += "quote failed: ${req.instrument.code}: ${t.message}"
          }
    }

    // Gold sources: one request per source, applied to all gold instruments.
    val sgeReqs = required.filter { routes[it.instrument.id] == QuoteRoute.GoldSge }
    goldFragments.sge?.let { result ->
      result
          .onSuccess { quote ->
            sgeReqs.forEach { req ->
              quotes[req.instrument.id] = quote.copy(instrumentId = req.instrument.id)
            }
            logs += "gold ok: SGE"
          }
          .onFailure { t ->
            sgeReqs.forEach {
              failures +=
                  failure(
                      it,
                      QuoteFailureKind.GOLD,
                      "eastmoney AU9999",
                      t.message ?: "黄金价格请求失败",
                      now(),
                  )
            }
            logs += "gold failed: SGE: ${t.message}"
          }
    }
    val xauReqs = required.filter { routes[it.instrument.id] == QuoteRoute.GoldXau }
    if (xauReqs.isNotEmpty()) {
      // XAU is requested in parallel with the FX stage and converted here, once the USD/CNY rate
      // is known (fresh or reused); a missing rate fails the gold quote regardless of the fetch.
      val usdCny = fxRates["USD"]
      if (usdCny == null) {
        xauReqs.forEach {
          failures += failure(it, QuoteFailureKind.GOLD, "gold-api XAU", "缺少 USD/CNY 汇率", now())
        }
        logs += "gold failed: XAU: missing USD/CNY"
      } else {
        goldFragments.xauUsdPerOz?.let { result ->
          result
              .onSuccess { usdPerOz ->
                val quote = xauQuote(usdPerOz, usdCny)
                xauReqs.forEach { req ->
                  quotes[req.instrument.id] = quote.copy(instrumentId = req.instrument.id)
                }
                logs += "gold ok: XAU"
              }
              .onFailure { t ->
                xauReqs.forEach {
                  failures +=
                      failure(
                          it,
                          QuoteFailureKind.GOLD,
                          "gold-api XAU",
                          t.message ?: "XAU 价格请求失败",
                          now(),
                      )
                }
                logs += "gold failed: XAU: ${t.message}"
              }
        }
      }
    }

    // Persist fresh quotes back into the cache. The save merges: reused entries keep their
    // original fetchedAt, and entries for instruments outside this fetch (e.g. a partial
    // fetchQuoteFor run) stay untouched.
    if (cacheStore != null) {
      val fetchedAt = now()
      val freshEntries =
          quotes
              .filterKeys { it !in reused }
              .mapNotNull { (id, quote) ->
                val routeKey =
                    routes[id]?.let(QuoteReuse::cacheableRouteKey) ?: return@mapNotNull null
                id to
                    QuoteCacheEntry(
                        price = quote.price.toPlainString(),
                        currency = quote.currency,
                        name = quote.name,
                        updateTime = quote.updateTime,
                        source = quote.source,
                        route = routeKey,
                        fetchedAt = fetchedAt,
                    )
              }
      val fxFresh = fxResult?.getOrNull()
      if (freshEntries.isNotEmpty() || fxFresh != null) {
        var updated = cache.copy(updatedAt = fetchedAt)
        if (fxFresh != null) {
          updated =
              updated.copy(
                  fx =
                      FxCache(
                          rates = fxFresh.rates.mapValues { (_, rate) -> rate.toPlainString() },
                          lastUpdateUnix = fxFresh.lastUpdateUnix,
                          nextUpdateUnix = fxFresh.nextUpdateUnix,
                          fetchedAt = fetchedAt,
                      )
              )
        }
        if (freshEntries.isNotEmpty()) {
          updated = updated.copy(entries = updated.entries + freshEntries)
        }
        cacheStore.save(updated)
      }
    }

    logs +=
        "quote fetch: ${System.currentTimeMillis() - startedAtMs}ms, reused=${reused.size}, force=$force"

    QuoteSnapshot(quotes = quotes, fxRates = fxRates, failures = failures, logs = logs)
  }

  /**
   * The cached entries whose source's publication schedule proves the price has not moved since the
   * last fetch, so the network can be skipped for them. A route change or a corrupted entry
   * invalidates the cache for that instrument.
   */
  private fun reusableEntries(
      required: List<RequiredInstrument>,
      routes: Map<String, QuoteRoute>,
      cache: QuoteCache,
      scheduleMoment: ZonedDateTime,
  ): Map<String, QuoteCacheEntry> {
    val result = linkedMapOf<String, QuoteCacheEntry>()
    required.forEach { req ->
      val route = routes[req.instrument.id] ?: return@forEach
      val routeKey = QuoteReuse.cacheableRouteKey(route) ?: return@forEach
      val entry = cache.entries[req.instrument.id] ?: return@forEach
      if (entry.route != routeKey) return@forEach
      val price = runCatching { BigDecimal(entry.price) }.getOrNull() ?: return@forEach
      if (price.signum() <= 0) return@forEach
      val ok =
          when (route) {
            QuoteRoute.FundBatch -> QuoteReuse.canReuseFund(entry, scheduleMoment)
            QuoteRoute.TencentEtf -> QuoteReuse.canReuseCnSession(entry.fetchedAt, scheduleMoment)
            QuoteRoute.TencentHk -> QuoteReuse.canReuseHkSession(entry.fetchedAt, scheduleMoment)
            else -> false
          }
      if (ok) result[req.instrument.id] = entry
    }
    return result
  }

  /**
   * Looks up the display name of an instrument from the same source its live quotes would use —
   * e.g. to prefill the name field of the instrument editor after the code is typed. The instrument
   * is usually not saved yet, so it is only read for routing. Returns null when the routed source
   * does not know the code or the request fails.
   */
  suspend fun lookupName(instrument: Instrument, goldSource: String): String? =
      when (val route = QuoteRouter.route(instrument, goldSource)) {
        QuoteRoute.FundBatch ->
            runCatching { fetchFundBatch(listOf(instrument.code)) }
                .getOrNull()
                ?.quotes
                ?.get(instrument.code)
                ?.name
        QuoteRoute.TencentEtf -> runCatching { fetchEtf(instrument) }.getOrNull()?.name
        QuoteRoute.TencentUs -> runCatching { fetchUs(instrument) }.getOrNull()?.name
        QuoteRoute.TencentHk -> runCatching { fetchHk(instrument) }.getOrNull()?.name
        // Gold codes are self-describing; no request needed.
        QuoteRoute.GoldSge -> "AU9999"
        QuoteRoute.GoldXau -> "XAU"
        else -> null
      }

  /**
   * Gold quotes are never reused (the prices move continuously), so this stage always requests. XAU
   * is fetched in USD and converted to CNY by the caller once the FX fragment is merged, so the
   * gold stage runs fully in parallel with the FX stage instead of waiting for it.
   */
  private suspend fun fetchGoldQuotes(
      required: List<RequiredInstrument>,
      routes: Map<String, QuoteRoute>,
  ): GoldFragments {
    val sge = required.filter { routes[it.instrument.id] == QuoteRoute.GoldSge }
    val sgeResult = if (sge.isEmpty()) null else runCatching { fetchGoldSge() }

    val xau = required.filter { routes[it.instrument.id] == QuoteRoute.GoldXau }
    val xauResult = if (xau.isEmpty()) null else runCatching { fetchGoldXauUsdPerOz() }
    return GoldFragments(sge = sgeResult, xauUsdPerOz = xauResult)
  }

  private data class GoldFragments(
      val sge: Result<Quote>?,
      val xauUsdPerOz: Result<BigDecimal>?,
  )

  /** Rebuilds a Quote from a cache entry; entries are validated before they are reused. */
  private fun QuoteCacheEntry.toQuote(instrumentId: String) =
      Quote(
          instrumentId = instrumentId,
          price = BigDecimal(price),
          currency = currency,
          name = name,
          updateTime = updateTime,
          source = source,
      )

  private fun requiredInstruments(
      data: PortfolioData,
      positions: Map<PositionKey, BigDecimal>,
      logs: MutableList<String>,
  ): List<RequiredInstrument> {
    val grouped = linkedMapOf<String, MutableList<String>>()
    positions.forEach { (key, quantity) ->
      if (quantity.signum() == 0) return@forEach
      val instrument = data.instrument(key.instrumentId)
      if (instrument == null) {
        logs += "missing instrument: ${key.instrumentId}"
        return@forEach
      }
      grouped.getOrPut(instrument.id) { mutableListOf() }.add(key.institutionId)
    }
    return grouped.map { (instrumentId, institutionIds) ->
      RequiredInstrument(
          instrument = data.instrument(instrumentId)!!,
          institutionIds = institutionIds.distinct(),
      )
    }
  }

  /** The FX fragment plus the publisher's own update stamps, kept for the reuse window. */
  private data class FxFetch(
      val rates: Map<String, BigDecimal>,
      val lastUpdateUnix: Long,
      val nextUpdateUnix: Long,
  )

  private suspend fun fetchFx(): FxFetch {
    val text = getWithRetry("https://open.er-api.com/v6/latest/USD")
    val root = parseObject(text)
    val rates = root.obj("rates") ?: error("rates missing")
    val cny = rates.decimal("CNY") ?: error("CNY rate missing")
    val hkd = rates.decimal("HKD") ?: error("HKD rate missing")
    val hkdCny = cny.divide(hkd, FX_SCALE, RoundingMode.HALF_UP)
    return FxFetch(
        rates = mapOf("USD" to cny, "HKD" to hkdCny),
        lastUpdateUnix = (root["time_last_update_unix"] as? JsonPrimitive)?.longOrNull ?: 0,
        nextUpdateUnix = (root["time_next_update_unix"] as? JsonPrimitive)?.longOrNull ?: 0,
    )
  }

  private fun fundUrl(codes: List<String>): String =
      "https://fundmobapi.eastmoney.com/FundMNewApi/FundMNFInfo" +
          "?pageIndex=1&pageSize=${codes.size}&plat=Android&appType=ttjj" +
          "&product=EFund&Version=6.3.3&deviceid=0&Fcodes=${codes.joinToString(",")}"

  private suspend fun fetchFundBatch(codes: List<String>): FundBatchResult {
    val distinct = codes.distinct()
    val batchResult = runCatching { parseFundResponse(getWithRetry(fundUrl(distinct))) }
    if (batchResult.isSuccess) return FundBatchResult(batchResult.getOrThrow())
    val message = batchResult.exceptionOrNull()?.message ?: "基金批量请求失败"
    // A single-code batch is already the per-code shape; retrying would repeat the same request.
    if (distinct.size == 1) {
      return FundBatchResult(
          quotes = emptyMap(),
          note = "fund batch failed: $message",
          failureMessages = mapOf(distinct.single() to message),
      )
    }
    // The batch endpoint occasionally answers a single HTTP 500 for the whole code list (the
    // same URL succeeds moments later), so retry every code on its own and keep whatever
    // comes back instead of losing all fund prices at once.
    val perCode =
        coroutineScope {
            distinct.map { code ->
              async { code to runCatching { parseFundResponse(getWithRetry(fundUrl(listOf(code)))) } }
            }
                .awaitAll()
          }
    val quotes = linkedMapOf<String, FundQuote>()
    val failureMessages = mutableMapOf<String, String>()
    perCode.forEach { (code, result) ->
      val quote = result.getOrNull()?.get(code)
      if (quote != null) quotes[code] = quote else failureMessages[code] = "基金批量请求失败"
    }
    val recovered = distinct.size - failureMessages.size
    val note =
        if (failureMessages.isEmpty()) {
          "fund batch failed: $message; per-code retry recovered $recovered"
        } else {
          "fund batch failed: $message; per-code retry recovered $recovered, failed: ${failureMessages.keys.joinToString(",")}"
        }
    return FundBatchResult(quotes, note, failureMessages)
  }

  private fun parseFundResponse(text: String): Map<String, FundQuote> {
    val root = parseObject(text)
    val success = (root["Success"] as? JsonPrimitive)?.booleanOrNull == true
    if (!success) error("Success=false")
    val datas = root.array("Datas") ?: error("Datas missing")
    val result = linkedMapOf<String, FundQuote>()
    datas.forEach { element ->
      val item = element as? JsonObject ?: return@forEach
      val code = item.string("FCODE") ?: return@forEach
      val newPrice = item.decimal("NEWPRICE")
      val nav = item.decimal("NAV")
      val price = if (newPrice != null && newPrice.signum() > 0) newPrice else nav
      if (price != null && price.signum() > 0) {
        result[code] =
            FundQuote(
                price = price,
                name = item.string("SHORTNAME") ?: code,
                updateTime = item.string("HQDATE") ?: item.string("PDATE") ?: "",
            )
      }
    }
    return result
  }

  private suspend fun fetchEtf(instrument: Instrument): Quote {
    val prefix = if (instrument.code.startsWith("1")) "sz" else "sh"
    val key = "$prefix${instrument.code}"
    return fetchTencentDayQuote(instrument, key, "CNY")
  }

  private suspend fun fetchHk(instrument: Instrument): Quote {
    // Tencent keys HK stocks as hk + the 5-digit code; a code without
    // leading zeros (hk1810) comes back empty.
    val key = "hk${instrument.code.padStart(5, '0')}"
    return fetchTencentDayQuote(instrument, key, "HKD")
  }

  /** Current price from the Tencent kline quote block, shared by ETF and HK. */
  private suspend fun fetchTencentDayQuote(
      instrument: Instrument,
      key: String,
      currency: String,
  ): Quote {
    val url = "https://web.ifzq.gtimg.cn/appstock/app/fqkline/get?param=$key,day,,,1,qfq"
    val root = parseObject(getWithRetry(url))
    val data = root.obj("data") ?: error("data missing")
    val item = data.obj(key) ?: error("$key missing")
    val qt = item.obj("qt") ?: error("qt missing")
    val arr = qt.array(key) ?: error("qt[$key] missing")
    val price = arr.getOrNull(3)?.stringValue()?.toBigDecimalOrNull() ?: error("price missing")
    if (price.signum() <= 0) error("price <= 0")
    return Quote(
        instrumentId = instrument.id,
        price = price,
        currency = currency,
        name = arr.getOrNull(1)?.stringValue() ?: instrument.code,
        updateTime = arr.getOrNull(30)?.stringValue() ?: "",
        source = "tencent $key",
    )
  }

  private suspend fun fetchUs(instrument: Instrument): Quote {
    val key = "us${instrument.code}"
    val url = "https://web.ifzq.gtimg.cn/appstock/app/fqkline/get?param=$key,day,,,1,qfq"
    val root = parseObject(getWithRetry(url))
    val data = root.obj("data") ?: error("data missing")
    val item = data.obj(key) ?: error("$key missing")
    val qt = item.obj("qt") ?: error("qt missing")
    val arr = qt.array(key) ?: error("qt[$key] missing")
    var price = arr.getOrNull(3)?.stringValue()?.toBigDecimalOrNull() ?: error("price missing")
    var updateTime = arr.getOrNull(30)?.stringValue() ?: ""
    val name = arr.getOrNull(1)?.stringValue() ?: instrument.code

    val pan = item.obj("pandata")
    val panPrice = pan?.decimal("last")
    if (panPrice != null && panPrice.signum() > 0) {
      price = panPrice
      val tag = pan.string("tag")
      updateTime = (pan.string("time") ?: "") + if (tag == "before") " (盘前)" else " (盘后)"
    }
    if (price.signum() <= 0) error("price <= 0")
    return Quote(
        instrumentId = instrument.id,
        price = price,
        currency = "USD",
        name = name,
        updateTime = updateTime,
        source = "tencent $key",
    )
  }

  private suspend fun fetchGoldSge(): Quote {
    val url =
        "https://push2.eastmoney.com/api/qt/stock/get" + "?secid=118.AU9999&fields=f43,f58,f59"
    val root = parseObject(getWithRetry(url))
    val data = root.obj("data") ?: error("data missing")
    val f43 = data.decimal("f43") ?: error("f43 missing")
    val f59 = data.int("f59") ?: 2
    val price = f43.movePointLeft(f59)
    if (price.signum() <= 0) error("price <= 0")
    return Quote(
        instrumentId = "",
        price = price,
        currency = "CNY",
        name = data.string("f58") ?: "AU9999",
        updateTime = "",
        source = "eastmoney AU9999",
    )
  }

  private suspend fun fetchGoldXauUsdPerOz(): BigDecimal {
    val root = parseObject(getWithRetry("https://api.gold-api.com/price/XAU"))
    val usdPerOz = root.decimal("price") ?: error("price missing")
    if (usdPerOz.signum() <= 0) error("price <= 0")
    return usdPerOz
  }

  /**
   * Converts the XAU USD-per-ounce price to CNY per gram. Ounce -> gram conversion uses extra
   * internal precision, then the final CNY-per-gram price is capped so the conversion does not
   * inflate scales.
   */
  private fun xauQuote(usdPerOz: BigDecimal, usdCny: BigDecimal): Quote {
    val price =
        usdPerOz
            .divide(BigDecimal("31.1035"), 10, RoundingMode.HALF_UP)
            .multiply(usdCny)
            .setScale(CNY_PRICE_SCALE, RoundingMode.HALF_UP)
    return Quote(
        instrumentId = "",
        price = price,
        currency = "CNY",
        name = "XAU",
        updateTime = "",
        source = "gold-api XAU",
    )
  }

  private suspend fun getWithRetry(url: String): String {
    var last: Throwable? = null
    repeat(retryCount + 1) { attempt ->
      try {
        return fetcher.get(url)
      } catch (t: Throwable) {
        last = t
        if (attempt < retryCount) delay(250)
      }
    }
    throw last ?: IllegalStateException("request failed: $url")
  }

  private fun parseObject(text: String): JsonObject =
      runCatching { json.parseToJsonElement(text).jsonObject }
          .getOrElse { error("JSON parse failed: ${it.message}") }

  private fun fxFailure(currency: String, message: String, timestamp: String) =
      QuoteFailure(
          instrumentId = null,
          instrumentCode = null,
          instrumentName = "$currency/CNY",
          institutionIds = emptyList(),
          kind = QuoteFailureKind.FX,
          source = "open.er-api.com",
          message = message,
          timestamp = timestamp,
      )

  private fun failure(
      req: RequiredInstrument,
      kind: QuoteFailureKind,
      source: String,
      message: String,
      timestamp: String,
  ) =
      QuoteFailure(
          instrumentId = req.instrument.id,
          instrumentCode = req.instrument.code,
          instrumentName = req.instrument.name,
          institutionIds = req.institutionIds,
          kind = kind,
          source = source,
          message = message,
          timestamp = timestamp,
      )

  private fun sourceLabel(route: QuoteRoute): String =
      when (route) {
        QuoteRoute.None -> "none"
        QuoteRoute.Manual -> "manual"
        QuoteRoute.FundBatch -> "eastmoney fundmobapi"
        QuoteRoute.TencentEtf -> "tencent etf"
        QuoteRoute.TencentUs -> "tencent us"
        QuoteRoute.TencentHk -> "tencent hk"
        QuoteRoute.GoldSge -> "eastmoney AU9999"
        QuoteRoute.GoldXau -> "gold-api XAU"
        is QuoteRoute.Unknown -> route.source
      }

  private data class RequiredInstrument(
      val instrument: Instrument,
      val institutionIds: List<String>,
  )

  private data class FundQuote(val price: BigDecimal, val name: String, val updateTime: String)

  /**
   * Fund batch outcome: parsed quotes, an optional log note when the per-code fallback ran, and
   * per-code failure messages for codes that could not be fetched.
   */
  private data class FundBatchResult(
      val quotes: Map<String, FundQuote>,
      val note: String? = null,
      val failureMessages: Map<String, String> = emptyMap(),
  )
}
