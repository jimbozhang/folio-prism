package com.jimbozhang.folioprism.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IdsTest {
  @Test
  fun plainCodeBecomesPrefixedLowercaseId() {
    assertEquals("ins_01810", suggestedInstrumentId("01810", emptySet()))
    assertEquals("ins_au9999", suggestedInstrumentId("AU9999", emptySet()))
    assertEquals("ins_voo", suggestedInstrumentId("VOO", emptySet()))
  }

  @Test
  fun nonAlphanumericCharactersBecomeUnderscores() {
    assertEquals("ins_brk_b", suggestedInstrumentId("BRK.B", emptySet()))
    assertEquals("ins_000001_sh", suggestedInstrumentId("000001.SH", emptySet()))
  }

  @Test
  fun surroundingWhitespaceIsTrimmed() {
    assertEquals("ins_510300", suggestedInstrumentId("  510300  ", emptySet()))
  }

  @Test
  fun collisionWithExistingIdReturnsNull() {
    assertNull(suggestedInstrumentId("AU9999", setOf("ins_au9999")))
    assertNull(suggestedInstrumentId("au9999", setOf("ins_au9999")))
  }

  @Test
  fun blankOrSymbolOnlyCodeReturnsNull() {
    assertNull(suggestedInstrumentId("", emptySet()))
    assertNull(suggestedInstrumentId("   ", emptySet()))
    assertNull(suggestedInstrumentId("...", emptySet()))
    assertNull(suggestedInstrumentId("___", emptySet()))
  }
}
