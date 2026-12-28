package com.jimbozhang.folioprism.data.history

import com.jimbozhang.folioprism.data.json.decimal
import com.jimbozhang.folioprism.data.json.obj
import com.jimbozhang.folioprism.data.json.string
import com.jimbozhang.folioprism.data.json.stringValue
import com.jimbozhang.folioprism.data.price.HttpFetcher
import com.jimbozhang.folioprism.domain.calc.localDate
import com.jimbozhang.folioprism.domain.history.PriceHistoryData
import com.jimbozhang.folioprism.domain.history.PriceSeries
import com.jimbozhang.folioprism.domain.model.AdjustmentEvent
import com.jimbozhang.folioprism.domain.model.CategoryIds
import com.jimbozhang.folioprism.domain.model.Event
import com.jimbozhang.folioprism.domain.model.ExpenseEvent
import com.jimbozhang.folioprism.domain.model.ExternalDirection
import com.jimbozhang.folioprism.domain.model.ExternalEvent
import com.jimbozhang.folioprism.domain.model.IncomeEvent
import com.jimbozhang.folioprism.domain.model.Instrument
import com.jimbozhang.folioprism.domain.model.InstrumentKind
import com.jimbozhang.folioprism.domain.model.OpeningEvent
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.domain.model.PositionRef
import com.jimbozhang.folioprism.domain.model.QuoteMode
import com.jimbozhang.folioprism.domain.model.TransferEvent
import com.jimbozhang.folioprism.domain.model.instrument
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/** Outcome of one maintenance run: the updated history plus per-instrument log lines. */
data class HistoryMaintenanceResult(val history: PriceHistoryData, val logs: List<String>)

/**
 * One holding window of an instrument: prices are needed from [from] (the day the position opened)
 * to [to] (the day it closed, or today while still held). The gap between a close and a later
 * repurchase is deliberately not covered — there is no position to value in it.
 */
data class LifecycleWindow(val from: LocalDate, val to: LocalDate)

/**
 * Maintains the complete price history of every held instrument: for each instrument, the holding
 * windows are derived from the event ledger (quantity opens, adjustments and transfers in and out),
 * and any window the stored history does not cover is fetched from the routed source and merged.
 * Maintenance runs at startup and after data changes; charts then read the stored history and never
 * fetch anything themselves.
 */
