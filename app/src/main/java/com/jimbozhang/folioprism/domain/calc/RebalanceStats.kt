package com.jimbozhang.folioprism.domain.calc

import com.jimbozhang.folioprism.domain.model.CategoryIds
import com.jimbozhang.folioprism.domain.model.Instrument
import com.jimbozhang.folioprism.domain.model.InstrumentKind
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.domain.model.SATELLITE_RULE
import com.jimbozhang.folioprism.domain.model.TransferEvent
import com.jimbozhang.folioprism.domain.model.category
import com.jimbozhang.folioprism.domain.model.instrument
import com.jimbozhang.folioprism.domain.money.toCnyAmount
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Direction of a rebalancing trade, by instrument kind. */
enum class RebalanceDirection {
  /** Cash was used to buy a quoted instrument. */
  CASH_TO_ASSET,

  /** A quoted instrument was sold into cash. */
  ASSET_TO_CASH,

  /** One quoted instrument was exchanged for another. */
  ASSET_TO_ASSET,
}

/** One rebalancing trade: a transfer between two different instruments. */
data class RebalanceRecord(
    val date: LocalDate,
    val direction: RebalanceDirection,
    val fromCategoryId: String,
    val fromCategoryName: String,
    /** "Code name" label of the sold instrument, for the flow listing. */
    val fromInstrumentLabel: String,
    val toCategoryId: String,
    val toCategoryName: String,
    /** "Code name" label of the bought instrument, for the flow listing. */
    val toInstrumentLabel: String,
    /** CNY value of the sold leg; null when that leg cannot be priced. */
    val outCny: BigDecimal?,
    /** CNY value of the bought leg; null when that leg cannot be priced. */
    val inCny: BigDecimal?,
    val feeLossCny: BigDecimal,
    /**
     * The transfer event this record opens in the detail dialog; a merged relay uses the sell leg.
     */
    val eventId: String,
)

/** One month of rebalancing activity, split by trade direction. */
data class RebalanceMonth(
    val month: YearMonth,
    val cashToAsset: Int,
    val assetToCash: Int,
    val assetToAsset: Int,
    val count: Int,
    val amountCny: BigDecimal,
)

/** Sold / bought amounts and counts of one category. */
data class RebalanceCategoryFlow(
    val categoryId: String,
    val categoryName: String,
    val outCny: BigDecimal,
    val inCny: BigDecimal,
    val outCount: Int,
    val inCount: Int,
)

/** How often money moved from one category to another. */
data class RebalancePair(
    val fromCategoryId: String,
    val toCategoryId: String,
    val fromName: String,
    val toName: String,
    val count: Int,
    val amountCny: BigDecimal,
)

/**
 * Rebalancing statistics for a date range (inclusive).
 *
 * Only transfers between different instruments count as rebalancing; moving the same instrument to
 * another institution and cash-to-cash currency exchange are reported separately and excluded from
 * the frequency figures. Amounts use the current FX rates; unpriceable legs leave the amount null
 * but the trade still counts. A sale into a cash account followed by a purchase from the same cash
 * account collapses into a single A → B rebalance dated on the purchase when the two cash amounts
 * match closely: equal amounts merge completely, and otherwise only the shared part merges while
 * the remainder keeps its original sell or buy record.
 */
data class RebalanceStats(
    val count: Int,
    val dayCount: Int,
    /** Average days between rebalancing days; null with fewer than two days. */
    val averageIntervalDays: Int?,
    /** Rebalancing trades within the last 30 days of the range. */
    val recent30DaysCount: Int,
    val amountCny: BigDecimal,
    val feeLossCny: BigDecimal,
    val months: List<RebalanceMonth>,
    val categoryFlows: List<RebalanceCategoryFlow>,
    val topPairs: List<RebalancePair>,
    val records: List<RebalanceRecord>,
    val accountMoveCount: Int,
    val fxSwapCount: Int,
    /** Transfers inside the cash category (cash to a money fund, ...). */
    val cashCategoryCount: Int,
    val incomplete: Boolean,
)

object RebalanceStatsCalculator {

  /**
   * Two relay legs count as the same money when their cash amounts differ by at most this fraction
   * of the larger amount. Exactly equal amounts merge completely; anything else inside the
   * tolerance merges only its shared part, so the books still balance.
   */
  private val RELAY_AMOUNT_TOLERANCE = BigDecimal("0.05")

  /** Rounding scale for the matched/remainder fractions of a partially merged relay. */
  private const val FRACTION_SCALE = 10

