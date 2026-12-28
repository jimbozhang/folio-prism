package com.jimbozhang.folioprism.domain.calc

import com.jimbozhang.folioprism.domain.assertDecimal
import com.jimbozhang.folioprism.domain.history.PriceHistoryData
import com.jimbozhang.folioprism.domain.history.PriceSeries
import com.jimbozhang.folioprism.domain.money.bd
import java.time.LocalDate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoricalPriceProviderTest {

  private val instrument = "ins_test"
  private val day1 = LocalDate.of(2026, 1, 1)
  private val day2 = LocalDate.of(2026, 1, 2)
  private val day6 = LocalDate.of(2026, 1, 6)
  private val day10 = LocalDate.of(2026, 1, 10)
  private val day11 = LocalDate.of(2026, 1, 11)
  private val day20 = LocalDate.of(2026, 1, 20)
  private val day40 = LocalDate.of(2026, 2, 10)
  private val points =
      mapOf(instrument to listOf(PricePoint(day1, bd("100")), PricePoint(day11, bd("120"))))

  @Test
  fun storedHistoryWinsOverInterpolation() {
    val history =
        PriceHistoryData(
            quotes = mapOf(instrument to PriceSeries(auto = mapOf("2026-01-06" to "200")))
        )
    val provider = HistoricalPriceProvider(history, emptyMap(), points)

    assertDecimal("200", provider.price(instrument, day6))
    // The stored previous close is preferred over interpolating.
    assertDecimal("200", provider.price(instrument, day11))
    // No history near day2: the stored close at day6 is an interpolation
    // anchor, so day2 bridges day1@100 towards day6@200 instead of flat-filling
    // the stale event price.
    assertDecimal("120", provider.price(instrument, day2))
    assertTrue(provider.usedInterpolation)
  }

  @Test
  fun interpolationBridgesStaleEventPriceIntoFirstStoredClose() {
    // History only starts at day11; the event price at day1 is stale. Without
    // the bridge the curve flat-fills 100 until day11 and then jumps to 150.
    val history =
        PriceHistoryData(
            quotes = mapOf(instrument to PriceSeries(auto = mapOf("2026-01-11" to "150")))
        )
    val provider =
        HistoricalPriceProvider(
            history,
            emptyMap(),
            mapOf(instrument to listOf(PricePoint(day1, bd("100")))),
        )

    assertDecimal("105", provider.price(instrument, day2))
    assertDecimal("125", provider.price(instrument, day6))
    assertDecimal("145", provider.price(instrument, day10))
    // The first stored close is looked up exactly, not interpolated.
    assertDecimal("150", provider.price(instrument, day11))
    assertTrue(provider.usedInterpolation)
  }

  @Test
  fun currentPriceOverridesHistoryAtAsOfDateOnly() {
    val history =
        PriceHistoryData(
            quotes = mapOf(instrument to PriceSeries(auto = mapOf("2026-01-06" to "200")))
        )
    val provider =
        HistoricalPriceProvider(
            history,
            emptyMap(),
            points,
            currentPrices = mapOf(instrument to bd("250")),
            currentAsOf = day6,
        )

    assertDecimal("250", provider.price(instrument, day6))
    // Other dates keep the historical behavior.
    assertDecimal("200", provider.price(instrument, day11))
    assertFalse(provider.usedInterpolation)
  }

  @Test
  fun interpolationFillsOnlyMissingDates() {
    val provider = HistoricalPriceProvider(PriceHistoryData(), emptyMap(), points)

    assertDecimal("102", provider.price(instrument, day2))
    assertDecimal("110", provider.price(instrument, day6))
    assertDecimal("120", provider.price(instrument, day11))
    // Beyond the last event point the curve keeps flat-filling the event price,
    // the long-standing behavior for event-priced assets.
    assertDecimal("120", provider.price(instrument, day20))
  }

  @Test
  fun storedCloseAloneDoesNotFlatFillBeyondStalenessWindow() {
    val history =
        PriceHistoryData(
            quotes = mapOf(instrument to PriceSeries(auto = mapOf("2026-01-06" to "200")))
        )
    val provider = HistoricalPriceProvider(history, emptyMap(), emptyMap())

    // Past the lookup's 30-day walk-back a stored close must not flat-fill:
    // the day stays unpriced so the curve marks it incomplete.
    assertNull(provider.price(instrument, day40))
  }
}
