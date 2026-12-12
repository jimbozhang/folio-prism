package com.jimbozhang.folioprism.ui.charts

import com.jimbozhang.folioprism.domain.history.DailyFlow
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowMarkersTest {

  private val date = LocalDate.of(2026, 3, 15)

  private fun bd(value: String) = BigDecimal(value)

  private fun markers(flow: DailyFlow, categoryId: String?, mode: FlowMarkerMode) =
      flowMarkerValues(listOf(flow), categoryId, mode)

  private fun assertMarker(expected: String, actual: BigDecimal?) {
    assertEquals(0, actual?.compareTo(bd(expected)))
  }

  @Test
  fun totalCurveIgnoresDividends() {
    // A dividend moves value between categories; its legs cancel on the total.
    val flow =
        DailyFlow(
            date = date,
            internalByCategory = mapOf("fund" to bd("-100"), "cash" to bd("100")),
            dividendByCategory = mapOf("fund" to bd("-100"), "cash" to bd("100")),
        )
    assertTrue(markers(flow, null, FlowMarkerMode.ALL).isEmpty())
    assertTrue(markers(flow, null, FlowMarkerMode.EX_DIVIDENDS).isEmpty())
  }

  @Test
  fun totalCurveCountsExternalFlows() {
    val flow =
        DailyFlow(
            date = date,
            externalByCategory = mapOf("cash" to bd("-500")),
            internalByCategory = mapOf("fund" to bd("-100"), "cash" to bd("100")),
            dividendByCategory = mapOf("fund" to bd("-100"), "cash" to bd("100")),
        )
    assertMarker("-500", markers(flow, null, FlowMarkerMode.ALL)[date])
    assertMarker("-500", markers(flow, null, FlowMarkerMode.EX_DIVIDENDS)[date])
  }

  @Test
  fun categoryDividendOnlyDayMarksInflowInAllModeOnly() {
    val flow =
        DailyFlow(
            date = date,
            internalByCategory = mapOf("fund" to bd("-100"), "cash" to bd("100")),
            dividendByCategory = mapOf("fund" to bd("-100"), "cash" to bd("100")),
        )
    assertMarker("100", markers(flow, "cash", FlowMarkerMode.ALL)[date])
    assertTrue(markers(flow, "cash", FlowMarkerMode.EX_DIVIDENDS).isEmpty())
  }

  @Test
  fun dividendOffsetByWithdrawalCarriesNoMarkerInAllMode() {
    // The day's only movement is a dividend arriving and a same-day withdrawal
    // of the same amount: the entries cancel, so no marker is drawn.
    val flow =
        DailyFlow(
            date = date,
            externalByCategory = mapOf("cash" to bd("-100")),
            internalByCategory = mapOf("cash" to bd("100")),
            dividendByCategory = mapOf("cash" to bd("100")),
        )
    assertTrue(markers(flow, "cash", FlowMarkerMode.ALL).isEmpty())
    // With dividends excluded the withdrawal is a plain external flow.
    assertMarker("-100", markers(flow, "cash", FlowMarkerMode.EX_DIVIDENDS)[date])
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
    assertTrue(markers(flow, null, FlowMarkerMode.NONE).isEmpty())
  }
}