  /** One transfer event that passed the exclusion filters, awaiting relay merging. */
  private class PendingTrade(
      val event: TransferEvent,
      val fromInstrument: Instrument,
      val toInstrument: Instrument,
      val direction: RebalanceDirection,
      /** Native value of the sold leg; null when it cannot be priced. */
      val outNative: BigDecimal?,
      /** Native value of the bought leg; null when it cannot be priced. */
      val inNative: BigDecimal?,
      val outFx: BigDecimal?,
      val inFx: BigDecimal?,
      val feeLossCny: BigDecimal,
  )

  fun calculate(
      data: PortfolioData,
      fxRates: Map<String, BigDecimal>,
      from: LocalDate,
      to: LocalDate,
      mergeRelays: Boolean = true,
  ): RebalanceStats {
    val pending = mutableListOf<PendingTrade>()
    var accountMoveCount = 0
    var fxSwapCount = 0
    var cashCategoryCount = 0
    var incomplete = false

    data.events
        .filterIsInstance<TransferEvent>()
        .filter { it.localDate() in from..to }
        .forEach { event ->
          val fromInstrument = data.instrument(event.from.instrumentId)
          val toInstrument = data.instrument(event.to.instrumentId)
          if (fromInstrument == null || toInstrument == null) {
            incomplete = true
            return@forEach
          }
          // Satellite assets stand outside the rebalancing strategy, so
          // trades into or out of them are not rebalancing activity.
          if (
              data.category(fromInstrument.categoryId)?.specialRule == SATELLITE_RULE ||
                  data.category(toInstrument.categoryId)?.specialRule == SATELLITE_RULE
          ) {
            return@forEach
          }
          if (fromInstrument.id == toInstrument.id) {
            accountMoveCount++
            return@forEach
          }
          if (
              fromInstrument.kind == InstrumentKind.CASH &&
                  toInstrument.kind == InstrumentKind.CASH &&
                  !sameCurrency(fromInstrument.currency, toInstrument.currency)
          ) {
            fxSwapCount++
            return@forEach
          }
          // Moving money between positions that both sit in the cash
          // category (cash to a money fund, ...) is not a rebalance.
          if (
              fromInstrument.categoryId == CategoryIds.CASH &&
                  toInstrument.categoryId == CategoryIds.CASH
          ) {
            cashCategoryCount++
            return@forEach
          }

          val outFx = fxRate(fromInstrument.currency, fxRates)
          val inFx = fxRate(toInstrument.currency, fxRates)
          if (outFx == null || inFx == null) incomplete = true
          val outNative = legValue(fromInstrument, event.fromQuantity, event.fromPrice)
          val inNative = legValue(toInstrument, event.toQuantity, event.toPrice)
          if (outNative == null || inNative == null) incomplete = true

          val direction =
              when {
                fromInstrument.categoryId == CategoryIds.CASH -> RebalanceDirection.CASH_TO_ASSET

                toInstrument.categoryId == CategoryIds.CASH -> RebalanceDirection.ASSET_TO_CASH

                else -> RebalanceDirection.ASSET_TO_ASSET
              }

          pending +=
              PendingTrade(
                  event = event,
                  fromInstrument = fromInstrument,
                  toInstrument = toInstrument,
                  direction = direction,
                  outNative = outNative,
                  inNative = inNative,
                  outFx = outFx,
                  inFx = inFx,
                  feeLossCny = feeLossCny(event, fxRates),
              )
        }

    val records =
        if (mergeRelays) mergeCashRelays(data, pending)
        else pending.map { originalRecord(data, it) }

    val days = records.map { it.date }.distinct().sorted()
    val months = monthlyActivity(records, from, to)
    val totalAmount = records.mapNotNull { it.outCny }.fold(BigDecimal.ZERO, BigDecimal::add)

    return RebalanceStats(
        count = records.size,
        dayCount = days.size,
        averageIntervalDays = averageInterval(days),
        recent30DaysCount = records.count { !it.date.isBefore(to.minusDays(29)) },
        amountCny = totalAmount,
        feeLossCny = records.fold(BigDecimal.ZERO) { acc, record -> acc.add(record.feeLossCny) },
        months = months,
        categoryFlows = categoryFlows(data, records),
        topPairs = topPairs(records),
        records = records,
        accountMoveCount = accountMoveCount,
        fxSwapCount = fxSwapCount,
        cashCategoryCount = cashCategoryCount,
        incomplete = incomplete,
    )
  }

