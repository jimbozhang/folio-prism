package com.jimbozhang.folioprism.ui.charts

import com.jimbozhang.folioprism.domain.calc.PositionKey
import com.jimbozhang.folioprism.domain.history.DailyFlow
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowMarkersTest {

  private val date = LocalDate.of(2026, 3, 15)

  private fun bd(value: String) = BigDecimal(value)

  private val fundKey = PositionKey("inst_1", "fund")
  private val cashKey = PositionKey("inst_1", "cash")

  private fun markers(flow: DailyFlow, categoryId: String?, mode: FlowMarkerMode) =
      flowMarkerValues(listOf(flow), categoryId, mode)

  private fun assertMarker(expected: String, actual: BigDecimal?) {
    assertEquals(0, actual?.compareTo(bd(expected)))
  }

  /** A cross-category dividend: the fund pays, the cash position receives. */
  private fun dividendFlow(
      externalByCategory: Map<String, BigDecimal> = emptyMap(),
      internalByCategory: Map<String, BigDecimal> = emptyMap(),
  ) =
      DailyFlow(
          date = date,
          externalByCategory = externalByCategory,
          internalByCategory = internalByCategory,
          dividendByCategory = mapOf("fund" to bd("-100"), "cash" to bd("100")),
          dividendByPosition = mapOf(fundKey to bd("-100"), cashKey to bd("100")),
      )

  @Test
  fun totalCurveIgnoresDividends() {
    // A dividend is market income moving between categories; its legs cancel
    // on the total, and it is never an external inflow.
    val flow = dividendFlow(internalByCategory = mapOf("fund" to bd("-100"), "cash" to bd("100")))
    assertTrue(markers(flow, null, FlowMarkerMode.ALL).isEmpty())
    assertTrue(markers(flow, null, FlowMarkerMode.EX_DIVIDENDS).isEmpty())
  }

  @Test
  fun totalCurveCountsExternalFlows() {
    // A plain withdrawal is a capital flow in both modes; the same-day
    // dividend is just market income and does not offset it.
    val flow =
        dividendFlow(
            externalByCategory = mapOf("cash" to bd("-150")),
            internalByCategory = mapOf("fund" to bd("-100"), "cash" to bd("100")),
        )
    assertMarker("-150", markers(flow, null, FlowMarkerMode.ALL)[date])
    // Excluding dividends, the dividend passed straight out (100 of the
    // withdrawal) is left out too.
    assertMarker("-50", markers(flow, null, FlowMarkerMode.EX_DIVIDENDS)[date])
  }

  @Test
  fun totalCurveDropsWithdrawalFullyFundedByDividend() {
    val flow =
        dividendFlow(
            externalByCategory = mapOf("cash" to bd("-100")),
            internalByCategory = mapOf("fund" to bd("-100"), "cash" to bd("100")),
        )
    assertMarker("-100", markers(flow, null, FlowMarkerMode.ALL)[date])
    assertTrue(markers(flow, null, FlowMarkerMode.EX_DIVIDENDS).isEmpty())
  }

  @Test
  fun immediatelyWithdrawnDividendIsOutflowOnlyInAllMode() {
    // A dividend withdrawn straight to an external account on receipt: the
    // outflow rides in the external map because the money leaves the
    // portfolio. "All" shows it as an outflow; "exclude dividends" treats it
    // as dividend money leaving and stays quiet.
    val flow =
        DailyFlow(
            date = date,
            externalByCategory = mapOf("fund" to bd("-100")),
            dividendByCategory = mapOf("fund" to bd("-100")),
            dividendByPosition = mapOf(fundKey to bd("-100")),
            withdrawnOutflow = bd("100"),
        )
    assertMarker("-100", markers(flow, null, FlowMarkerMode.ALL)[date])
    assertTrue(markers(flow, null, FlowMarkerMode.EX_DIVIDENDS).isEmpty())
  }

  @Test
  fun withdrawnDividendDoesNotHideOtherOutflows() {
    // A withdrawn dividend beside a separate capital withdrawal on the same
    // day: "exclude dividends" hides only the dividend portion.
    val flow =
        DailyFlow(
            date = date,
            externalByCategory = mapOf("fund" to bd("-100"), "cash" to bd("-50")),
            dividendByCategory = mapOf("fund" to bd("-100")),
            dividendByPosition = mapOf(fundKey to bd("-100")),
            withdrawnOutflow = bd("100"),
        )
    assertMarker("-150", markers(flow, null, FlowMarkerMode.ALL)[date])
    assertMarker("-50", markers(flow, null, FlowMarkerMode.EX_DIVIDENDS)[date])
  }

  @Test
  fun categoryDividendOnlyDayMarksInflowInAllModeOnly() {
    val flow = dividendFlow(internalByCategory = mapOf("fund" to bd("-100"), "cash" to bd("100")))
    assertMarker("100", markers(flow, "cash", FlowMarkerMode.ALL)[date])
    assertTrue(markers(flow, "cash", FlowMarkerMode.EX_DIVIDENDS).isEmpty())
  }

  @Test
  fun dividendPassedStraightOutIsUnmarkedOnlyWhenExcluding() {
    // The cash category receives a dividend and withdraws the same amount on
    // the same day: "all" still shows the real withdrawal; "exclude
    // dividends" treats the day as dividend pass-through and stays quiet.
    val flow =
        dividendFlow(
            externalByCategory = mapOf("cash" to bd("-100")),
            internalByCategory = mapOf("cash" to bd("100")),
        )
    assertMarker("-100", markers(flow, "cash", FlowMarkerMode.ALL)[date])
    assertTrue(markers(flow, "cash", FlowMarkerMode.EX_DIVIDENDS).isEmpty())
  }

  @Test
  fun partialWithdrawalBelowDividendIsNotTreatedAsPassThrough() {
    // Only part of the dividend left the account, so the outflow is not the
    // dividend being passed straight out.
    val flow =
        dividendFlow(
            externalByCategory = mapOf("cash" to bd("-40")),
            internalByCategory = mapOf("cash" to bd("100")),
        )
    assertMarker("60", markers(flow, "cash", FlowMarkerMode.ALL)[date])
    assertMarker("-40", markers(flow, "cash", FlowMarkerMode.EX_DIVIDENDS)[date])
  }

  @Test
  fun positionDividendDaysFollowTheSameRules() {
    // Position scope folds the position's movements into one external entry.
    val flow =
        DailyFlow(
            date = date,
            externalByCategory = mapOf("inst_1/cash" to bd("0")),
            dividendByCategory = mapOf("inst_1/cash" to bd("100")),
        )
    // A dividend arriving and the full amount leaving the same position
    // cancels out in both modes; the folded net is zero.
    assertTrue(markers(flow, "inst_1/cash", FlowMarkerMode.ALL).isEmpty())
    assertTrue(markers(flow, "inst_1/cash", FlowMarkerMode.EX_DIVIDENDS).isEmpty())
  }

  @Test
  fun nonDividendCancellationStillPicksALeg() {
    val flow =
        DailyFlow(
            date = date,
            externalByCategory = mapOf("cash" to bd("500")),
            internalByCategory = mapOf("cash" to bd("-500")),
        )
    assertFalse(markers(flow, "cash", FlowMarkerMode.ALL).isEmpty())
  }

  @Test
  fun noneModeDrawsNothing() {
    val flow = DailyFlow(date = date, externalByCategory = mapOf("cash" to bd("500")))
    assertNull(markers(flow, null, FlowMarkerMode.NONE)[date])
  }
}
