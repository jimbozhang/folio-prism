package com.jimbozhang.folioprism.domain.calc

import com.jimbozhang.folioprism.domain.model.Instrument
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.domain.model.PositionRef
import com.jimbozhang.folioprism.domain.model.TransferEvent
import com.jimbozhang.folioprism.domain.model.instrument
import com.jimbozhang.folioprism.domain.money.toCnyAmount
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

/**
 * One realized P&L entry with its display context: the sold leg of a transfer, valued in CNY with
 * the current FX rates. [realized] keeps the native amount and pct for the detail rows.
 */
data class RealizedRecord(
    val eventId: String,
    val date: LocalDate,
    val instrumentId: String,
    /** "Institution code" display label of the sold leg. */
    val instrumentLabel: String,
    /** Currency of the sold leg's native amount. */
    val currency: String,
    val realized: RealizedPnl,
    val amountCny: BigDecimal,
)

/** Realized P&L aggregated over one instrument. */
data class RealizedInstrument(
    val instrumentId: String,
    val instrumentLabel: String,
    val amountCny: BigDecimal,
    val count: Int,
    /** Weighted pct over the entries with a known cost; null when none has one. */
    val weightedPct: BigDecimal?,
)

/** One month of realized P&L; zero-filled months are kept so the chart has a steady axis. */
data class RealizedMonth(val month: YearMonth, val amountCny: BigDecimal, val count: Int)

/**
 * Realized P&L statistics for a date range (inclusive).
 *
 * Every transfer whose out leg is a priced asset books a realized entry (see
 * [RealizedPnlCalculator]); entries outside the range are ignored. Amounts convert with the current
 * FX rates, matching the rest of the app; a missing rate drops that record and marks the result
 * incomplete. The weighted pct sums the CNY amount and the CNY cost of the entries with a positive
 * cost, so zero-cost disposals count towards the totals and the win rate but not towards the
 * percentage.
 */
data class RealizedStats(
    val totalCny: BigDecimal,
    val count: Int,
    /** Entries with a positive CNY amount. */
    val winCount: Int,
    /** Sum of the positive CNY amounts. */
    val profitCny: BigDecimal,
    /** Sum of the negative CNY amounts; zero when nothing lost. */
    val lossCny: BigDecimal,
    /** Σ amount / Σ cost over the entries with cost > 0; null when none has a cost. */
    val weightedPct: BigDecimal?,
    /** Oldest month first, zero-filled from the range's first month through the current month. */
    val months: List<RealizedMonth>,
    /** Sorted by CNY amount, descending. */
    val instruments: List<RealizedInstrument>,
    /** Newest first. */
    val records: List<RealizedRecord>,
    val incomplete: Boolean,
)

object RealizedStatsCalculator {

  /** Precision of the weighted pct division. */
  private const val PCT_SCALE = 8

  fun calculate(
      data: PortfolioData,
      realized: Map<String, RealizedPnl>,
      fxRates: Map<String, BigDecimal>,
      from: LocalDate,
      to: LocalDate,
      today: LocalDate = LocalDate.now(),
  ): RealizedStats {
    var incomplete = false
    val records = mutableListOf<RealizedRecord>()

    data.events.filterIsInstance<TransferEvent>().forEach { event ->
      val pnl = realized[event.id] ?: return@forEach
      val date = event.localDate()
      if (date.isBefore(from) || date.isAfter(to)) return@forEach
      val instrument = data.instrument(event.from.instrumentId)
      val currency = instrument?.currency ?: "CNY"
      val rate = fxRate(currency, fxRates)
      if (rate == null) {
        incomplete = true
        return@forEach
      }
      records +=
          RealizedRecord(
              eventId = event.id,
              date = date,
              instrumentId = event.from.instrumentId,
              instrumentLabel = soldLegLabel(data, event.from),
              currency = currency,
              realized = pnl,
              amountCny = pnl.amount.multiply(rate).toCnyAmount(),
          )
    }

    val sorted =
        records.sortedWith(
            compareByDescending<RealizedRecord> { it.date }.thenByDescending { it.eventId }
        )
    val byMonth = records.groupBy { YearMonth.from(it.date) }

    return RealizedStats(
        totalCny = sum(records),
        count = records.size,
        winCount = records.count { it.amountCny.signum() > 0 },
        profitCny =
            records
                .filter { it.amountCny.signum() > 0 }
                .fold(BigDecimal.ZERO) { acc, record -> acc.add(record.amountCny) },
        lossCny =
            records
                .filter { it.amountCny.signum() < 0 }
                .fold(BigDecimal.ZERO) { acc, record -> acc.add(record.amountCny) },
        weightedPct = weightedPct(records, fxRates),
        months = monthlyBuckets(byMonth, from, to, today),
        instruments = instrumentRows(data, records, fxRates),
        records = sorted,
        incomplete = incomplete,
    )
  }

