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
import com.jimbozhang.folioprism.domain.model.TransferEvent
import com.jimbozhang.folioprism.domain.opening
import com.jimbozhang.folioprism.domain.portfolio
import com.jimbozhang.folioprism.domain.quotedInstrument
import com.jimbozhang.folioprism.domain.ref
import com.jimbozhang.folioprism.domain.transfer
import org.junit.Assert.assertNull
import org.junit.Test

class RealizedPnlCalculatorTest {

  private val fund = quotedInstrument(FUND, CategoryIds.GROWTH)
  private val growth = quotedInstrument(GROWTH, CategoryIds.GROWTH)
  private val usEquity = quotedInstrument(US_EQ, CategoryIds.US_EQUITY, currency = "USD")
  private val cashCny = cashInstrument(CASH_CNY, "CNY")

  private val fundRef = ref(INST_A, FUND)
  private val cashRef = ref(INST_A, CASH_CNY)
  private val growthRefA = ref(INST_A, GROWTH)
  private val growthRefB = ref(INST_B, GROWTH)
  private val usEquityRef = ref(INST_B, US_EQ)

  /** The realized entry for this transfer, keyed by its event id. */
  private fun TransferEvent.realized(data: PortfolioData): RealizedPnl? =
      RealizedPnlCalculator.compute(data)[id]

  @Test
  fun `partial sell books gain over the average cost of the disposed share`() {
    val buy = transfer(cashRef, fundRef, "1200", "1000", fromPrice = "1.20")
    val sell =
        transfer(
            fundRef,
            cashRef,
            "500",
            "750",
            fromPrice = "1.50",
            date = "2026-02-01T00:00:00+08:00",
        )
    val data = portfolio(instruments = listOf(cashCny, fund), events = listOf(buy, sell))

    val pnl = sell.realized(data)!!
    // Proceeds 500 x 1.50 = 750; cost share 1200 x (500 / 1000) = 600.
    assertDecimal("150", pnl.amount)
    assertDecimal("600", pnl.cost)
    assertDecimal("0.25", pnl.pct)
    // The buy's out leg is cash, so it books nothing.
    assertNull(buy.realized(data))
  }

  @Test
  fun `partial sell below cost books a negative pnl`() {
    val buy = transfer(cashRef, fundRef, "1200", "1000", fromPrice = "1.20")
    val sell =
        transfer(
            fundRef,
            cashRef,
            "500",
            "500",
            fromPrice = "1.00",
            date = "2026-02-01T00:00:00+08:00",
        )
    val data = portfolio(instruments = listOf(cashCny, fund), events = listOf(buy, sell))

    val pnl = sell.realized(data)!!
    assertDecimal("-100", pnl.amount)
    assertDecimal("600", pnl.cost)
    assertDecimal("-0.16666667", pnl.pct)
  }

  @Test
  fun `position to position rebalance books the from leg and re-bases the in leg`() {
    val open = opening(growthRefA, quantity = "1000", price = "1.00")
    val rebalance =
        transfer(
            growthRefA,
            usEquityRef,
            "400",
            "400",
            fromPrice = "2.00",
            toPrice = "2.00",
            date = "2026-02-01T00:00:00+08:00",
        )
    val sell =
        transfer(
            usEquityRef,
            cashRef,
            "200",
            "600",
            fromPrice = "3.00",
            date = "2026-03-01T00:00:00+08:00",
        )
    val data =
        portfolio(
            instruments = listOf(cashCny, growth, usEquity),
            events = listOf(open, rebalance, sell),
        )

    // Rebalance out leg: proceeds 400 x 2 = 800 minus cost share 1000 x 0.4 = 400.
    val rebalancePnl = rebalance.realized(data)!!
    assertDecimal("400", rebalancePnl.amount)
    assertDecimal("1.00000000", rebalancePnl.pct)
    // Later sell of the received lot: basis 400 x 2 = 800, share half of it.
    val sellPnl = sell.realized(data)!!
    assertDecimal("200", sellPnl.amount)
    assertDecimal("400", sellPnl.cost)
  }

  @Test
  fun `same instrument account move with a price books nothing under the same-category rule`() {
    val open = opening(growthRefA, quantity = "1000", price = "1.00")
    val move =
        transfer(
            growthRefA,
            growthRefB,
            "300",
            "300",
            fromPrice = "1.50",
            date = "2026-02-01T00:00:00+08:00",
        )
    val data = portfolio(instruments = listOf(growth), events = listOf(open, move))

    // Both legs are growth-category, so the move is a rebalance within one
    // bucket, not a profit-taking, even though it carries a price. The cost
    // book still follows the quantity across accounts.
    assertNull(move.realized(data))
  }

  @Test
  fun `same category across different instruments books nothing`() {
    val open = opening(growthRefA, quantity = "1000", price = "1.00")
    val swap =
        transfer(
            growthRefA,
            fundRef,
            "400",
            "400",
            fromPrice = "2.00",
            toPrice = "2.00",
            date = "2026-02-01T00:00:00+08:00",
        )
    val data = portfolio(instruments = listOf(growth, fund), events = listOf(open, swap))

    // growth and fund are both growth-category; a dividend-to-dividend style
    // swap books no realized entry.
    assertNull(swap.realized(data))
  }

  @Test
  fun `priceless account move books nothing`() {
    val open = opening(growthRefA, quantity = "1000", price = "1.00")
    val move = transfer(growthRefA, growthRefB, "300", "300", date = "2026-02-01T00:00:00+08:00")
    val data = portfolio(instruments = listOf(growth), events = listOf(open, move))

    assertNull(move.realized(data))
  }
}
