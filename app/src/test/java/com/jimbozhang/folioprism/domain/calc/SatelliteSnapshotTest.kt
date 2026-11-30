package com.jimbozhang.folioprism.domain.calc

import com.jimbozhang.folioprism.domain.CASH_CNY
import com.jimbozhang.folioprism.domain.INST_A
import com.jimbozhang.folioprism.domain.assertDecimal
import com.jimbozhang.folioprism.domain.cashInstrument
import com.jimbozhang.folioprism.domain.model.Category
import com.jimbozhang.folioprism.domain.model.CategoryIds
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.domain.money.bd
import com.jimbozhang.folioprism.domain.portfolio
import com.jimbozhang.folioprism.domain.quotedInstrument
import java.time.LocalDate
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SatelliteSnapshotTest {

  private val date = LocalDate.of(2026, 1, 1)
  private val hkStock = "ins_hk"
  private val satelliteId = "cat_satellite"

  private fun data(): PortfolioData {
    val base =
        portfolio(
            instruments =
                listOf(
                    cashInstrument(CASH_CNY, "CNY"),
                    quotedInstrument(hkStock, satelliteId, currency = "HKD", code = "01810"),
                )
        )
    return base.copy(
        settings =
            base.settings.copy(
                categories =
                    base.settings.categories +
                        Category(
                            id = satelliteId,
                            name = "卫星",
                            order = 9,
                            color = "#123456",
                            targetPct = bd("0"),
                            minPct = bd("0"),
                            maxPct = bd("0"),
                            specialRule = "satellite",
                        )
            )
    )
  }

  private val positions =
      mapOf(PositionKey(INST_A, CASH_CNY) to bd("100"), PositionKey(INST_A, hkStock) to bd("10"))

  private fun provider() =
      MapPriceProvider(prices = mapOf(hkStock to bd("100")), fxRates = mapOf("HKD" to bd("0.9")))

  @Test
  fun satelliteCountsInTotalAndInDividendBase() {
    val snapshot = SnapshotCalculator.build(data(), positions, provider(), date)

    // Total assets include the satellite position (10 * 100 HKD * 0.9).
    assertDecimal("1000", snapshot.totalValueCny)
    assertDecimal("900", snapshot.satelliteValueCny)
    assertDecimal("100", snapshot.strategyValueCny)
    assertDecimal("100", snapshot.portfolioValueCny)

    val satellite = snapshot.categories.single { it.isSatellite }
    assertDecimal("0.9", satellite.share)
    assertNull(satellite.targetValueCny)
    assertNull(satellite.minValueCny)
    assertNull(satellite.maxValueCny)
    assertNull(satellite.gapToTargetCny)
    assertTrue(satellite.inRange)

    // Non-dividend categories use the portfolio base (total - satellite -
    // dividend); the cash holds all of it here.
    val cash = snapshot.categories.single { it.category.id == CategoryIds.CASH }
    assertDecimal("1", cash.share)

    // The dividend base is total assets (1000), satellite included:
    // dynAmount(0.32, 1000, 0) = 32 * 1000 / 68 = 470.59.
    val dividend = snapshot.categories.single { it.category.id == CategoryIds.DIVIDEND }
    assertDecimal("470.59", dividend.targetValueCny)
    assertDecimal("0", dividend.share)
  }

  @Test
  fun satelliteMovesDividendShareAndRange() {
    val dividendInstrument = "ins_dividend"
    val data =
        data()
            .copy(
                instruments =
                    data().instruments +
                        quotedInstrument(
                            dividendInstrument,
                            CategoryIds.DIVIDEND,
                            code = "510880",
                        )
            )
    val prices =
        MapPriceProvider(
            prices = mapOf(hkStock to bd("100"), dividendInstrument to bd("1")),
            fxRates = mapOf("HKD" to bd("0.9")),
        )
    val dividendPositions = positions + (PositionKey(INST_A, dividendInstrument) to bd("200"))
    val snapshot = SnapshotCalculator.build(data, dividendPositions, prices, date)
    val dividend = snapshot.categories.single { it.category.id == CategoryIds.DIVIDEND }

    // Total 1200 = dividend 200 + satellite 900 + cash 100.
    assertDecimal("1200", snapshot.totalValueCny)
    assertDecimal("0.1666666667", dividend.share)
    assertDecimal("470.59", dividend.targetValueCny)
    assertDecimal("404.49", dividend.minValueCny)
    assertDecimal("543.21", dividend.maxValueCny)
    assertDecimal("0.32", dividend.visualTarget)

    // Without the satellite the same dividend is 200 of 300 and targets
    // 32% of 300 instead of 32% of 1200.
    val noSatellite =
        SnapshotCalculator.build(
            data =
                data.copy(
                    settings =
                        data.settings.copy(
                            categories = data.settings.categories.filterNot { it.isSatelliteRule() }
                        ),
                    instruments = data.instruments.filterNot { it.id == hkStock },
                ),
            positions = dividendPositions - PositionKey(INST_A, hkStock),
            provider = prices,
            date = date,
        )
    val noSatelliteDividend =
        noSatellite.categories.single { it.category.id == CategoryIds.DIVIDEND }
    assertDecimal("300", noSatellite.totalValueCny)
    assertDecimal("0.6666666667", noSatelliteDividend.share)
    assertDecimal("47.06", noSatelliteDividend.targetValueCny)
  }

  @Test
  fun summarySharesDivideTotalAssetsIncludingSatellite() {
    val snapshot = SnapshotCalculator.build(data(), positions, provider(), date)

    // The summary card shares use total assets (1000 CNY) as the
    // denominator, so dividend + portfolio + satellite = 100%:
    // portfolio = 100 CNY cash, satellite = 900 CNY, dividend = 0.
    assertDecimal("0", snapshot.dividendShare)
    assertDecimal("0.1", snapshot.portfolioShare)
    val satellite = snapshot.categories.single { it.isSatellite }
    assertDecimal("0.9", satellite.share)
  }

  @Test
  fun withoutSatelliteTheBasesAreUnchanged() {
    val noSatellite =
        data()
            .copy(
                settings =
                    data()
                        .settings
                        .copy(
                            categories =
                                data().settings.categories.filterNot { it.isSatelliteRule() }
                        )
            )
    val snapshot = SnapshotCalculator.build(noSatellite, positions, provider(), date)
    assertDecimal("1000", snapshot.totalValueCny)
    assertDecimal("0", snapshot.satelliteValueCny)
    assertDecimal("1000", snapshot.strategyValueCny)
  }

  private fun Category.isSatelliteRule(): Boolean = specialRule == "satellite"
}
