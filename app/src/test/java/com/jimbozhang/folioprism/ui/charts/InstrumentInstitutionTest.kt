package com.jimbozhang.folioprism.ui.charts

import com.jimbozhang.folioprism.domain.calc.PositionKey
import com.jimbozhang.folioprism.domain.model.Instrument
import com.jimbozhang.folioprism.domain.model.InstrumentKind
import com.jimbozhang.folioprism.domain.model.PortfolioData
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class InstrumentInstitutionTest {

  private fun instrument(id: String, institutionName: String) =
      Instrument(
          id = id,
          categoryId = "cat",
          code = id,
          name = id,
          currency = "CNY",
          unit = "份",
          kind = InstrumentKind.QUOTED,
          institutionName = institutionName,
      )

  private fun data(vararg instruments: Instrument) = PortfolioData(instruments = instruments.toList())

  private fun position(institutionId: String, instrumentId: String, value: String?) =
      PositionKey(institutionId, instrumentId) to value?.let(::BigDecimal)

  @Test
  fun sumsValuePerInstrumentInstitution() {
    val data =
        data(
            instrument("ins_a", "南方基金"),
            instrument("ins_b", "南方基金"),
            instrument("ins_c", "易方达基金"),
        )
    val values =
        mapOf(
            position("inst_1", "ins_a", "100"),
            // The same fund company across two custody institutions merges.
            position("inst_2", "ins_b", "200"),
            position("inst_1", "ins_c", "50"),
        )

    val rows = instrumentInstitutionValues(values, data)

    assertEquals(listOf("南方基金", "易方达基金"), rows.keys.toList())
    assertEquals(0, rows.getValue("南方基金").compareTo(BigDecimal("300")))
    assertEquals(0, rows.getValue("易方达基金").compareTo(BigDecimal("50")))
  }

  @Test
  fun blankInstitutionNameGroupsUnderUnset() {
    val data = data(instrument("ins_a", "  "), instrument("ins_b", ""))
    val values =
        mapOf(position("inst_1", "ins_a", "100"), position("inst_1", "ins_b", "20"))

    val rows = instrumentInstitutionValues(values, data)

    assertEquals(
        setOf(UNSET_INSTRUMENT_INSTITUTION),
        rows.keys,
    )
    assertEquals(
        0,
        rows.getValue(UNSET_INSTRUMENT_INSTITUTION).compareTo(BigDecimal("120")),
    )
  }

  @Test
  fun unpricedAndZeroValuesAreSkipped() {
    val data = data(instrument("ins_a", "南方基金"))
    val values =
        mapOf(
            position("inst_1", "ins_a", null),
            position("inst_2", "ins_a", "0"),
            position("inst_3", "ins_a", "30"),
        )

    val rows = instrumentInstitutionValues(values, data)

    assertEquals(0, rows.getValue("南方基金").compareTo(BigDecimal("30")))
  }

  @Test
  fun zeroTotalInstitutionIsDropped() {
    val data = data(instrument("ins_a", "南方基金"), instrument("ins_b", "易方达基金"))
    val values =
        mapOf(
            position("inst_1", "ins_a", "100"),
            position("inst_2", "ins_a", "-100"),
            position("inst_1", "ins_b", "40"),
        )

    val rows = instrumentInstitutionValues(values, data)

    assertFalse("南方基金" in rows)
    assertEquals(0, rows.getValue("易方达基金").compareTo(BigDecimal("40")))
  }
}
