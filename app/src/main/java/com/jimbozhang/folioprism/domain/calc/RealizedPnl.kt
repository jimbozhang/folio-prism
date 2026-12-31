package com.jimbozhang.folioprism.domain.calc

import com.jimbozhang.folioprism.domain.model.AdjustmentEvent
import com.jimbozhang.folioprism.domain.model.CategoryIds
import com.jimbozhang.folioprism.domain.model.ExpenseEvent
import com.jimbozhang.folioprism.domain.model.ExternalDirection
import com.jimbozhang.folioprism.domain.model.ExternalEvent
import com.jimbozhang.folioprism.domain.model.IncomeEvent
import com.jimbozhang.folioprism.domain.model.Instrument
import com.jimbozhang.folioprism.domain.model.InstrumentKind
import com.jimbozhang.folioprism.domain.model.OpeningEvent
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.domain.model.PositionRef
import com.jimbozhang.folioprism.domain.model.TransferEvent
import com.jimbozhang.folioprism.domain.model.category
import com.jimbozhang.folioprism.domain.model.categoryOf
import com.jimbozhang.folioprism.domain.model.instrument
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Realized profit or loss booked by one transfer's out leg: the proceeds of the disposed quantity
 * minus its average acquisition cost. [pct] is [amount] over [cost] as a fraction (0.12 = +12%),
 * null when the disposed cost is unknown or zero.
 */
data class RealizedPnl(val amount: BigDecimal, val cost: BigDecimal, val pct: BigDecimal?)

/**
 * Replays the ledger with a moving average cost book (quantity plus acquisition cost per position)
 * and reports the realized P&L of every transfer whose out leg is an asset rather than cash and
 * whose legs sit in different categories: a move inside one category (e.g. dividend fund to
 * dividend fund, or the same fund between accounts) keeps the owner's exposure in the same bucket,
 * so it is a rebalance rather than a profit-taking and books nothing.
 *
 * Cost rules per event kind, mirroring [EventReplay] so the book stays consistent with the
 * quantities:
 * - opening: cost is the recorded amount, else quantity x price;
 * - transfer out leg (asset): removes cost proportionally to the disposed quantity and books
 *   `quantity x price - removed cost` as realized when the out leg carries a price;
 * - transfer in leg (asset): adds `quantity x (toPrice ?: fromPrice)`;
 * - income/external/expense/adjustment: cost follows the quantity delta, using the recorded price
 *   when the delta is an increase, and the proportional removal otherwise. Cash legs only move
 *   quantity; their cost is meaningless.
 */
object RealizedPnlCalculator {

  /** Precision for proportional cost removals; amounts keep their natural scale. */
  private const val COST_SCALE = 8

  private class CostLot {
    var quantity: BigDecimal = BigDecimal.ZERO
    var cost: BigDecimal = BigDecimal.ZERO
  }

  fun compute(data: PortfolioData): Map<String, RealizedPnl> {
    val realized = mutableMapOf<String, RealizedPnl>()
    val book = mutableMapOf<PositionKey, CostLot>()

    fun lot(ref: PositionRef): CostLot =
        book.getOrPut(PositionKey(ref.institutionId, ref.instrumentId)) { CostLot() }

    data.events.sortedWith(eventComparator()).forEach { event ->
      when (event) {
        is OpeningEvent -> {
          val quantity = event.quantity ?: event.amount ?: BigDecimal.ZERO
          val lot = lot(event.position)
          lot.quantity = lot.quantity.add(quantity)
          if (isAsset(data, event.position)) {
            val cost =
                event.amount
                    ?: event.price?.multiply(event.quantity ?: BigDecimal.ZERO)
                    ?: BigDecimal.ZERO
            lot.cost = lot.cost.add(cost)
          }
        }

        is TransferEvent -> {
          applyOutLeg(data, event, ::lot, realized)
          applyInLeg(data, event, ::lot)
          val feePosition = event.feePosition
          val feeAmount = event.feeAmount
          if (feePosition != null && feeAmount != null) {
            val feeLot = lot(feePosition)
            feeLot.quantity = feeLot.quantity.subtract(feeAmount)
          }
        }

        is IncomeEvent -> {
          val destination = event.destination
          if (destination != null) {
            val lot = lot(destination)
            lot.quantity = lot.quantity.add(event.amount)
            if (isAsset(data, destination)) {
              lot.cost = lot.cost.add(event.amount)
            }
          }
        }

        is ExpenseEvent -> {
          val position = event.position
          if (position != null) {
            val lot = lot(position)
            val before = lot.quantity
            lot.quantity = lot.quantity.subtract(event.amount)
            if (isAsset(data, position)) {
              lot.cost = lot.cost.subtract(proportionalCost(lot, before, event.amount))
            }
          }
        }

        is ExternalEvent -> {
          val lot = lot(event.position)
          val delta =
              if (event.direction == ExternalDirection.IN) event.amount else event.amount.negate()
          val before = lot.quantity
          lot.quantity = lot.quantity.add(delta)
          if (isAsset(data, event.position)) {
            lot.cost =
                if (delta.signum() > 0) {
                  lot.cost.add(delta)
                } else {
                  lot.cost.subtract(proportionalCost(lot, before, delta.negate()))
                }
          }
        }

        is AdjustmentEvent -> {
          val delta = event.deltaQuantity ?: event.deltaAmount
          if (delta != null) {
            val lot = lot(event.position)
            val before = lot.quantity
            lot.quantity = lot.quantity.add(delta)
            if (isAsset(data, event.position)) {
              val price = event.price
              lot.cost =
                  when {
                    delta.signum() > 0 && price != null -> lot.cost.add(delta.multiply(price))
                    delta.signum() < 0 ->
                        lot.cost.subtract(proportionalCost(lot, before, delta.negate()))
                    else -> lot.cost
                  }
            }
          }
        }
      }
    }
    return realized
  }

