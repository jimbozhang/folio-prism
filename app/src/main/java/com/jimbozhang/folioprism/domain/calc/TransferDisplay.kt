package com.jimbozhang.folioprism.domain.calc

import com.jimbozhang.folioprism.domain.model.CategoryIds
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.domain.model.TransferEvent
import com.jimbozhang.folioprism.domain.model.category
import com.jimbozhang.folioprism.domain.model.instrument

/**
 * Smart display labels for transfers in the transaction list. The event stays a plain transfer in
 * the data; this only names it the way the list reads.
 *
 * Classification follows asset categories, so instruments that sit in the cash category (money
 * funds, ...) count as cash.
 */
object TransferDisplay {
  const val BUY = "买入"
  const val SELL = "卖出"
  const val REBALANCE = "调仓"
  const val CASH_MOVE = "现金转账"
  const val FX_SWAP = "换汇"
  /** Fallback: a leg that cannot be resolved, or the same instrument moved between institutions. */
  const val TRANSFER = "转账"

  fun label(data: PortfolioData, event: TransferEvent): String {
    val from = data.instrument(event.from.instrumentId) ?: return TRANSFER
    val to = data.instrument(event.to.instrumentId) ?: return TRANSFER
    val fromCash = isCashCategory(data, from.categoryId)
    val toCash = isCashCategory(data, to.categoryId)
    // Moving the same instrument between institutions is an account move, not a trade.
    if (from.id == to.id && !fromCash) return TRANSFER
    return when {
      fromCash && toCash -> if (sameCurrency(from.currency, to.currency)) CASH_MOVE else FX_SWAP
      fromCash -> BUY
      toCash -> SELL
      else -> REBALANCE
    }
  }

  private fun isCashCategory(data: PortfolioData, categoryId: String): Boolean =
      data.category(categoryId)?.id == CategoryIds.CASH

  /** CNY and CNH count as one currency, as elsewhere in the app. */
  private fun sameCurrency(first: String, second: String): Boolean {
    val a = first.uppercase()
    val b = second.uppercase()
    return a == b || (a in CNY_LIKE && b in CNY_LIKE)
  }

  private val CNY_LIKE = setOf("CNY", "CNH")
}