  /**
   * Turns the pending trades into records, collapsing cash pass-throughs: a sale into a cash
   * account followed by a purchase from the same cash account becomes one ASSET_TO_ASSET record
   * dated on the purchase, when the two cash amounts match closely. A sell-and-rebuy of the same
   * instrument is not a relay. When the amounts only roughly match, the shared part merges and the
   * remainder keeps its original sell or buy record, so the books still balance.
   */
  private fun mergeCashRelays(
      data: PortfolioData,
      pending: List<PendingTrade>,
  ): List<RebalanceRecord> {
    val sellToBuy = mutableMapOf<PendingTrade, PendingTrade>()
    val buyToSell = mutableMapOf<PendingTrade, PendingTrade>()
    val consumedSells = mutableSetOf<PendingTrade>()
    // Process purchases chronologically so a sale always funds a later purchase.
    val buys =
        pending
            .filter {
              it.direction == RebalanceDirection.CASH_TO_ASSET &&
                  it.fromInstrument.kind == InstrumentKind.CASH
            }
            .sortedBy { it.event.localDate() }
    buys.forEach { buy ->
      val buyCash = relayAmount(buy) ?: return@forEach
      val best =
          pending
              .filter {
                it.direction == RebalanceDirection.ASSET_TO_CASH &&
                    it.toInstrument.kind == InstrumentKind.CASH &&
                    it !in consumedSells &&
                    // Same cash account on both legs of the relay.
                    it.toInstrument.id == buy.fromInstrument.id &&
                    // Selling A to buy A again is a round trip, not a relay.
                    it.fromInstrument.id != buy.toInstrument.id &&
                    !it.event.localDate().isAfter(buy.event.localDate()) &&
                    relayAmount(it)?.let { amount -> withinRelayTolerance(amount, buyCash) } == true
              }
              // Closest amount wins; on a tie the most recent sale does.
              .sortedWith(
                  compareBy<PendingTrade> { (relayAmount(it)!! - buyCash).abs() }
                      .thenByDescending { it.event.localDate() }
              )
              .firstOrNull()
      if (best != null) {
        consumedSells += best
        buyToSell[buy] = best
        sellToBuy[best] = buy
      }
    }

    val records = mutableListOf<RebalanceRecord>()
    pending.forEach { trade ->
      val sell = buyToSell[trade]
      when {
        sell != null -> {
          val matched = minOf(relayAmount(sell)!!, relayAmount(trade)!!)
          records += mergedRecord(data, sell, trade, matched)
          // The purchase spent more than the sale raised: keep the extra as a plain buy.
          if (relayAmount(trade)!! > matched) {
            records += buyRemainderRecord(data, trade, matched)
          }
        }
        sellToBuy.containsKey(trade) -> {
          val buy = sellToBuy.getValue(trade)
          val matched = minOf(relayAmount(trade)!!, relayAmount(buy)!!)
          // The sale raised more than the purchase spent: keep the rest as a plain sell.
          if (relayAmount(trade)!! > matched) {
            records += sellRemainderRecord(data, trade, matched)
          }
        }
        else -> records += originalRecord(data, trade)
      }
    }
    return records
  }

  /** The single ASSET_TO_ASSET record a cash pass-through collapses into, dated on the purchase. */
  private fun mergedRecord(
      data: PortfolioData,
      sell: PendingTrade,
      buy: PendingTrade,
      matched: BigDecimal,
  ): RebalanceRecord {
    val sellFraction = fractionOf(matched, relayAmount(sell)!!)
    val buyFraction = fractionOf(matched, relayAmount(buy)!!)
    return RebalanceRecord(
        date = buy.event.localDate(),
        direction = RebalanceDirection.ASSET_TO_ASSET,
        fromCategoryId = sell.fromInstrument.categoryId,
        fromCategoryName = categoryName(data, sell.fromInstrument.categoryId),
        fromInstrumentLabel = instrumentLabel(sell.fromInstrument),
        toCategoryId = buy.toInstrument.categoryId,
        toCategoryName = categoryName(data, buy.toInstrument.categoryId),
        toInstrumentLabel = instrumentLabel(buy.toInstrument),
        outCny = scaledCny(sell.outNative, sellFraction, sell.outFx),
        inCny = scaledCny(buy.inNative, buyFraction, buy.inFx),
        feeLossCny =
            sell.feeLossCny
                .multiply(sellFraction)
                .add(buy.feeLossCny.multiply(buyFraction))
                .toCnyAmount(),
        eventId = sell.event.id,
    )
  }