  /**
   * Removes the disposed quantity from the out leg's cost book and records the realized P&L when
   * the leg is an asset carrying a price and the transfer leaves its category.
   */
  private fun applyOutLeg(
      data: PortfolioData,
      event: TransferEvent,
      lot: (PositionRef) -> CostLot,
      realized: MutableMap<String, RealizedPnl>,
  ) {
    val outLot = lot(event.from)
    val before = outLot.quantity
    val removed =
        if (isAsset(data, event.from)) proportionalCost(outLot, before, event.fromQuantity)
        else BigDecimal.ZERO
    outLot.quantity = before.subtract(event.fromQuantity)
    outLot.cost = outLot.cost.subtract(removed)

    val price = event.fromPrice ?: return
    if (!isAsset(data, event.from)) return
    // Same-category move (dividend fund to dividend fund, or the same fund
    // between accounts): the exposure stays in one bucket, so this is a
    // rebalance rather than a profit-taking. The cost book still moves; only
    // the realized entry is skipped.
    val fromCategory = data.categoryOf(event.from.instrumentId)
    val toCategory = data.categoryOf(event.to.instrumentId)
    if (fromCategory != null && fromCategory.id == toCategory?.id) return
    val proceeds = event.fromQuantity.multiply(price)
    val amount = proceeds.subtract(removed)
    val pct =
        if (removed.signum() > 0) {
          amount.divide(removed, COST_SCALE, RoundingMode.HALF_UP)
        } else {
          null
        }
    realized[event.id] = RealizedPnl(amount = amount, cost = removed, pct = pct)
  }

  private fun applyInLeg(data: PortfolioData, event: TransferEvent, lot: (PositionRef) -> CostLot) {
    val inLot = lot(event.to)
    inLot.quantity = inLot.quantity.add(event.toQuantity)
    if (isAsset(data, event.to)) {
      // An account move may leave the in price empty; the out price is the best basis.
      val unitPrice = event.toPrice ?: event.fromPrice ?: BigDecimal.ZERO
      inLot.cost = inLot.cost.add(event.toQuantity.multiply(unitPrice))
    }
  }

  /**
   * Cost removed when [removedQuantity] leaves a lot that held [before]: proportional to the
   * quantity share. A lot at or below zero holds no trackable cost.
   */
  private fun proportionalCost(
      lot: CostLot,
      before: BigDecimal,
      removedQuantity: BigDecimal,
  ): BigDecimal {
    if (before.signum() <= 0 || removedQuantity.signum() <= 0) return BigDecimal.ZERO
    val share = removedQuantity.min(before).divide(before, COST_SCALE, RoundingMode.HALF_UP)
    return lot.cost.multiply(share)
  }

  /**
   * Asset vs cash for cost tracking: a quoted instrument outside the cash category. Category-based,
   * so money-market funds sitting in the cash category count as cash, as in [TransferDisplay].
   */
  private fun isAsset(data: PortfolioData, ref: PositionRef): Boolean {
    val instrument: Instrument = data.instrument(ref.instrumentId) ?: return false
    if (instrument.kind == InstrumentKind.CASH) return false
    return data.category(instrument.categoryId)?.id != CategoryIds.CASH
  }
}