class HistoricalPriceService(
    private val fetcher: HttpFetcher,
    private val historyRepository: PriceHistoryRepository,
    private val retryCount: Int = 1,
    private val now: () -> String = { OffsetDateTime.now().toString() },
    // How long to refrain from retrying an instrument after a failed fetch, so
    // a failing/rate-limited source isn't hammered within one session.
    private val failureBackoffMs: Long = 60_000L,
    // Base length of the escalating retry window armed by a REPEATED failure
    // (or by a fetch that succeeded but still could not cover the windows,
    // e.g. a delisted instrument): the window doubles with each consecutive
    // failure, so a permanently failing source is probed at most once every
    // few weeks instead of on every app start.
    private val retryBaseMs: Long = 24 * 60 * 60 * 1000L,
    private val retryCapMs: Long = 30 * 24 * 60 * 60 * 1000L,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
  private val json = Json { ignoreUnknownKeys = true }
  private val chinaZone = ZoneId.of("Asia/Shanghai")
  private var memoryHistory: PriceHistoryData? = null
  // InstrumentId -> wall-clock millis of its last failed fetch. Backs the
  // negative cache: a recently failed instrument is not retried within the
  // backoff window. Kept in memory only; a fresh session retries freely.
  private val lastFailedAt = linkedMapOf<String, Long>()
  private val sixDigits = Regex("^\\d{6}$")
  private val fiveDigits = Regex("^\\d{5}$")
  private val onExchange = Regex("^[15]\\d{5}$")
  private val usTicker = Regex("^[A-Z]{2,5}$")

  /**
   * The stored history for pure reads (chart computation). Loads from disk once per session;
   * maintenance keeps the in-memory copy current.
   */
  suspend fun snapshot(): PriceHistoryData =
      memoryHistory ?: historyRepository.load().also { memoryHistory = it }

  /**
   * Drops the in-memory copy so the next [snapshot] re-reads the file (e.g. after a web upload).
   */
  fun invalidate() {
    memoryHistory = null
  }

  /**
   * Fetches whatever holding windows of [data] are not covered yet, up to [today]. Instruments with
   * no price source (cash, manual, unknown) are skipped with a log line; covered instruments cost
   * nothing. Returns the updated history and per-instrument logs. [onProgress] receives a line per
   * instrument as the run advances, so a long or stalled maintenance is observable while it runs —
   * the returned logs only surface at the very end.
   *
   * [force] bypasses the persisted retry backoff: an explicit user-triggered refresh must probe
   * every uncovered instrument even inside a window armed by an earlier failure, otherwise the
   * backoff would silence the source for up to [retryCapMs] with no way to ask for a retry.
   */
  suspend fun maintain(
      data: PortfolioData,
      today: LocalDate,
      onProgress: (String) -> Unit = {},
      force: Boolean = false,
  ): HistoryMaintenanceResult {
    val logs = mutableListOf<String>()
    var history = snapshot()
    var changed = false
    val windows = lifecycleWindows(data, today)

    data.instruments.forEach { instrument ->
      val instrumentWindows = windows[instrument.id] ?: return@forEach
      val source = route(instrument)
      onProgress("maintain ${instrument.code}: route=${source.name}")
      when (source) {
        HistorySource.CASH -> return@forEach
        HistorySource.MANUAL -> {
          logs += "history skipped (manual): ${instrument.code}"
          return@forEach
        }

        HistorySource.UNKNOWN -> {
          logs += "history skipped (unknown source): ${instrument.code}"
          return@forEach
        }

        else -> Unit
      }

      val uncovered = instrumentWindows.filterNot { isCovered(history.quotes[instrument.id], it) }
      if (uncovered.isEmpty()) {
        // Every window is stored: drop any stale failure records so they
        // cannot suppress a later genuine refetch.
        val current = history.quotes[instrument.id]
        if (current != null && hasFailureRecord(current)) {
          history =
              history.copy(
                  quotes = history.quotes + (instrument.id to current.clearingFailureRecord())
              )
          changed = true
        }
        logs += "history complete: ${instrument.code}"
        return@forEach
      }

      if (!force && inRetryBackoff(instrument.id, history, source.name)) {
        logs += "history backoff: ${instrument.code}"
        return@forEach
      }

      var failure: String? = null
      var fetchedSource: String? = null
      uncovered.forEach { window ->
        val result =
            try {
              Result.success(fetchSeries(source, instrument, window.from, window.to))
            } catch (e: CancellationException) {
              // A superseded maintenance run was cancelled; stop fetching
              // instead of iterating the remaining windows.
              throw e
            } catch (e: Exception) {
              Result.failure(e)
            }
        result
            .onSuccess { series ->
              history =
                  historyRepository.mergeSeries(
                      history = history,
                      instrumentId = instrument.id,
                      prices = series.prices,
                      source = series.source,
                      fetchedAt = now(),
                  )
              changed = true
              fetchedSource = series.source
              logs += "history ok: ${instrument.code} (${series.source})"
            }
            .onFailure { if (failure == null) failure = it.message ?: it::class.simpleName }
      }

      val stillUncovered = uncovered.filterNot { isCovered(history.quotes[instrument.id], it) }
      when {
        failure != null -> {
          // A real (non-cancellation) failure: back off retries so a failing
          // source isn't hammered, and remember the failure in the stored
          // history — the in-memory backoff is wiped on every restart.
          lastFailedAt[instrument.id] = clockMs()
          history =
              history.copy(
                  quotes =
                      history.quotes +
                          (instrument.id to
                              newFailureRecord(
                                  history.quotes[instrument.id] ?: PriceSeries(),
                                  clockMs(),
                                  source.name,
                                  failure,
                              ))
              )
          changed = true
          logs += "history failed: ${instrument.code}: $failure"
        }

        stillUncovered.isNotEmpty() -> {
          // The source answered but still cannot cover the windows (e.g. a
          // delisted instrument, or a holiday stretch): treat it like a
          // failure for backoff purposes so it is not chased on every start.
          lastFailedAt[instrument.id] = clockMs()
          history =
              history.copy(
                  quotes =
                      history.quotes +
                          (instrument.id to
                              newFailureRecord(
                                  history.quotes[instrument.id] ?: PriceSeries(),
                                  clockMs(),
                                  source.name,
                                  "answered but still uncovered (data ends " +
                                      "${maxHistoryDate(history.quotes[instrument.id])})",
                              ))
              )
          changed = true
          logs +=
              "history incomplete: ${instrument.code} " +
                  "(data ends ${maxHistoryDate(history.quotes[instrument.id])})"
        }

        else -> {
          // Full coverage: drop the failure records so a later genuine gap
          // is not suppressed by a stale record.
          lastFailedAt.remove(instrument.id)
          val current = history.quotes[instrument.id]
          if (current != null && hasFailureRecord(current)) {
            history =
                history.copy(
                    quotes = history.quotes + (instrument.id to current.clearingFailureRecord())
                )
            changed = true
          }
        }
      }
    }

    if (changed) {
      history = historyRepository.save(history)
      memoryHistory = history
    }
    return HistoryMaintenanceResult(history, logs)
  }

  /**
   * The holding windows of every instrument in [data], as of [today]: intervals on which the
   * instrument's cumulative quantity (summed across institutions) is positive. A window opens on
   * the day the quantity turns positive and closes on the day it turns zero or negative again; an
   * instrument still held ends at [today]. Repurchases open a second window; the gap between a
   * close and the repurchase is not a window and never fetched.
   */
  fun lifecycleWindows(data: PortfolioData, today: LocalDate): Map<String, List<LifecycleWindow>> {
    val cumulative = mutableMapOf<String, BigDecimal>()
    val openAt = mutableMapOf<String, LocalDate>()
    val windows = mutableMapOf<String, MutableList<LifecycleWindow>>()
    data.events
        .filter { !it.localDate().isAfter(today) }
        .sortedBy { it.localDate() }
        .forEach { event ->
          val date = event.localDate()
          quantityDeltas(event).forEach { (instrumentId, delta) ->
            val before = cumulative[instrumentId] ?: BigDecimal.ZERO
            val after = before.add(delta)
            cumulative[instrumentId] = after
            if (before.signum() <= 0 && after.signum() > 0) {
              openAt[instrumentId] = date
            } else if (before.signum() > 0 && after.signum() <= 0) {
              val start = openAt.remove(instrumentId)
              if (start != null) {
                windows.getOrPut(instrumentId) { mutableListOf() } += LifecycleWindow(start, date)
              }
            }
          }
        }
    openAt.forEach { (instrumentId, start) ->
      windows.getOrPut(instrumentId) { mutableListOf() } += LifecycleWindow(start, today)
    }
    return windows
  }

  /**
   * The per-instrument quantity deltas one event applies, mirroring the ledger replay rules. Cash
   * instruments track amounts as quantities; they are routed away before any fetching.
   */
  private fun quantityDeltas(event: Event): Map<String, BigDecimal> {
    val deltas = mutableMapOf<String, BigDecimal>()

    fun add(ref: PositionRef, delta: BigDecimal) {
      deltas[ref.instrumentId] = (deltas[ref.instrumentId] ?: BigDecimal.ZERO).add(delta)
    }

    when (event) {
      is OpeningEvent -> add(event.position, event.quantity ?: event.amount ?: BigDecimal.ZERO)
      is TransferEvent -> {
        add(event.from, event.fromQuantity.negate())
        add(event.to, event.toQuantity)
        val feePosition = event.feePosition
        val feeAmount = event.feeAmount
        if (feePosition != null && feeAmount != null) {
          add(feePosition, feeAmount.negate())
        }
      }
      is IncomeEvent -> event.destination?.let { add(it, event.amount) }
      is ExpenseEvent -> event.position?.let { add(it, event.amount.negate()) }
      is ExternalEvent ->
          add(
              event.position,
              if (event.direction == ExternalDirection.IN) event.amount else event.amount.negate(),
          )
      is AdjustmentEvent ->
          add(event.position, event.deltaQuantity ?: event.deltaAmount ?: BigDecimal.ZERO)
    }
    return deltas.filterValues { it.signum() != 0 }
  }

  /**
   * A stored series covers a window when it has a close within 30 days before the window start (the
   * provider's look-back window) and a close near the window end: on or after the last weekday up
   * to the window end minus three days, which covers weekends and short holidays.
   */
  private fun isCovered(series: PriceSeries?, window: LifecycleWindow): Boolean {
    if (series == null) return false
    val dates = seriesDates(series)
    if (dates.isEmpty()) return false
    val hasStart = dates.any { !it.isBefore(window.from.minusDays(30)) && !it.isAfter(window.from) }
    val hasEnd = dates.any { !it.isBefore(lastWeekday(window.to).minusDays(3)) }
    return hasStart && hasEnd
  }

  private fun seriesDates(series: PriceSeries): List<LocalDate> =
      (series.auto.keys + series.manual.keys).mapNotNull {
        runCatching { LocalDate.parse(it) }.getOrNull()
      }

  /** The last weekday on or before [date]: exchanges are closed on weekends. */
  private fun lastWeekday(date: LocalDate): LocalDate {
    var day = date
    while (day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY) {
      day = day.minusDays(1)
    }
    return day
  }

  /**
   * True when [instrumentId] failed a recent fetch (in-memory) or carries a persisted escalating
   * retry window armed by [routeLabel], so it should not be retried yet. A window armed under a
   * different route — or by an older app version, which recorded no label — is stale: it must not
   * suppress a fetch that now goes to another source (e.g. a bond rerouted from tencent to
   * eastmoney would otherwise stay quiet until the old window expired).
   */
  private fun inRetryBackoff(
      instrumentId: String,
      history: PriceHistoryData,
      routeLabel: String,
  ): Boolean {
    val failedAt = lastFailedAt[instrumentId]
    if (failedAt != null && clockMs() - failedAt < failureBackoffMs) return true
    val series = history.quotes[instrumentId] ?: return false
    val retryUntil = series.retryUntilMs?.toLongOrNull() ?: return false
    if (series.failedSource != routeLabel) return false
    return clockMs() < retryUntil
  }

  /**
   * The stored failure record after a fetch that failed or could not cover the windows: [prev]'s
   * lastFailedAtMs is updated to now and labelled with [routeLabel], and a REPEATED record under
   * the same route arms an escalating retry window in [PriceSeries.retryUntilMs] — doubling from
   * retryBaseMs on each consecutive failure, capped at retryCapMs. The first record arms no window:
   * the next start still retries once, so a transient failure self-heals without a full day of
   * quiet. A record from another route (or an unlabelled one from an older version) does not carry
   * its escalation window over: the failure starts a fresh ladder. [reason] is persisted as
   * [PriceSeries.failedReason] so a failure observed on the device can be read from the stored
   * history without logcat.
   */
  private fun newFailureRecord(
      prev: PriceSeries,
      nowMs: Long,
      routeLabel: String,
      reason: String,
  ): PriceSeries {
    val stale = prev.failedSource != routeLabel
    if (prev.lastFailedAtMs == null || stale) {
      return prev.copy(
          lastFailedAtMs = nowMs.toString(),
          retryUntilMs = null,
          failedSource = routeLabel,
          failedReason = reason,
      )
    }
    val prevWindowMs =
        prev.retryUntilMs?.toLongOrNull()?.minus(prev.lastFailedAtMs.toLongOrNull() ?: 0L) ?: 0L
    val nextWindowMs = minOf(retryCapMs, maxOf(retryBaseMs, prevWindowMs * 2))
    return prev.copy(
        lastFailedAtMs = nowMs.toString(),
        retryUntilMs = (nowMs + nextWindowMs).toString(),
        failedSource = routeLabel,
        failedReason = reason,
    )
  }

  /** Any persisted failure marker: a recorded failure, an armed window, or a route label. */
  private fun hasFailureRecord(series: PriceSeries): Boolean =
      series.lastFailedAtMs != null || series.retryUntilMs != null || series.failedSource != null

  /** The series with every failure marker dropped. */
  private fun PriceSeries.clearingFailureRecord(): PriceSeries =
      copy(lastFailedAtMs = null, retryUntilMs = null, failedSource = null, failedReason = null)

  private fun maxHistoryDate(series: PriceSeries?): LocalDate? =
      seriesDates(series ?: PriceSeries()).maxOrNull()

  private suspend fun fetchSeries(
      source: HistorySource,
      instrument: Instrument,
      from: LocalDate,
      to: LocalDate,
  ): HistoricalSeries =
      when (source) {
        HistorySource.FUND -> fetchFundHistory(instrument, from, to)
        HistorySource.TENCENT -> fetchTencentHistory(instrument, from, to)
        HistorySource.EASTMONEY_KLINE ->
            try {
              fetchEastMoneyKline(instrument, from, to)
            } catch (e: CancellationException) {
              throw e
            } catch (e: EmptySourceResponse) {
              // Eastmoney answered: no exchange listing for this code. An OTC bond fund's
              // NAV comes from the fund API; if that also answers empty, fall to the
              // tencent kline for whatever sparse data that source has.
              try {
                fetchFundHistory(instrument, from, to)
              } catch (e2: CancellationException) {
                throw e2
              } catch (e2: EmptySourceResponse) {
                fetchTencentHistory(instrument, from, to)
              }
            } catch (e: Exception) {
              // Network or parse failure: never fall through to the fund API here. Its
              // namespace collides with exchange codes (019838 is both a bond and an
              // unrelated fund), so a failure would book the wrong instrument's NAV.
              // The tencent kline is the only safe fallback; if it also fails, surface the
              // eastmoney error and let maintain() record the failure for retry.
              try {
                fetchTencentHistory(instrument, from, to)
              } catch (e2: CancellationException) {
                throw e2
              } catch (e2: Exception) {
                throw e
              }
            }
        HistorySource.US_SINA -> fetchSinaUsHistory(instrument, from, to)
        HistorySource.GOLD_SINA -> fetchSinaGoldHistory(from, to)
        else -> error("unexpected history source: $source")
      }

  private fun route(instrument: Instrument): HistorySource {
    if (instrument.kind == InstrumentKind.CASH) return HistorySource.CASH
    if (instrument.quote.mode == QuoteMode.MANUAL || instrument.quote.source == "manual") {
      return HistorySource.MANUAL
    }
    // An explicit quote source wins: e.g. a bond-category fund quoted from
    // the fund API also needs fund history, not an exchange kline.
    when (instrument.quote.source.trim().lowercase()) {
      "eastmoneyfund",
      "fund",
      "fundbatch" -> return HistorySource.FUND
      "tencentetf",
      "etf" -> return HistorySource.TENCENT
      // Exchange bonds: Tencent's kline has almost no history coverage for
      // them (often a single bar), which left bond curves interpolated from
      // transaction prices; Eastmoney's stock kline has the full daily series.
      "bond" -> return HistorySource.EASTMONEY_KLINE
      "tencentus",
      "us" -> return HistorySource.US_SINA
      "tencenthk",
      "hk" -> return HistorySource.TENCENT
      "au9999",
      "sge",
      "xau" -> return HistorySource.GOLD_SINA
    }
    return when {
      instrument.code.equals("AU9999", ignoreCase = true) -> HistorySource.GOLD_SINA
      // Exchange-listed codes (ETFs, LOFs, Shenzhen bonds): the tencent kline has them.
      sixDigits.matches(instrument.code) && onExchange.matches(instrument.code) ->
          HistorySource.TENCENT
      // Bond-category codes without an explicit source. Exchange bonds (e.g. 019838) have almost
      // no history on the tencent kline — the same gap the explicit "bond" source fixes — so they
      // go to eastmoney. An OTC bond fund (e.g. 006961) has no exchange listing: its eastmoney
      // kline comes back empty and the fetch chain falls through to the fund NAV.
      sixDigits.matches(instrument.code) && instrument.categoryId == CategoryIds.CN_BOND ->
          HistorySource.EASTMONEY_KLINE
      sixDigits.matches(instrument.code) -> HistorySource.FUND
      usTicker.matches(instrument.code) -> HistorySource.US_SINA
      fiveDigits.matches(instrument.code) -> HistorySource.TENCENT
      else -> HistorySource.UNKNOWN
    }
  }

  private suspend fun fetchFundHistory(
      instrument: Instrument,
      from: LocalDate,
      to: LocalDate,
  ): HistoricalSeries {
    val text = getWithRetry("https://fund.eastmoney.com/pingzhongdata/${instrument.code}.js")
    val marker = "Data_netWorthTrend = "
    val markerIndex = text.indexOf(marker)
    if (markerIndex < 0) error("Data_netWorthTrend not found")
    val start = text.indexOf('[', markerIndex)
    val end = text.indexOf(']', start)
    if (start < 0 || end < 0) error("Data_netWorthTrend array not found")
    val array =
        json.parseToJsonElement(text.substring(start, end + 1)) as? JsonArray
            ?: error("Data_netWorthTrend is not an array")
    val prices = linkedMapOf<LocalDate, BigDecimal>()
    array.forEach { element ->
      val obj = element as? JsonObject ?: return@forEach
      val timestamp = (obj["x"] as? JsonPrimitive)?.longOrNull ?: return@forEach
      val nav = obj.decimal("y") ?: return@forEach
      val date = Instant.ofEpochMilli(timestamp).atZone(chinaZone).toLocalDate()
      if (!date.isBefore(from) && !date.isAfter(to)) prices[date] = nav
    }
    if (prices.isEmpty()) throw EmptySourceResponse("no fund NAV in range")
    return HistoricalSeries(prices, "eastmoney fund history")
  }

  /**
   * Daily closes of an exchange-traded instrument from Eastmoney's stock kline API. Unadjusted
   * (fqt=0) closes are used: the flow-adjusted index treats income events as position outflows, so
   * the price series must keep the ex-date movement visible instead of smoothing it away.
   */
  private suspend fun fetchEastMoneyKline(
      instrument: Instrument,
      from: LocalDate,
      to: LocalDate,
  ): HistoricalSeries {
    val market = if (instrument.code.startsWith("1")) "0" else "1"
    val secid = "$market.${instrument.code}"
    val url =
        "https://push2his.eastmoney.com/api/qt/stock/kline/get" +
            "?secid=$secid" +
            "&fields1=f1,f2,f3,f4,f5,f6" +
            "&fields2=f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61" +
            "&klt=101&fqt=0" +
            "&beg=${from.format(DateTimeFormatter.BASIC_ISO_DATE)}" +
            "&end=${to.format(DateTimeFormatter.BASIC_ISO_DATE)}"
    val root = parseObject(getWithRetry(url))
    val klines =
        root.obj("data")?.let { it["klines"] } as? JsonArray
            ?: throw EmptySourceResponse("kline array missing")
    val prices = linkedMapOf<LocalDate, BigDecimal>()
    klines.forEach { element ->
      val row = (element as? JsonPrimitive)?.content ?: return@forEach
      // Each row is "date,open,close,high,low,volume,amount,..." per fields2.
      val parts = row.split(',')
      if (parts.size < 3) return@forEach
      val date = runCatching { LocalDate.parse(parts[0]) }.getOrNull() ?: return@forEach
      val close = parts[2].toBigDecimalOrNull() ?: return@forEach
      if (!date.isBefore(from) && !date.isAfter(to)) prices[date] = close
    }
    if (prices.isEmpty()) throw EmptySourceResponse("no eastmoney kline in range")
    return HistoricalSeries(prices, "eastmoney kline ($secid)")
  }

  private fun tencentKlineKey(instrument: Instrument): String =
      if (fiveDigits.matches(instrument.code)) {
        "hk${instrument.code.padStart(5, '0')}"
      } else {
        val prefix = if (instrument.code.startsWith("1")) "sz" else "sh"
        "$prefix${instrument.code}"
      }

  /**
   * Tencent's kline answers at most ~640 bars per request no matter the count parameter, but it
   * honors the from/to window: a window with fewer bars returns all of them. The full history is
   * therefore fetched in calendar segments of at most [TENCENT_SEGMENT_YEARS] years and merged. A
   * segment that fails does not abort the others; whatever is fetched is stored, and the coverage
   * recheck re-arms the retry window for the remainder.
   */
  private suspend fun fetchTencentHistory(
      instrument: Instrument,
      from: LocalDate,
      to: LocalDate,
  ): HistoricalSeries {
    val key = tencentKlineKey(instrument)
    val prices = linkedMapOf<LocalDate, BigDecimal>()
    var last: Throwable? = null
    var segmentFrom = from
    while (!segmentFrom.isAfter(to)) {
      val segmentTo = minOf(segmentFrom.plusYears(TENCENT_SEGMENT_YEARS).minusDays(1), to)
      val url =
          "https://web.ifzq.gtimg.cn/appstock/app/fqkline/get" +
              "?param=$key,day,$segmentFrom,$segmentTo,1000,qfq"
      try {
        prices += fetchTencentRows(key, url, segmentFrom, segmentTo)
      } catch (t: CancellationException) {
        throw t
      } catch (t: Throwable) {
        last = t
      }
      segmentFrom = segmentTo.plusDays(1)
    }
    if (prices.isEmpty()) {
      // Last resort: the no-range URL returns the most recent bars regardless
      // of the window parameters, for sources that reject dated ranges.
      val url = "https://web.ifzq.gtimg.cn/appstock/app/fqkline/get" + "?param=$key,day,,,1000,qfq"
      try {
        prices += fetchTencentRows(key, url, from, to)
      } catch (t: CancellationException) {
        throw t
      } catch (t: Throwable) {
        last = t
      }
    }
    if (prices.isEmpty()) throw last ?: IllegalStateException("no kline data in range")
    return HistoricalSeries(prices, "tencent kline ($key)")
  }

  private suspend fun fetchTencentRows(
      key: String,
      url: String,
      from: LocalDate,
      to: LocalDate,
  ): Map<LocalDate, BigDecimal> {
    val root = parseObject(getWithRetry(url))
    val data = root.obj("data")?.obj(key) ?: error("$key missing")
    val rows =
        (data["qfqday"] as? JsonArray)
            ?: (data["day"] as? JsonArray)
            ?: error("kline array missing")
    val prices = linkedMapOf<LocalDate, BigDecimal>()
    rows.forEach { row ->
      val arr = row as? JsonArray ?: return@forEach
      val dateText = arr.getOrNull(0)?.stringValue() ?: return@forEach
      val close = arr.getOrNull(2)?.stringValue()?.toBigDecimalOrNull() ?: return@forEach
      val date = runCatching { LocalDate.parse(dateText) }.getOrNull() ?: return@forEach
      if (!date.isBefore(from) && !date.isAfter(to)) prices[date] = close
    }
    return prices
  }

  private suspend fun fetchSinaUsHistory(
      instrument: Instrument,
      from: LocalDate,
      to: LocalDate,
  ): HistoricalSeries {
    val url =
        "https://stock.finance.sina.com.cn/usstock/api/jsonp.php/" +
            "var%20x=/US_MinKService.getDailyK?symbol=${instrument.code}&___qn=3"
    val prices = parseSinaSeries(getWithRetry(url), from, to)
    if (prices.isEmpty()) error("no Sina US history in range")
    return HistoricalSeries(prices, "sina US daily (${instrument.code})")
  }

  /**
   * Historical gold uses Sina's Shanghai gold futures continuous contract AU0 as a proxy for AU9999
   * spot; XAU history is not available without a key.
   */
  private suspend fun fetchSinaGoldHistory(from: LocalDate, to: LocalDate): HistoricalSeries {
    val url =
        "https://stock.finance.sina.com.cn/futures/api/jsonp.php/" +
            "var%20_AU0=/InnerFuturesNewService.getDailyKLine?symbol=AU0"
    val prices = parseSinaSeries(getWithRetry(url), from, to)
    if (prices.isEmpty()) error("no Sina AU0 history in range")
    return HistoricalSeries(prices, "sina AU0 futures (proxy for AU9999)")
  }

  private fun parseSinaSeries(
      text: String,
      from: LocalDate,
      to: LocalDate,
  ): Map<LocalDate, BigDecimal> {
    val start = text.indexOf('[')
    val end = text.lastIndexOf(']')
    if (start < 0 || end <= start) error("Sina array not found")
    val array =
        json.parseToJsonElement(text.substring(start, end + 1)) as? JsonArray
            ?: error("Sina payload is not an array")
    val prices = linkedMapOf<LocalDate, BigDecimal>()
    array.forEach { element ->
      val obj = element as? JsonObject ?: return@forEach
      val dateText = obj.string("d") ?: return@forEach
      val close = obj.decimal("c") ?: return@forEach
      val date = runCatching { LocalDate.parse(dateText) }.getOrNull() ?: return@forEach
      if (!date.isBefore(from) && !date.isAfter(to)) prices[date] = close
    }
    return prices
  }

  private suspend fun getWithRetry(url: String): String {
    var last: Throwable? = null
    repeat(retryCount + 1) { attempt ->
      try {
        return fetcher.get(url)
      } catch (t: Throwable) {
        last = t
        if (attempt < retryCount) delay(500)
      }
    }
    throw last ?: IllegalStateException("request failed: $url")
  }

  private fun parseObject(text: String): JsonObject =
      runCatching { json.parseToJsonElement(text).jsonObject }
          .getOrElse { error("JSON parse failed: ${it.message}") }

  /**
   * A source answered the request but has no rows for this code. Distinct from a network failure:
   * only an empty answer may justify falling through to another source. Fund codes collide with
   * exchange codes (019838 is both a bond and an unrelated fund), so falling through on a network
   * failure would book the wrong instrument's NAV.
   */
  private class EmptySourceResponse(message: String) : Exception(message)

  private enum class HistorySource {
    CASH,
    MANUAL,
    FUND,
    TENCENT,
    EASTMONEY_KLINE,
    US_SINA,
    GOLD_SINA,
    UNKNOWN,
  }

  private data class HistoricalSeries(val prices: Map<LocalDate, BigDecimal>, val source: String)

  private companion object {
    /** Calendar years per Tencent kline request; ~490 trading days, below the ~640-bar cap. */
    const val TENCENT_SEGMENT_YEARS = 2L
  }
}