  /** The unmatched part of a sale-into-cash leg, kept as its own ASSET_TO_CASH record. */
  private fun sellRemainderRecord(
      data: PortfolioData,
      sell: PendingTrade,
      matched: BigDecimal,
  ): RebalanceRecord {
    val fraction = fractionOf(relayAmount(sell)!!.subtract(matched), relayAmount(sell)!!)
    return RebalanceRecord(
        date = sell.event.localDate(),
        direction = RebalanceDirection.ASSET_TO_CASH,
        fromCategoryId = sell.fromInstrument.categoryId,
        fromCategoryName = categoryName(data, sell.fromInstrument.categoryId),
        fromInstrumentLabel = instrumentLabel(sell.fromInstrument),
        toCategoryId = sell.toInstrument.categoryId,
        toCategoryName = categoryName(data, sell.toInstrument.categoryId),
        toInstrumentLabel = instrumentLabel(sell.toInstrument),
        outCny = scaledCny(sell.outNative, fraction, sell.outFx),
        inCny = scaledCny(sell.inNative, fraction, sell.inFx),
        feeLossCny = sell.feeLossCny.multiply(fraction).toCnyAmount(),
        eventId = sell.event.id,
    )
  }

  /** The unmatched part of a buy-from-cash leg, kept as its own CASH_TO_ASSET record. */
  private fun buyRemainderRecord(
      data: PortfolioData,
      buy: PendingTrade,
      matched: BigDecimal,
  ): RebalanceRecord {
    val fraction = fractionOf(relayAmount(buy)!!.subtract(matched), relayAmount(buy)!!)
    return RebalanceRecord(
        date = buy.event.localDate(),
        direction = RebalanceDirection.CASH_TO_ASSET,
        fromCategoryId = buy.fromInstrument.categoryId,
        fromCategoryName = categoryName(data, buy.fromInstrument.categoryId),
        fromInstrumentLabel = instrumentLabel(buy.fromInstrument),
        toCategoryId = buy.toInstrument.categoryId,
        toCategoryName = categoryName(data, buy.toInstrument.categoryId),
        toInstrumentLabel = instrumentLabel(buy.toInstrument),
        outCny = scaledCny(buy.outNative, fraction, buy.outFx),
        inCny = scaledCny(buy.inNative, fraction, buy.inFx),
        feeLossCny = buy.feeLossCny.multiply(fraction).toCnyAmount(),
        eventId = buy.event.id,
    )
  }

  /** A pending trade that took part in no relay keeps its own record. */
  private fun originalRecord(data: PortfolioData, trade: PendingTrade): RebalanceRecord =
      RebalanceRecord(
          date = trade.event.localDate(),
          direction = trade.direction,
          fromCategoryId = trade.fromInstrument.categoryId,
          fromCategoryName = categoryName(data, trade.fromInstrument.categoryId),
          fromInstrumentLabel = instrumentLabel(trade.fromInstrument),
          toCategoryId = trade.toInstrument.categoryId,
          toCategoryName = categoryName(data, trade.toInstrument.categoryId),
          toInstrumentLabel = instrumentLabel(trade.toInstrument),
          outCny = scaledCny(trade.outNative, BigDecimal.ONE, trade.outFx),
          inCny = scaledCny(trade.inNative, BigDecimal.ONE, trade.inFx),
          feeLossCny = trade.feeLossCny,
          eventId = trade.event.id,
      )

  /** Native value × fraction × FX, rounded; null when the leg or its FX is missing. */
  private fun scaledCny(native: BigDecimal?, fraction: BigDecimal, fx: BigDecimal?): BigDecimal? =
      native?.let { value ->
        fx?.let { value.multiply(fraction).multiply(it).toCnyAmount() }
      }

  /**
   * Portion of one leg's cash amount; a zero whole stays a whole so zero-amount legs pass through.
   */
  private fun fractionOf(part: BigDecimal, whole: BigDecimal): BigDecimal =
      if (whole.signum() == 0) {
        BigDecimal.ONE
      } else {
        part.divide(whole, FRACTION_SCALE, RoundingMode.HALF_UP)
      }

  /** The cash amount one relay leg moves; null when the cash leg has no amount. */
  private fun relayAmount(trade: PendingTrade): BigDecimal? =
      if (trade.direction == RebalanceDirection.ASSET_TO_CASH) trade.inNative else trade.outNative

  /** True when two relay cash amounts are close enough to count as the same money. */
  private fun withinRelayTolerance(first: BigDecimal, second: BigDecimal): Boolean {
    val diff = first.subtract(second).abs()
    val larger = if (first >= second) first else second
    return diff <= larger.multiply(RELAY_AMOUNT_TOLERANCE)
  }

