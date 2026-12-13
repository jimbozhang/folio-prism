package com.jimbozhang.folioprism.domain.calc

import com.jimbozhang.folioprism.domain.CASH_CNH
import com.jimbozhang.folioprism.domain.CASH_CNY
import com.jimbozhang.folioprism.domain.CASH_USD
import com.jimbozhang.folioprism.domain.FUND
import com.jimbozhang.folioprism.domain.INST_A
import com.jimbozhang.folioprism.domain.INST_B
import com.jimbozhang.folioprism.domain.US_EQ
import com.jimbozhang.folioprism.domain.cashInstrument
import com.jimbozhang.folioprism.domain.model.CategoryIds
import com.jimbozhang.folioprism.domain.portfolio
import com.jimbozhang.folioprism.domain.quotedInstrument
import com.jimbozhang.folioprism.domain.ref
import com.jimbozhang.folioprism.domain.transfer
import org.junit.Assert.assertEquals
import org.junit.Test

class TransferDisplayTest {

  private val fund = quotedInstrument(FUND, CategoryIds.GROWTH, code = "008163")
  private val usEquity =
      quotedInstrument(US_EQ, CategoryIds.US_EQUITY, currency = "USD", code = "VOO")
  private val moneyFund = quotedInstrument("ins_money_fund", CategoryIds.CASH, code = "000015")

  private val data =
      portfolio(
          instruments =
              listOf(
                  cashInstrument(CASH_CNY, "CNY"),
                  cashInstrument(CASH_USD, "USD"),
                  cashInstrument(CASH_CNH, "CNH"),
                  fund,
                  usEquity,
                  moneyFund,
              )
      )

  private fun label(
      from: com.jimbozhang.folioprism.domain.model.PositionRef,
      to: com.jimbozhang.folioprism.domain.model.PositionRef,
  ) = TransferDisplay.label(data, transfer(from, to, "100", "100"))

  @Test
  fun cashToAssetIsBuy() {
    assertEquals(TransferDisplay.BUY, label(ref(INST_A, CASH_CNY), ref(INST_A, FUND)))
  }

  @Test
  fun assetToCashIsSell() {
    assertEquals(TransferDisplay.SELL, label(ref(INST_A, FUND), ref(INST_A, CASH_CNY)))
  }

  @Test
  fun assetToAssetIsRebalance() {
    assertEquals(TransferDisplay.REBALANCE, label(ref(INST_A, FUND), ref(INST_A, US_EQ)))
  }

  @Test
  fun sameCurrencyCashMoveIsCashTransfer() {
    assertEquals(
        TransferDisplay.CASH_MOVE,
        label(ref(INST_A, CASH_CNY), ref(INST_B, CASH_CNY)),
    )
  }

  @Test
  fun cnyAndCnhCountAsOneCurrency() {
    assertEquals(TransferDisplay.CASH_MOVE, label(ref(INST_A, CASH_CNY), ref(INST_A, CASH_CNH)))
  }

  @Test
  fun differentCurrencyCashMoveIsFxSwap() {
    assertEquals(TransferDisplay.FX_SWAP, label(ref(INST_A, CASH_CNY), ref(INST_A, CASH_USD)))
  }

  @Test
  fun moneyFundCountsAsCash() {
    assertEquals(
        TransferDisplay.CASH_MOVE,
        label(ref(INST_A, CASH_CNY), ref(INST_A, "ins_money_fund")),
    )
    assertEquals(TransferDisplay.BUY, label(ref(INST_A, "ins_money_fund"), ref(INST_A, FUND)))
  }

  @Test
  fun sameInstrumentBetweenInstitutionsIsPlainTransfer() {
    assertEquals(TransferDisplay.TRANSFER, label(ref(INST_A, FUND), ref(INST_B, FUND)))
  }

  @Test
  fun unresolvedInstrumentFallsBackToPlainTransfer() {
    assertEquals(
        TransferDisplay.TRANSFER,
        label(ref(INST_A, CASH_CNY), ref(INST_A, "ins_missing")),
    )
  }
}
