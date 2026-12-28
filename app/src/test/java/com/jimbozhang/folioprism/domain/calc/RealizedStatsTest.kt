package com.jimbozhang.folioprism.domain.calc

import com.jimbozhang.folioprism.domain.CASH_CNY
import com.jimbozhang.folioprism.domain.FUND
import com.jimbozhang.folioprism.domain.GROWTH
import com.jimbozhang.folioprism.domain.INST_A
import com.jimbozhang.folioprism.domain.INST_B
import com.jimbozhang.folioprism.domain.US_EQ
import com.jimbozhang.folioprism.domain.assertDecimal
import com.jimbozhang.folioprism.domain.cashInstrument
import com.jimbozhang.folioprism.domain.model.CategoryIds
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.domain.opening
import com.jimbozhang.folioprism.domain.portfolio
import com.jimbozhang.folioprism.domain.quotedInstrument
import com.jimbozhang.folioprism.domain.ref
import com.jimbozhang.folioprism.domain.transfer
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RealizedStatsTest {

  private val fund = quotedInstrument(FUND, CategoryIds.GROWTH)
  private val growth = quotedInstrument(GROWTH, CategoryIds.GROWTH)
  private val usEquity = quotedInstrument(US_EQ, CategoryIds.US_EQUITY, currency = "USD")
  private val cashCny = cashInstrument(CASH_CNY, "CNY")

  private val fundRef = ref(INST_A, FUND)
  private val cashRef = ref(INST_A, CASH_CNY)
  private val growthRefA = ref(INST_A, GROWTH)
  private val usEquityRef = ref(INST_B, US_EQ)

  private fun stats(
      data: PortfolioData,
      from: String = "2026-01-01",
      to: String = "2026-03-31",
      today: String = "2026-03-31",
      fxRates: Map<String, BigDecimal> = emptyMap(),
  ): RealizedStats =
      RealizedStatsCalculator.calculate(
          data = data,
          realized = RealizedPnlCalculator.compute(data),
          fxRates = fxRates,
          from = LocalDate.parse(from),
          to = LocalDate.parse(to),
          today = LocalDate.parse(today),
      )

  /** 1000 units at 1.00 in January, half sold at a gain in February, half at a loss in March. */
  private fun twoSells(): PortfolioData {
    val open = opening(growthRefA, quantity = "1000", price = "1.00")
    val win =
        transfer(
            growthRefA,
            cashRef,
            "500",
            "750",
            fromPrice = "1.50",
            date = "2026-02-01T00:00:00+08:00",
        )
    val loss =
        transfer(
            growthRefA,
            cashRef,
            "500",
            "400",
            fromPrice = "0.80",
            date = "2026-03-01T00:00:00+08:00",
        )
    return portfolio(instruments = listOf(cashCny, growth), events = listOf(open, win, loss))
  }

  @Test
  fun `monthly buckets are zero-filled from the first month in the range`() {
    val result = stats(twoSells())

    assertEquals(3, result.months.size)
    assertDecimal("0", result.months[0].amountCny)
    assertEquals(0, result.months[0].count)
    assertDecimal("250", result.months[1].amountCny)
    assertEquals(1, result.months[1].count)
    assertDecimal("-100", result.months[2].amountCny)
    assertEquals(1, result.months[2].count)
  }

  @Test
  fun `totals, win count and win rate come from the CNY signs`() {
    val result = stats(twoSells())

    assertEquals(2, result.count)
    assertEquals(1, result.winCount)
    assertDecimal("150", result.totalCny)
    assertDecimal("250", result.profitCny)
    assertDecimal("-100", result.lossCny)
    // (250 - 100) / (500 + 500) = 0.15: pnl amounts over disposed cost.
    assertDecimal("0.15", result.weightedPct)
  }

  @Test
  fun `zero-cost entries count in the totals but stay out of the weighted pct`() {
    // A costless opening: quantity without amount or price.
    val open = opening(fundRef, quantity = "1000")
    val costlessSell =
        transfer(
            fundRef,
            cashRef,
            "1000",
            "2000",
            fromPrice = "2.00",
            date = "2026-02-01T00:00:00+08:00",
        )
    val openGrowth = opening(growthRefA, quantity = "1000", price = "1.00")
    val pricedSell =
        transfer(
            growthRefA,
            cashRef,
            "500",
            "1000",
            fromPrice = "2.00",
            date = "2026-02-15T00:00:00+08:00",
        )
    val data =
        portfolio(
            instruments = listOf(cashCny, fund, growth),
            events = listOf(open, costlessSell, openGrowth, pricedSell),
        )

    val result = stats(data)

    assertEquals(2, result.count)
    // The costless disposal lands in the totals: 2000 + (1000 - 500) = 2500.
    assertDecimal("2500", result.totalCny)
    // Only the priced entry feeds the percentage: 500 / 500 = 1.
    assertDecimal("1", result.weightedPct)
    // Its own instrument row has no cost at all, so no pct.
    val fundRow = result.instruments.first { it.instrumentId == FUND }
    assertNull(fundRow.weightedPct)
    assertDecimal("2000", fundRow.amountCny)
  }

  @Test
  fun `weighted pct is null when no entry carries a cost`() {
    val open = opening(fundRef, quantity = "1000")
    val sell =
        transfer(
            fundRef,
            cashRef,
            "1000",
            "2000",
            fromPrice = "2.00",
            date = "2026-02-01T00:00:00+08:00",
        )
    val data = portfolio(instruments = listOf(cashCny, fund), events = listOf(open, sell))

    val result = stats(data)

    assertNull(result.weightedPct)
    assertDecimal("2000", result.totalCny)
  }

  @Test
  fun `range filtering keeps only the sells inside the range`() {
    val result = stats(twoSells(), from = "2026-02-15", to = "2026-03-31")

    assertEquals(1, result.count)
    assertDecimal("-100", result.totalCny)
    // Still zero-filled from the range's first month.
    assertEquals(2, result.months.size)
    assertDecimal("0", result.months[0].amountCny)
    assertDecimal("-100", result.months[1].amountCny)
  }

  @Test
  fun `instruments sort by CNY desc and records run newest first`() {
    val openFund = opening(fundRef, quantity = "1000", price = "1.00")
    val fundSell =
        transfer(
            fundRef,
            cashRef,
            "1000",
            "1200",
            fromPrice = "1.20",
            date = "2026-02-01T00:00:00+08:00",
        )
    val openUs = opening(usEquityRef, quantity = "10", price = "10.00")
    val usSell =
        transfer(
            usEquityRef,
            usEquityRef,
            "5",
            "5",
            fromPrice = "20.00",
            toPrice = "20.00",
            date = "2026-03-01T00:00:00+08:00",
        )
    val data =
        portfolio(
            instruments = listOf(cashCny, fund, usEquity),
            events = listOf(openFund, fundSell, openUs, usSell),
        )
    // The USD sell converts at 7.2: 5 x 20 - 50 = 50 native = 360 CNY.
    val result = stats(data, fxRates = mapOf("USD" to BigDecimal("7.2")))

    // 360 CNY from the USD equity outranks the 200 CNY fund gain.
    assertEquals(US_EQ, result.instruments[0].instrumentId)
    assertDecimal("360", result.instruments[0].amountCny)
    assertEquals(FUND, result.instruments[1].instrumentId)
    assertDecimal("200", result.instruments[1].amountCny)

    // Newest first: the March sell, then the February one.
    assertEquals(usSell.id, result.records[0].eventId)
    assertEquals(fundSell.id, result.records[1].eventId)
    assertEquals("B $US_EQ", result.records[0].instrumentLabel)
    assertEquals("A $FUND", result.records[1].instrumentLabel)
  }
}