  private fun monthlyActivity(
      records: List<RebalanceRecord>,
      from: LocalDate,
      to: LocalDate,
  ): List<RebalanceMonth> {
    val byMonth = records.groupBy { YearMonth.from(it.date) }
    return generateSequence(YearMonth.from(from)) { it.plusMonths(1) }
        .takeWhile { !it.isAfter(YearMonth.from(to)) }
        .map { month ->
          val monthRecords = byMonth[month].orEmpty()
          RebalanceMonth(
              month = month,
              cashToAsset = monthRecords.count { it.direction == RebalanceDirection.CASH_TO_ASSET },
              assetToCash = monthRecords.count { it.direction == RebalanceDirection.ASSET_TO_CASH },
              assetToAsset =
                  monthRecords.count { it.direction == RebalanceDirection.ASSET_TO_ASSET },
              count = monthRecords.size,
              amountCny =
                  monthRecords.mapNotNull { it.outCny }.fold(BigDecimal.ZERO, BigDecimal::add),
          )
        }
        .toList()
        .asReversed()
  }

  private fun averageInterval(days: List<LocalDate>): Int? {
    if (days.size < 2) return null
    val span = ChronoUnit.DAYS.between(days.first(), days.last())
    return BigDecimal(span).divide(BigDecimal(days.size - 1), 0, RoundingMode.HALF_UP).toInt()
  }

  private fun categoryFlows(
      data: PortfolioData,
      records: List<RebalanceRecord>,
  ): List<RebalanceCategoryFlow> {
    val ids = records.flatMap { listOf(it.fromCategoryId, it.toCategoryId) }.distinct()
    return ids.map { categoryId ->
          val out = records.filter { it.fromCategoryId == categoryId }
          val into = records.filter { it.toCategoryId == categoryId }
          RebalanceCategoryFlow(
              categoryId = categoryId,
              categoryName = categoryName(data, categoryId),
              outCny = out.mapNotNull { it.outCny }.fold(BigDecimal.ZERO, BigDecimal::add),
              inCny = into.mapNotNull { it.inCny }.fold(BigDecimal.ZERO, BigDecimal::add),
              outCount = out.size,
              inCount = into.size,
          )
        }
        .sortedByDescending { it.outCny.add(it.inCny) }
  }

  private fun topPairs(records: List<RebalanceRecord>): List<RebalancePair> =
      records
          .groupBy { it.fromCategoryId to it.toCategoryId }
          .map { (key, list) ->
            RebalancePair(
                fromCategoryId = key.first,
                toCategoryId = key.second,
                fromName = list.first().fromCategoryName,
                toName = list.first().toCategoryName,
                count = list.size,
                amountCny = list.mapNotNull { it.outCny }.fold(BigDecimal.ZERO, BigDecimal::add),
            )
          }
          .sortedWith(
              compareByDescending<RebalancePair> { it.count }.thenByDescending { it.amountCny }
          )
          .take(3)

  private fun feeLossCny(event: TransferEvent, fxRates: Map<String, BigDecimal>): BigDecimal {
    var total = BigDecimal.ZERO
    if (event.lossAmount.signum() != 0) {
      fxRate(event.lossCurrency, fxRates)?.let {
        total = total.add(event.lossAmount.multiply(it).toCnyAmount())
      }
    }
    val feeAmount = event.feeAmount
    val feeCurrency = event.feeCurrency
    if (feeAmount != null && feeAmount.signum() != 0 && feeCurrency != null) {
      fxRate(feeCurrency, fxRates)?.let { total = total.add(feeAmount.multiply(it).toCnyAmount()) }
    }
    return total
  }

  /** Native value of one leg; null when a quoted leg has no usable price. */
  private fun legValue(
      instrument: Instrument,
      quantity: BigDecimal,
      price: BigDecimal?,
  ): BigDecimal? =
      when (instrument.kind) {
        InstrumentKind.CASH -> quantity
        InstrumentKind.QUOTED -> price?.let { quantity.multiply(it) }
      }

  private fun sameCurrency(first: String, second: String): Boolean {
    val a = first.uppercase()
    val b = second.uppercase()
    return a == b || (a in CNY_LIKE && b in CNY_LIKE)
  }

  private fun categoryName(data: PortfolioData, categoryId: String): String =
      data.settings.categories.firstOrNull { it.id == categoryId }?.name ?: categoryId

  private fun instrumentLabel(instrument: Instrument): String =
      if (instrument.code.isEmpty()) instrument.name else "${instrument.code} ${instrument.name}"

  private fun fxRate(currency: String, fxRates: Map<String, BigDecimal>): BigDecimal? =
      when (currency.uppercase()) {
        "CNY",
        "CNH" -> BigDecimal.ONE
        else -> fxRates[currency.uppercase()]
      }

  private val CNY_LIKE = setOf("CNY", "CNH")
}
