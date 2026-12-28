package com.jimbozhang.folioprism.domain.history

import com.jimbozhang.folioprism.domain.calc.PositionKey
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.serialization.Serializable

/**
 * The maintained price history of one instrument. [auto] holds daily closes fetched from the
 * source, [manual] holds user-entered closes. The series is maintained across app starts: it covers
 * every holding window of the instrument from opening to closing (or up to today while still held),
 * so charts read from it instead of triggering fetches.
 */
@Serializable
data class PriceSeries(
    val auto: Map<String, String> = emptyMap(),
    val manual: Map<String, String> = emptyMap(),
    val lastAutoFetchAt: String? = null,
    val source: String? = null,
    /**
     * Epoch millis until which this series must not be re-fetched, armed by consecutive fetch
     * failures or by fetches that succeeded but could not cover the instrument's holding windows
     * (e.g. a delisted instrument). The window doubles with each consecutive failure, capped, so a
     * failing or incomplete source is probed at most once every few weeks instead of on every app
     * start. Null: no retry record.
     */
    val retryUntilMs: String? = null,
    /**
     * Epoch millis of the last failed fetch, persisted so the failure is not forgotten on restart
     * (the in-memory backoff alone is wiped on every start). Null: no recorded failure.
     */
    val lastFailedAtMs: String? = null,
    /**
     * The route label of the history source that armed [retryUntilMs]. A record armed under a
     * different route — e.g. by the old tencent routing before bond-category codes moved to
     * eastmoney — must not suppress a fetch that now goes elsewhere, so a mismatched label makes
     * the window stale and it is ignored (and re-armed with the current label on the next failure).
     * Null on records written by older app versions: such windows are treated as stale once, then
     * replaced by a labelled record.
     */
    val failedSource: String? = null,
    /**
     * Short reason for the failure that armed [lastFailedAtMs]: the exception message, or a note
     * that the source answered but still could not cover the windows. Persisted so a failure on the
     * device can be read from the stored history without logcat. Null: no recorded failure.
     */
    val failedReason: String? = null,
)

/** The whole maintained price history file, keyed by instrument id. */
@Serializable
data class PriceHistoryData(
    val schemaVersion: Int = 1,
    val updatedAt: String = "",
    val quotes: Map<String, PriceSeries> = emptyMap(),
)

data class DailyPortfolioValue(
    val date: LocalDate,
    /** Null when any held position could not be priced on this day. */
    val totalCny: BigDecimal?,
    /** Null when any position in that category could not be priced. */
    val categoryValues: Map<String, BigDecimal?>,
    /** Value of each position this day. Null when a nonzero position could not be priced. */
    val positionValues: Map<PositionKey, BigDecimal?> = emptyMap(),
    val incomplete: Boolean,
)

/**
 * Non-market value changes of one day, split by category.
 *
 * [externalByCategory] is money entering or leaving the portfolio from the outside (deposits,
 * withdrawals, openings, adjustments); [internalByCategory] is movement between categories
 * (transfers, dividends into cash, expenses paid from another category). Internal entries sum to
 * zero across categories.
 */
data class DailyFlow(
    val date: LocalDate,
    val externalByCategory: Map<String, BigDecimal> = emptyMap(),
    val internalByCategory: Map<String, BigDecimal> = emptyMap(),
    /**
     * Per-position non-market movement of the day: anything in or out of that position. Unlike the
     * category maps, same-category transfers count too, since every movement into or out of a
     * position is a flow for that position's curve.
     */
    val positionFlows: Map<PositionKey, BigDecimal> = emptyMap(),
    /**
     * Gross inflow of the day per category (all sources), and the gross external inflow of the
     * whole portfolio. The flow-adjusted curve divides the day's market move by the day's opening
     * capital — the previous value plus this inflow — so a day that pushes money through a
     * near-empty balance does not explode into a huge fake return.
     */
    val categoryInflows: Map<String, BigDecimal> = emptyMap(),
    val positionInflows: Map<PositionKey, BigDecimal> = emptyMap(),
    val totalInflow: BigDecimal = BigDecimal.ZERO,
    /**
     * The dividend part of the day's flows, positive = toward the category (or position).
     * [dividendByCategory] is the dividend subset of [internalByCategory] for cross-category
     * dividends, plus the outflow leg of income withdrawn straight out — that leg rides in
     * [externalByCategory] since the money leaves the portfolio; [dividendByPosition] is the
     * dividend subset of [positionFlows]. The chart's "exclude dividends" marker mode subtracts
     * these legs, and also the part of the day's outflow that is a dividend transferred straight
     * back out, so dividend pass-through days stay unmarked.
     */
    val dividendByCategory: Map<String, BigDecimal> = emptyMap(),
    val dividendByPosition: Map<PositionKey, BigDecimal> = emptyMap(),
    /**
     * Dividend income withdrawn straight to an external account on this day, positive = amount
     * withdrawn. The withdrawal itself rides in [externalByCategory] as an outflow; this total lets
     * the chart's "exclude dividends" marker mode treat that outflow as dividend money leaving
     * rather than capital, so the day stays unmarked.
     */
    val withdrawnOutflow: BigDecimal = BigDecimal.ZERO,
) {
  /** Net flow of one category, positive = into the category. */
  fun netFor(categoryId: String): BigDecimal =
      (externalByCategory[categoryId] ?: BigDecimal.ZERO) +
          (internalByCategory[categoryId] ?: BigDecimal.ZERO)

  /** Net external flow of the whole portfolio; internal movement cancels out. */
  val netTotal: BigDecimal
    get() = externalByCategory.values.fold(BigDecimal.ZERO, BigDecimal::add)
}

data class CategoryPnl(
    val categoryId: String,
    val categoryName: String,
    val pnlCny: BigDecimal?,
    val incomplete: Boolean,
)

/**
 * P&L of a single instrument over the range, used to drill into a category's P&L. [pnlCny] = end
 * value − start value − instrument flows − embedded transfer losses attributed to the instrument,
 * so the P&Ls of a category's instruments sum to the category P&L (except for cross-category
 * expenses, which keep the category-level attribution convention).
 */
data class InstrumentPnl(
    val categoryId: String,
    val instrumentId: String,
    val name: String,
    val code: String,
    val startValue: BigDecimal?,
    val pnlCny: BigDecimal?,
    val incomplete: Boolean,
    /** True when the instrument is a cash kind. */
    val isCash: Boolean = false,
)

data class HistoryResult(
    val from: LocalDate,
    val to: LocalDate,
    val curve: List<DailyPortfolioValue>,
    val categoryPnl: List<CategoryPnl>,
    /** Per-instrument P&L for the range, grouped by [InstrumentPnl.categoryId]. */
    val instrumentPnl: List<InstrumentPnl> = emptyList(),
    val logs: List<String>,
    /** Days with non-market value changes, for the flow markers on the curve. */
    val dailyFlows: List<DailyFlow> = emptyList(),
    /**
     * The same curve restated so that capital flows no longer move it: each day's market return is
     * applied to the previous adjusted value, so the line only rises and falls with prices,
     * dividends and fees.
     */
    val adjustedCurve: List<DailyPortfolioValue> = emptyList(),
)
