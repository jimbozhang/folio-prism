package com.jimbozhang.folioprism.ui.components

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {

  @Test
  fun cashCnyPadsToTwoDecimals() {
    assertEquals("¥4,350.00", formatCashCny(BigDecimal("4350")))
    assertEquals("¥4,350.00", formatCashCny(BigDecimal("4350.00")))
    assertEquals("¥38.70", formatCashCny(BigDecimal("38.7")))
    assertEquals("--", formatCashCny(null))
  }

  @Test
  fun cashNativePadsToTwoDecimals() {
    assertEquals("¥250.00", formatCashNative(BigDecimal("250"), "CNY"))
    assertEquals("¥250.00", formatCashNative(BigDecimal("250"), "CNH"))
    assertEquals("$150.00", formatCashNative(BigDecimal("150"), "USD"))
    assertEquals("HK$600.00", formatCashNative(BigDecimal("600"), "HKD"))
    assertEquals("--", formatCashNative(null, "CNY"))
  }

  @Test
  fun cashNumberHasNoPrefix() {
    assertEquals("4,350.00", formatCashNumber(BigDecimal("4350")))
    assertEquals("0.00", formatCashNumber(BigDecimal.ZERO))
  }

  @Test
  fun cnyAndNativeAmountsPadToTwoDecimals() {
    assertEquals("¥160,000.00", formatCny(BigDecimal("160000")))
    assertEquals("¥4,350.00", formatCny(BigDecimal("4350.00")))
    assertEquals("¥38.70", formatCny(BigDecimal("38.7")))
    assertEquals("$150.00", formatNative(BigDecimal("150"), "USD"))
    assertEquals("HK$600.00", formatNative(BigDecimal("600"), "HKD"))
    assertEquals("--", formatCny(null))
    assertEquals("--", formatNative(null, "USD"))
  }

  @Test
  fun amountsKeepDigitsBeyondTwo() {
    assertEquals("¥38.751", formatCny(BigDecimal("38.751")))
    assertEquals("$150.125", formatNative(BigDecimal("150.125"), "USD"))
  }

  @Test
  fun cnyWanUsesOneDecimal() {
    assertEquals("¥5.4万", formatCnyWan(BigDecimal("53833.75")))
    assertEquals("¥1.4万", formatCnyWan(BigDecimal("14000.50")))
    assertEquals("¥3.6万", formatCnyWan(BigDecimal("35988.65")))
    assertEquals("¥0.4万", formatCnyWan(BigDecimal("3844.60")))
    assertEquals("¥5万", formatCnyWan(BigDecimal("50000")))
    assertEquals("¥1.5亿", formatCnyWan(BigDecimal("150000000")))
    assertEquals("¥0", formatCnyWan(BigDecimal.ZERO))
    assertEquals("--", formatCnyWan(null))
  }

  @Test
  fun quantityKeepsExactDigits() {
    assertEquals("4,000.5", formatQuantity(BigDecimal("4000.5")))
    assertEquals("10,000", formatQuantity(BigDecimal("10000")))
  }
}
