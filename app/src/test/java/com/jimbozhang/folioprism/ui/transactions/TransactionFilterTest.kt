package com.jimbozhang.folioprism.ui.transactions

import com.jimbozhang.folioprism.domain.CASH_CNY
import com.jimbozhang.folioprism.domain.DATE1
import com.jimbozhang.folioprism.domain.FUND
import com.jimbozhang.folioprism.domain.GROWTH
import com.jimbozhang.folioprism.domain.INST_A
import com.jimbozhang.folioprism.domain.INST_B
import com.jimbozhang.folioprism.domain.model.IncomeEvent
import com.jimbozhang.folioprism.domain.model.IncomeKind
import com.jimbozhang.folioprism.domain.money.bd
import com.jimbozhang.folioprism.domain.opening
import com.jimbozhang.folioprism.domain.ref
import com.jimbozhang.folioprism.domain.transfer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionFilterTest {

  private val moved =
      transfer(
          from = ref(INST_A, FUND),
          to = ref(INST_B, CASH_CNY),
          fromQuantity = "1",
          toQuantity = "100",
      )
  private val opened = opening(ref(INST_A, GROWTH), amount = "500")
  private val dividend =
      IncomeEvent(
          kind = IncomeKind.DIVIDEND,
          destination = ref(INST_B, CASH_CNY),
          amount = bd("5"),
          currency = "CNY",
          date = DATE1,
          source = ref(INST_A, FUND),
      )
  private val interest =
      IncomeEvent(
          kind = IncomeKind.INTEREST,
          destination = ref(INST_B, CASH_CNY),
          amount = bd("2"),
          currency = "CNY",
          date = DATE1,
      )
  private val feePaying =
      transfer(
              from = ref(INST_A, FUND),
              to = ref(INST_A, GROWTH),
              fromQuantity = "1",
              toQuantity = "1",
          )
          .copy(feePosition = ref(INST_B, CASH_CNY), feeAmount = bd("1"), feeCurrency = "CNY")

  @Test
  fun emptyFilterMatchesEverything() {
    val filter = TransactionFilter()

    assertTrue(filter.isEmpty)
    assertEquals(0, filter.activeCount)
    assertTrue(filter.matches(moved))
    assertTrue(filter.matches(opened))
  }

  @Test
  fun typeFilterMatchesOnlyThatType() {
    val filter = TransactionFilter(type = "transfer")

    assertTrue(filter.matches(moved))
    assertFalse(filter.matches(opened))
    assertFalse(filter.matches(dividend))
  }

  @Test
  fun interestFilterMatchesOnlyInterestIncome() {
    val filter = TransactionFilter(type = "interest")

    assertTrue(filter.matches(interest))
    assertFalse(filter.matches(dividend))
    assertFalse(filter.matches(moved))
  }

  @Test
  fun dividendFilterMatchesOnlyDividendIncome() {
    val filter = TransactionFilter(type = "dividend")

    assertTrue(filter.matches(dividend))
    assertFalse(filter.matches(interest))
    assertFalse(filter.matches(moved))
  }

  @Test
  fun institutionFilterMatchesEitherLeg() {
    val filter = TransactionFilter(institutionIds = setOf(INST_B))

    assertTrue(filter.matches(moved))
    assertFalse(filter.matches(opened))
  }

  @Test
  fun instrumentFilterMatchesEitherLeg() {
    val filter = TransactionFilter(instrumentIds = setOf(FUND))

    assertTrue(filter.matches(moved))
    assertTrue(filter.matches(dividend))
    assertFalse(filter.matches(opened))
  }

  @Test
  fun institutionAndInstrumentMustMatchTheSameLeg() {
    // FUND belongs to INST_A and CASH_CNY to INST_B: the combination exists
    // only on the out leg, so it is matched; crossing the legs is not.
    assertTrue(
        TransactionFilter(institutionIds = setOf(INST_A), instrumentIds = setOf(FUND))
            .matches(moved)
    )
    assertFalse(
        TransactionFilter(institutionIds = setOf(INST_B), instrumentIds = setOf(FUND))
            .matches(moved)
    )
  }

  @Test
  fun multiInstitutionSelectionIsAUnion() {
    val filter = TransactionFilter(institutionIds = setOf(INST_A, INST_B))

    assertTrue(filter.matches(moved))
    assertTrue(filter.matches(opened))
    assertTrue(filter.matches(dividend))
    assertTrue(filter.matches(interest))
    assertEquals(2, filter.activeCount)
  }

  @Test
  fun multiInstrumentSelectionMatchesAnyLeg() {
    val filter = TransactionFilter(instrumentIds = setOf(FUND, GROWTH))

    assertTrue(filter.matches(moved))
    assertTrue(filter.matches(opened))
    assertTrue(filter.matches(dividend))
    assertFalse(filter.matches(interest))
  }

  @Test
  fun multiSelectStillRequiresOneMatchingLeg() {
    // INST_A matches every leg of feePaying except the fee position (INST_B),
    // and FUND/GROWTH both appear on INST_A legs, so this passes; adding INST_B
    // to the institution set does not break it, but an unrelated instrument set does.
    val ok = TransactionFilter(institutionIds = setOf(INST_A), instrumentIds = setOf(FUND, GROWTH))
    assertTrue(ok.matches(feePaying))
    val bad = TransactionFilter(institutionIds = setOf(INST_A), instrumentIds = setOf(CASH_CNY))
    assertFalse(bad.matches(feePaying))
  }

  @Test
  fun incomeWithoutSourceMatchesDestinationOnly() {
    assertTrue(TransactionFilter(institutionIds = setOf(INST_B)).matches(interest))
    assertFalse(TransactionFilter(institutionIds = setOf(INST_A)).matches(interest))
  }

  @Test
  fun transferFeeAccountCountsAsTouchedPosition() {
    assertTrue(TransactionFilter(institutionIds = setOf(INST_B)).matches(feePaying))
    assertTrue(TransactionFilter(instrumentIds = setOf(CASH_CNY)).matches(feePaying))
    // The two legs still win when both filters are set together.
    assertFalse(
        TransactionFilter(institutionIds = setOf(INST_B), instrumentIds = setOf(FUND))
            .matches(feePaying)
    )
  }

  @Test
  fun realizedTargetsOnlyTransfersWithBookedPnl() {
    val filter = TransactionFilter(type = "realized")

    assertTrue(filter.matches(moved, setOf(moved.id)))
    assertFalse(filter.matches(moved))
    assertFalse(filter.matches(feePaying, setOf(moved.id)))
    assertFalse(filter.matches(dividend, setOf(dividend.id, moved.id)))
  }

  @Test
  fun activeCountCountsSelectedIds() {
    val filter =
        TransactionFilter(
            type = "transfer",
            institutionIds = setOf(INST_A, INST_B),
            instrumentIds = setOf(FUND, GROWTH),
        )

    assertEquals(5, filter.activeCount)
    assertFalse(filter.isEmpty)
  }
}
