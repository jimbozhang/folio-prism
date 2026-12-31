package com.jimbozhang.folioprism.ui.transactions

import com.jimbozhang.folioprism.domain.model.AdjustmentEvent
import com.jimbozhang.folioprism.domain.model.Event
import com.jimbozhang.folioprism.domain.model.ExpenseEvent
import com.jimbozhang.folioprism.domain.model.ExternalEvent
import com.jimbozhang.folioprism.domain.model.IncomeEvent
import com.jimbozhang.folioprism.domain.model.IncomeKind
import com.jimbozhang.folioprism.domain.model.OpeningEvent
import com.jimbozhang.folioprism.domain.model.PositionRef
import com.jimbozhang.folioprism.domain.model.TransferEvent
import com.jimbozhang.folioprism.domain.model.positionRefs

// The filter splits income into its two kinds; the event editor keeps a
// single income type and lets the user pick the kind there. "realized" is not an event type:
// it targets transfers whose out leg booked a realized P&L.
internal val eventTypeFilterOptions =
    listOf(
        "transfer" to "转账",
        "realized" to "止盈",
        "interest" to "利息",
        "dividend" to "分红",
        "external" to "外部",
        "expense" to "损耗",
        "opening" to "期初",
        "adjustment" to "调整",
    )

/**
 * Filter applied to the transaction list. Type is single-choice; institution and instrument are
 * multi-choice (an empty set means "all"). A position matches when its institution is among the
 * selected ones AND its instrument is among the selected ones, on the SAME position reference, so a
 * transfer whose two legs touch different positions is not matched by a combination that no single
 * leg satisfies.
 */
internal data class TransactionFilter(
    val type: String? = null,
    val institutionIds: Set<String> = emptySet(),
    val instrumentIds: Set<String> = emptySet(),
) {
  val activeCount: Int
    get() = (if (type != null) 1 else 0) + institutionIds.size + instrumentIds.size

  val isEmpty: Boolean
    get() = activeCount == 0

  /**
   * [realizedEventIds] carries the ids of events with a booked realized P&L, needed only by the
   * "realized" type filter.
   */
  fun matches(event: Event, realizedEventIds: Set<String> = emptySet()): Boolean {
    if (type != null && !typeMatches(event, type, realizedEventIds)) return false
    if (institutionIds.isEmpty() && instrumentIds.isEmpty()) return true
    return event.filterRefs().any { ref ->
      (institutionIds.isEmpty() || ref.institutionId in institutionIds) &&
          (instrumentIds.isEmpty() || ref.instrumentId in instrumentIds)
    }
  }
}

/**
 * Positions an event touches for filtering purposes. Unlike the referential check, a transfer's
 * separately paid fee is included: that cash account took part in the event even though it is not
 * one of the two legs.
 */
private fun Event.filterRefs(): List<PositionRef> =
    when (this) {
      is TransferEvent -> feePosition?.let { positionRefs() + it } ?: positionRefs()
      else -> positionRefs()
    }

internal fun Event.typeKey(): String =
    when (this) {
      is TransferEvent -> "transfer"
      is IncomeEvent -> "income"
      is ExternalEvent -> "external"
      is ExpenseEvent -> "expense"
      is OpeningEvent -> "opening"
      is AdjustmentEvent -> "adjustment"
    }

/**
 * Type filter matching. Besides the event types, the filter offers "interest" and "dividend", which
 * target a single income kind, and "realized", which targets transfers with a booked realized P&L.
 */
private fun typeMatches(event: Event, type: String, realizedEventIds: Set<String>): Boolean =
    when (type) {
      "interest" -> event is IncomeEvent && event.kind == IncomeKind.INTEREST
      "dividend" -> event is IncomeEvent && event.kind == IncomeKind.DIVIDEND
      "realized" -> event is TransferEvent && event.id in realizedEventIds
      else -> event.typeKey() == type
    }