  private fun sum(records: List<RealizedRecord>): BigDecimal =
      records.fold(BigDecimal.ZERO) { acc, record -> acc.add(record.amountCny) }

  /**
   * Σ CNY amount over Σ CNY cost, considering only the entries whose disposed cost is positive;
   * null when no entry carries a cost.
   */
  private fun weightedPct(
      records: List<RealizedRecord>,
      fxRates: Map<String, BigDecimal>,
  ): BigDecimal? {
    var amount = BigDecimal.ZERO
    var cost = BigDecimal.ZERO
    records.forEach { record ->
      val pnl = record.realized
      if (pnl.cost.signum() <= 0) return@forEach
      val rate = fxRate(record.currency, fxRates) ?: return@forEach
      amount = amount.add(pnl.amount.multiply(rate).toCnyAmount())
      cost = cost.add(pnl.cost.multiply(rate).toCnyAmount())
    }
    if (cost.signum() <= 0) return null
    return amount.divide(cost, PCT_SCALE, RoundingMode.HALF_UP)
  }

  private fun monthlyBuckets(
      byMonth: Map<YearMonth, List<RealizedRecord>>,
      from: LocalDate,
      to: LocalDate,
      today: LocalDate,
  ): List<RealizedMonth> {
    val last = maxOf(YearMonth.from(to), YearMonth.from(today))
    return generateSequence(YearMonth.from(from)) { it.plusMonths(1) }
        .takeWhile { !it.isAfter(last) }
        .map { month ->
          val monthRecords = byMonth[month].orEmpty()
          RealizedMonth(
              month = month,
              amountCny = sum(monthRecords),
              count = monthRecords.size,
          )
        }
        .toList()
  }

  private fun instrumentRows(
      data: PortfolioData,
      records: List<RealizedRecord>,
      fxRates: Map<String, BigDecimal>,
  ): List<RealizedInstrument> =
      records
          .groupBy { it.instrumentId }
          .map { (instrumentId, list) ->
            val instrument = data.instrument(instrumentId)
            RealizedInstrument(
                instrumentId = instrumentId,
                instrumentLabel = instrument?.let(::instrumentLabel) ?: instrumentId,
                amountCny = sum(list),
                count = list.size,
                weightedPct = weightedPct(list, fxRates),
            )
          }
          .sortedByDescending { it.amountCny }

  /** "Institution code" of the sold leg, for the detail rows. */
  private fun soldLegLabel(data: PortfolioData, ref: PositionRef): String {
    val institution = data.institutions.firstOrNull { it.id == ref.institutionId }?.name
    val instrument = data.instrument(ref.instrumentId)
    val code = instrument?.let { if (it.code.isEmpty()) it.name else it.code } ?: ref.instrumentId
    return listOfNotNull(institution, code).joinToString(" ")
  }

  private fun instrumentLabel(instrument: Instrument): String =
      if (instrument.code.isEmpty()) instrument.name else "${instrument.code} ${instrument.name}"

  private fun fxRate(currency: String, fxRates: Map<String, BigDecimal>): BigDecimal? =
      when (currency.uppercase()) {
        "CNY",
        "CNH" -> BigDecimal.ONE

        else -> fxRates[currency.uppercase()]
      }
}
