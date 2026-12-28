package com.jimbozhang.folioprism.domain.calc

import com.jimbozhang.folioprism.domain.history.PriceHistoryData
import com.jimbozhang.folioprism.domain.history.PriceSeries
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class PricePoint(val date: LocalDate, val price: BigDecimal)

class HistoricalPriceProvider(
    private val history: PriceHistoryData,
    private val currentFxRates: Map<String, BigDecimal> = emptyMap(),
    private val eventPrices: Map<String, List<PricePoint>> = emptyMap(),
    /** Live prices (native currency) that override the history at [currentAsOf]. */
    private val currentPrices: Map<String, BigDecimal> = emptyMap(),
    /** The single date for which [currentPrices] apply, or null. */
    private val currentAsOf: LocalDate? = null,
) : PriceProvider {

  /** True when at least one date had no stored price and used interpolation. */
  var usedInterpolation: Boolean = false
    private set

  override fun price(instrumentId: String, date: LocalDate): BigDecimal? {
    // On the "now" date, prefer the live quote so the curve end matches
    // the home screen; the history holds the last daily close.
    if (date == currentAsOf) {
      currentPrices[instrumentId]?.let {
        return it
      }
    }
    lookup(history.quotes[instrumentId], date)?.let {
      return it
    }
    // Bridge the remaining gap with a straight line between the nearest known
    // prices on either side. Known prices include the stored history closes on
    // top of the transaction/opening/manual points, so a fallback segment
    // connects smoothly into the first real close instead of jumping at the
    // seam when history only starts mid-range.
    return interpolate(
            knownPoints(history.quotes[instrumentId], eventPrices[instrumentId]),
            eventPrices[instrumentId],
            date,
        )
        ?.also { usedInterpolation = true }
  }

  /** All known price points of one instrument: event/manual prices plus stored closes. */
  private fun knownPoints(series: PriceSeries?, events: List<PricePoint>?): List<PricePoint>? {
    val eventPoints = events.orEmpty()
    if (series == null) {
      return eventPoints.ifEmpty { null }
    }
    val stored = buildList {
      series.manual.forEach { (day, price) ->
        price.toBigDecimalOrNull()?.let { add(PricePoint(LocalDate.parse(day), it)) }
      }
      series.auto.forEach { (day, price) ->
        price.toBigDecimalOrNull()?.let { add(PricePoint(LocalDate.parse(day), it)) }
      }
    }
    if (stored.isEmpty()) {
      return eventPoints.ifEmpty { null }
    }
    return (eventPoints + stored).sortedBy { it.date }
  }

  /** Current FX only; the date is irrelevant by design. */
  override fun fxRate(currency: String): BigDecimal? =
      when (currency.uppercase()) {
        "CNY",
        "CNH" -> BigDecimal.ONE
        else -> currentFxRates[currency.uppercase()]
      }

  private fun lookup(series: PriceSeries?, date: LocalDate): BigDecimal? {
    if (series == null) return null
    series.manual[date.toString()]?.let {
      return it.toBigDecimalOrNull()
    }
    series.auto[date.toString()]?.let {
      return it.toBigDecimalOrNull()
    }

    // Use the most recent previous close (weekends / holidays / NAV gaps).
    for (daysBack in 1..30) {
      val previous = date.minusDays(daysBack.toLong())
      series.manual[previous.toString()]?.let {
        return it.toBigDecimalOrNull()
      }
      series.auto[previous.toString()]?.let {
        return it.toBigDecimalOrNull()
      }
    }
    return null
  }

  /**
   * Connects the known price points with straight lines. Manual-price assets have no intermediate
   * quotes, so their curve is entirely interpolated; for quoted assets this only fills gaps the
   * stored history does not cover.
   *
   * Outside the known range there is no second anchor to ramp to, and the flat-fill there consults
   * only [flatFillPoints] (the transaction/opening prices): stored closes keep the lookup's 30-day
   * staleness limit, so a range the history does not cover stays unpriced (and marks the day
   * incomplete) instead of silently flat-filling a stale close.
   */
  private fun interpolate(
      points: List<PricePoint>?,
      flatFillPoints: List<PricePoint>?,
      date: LocalDate,
  ): BigDecimal? {
    if (points.isNullOrEmpty()) return null
    points
        .firstOrNull { it.date == date }
        ?.let {
          return it.price
        }

    val previous = points.lastOrNull { it.date.isBefore(date) }
    val next = points.firstOrNull { it.date.isAfter(date) }
    return when {
      previous != null && next != null -> {
        val totalDays = ChronoUnit.DAYS.between(previous.date, next.date)
        val offsetDays = ChronoUnit.DAYS.between(previous.date, date)
        if (totalDays <= 0) {
          previous.price
        } else {
          val delta = next.price.subtract(previous.price)
          val fraction =
              BigDecimal(offsetDays).divide(BigDecimal(totalDays), 10, RoundingMode.HALF_UP)
          previous.price.add(delta.multiply(fraction))
        }
      }
      else -> {
        val fillPrevious = flatFillPoints?.lastOrNull { it.date.isBefore(date) }
        val fillNext = flatFillPoints?.firstOrNull { it.date.isAfter(date) }
        fillPrevious?.price ?: fillNext?.price
      }
    }
  }
}
