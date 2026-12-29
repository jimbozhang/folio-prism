package com.jimbozhang.folioprism.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CurrencyExchange
import androidx.compose.material.icons.outlined.Diamond
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.SatelliteAlt
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Wallet
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.jimbozhang.folioprism.data.price.LivePriceProvider
import com.jimbozhang.folioprism.domain.calc.DividendRecord
import com.jimbozhang.folioprism.domain.calc.DividendStats
import com.jimbozhang.folioprism.domain.calc.DividendStatsCalculator
import com.jimbozhang.folioprism.domain.calc.EventReplay
import com.jimbozhang.folioprism.domain.calc.PortfolioSnapshot
import com.jimbozhang.folioprism.domain.calc.PositionKey
import com.jimbozhang.folioprism.domain.calc.RealizedInstrument
import com.jimbozhang.folioprism.domain.calc.RealizedPnlCalculator
import com.jimbozhang.folioprism.domain.calc.RealizedRecord
import com.jimbozhang.folioprism.domain.calc.RealizedStats
import com.jimbozhang.folioprism.domain.calc.RealizedStatsCalculator
import com.jimbozhang.folioprism.domain.calc.RebalanceCategoryFlow
import com.jimbozhang.folioprism.domain.calc.RebalanceDirection
import com.jimbozhang.folioprism.domain.calc.RebalancePair
import com.jimbozhang.folioprism.domain.calc.RebalanceRecord
import com.jimbozhang.folioprism.domain.calc.RebalanceStats
import com.jimbozhang.folioprism.domain.calc.RebalanceStatsCalculator
import com.jimbozhang.folioprism.domain.calc.SnapshotCalculator
import com.jimbozhang.folioprism.domain.calc.localDate
import com.jimbozhang.folioprism.domain.calc.parseEventTime
import com.jimbozhang.folioprism.domain.history.CategoryPnl
import com.jimbozhang.folioprism.domain.history.DailyFlow
import com.jimbozhang.folioprism.domain.history.DailyPortfolioValue
import com.jimbozhang.folioprism.domain.history.DateRange
import com.jimbozhang.folioprism.domain.history.HistoryResult
import com.jimbozhang.folioprism.domain.history.InstrumentPnl
import com.jimbozhang.folioprism.domain.model.AdjustmentEvent
import com.jimbozhang.folioprism.domain.model.Category
import com.jimbozhang.folioprism.domain.model.CategoryIds
import com.jimbozhang.folioprism.domain.model.Event
import com.jimbozhang.folioprism.domain.model.ExpenseEvent
import com.jimbozhang.folioprism.domain.model.ExternalClassification
import com.jimbozhang.folioprism.domain.model.ExternalDirection
import com.jimbozhang.folioprism.domain.model.ExternalEvent
import com.jimbozhang.folioprism.domain.model.IncomeEvent
import com.jimbozhang.folioprism.domain.model.Instrument
import com.jimbozhang.folioprism.domain.model.InstrumentKind
import com.jimbozhang.folioprism.domain.model.OpeningEvent
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.domain.model.PositionRef
import com.jimbozhang.folioprism.domain.model.TransferEvent
import com.jimbozhang.folioprism.domain.model.instrument
import com.jimbozhang.folioprism.domain.money.toCnyAmount
import com.jimbozhang.folioprism.domain.money.toMoneyAmount
import com.jimbozhang.folioprism.domain.quote.QuoteSnapshot
import com.jimbozhang.folioprism.ui.HistoryUiState
import com.jimbozhang.folioprism.ui.components.DateRangePickerDialog
import com.jimbozhang.folioprism.ui.components.FolioModeChip
import com.jimbozhang.folioprism.ui.components.FolioSwitch
import com.jimbozhang.folioprism.ui.components.HoldingRow
import com.jimbozhang.folioprism.ui.components.RangeArrowButton
import com.jimbozhang.folioprism.ui.components.formatCashCny
import com.jimbozhang.folioprism.ui.components.formatCashNative
import com.jimbozhang.folioprism.ui.components.formatCny
import com.jimbozhang.folioprism.ui.components.formatCnyCompact
import com.jimbozhang.folioprism.ui.components.formatNative
import com.jimbozhang.folioprism.ui.components.formatPercent
import com.jimbozhang.folioprism.ui.components.formatPercentSigned
import com.jimbozhang.folioprism.ui.components.formatQuantity
import com.jimbozhang.folioprism.ui.theme.FolioBackground
import com.jimbozhang.folioprism.ui.theme.FolioBlue
import com.jimbozhang.folioprism.ui.theme.FolioCoral
import com.jimbozhang.folioprism.ui.theme.FolioDivider
import com.jimbozhang.folioprism.ui.theme.FolioGold
import com.jimbozhang.folioprism.ui.theme.FolioGreen
import com.jimbozhang.folioprism.ui.theme.FolioInk
import com.jimbozhang.folioprism.ui.theme.FolioMuted
import com.jimbozhang.folioprism.ui.transactions.EventDetailDialog
import com.jimbozhang.folioprism.ui.transactions.EventEditorDialog
import com.jimbozhang.folioprism.ui.transactions.linkedIdsToRemove
import com.jimbozhang.folioprism.ui.transactions.realizedColor
import com.jimbozhang.folioprism.ui.transactions.realizedPnlText
import com.jimbozhang.folioprism.ui.transactions.shortPosition
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class ChartType(
    val label: String,
    val icon: ImageVector,
    val needsHistory: Boolean,
    val usesRange: Boolean,
) {
  ASSETS("资产走势", Icons.AutoMirrored.Outlined.ShowChart, needsHistory = true, usesRange = true),
  CATEGORY_PNL("类别盈亏", Icons.Outlined.PieChart, needsHistory = true, usesRange = true),
  REBALANCE("调仓统计", Icons.Outlined.SwapVert, needsHistory = false, usesRange = true),
  DIVIDENDS("分红统计", Icons.Outlined.Wallet, needsHistory = false, usesRange = true),
  REALIZED("止盈统计", Icons.Outlined.Payments, needsHistory = false, usesRange = true),
  INSTITUTIONS("机构分布", Icons.Outlined.AccountBalance, needsHistory = false, usesRange = false),
  CURRENCIES("币种分布", Icons.Outlined.CurrencyExchange, needsHistory = false, usesRange = false),
  FLOWS("投入取出", Icons.Outlined.Savings, needsHistory = false, usesRange = true),
}

/**
 * The range a chart opens with: the user's default start date from the settings when set, otherwise
 * category P&L starts from the first day of the current month and all other charts from the first
 * day of the current year.
 */
private fun ChartType.defaultRange(today: LocalDate, defaultFrom: LocalDate?): DateRange =
    when {
      defaultFrom != null -> DateRange(defaultFrom, today)
      this == ChartType.CATEGORY_PNL -> DateRange.monthToDate(today)
      else -> DateRange.yearToDate(today)
    }

/** Every position an event touches, across event kinds. */
private fun Event.positions(): List<PositionRef> =
    when (this) {
      is TransferEvent -> listOfNotNull(from, to, feePosition)
      is IncomeEvent -> listOfNotNull(destination, source)
      is ExpenseEvent -> listOfNotNull(position)
      is ExternalEvent -> listOf(position)
      is OpeningEvent -> listOf(position)
      is AdjustmentEvent -> listOf(position)
    }

/** Whether any position the event touches belongs to [categoryId]. */
private fun Event.touchesCategory(categoryId: String, data: PortfolioData): Boolean =
    positions().any { data.instrument(it.instrumentId)?.categoryId == categoryId }

private data class MonthFlow(
    val month: YearMonth,
    val inflow: BigDecimal,
    val outflow: BigDecimal,
    /** Every flow record in this month; drives the drill-down card. */
    val records: List<FlowRecord> = emptyList(),
)

/**
 * One line of the 投入取出 drill-down: an external deposit/withdrawal event, or a synthesized outflow
 * for income that was withdrawn immediately (single-record form, no destination) so the withdrawal
 * still shows up in the chart.
 */
private data class FlowRecord(
    val date: LocalDate,
    val isIn: Boolean,
    val amount: BigDecimal,
    val currency: String,
    /** First line: the cash account, or the source of a withdrawn income. */
    val accountLine: String,
    /** Second line: direction · classification, plus the external label when set. */
    val contextLine: String,
    val note: String = "",
    /** The event this record was built from; opens the event detail dialog. */
    val eventId: String = "",
)

private data class DistributionRowData(
    val id: String,
    val name: String,
    val value: BigDecimal,
    val color: Color,
)

private data class InstitutionHolding(
    val name: String,
    val quantity: BigDecimal,
    val unit: String,
    val valueCny: BigDecimal?,
    val isCash: Boolean,
    /**
     * Custody institution display name, shown when the group itself is not a custody institution.
     */
    val custody: String? = null,
)

private val dateRangeSaver =
    listSaver<DateRange, Long>(
        save = { listOf(it.from.toEpochDay(), it.to.toEpochDay()) },
        restore = { DateRange(LocalDate.ofEpochDay(it[0]), LocalDate.ofEpochDay(it[1])) },
    )

private val localDateSaver =
    Saver<LocalDate?, String>(
        save = { it?.toString() ?: "" },
        restore = { if (it.isEmpty()) null else LocalDate.parse(it) },
    )

/** Survives the merge of the old CATEGORY_ASSETS tab into ASSETS. */
private val chartTypeSaver =
    Saver<ChartType, String>(
        save = { it.name },
        restore = { name ->
          // Unrecognized names (including the legacy CATEGORY_ASSETS tab) fall
          // back to the default chart.
          ChartType.entries.firstOrNull { it.name == name } ?: ChartType.ASSETS
        },
    )

@Composable
fun ChartsScreen(
    data: PortfolioData,
    quotes: QuoteSnapshot,
    historyState: HistoryUiState,
    onLoadHistory: (LocalDate, LocalDate) -> Unit,
    onSetMergeRelays: (Boolean) -> Unit,
    onUpdateData: ((PortfolioData) -> PortfolioData) -> Unit,
    contentPadding: PaddingValues,
) {
  val positions = remember(data) { EventReplay.replay(data.events) }
  val snapshot =
      remember(data, positions, quotes) {
        SnapshotCalculator.build(data, positions, LivePriceProvider(quotes), LocalDate.now())
      }
  val today = LocalDate.now()
  val earliestEvent = remember(data.events) { data.events.minOfOrNull { it.localDate() } }
  val earliestOpening =
      remember(data.events) {
        data.events.filterIsInstance<OpeningEvent>().minOfOrNull { it.localDate() }
      }

  var chart by rememberSaveable(stateSaver = chartTypeSaver) { mutableStateOf(ChartType.ASSETS) }
  // The user's default start date from the settings; a missing or malformed value keeps the
  // built-in defaults.
  val defaultFrom =
      remember(data.settings.charts) {
        data.settings.charts.defaultFrom?.let { s ->
          runCatching { LocalDate.parse(s) }.getOrNull()
        }
      }
  var rawRange by
      rememberSaveable(stateSaver = dateRangeSaver) {
        mutableStateOf(chart.defaultRange(today, defaultFrom))
      }
  // Which default start date [rawRange] was derived from; null once the user picks a range
  // manually. When it holds an old settings value, the range still reflects the former
  // default and is re-derived from the current one when this page comes back.
  var rangeFromDefault by
      rememberSaveable(stateSaver = localDateSaver) { mutableStateOf(defaultFrom) }
  LaunchedEffect(Unit) {
    if (rangeFromDefault != null && rangeFromDefault != defaultFrom) {
      rawRange = chart.defaultRange(today, defaultFrom)
      rangeFromDefault = defaultFrom
    }
  }
  var showRangePicker by remember { mutableStateOf(false) }
  val orderedCategories =
      remember(data.settings.categories) { data.settings.categories.sortedBy { it.order } }
  // "" means the merged page shows the whole portfolio; otherwise the
  // selected category's own curve. A non-null [assetPosition] drills further
  // into one holding of that category. Holdings are per institution: the same
  // instrument at two institutions is two different assets.
  var assetScopeId by rememberSaveable { mutableStateOf("") }
  val selectedCategory = orderedCategories.firstOrNull { it.id == assetScopeId }
  var assetPosition by remember { mutableStateOf<PositionKey?>(null) }
  // Charts never show days before the displayed scope was opened: the total
  // view starts at the portfolio's earliest opening, a category view at that
  // category's own opening (falling back to its earliest event), a holding
  // view at the holding's earliest event.
  val scopeStart =
      remember(data, chart, assetScopeId, assetPosition, earliestOpening) {
        if (chart != ChartType.ASSETS || assetScopeId.isEmpty()) {
          earliestOpening
        } else {
          fun startOf(events: List<Event>): LocalDate? =
              events.filterIsInstance<OpeningEvent>().minOfOrNull { it.localDate() }
                  ?: events.minOfOrNull { it.localDate() }
          val categoryStart = startOf(data.events.filter { it.touchesCategory(assetScopeId, data) })
          val positionStart = assetPosition?.let { key ->
            startOf(
                data.events.filter { event ->
                  event.positions().any {
                    it.institutionId == key.institutionId && it.instrumentId == key.instrumentId
                  }
                }
            )
          }
          positionStart ?: categoryStart ?: earliestOpening
        }
      }
  val pickerEarliest = scopeStart ?: earliestEvent
  val range = rawRange.clampStart(scopeStart)

  val monthlyFlows =
      remember(data.events, range, quotes.fxRates) { monthlyFlows(data, quotes.fxRates, range) }
  val dividendStats =
      remember(data, quotes.fxRates, range) {
        DividendStatsCalculator.calculate(data, quotes.fxRates, range.from, range.to)
      }
  val rebalanceStats =
      remember(data, quotes.fxRates, range, data.settings.charts.mergeCashRelays) {
        RebalanceStatsCalculator.calculate(
            data,
            quotes.fxRates,
            range.from,
            range.to,
            mergeRelays = data.settings.charts.mergeCashRelays,
        )
      }
  val realizedPnl = remember(data.events) { RealizedPnlCalculator.compute(data) }
  val realizedStats =
      remember(data, realizedPnl, quotes.fxRates, range) {
        RealizedStatsCalculator.calculate(
            data,
            realizedPnl,
            quotes.fxRates,
            range.from,
            range.to,
        )
      }
  // Event detail/edit dialogs reached by tapping a realized record; the same
  // wiring the transactions page uses (delete removes linked events, save
  // replaces the edited one).
  var viewingEvent by remember { mutableStateOf<Event?>(null) }
  var showEventEditor by remember { mutableStateOf(false) }
  var editingEvent by remember { mutableStateOf<Event?>(null) }
  val dividendInstrumentColors =
      remember(data.instruments, data.settings.categories) {
        data.instruments.associate { ins ->
          val category = data.settings.categories.firstOrNull { it.id == ins.categoryId }
          ins.id to (category?.let(::categoryColor) ?: FolioGold)
        }
      }
  val institutionRows =
      remember(snapshot.brokerValues, data.institutions) { institutionRows(snapshot, data) }
  val institutionHoldings =
      remember(positions, snapshot.positionValues, data.instruments) {
        holdingsByInstitution(data, positions, snapshot.positionValues)
      }
  val instrumentInstitutionRows =
      remember(snapshot.positionValues, data.instruments) {
        instrumentInstitutionRows(snapshot.positionValues, data)
      }
  val instrumentInstitutionHoldings =
      remember(positions, snapshot.positionValues, data.instruments) {
        holdingsByInstrumentInstitution(data, positions, snapshot.positionValues)
      }
  val currencyRows = remember(snapshot.currencyValues) { currencyRows(snapshot) }

  val quotesFingerprint = remember(quotes) { quotesFingerprint(quotes) }
  var historyQuotesFingerprint by remember { mutableStateOf<String?>(null) }

  // The curve content for the current scope. While a new range loads, the
  // last rendered streams stay on screen instead of collapsing the page to a
  // loading card — a shrinking list would clamp the user's scroll position.
  val freshStreams =
      remember(historyState, range, selectedCategory?.id, assetPosition) {
        (historyState as? HistoryUiState.Ready)
            ?.takeIf { it.result.from == range.from && it.result.to == range.to }
            ?.let { scopeStreams(it.result, selectedCategory?.id, assetPosition) }
      }
  var lastStreams by remember { mutableStateOf<ScopeStreams?>(null) }
  if (freshStreams != null) {
    lastStreams = freshStreams
  }
  val streams = freshStreams ?: lastStreams
  val flowScopeId = assetPosition?.let(::positionFlowKey) ?: selectedCategory?.id

  LaunchedEffect(chart, range, data.events.size) {
    if (!chart.needsHistory) return@LaunchedEffect
    val ready = historyState as? HistoryUiState.Ready
    if (ready == null || ready.result.from != range.from || ready.result.to != range.to) {
      historyQuotesFingerprint = quotesFingerprint
      onLoadHistory(range.from, range.to)
    }
  }

  // After a quote refresh, if prices or FX rates changed since the displayed
  // result was built, rebuild it for the same range so the chart reflects the
  // new prices. No other setting (chart type, range, ...) is touched.
  LaunchedEffect(quotesFingerprint, chart) {
    if (quotesFingerprint == historyQuotesFingerprint) return@LaunchedEffect
    if (!chart.needsHistory) return@LaunchedEffect
    val ready = historyState as? HistoryUiState.Ready
    if (ready == null || ready.result.from != range.from || ready.result.to != range.to) {
      return@LaunchedEffect
    }
    historyQuotesFingerprint = quotesFingerprint
    onLoadHistory(range.from, range.to)
  }

  Column(modifier = Modifier.fillMaxSize().background(FolioBackground)) {
    ChartHeader(
        chart = chart,
        contentPadding = contentPadding,
        onSelected = { selected ->
          // Each chart carries its own default range. When the current
          // range is still the open chart's default (i.e. the user has
          // not customized it), adopt the selected chart's default;
          // otherwise keep the user's choice.
          if (rawRange == chart.defaultRange(today, defaultFrom)) {
            rawRange = selected.defaultRange(today, defaultFrom)
            rangeFromDefault = defaultFrom
          }
          chart = selected
        },
    )
    // A fresh scroll position per chart so a new page never opens halfway
    // down with its first card clipped. Nothing on this page scrolls by
    // itself: picking any scope inside the holdings tree keeps the current
    // scroll position, and the user moves the page themselves.
    val listState = remember(chart) { LazyListState() }
    // The day under the finger on the assets curve; the page header shows it
    // while the finger stays down and reverts to the live amount on lift.
    var chartProbe by remember { mutableStateOf<ChartProbe?>(null) }
    LaunchedEffect(chart, assetScopeId, range) {
      if (chartProbe != null) {
        chartProbe = null
      }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.weight(1f).fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      when (chart) {
        ChartType.ASSETS ->
            assetsContent(
                historyState = historyState,
                streams = streams,
                flowScopeId = flowScopeId,
                snapshot = snapshot,
                data = data,
                quotes = quotes,
                positions = positions,
                categoryId = selectedCategory?.id,
                position = assetPosition,
                // Re-tapping the highlighted row clears the selection back to
                // the whole portfolio, like the old ✕.
                onSelectCategory = { id ->
                  if (assetScopeId == id && assetPosition == null) {
                    assetScopeId = ""
                    assetPosition = null
                  } else {
                    assetScopeId = id
                    assetPosition = null
                  }
                },
                onSelectPosition = { key ->
                  if (assetPosition == key) {
                    assetScopeId = ""
                    assetPosition = null
                  } else {
                    assetPosition = key
                  }
                },
                probe = chartProbe,
                onProbe = { chartProbe = it },
                onRetry = { onLoadHistory(range.from, range.to) },
            )

        ChartType.CATEGORY_PNL ->
            categoryPnlContent(
                historyState = historyState,
                range = range,
                onRetry = { onLoadHistory(range.from, range.to) },
            )

        ChartType.FLOWS ->
            flowsContent(
                monthly = monthlyFlows,
                data = data,
                fxRates = quotes.fxRates,
                range = range,
                onViewRecord = { eventId ->
                  viewingEvent = data.events.firstOrNull { it.id == eventId }
                },
            )

        ChartType.REBALANCE ->
            rebalanceContent(
                stats = rebalanceStats,
                range = range,
                mergeRelays = data.settings.charts.mergeCashRelays,
                onSetMergeRelays = onSetMergeRelays,
                onViewRecord = { eventId ->
                  viewingEvent = data.events.firstOrNull { it.id == eventId }
                },
            )

        ChartType.DIVIDENDS ->
            dividendsContent(
                stats = dividendStats,
                range = range,
                instrumentColors = dividendInstrumentColors,
                onViewRecord = { eventId ->
                  viewingEvent = data.events.firstOrNull { it.id == eventId }
                },
            )

        ChartType.REALIZED ->
            realizedContent(
                stats = realizedStats,
                range = range,
                onViewRecord = { record ->
                  viewingEvent = data.events.firstOrNull { it.id == record.eventId }
                },
            )

        ChartType.INSTITUTIONS -> {
          distributionContent(
              title = "托管机构",
              rows = institutionRows,
              total = snapshot.totalValueCny,
              holdings = institutionHoldings,
              showHeader = true,
          )
          distributionContent(
              title = "发行机构",
              rows = instrumentInstitutionRows,
              total = snapshot.totalValueCny,
              holdings = instrumentInstitutionHoldings,
              showHeader = true,
          )
        }

        ChartType.CURRENCIES ->
            currencyDistributionContent(
                rows = currencyRows,
                total = snapshot.totalValueCny,
            )
      }
    }

    if (chart.usesRange) {
      ChartRangeBar(
          range = range,
          today = today,
          earliestStart = scopeStart,
          onShift = {
            rawRange = it
            rangeFromDefault = null
          },
          onPick = { showRangePicker = true },
      )
    }
  }

  if (showRangePicker) {
    DateRangePickerDialog(
        initial = range,
        today = today,
        earliest = pickerEarliest,
        onDismiss = { showRangePicker = false },
        onConfirm = {
          rawRange = it
          rangeFromDefault = null
          showRangePicker = false
        },
    )
  }

  viewingEvent?.let { event ->
    EventDetailDialog(
        data = data,
        event = event,
        realizedPnl = realizedPnl[event.id],
        onDismiss = { viewingEvent = null },
        onEdit = {
          viewingEvent = null
          editingEvent = event
          showEventEditor = true
        },
    )
  }

  if (showEventEditor) {
    EventEditorDialog(
        data = data,
        quotes = quotes,
        initial = editingEvent,
        onDismiss = { showEventEditor = false },
        onDelete =
            editingEvent?.let { event ->
              {
                val remove = linkedIdsToRemove(data, event)
                onUpdateData { current ->
                  current.copy(events = current.events.filterNot { it.id in remove })
                }
                showEventEditor = false
                editingEvent = null
              }
            },
        onSave = { newEvents ->
          val old = editingEvent
          onUpdateData { current ->
            var events = current.events
            if (old != null) {
              val remove = linkedIdsToRemove(current, old)
              events = events.filterNot { it.id in remove }
            }
            current.copy(events = events + newEvents)
          }
          showEventEditor = false
        },
    )
  }
}

private fun categoryColor(category: Category): Color =
    runCatching { Color(android.graphics.Color.parseColor(category.color)) }.getOrElse { FolioGold }

@Composable
private fun ChartHeader(
    chart: ChartType,
    contentPadding: PaddingValues,
    onSelected: (ChartType) -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }
  Box(
      modifier =
          Modifier.fillMaxWidth()
              .padding(
                  start = 16.dp,
                  end = 16.dp,
                  top = contentPadding.calculateTopPadding() + 14.dp,
                  bottom = 4.dp,
              )
  ) {
    Row(
        modifier =
            Modifier.clip(RoundedCornerShape(10.dp))
                .clickable { expanded = true }
                .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
          text = chart.label,
          style = MaterialTheme.typography.headlineSmall,
          color = FolioInk,
      )
      Spacer(modifier = Modifier.width(4.dp))
      Icon(
          imageVector = Icons.Outlined.ExpandMore,
          contentDescription = "切换图表",
          tint = FolioGold,
          modifier = Modifier.size(24.dp),
      )
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
      ChartType.entries.forEach { type ->
        val selected = type == chart
        DropdownMenuItem(
            text = { Text(text = type.label, color = if (selected) FolioGold else FolioInk) },
            leadingIcon = {
              Icon(
                  imageVector = type.icon,
                  contentDescription = null,
                  tint = if (selected) FolioGold else FolioMuted,
                  modifier = Modifier.size(20.dp),
              )
            },
            trailingIcon = {
              if (selected) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = FolioGold,
                )
              }
            },
            onClick = {
              onSelected(type)
              expanded = false
            },
        )
      }
    }
  }
}

@Composable
private fun ChartRangeBar(
    range: DateRange,
    today: LocalDate,
    earliestStart: LocalDate?,
    onShift: (DateRange) -> Unit,
    onPick: () -> Unit,
) {
  Surface(color = Color.White, shadowElevation = 10.dp) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      RangeArrowButton(
          icon = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
          contentDescription = "上一区间",
          enabled = earliestStart == null || range.from.isAfter(earliestStart),
          onClick = { onShift(range.shiftBack()) },
      )
      Row(
          modifier =
              Modifier.weight(1f)
                  .clip(RoundedCornerShape(8.dp))
                  .clickable(onClick = onPick)
                  .padding(vertical = 6.dp),
          horizontalArrangement = Arrangement.Center,
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
            text = range.label(),
            style = MaterialTheme.typography.titleSmall,
            color = FolioInk,
        )
        Spacer(modifier = Modifier.width(2.dp))
        Icon(
            imageVector = Icons.Outlined.ExpandMore,
            contentDescription = "选择日期区间",
            tint = FolioMuted,
            modifier = Modifier.size(16.dp),
        )
      }
      RangeArrowButton(
          icon = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
          contentDescription = "下一区间",
          enabled = range.canShiftForward(today),
          onClick = { onShift(range.shiftForward(today)) },
      )
    }
  }
}

/** The curve streams of the displayed scope and the flows keyed to match them. */
private data class ScopeStreams(
    val curve: List<DailyPortfolioValue>,
    val adjusted: List<DailyPortfolioValue>,
    val flows: List<DailyFlow>,
)

/** Flow key for a holding scope; distinct from every category id. */
private fun positionFlowKey(position: PositionKey): String =
    "${position.institutionId}/${position.instrumentId}"

/**
 * The curve, its flow-adjusted twin, and the flows for the displayed scope: the whole portfolio,
 * one category, or one holding. A holding folds its position flows into the category shape so the
 * summary and the chart markers share one code path.
 */
private fun scopeStreams(
    result: HistoryResult,
    categoryId: String?,
    position: PositionKey?,
): ScopeStreams {
  val curve: List<DailyPortfolioValue>
  val adjusted: List<DailyPortfolioValue>
  if (categoryId == null) {
    curve = result.curve
    adjusted = result.adjustedCurve
  } else if (position != null) {
    fun positionStream(points: List<DailyPortfolioValue>) = points.map { point ->
      DailyPortfolioValue(
          date = point.date,
          totalCny = point.positionValues[position],
          categoryValues = emptyMap(),
          incomplete = point.positionValues[position] == null && point.incomplete,
      )
    }
    curve = positionStream(result.curve)
    adjusted = positionStream(result.adjustedCurve)
  } else {
    fun categoryStream(points: List<DailyPortfolioValue>) = points.map { point ->
      DailyPortfolioValue(
          date = point.date,
          totalCny = point.categoryValues[categoryId],
          categoryValues = emptyMap(),
          incomplete = point.categoryValues[categoryId] == null && point.incomplete,
      )
    }
    curve = categoryStream(result.curve)
    adjusted = categoryStream(result.adjustedCurve)
  }
  val flows =
      if (position != null) {
        val key = positionFlowKey(position)
        result.dailyFlows.mapNotNull { flow ->
          flow.positionFlows[position]?.let { amount ->
            val dividend = flow.dividendByPosition[position]
            DailyFlow(
                date = flow.date,
                externalByCategory = mapOf(key to amount),
                // Keep the dividend leg identifiable: a holding's folded flow
                // carries it inside the external entry.
                dividendByCategory = if (dividend != null) mapOf(key to dividend) else emptyMap(),
            )
          }
        }
      } else {
        result.dailyFlows
      }
  return ScopeStreams(curve, adjusted, flows)
}

/**
 * The merged 总资产 page. With no category selected the curve is the whole portfolio; with a category
 * selected it is that category's. Tapping a holding drills into that position's own curve: a
 * holding is one position (institution + instrument), so the same instrument at two institutions
 * counts as two different assets. All scopes scroll with the page and share the chart modes.
 */
private fun LazyListScope.assetsContent(
    historyState: HistoryUiState,
    streams: ScopeStreams?,
    flowScopeId: String?,
    snapshot: PortfolioSnapshot,
    data: PortfolioData,
    quotes: QuoteSnapshot,
    positions: Map<PositionKey, BigDecimal>,
    categoryId: String?,
    position: PositionKey?,
    onSelectCategory: (String) -> Unit,
    onSelectPosition: (PositionKey) -> Unit,
    probe: ChartProbe?,
    onProbe: (ChartProbe?) -> Unit,
    onRetry: () -> Unit,
) {
  // The amount of this scope heads the page; it never depends on the
  // selected range. While the finger is on the curve, the header instead
  // shows the date and amount under it; otherwise it names what the curve
  // actually displays: the whole portfolio, one category, or one holding.
  val currentCategory = categoryId?.let { id ->
    snapshot.categories.firstOrNull { it.category.id == id }
  }
  val currentPositionValue = position?.let { snapshot.positionValues[it] }
  val scopeLabel =
      when {
        position != null -> {
          val instrument = data.instrument(position.instrumentId)
          val institution = data.institutions.firstOrNull { it.id == position.institutionId }?.name
          listOfNotNull(
                  institution,
                  instrument?.code?.takeIf { it.isNotBlank() },
                  instrument?.name,
              )
              .joinToString(" ")
        }
        categoryId != null -> currentCategory?.category?.name ?: "总资产"
        else -> "总资产"
      }

  item {
    BigValueHeader(
        label = probe?.dateLabel ?: scopeLabel,
        value =
            formatCny(
                probe?.valueCny
                    ?: when {
                      position != null -> currentPositionValue
                      categoryId == null -> snapshot.totalValueCny
                      else -> currentCategory?.valueCny
                    }
            ),
        color = FolioInk,
    )
  }
  // The item structure stays constant across loading/error/ready states so a
  // scope switch (which reloads the range) never shifts the rows around the
  // holdings tree under the user's finger.
  item {
    when {
      streams != null ->
          AssetChartSection(
              curve = streams.curve,
              adjustedCurve = streams.adjusted,
              flows = streams.flows,
              categoryId = flowScopeId,
              onProbe = onProbe,
          )

      historyState is HistoryUiState.Error -> ErrorBlock(historyState.message, onRetry)
      else -> LoadingBlock()
    }
  }
  item {
    if (streams != null) {
      HistorySummary(
          curve = streams.curve,
          adjustedCurve = streams.adjusted,
          flows = streams.flows,
          categoryId = flowScopeId,
      )
    }
  }
  // The tree is the page's scope navigator: every level shows its curve.
  item {
    ScopeHoldingsTree(
        data = data,
        quotes = quotes,
        snapshot = snapshot,
        positions = positions,
        scopeCategoryId = categoryId,
        selectedPosition = position,
        onSelectCategory = onSelectCategory,
        onSelectPosition = onSelectPosition,
    )
  }
}

/**
 * Three-level holdings navigator: the whole portfolio, its categories, and each category's
 * positions. Tapping a level shows its curve; the level of the current scope stays expanded.
 */
@Composable
private fun ScopeHoldingsTree(
    data: PortfolioData,
    quotes: QuoteSnapshot,
    snapshot: PortfolioSnapshot,
    positions: Map<PositionKey, BigDecimal>,
    scopeCategoryId: String?,
    selectedPosition: PositionKey?,
    onSelectCategory: (String) -> Unit,
    onSelectPosition: (PositionKey) -> Unit,
) {
  val orderedCategories =
      remember(data.settings.categories) { data.settings.categories.sortedBy { it.order } }
  // Positions of the expanded category (the one the chart is scoped to).
  val expandedHoldings =
      remember(scopeCategoryId, positions, data.instruments, snapshot) {
        if (scopeCategoryId == null) {
          emptyList()
        } else {
          positions.entries
              .filter { (key, quantity) ->
                quantity.signum() != 0 &&
                    data.instrument(key.instrumentId)?.categoryId == scopeCategoryId
              }
              .sortedByDescending { (key, _) -> snapshot.positionValues[key] ?: BigDecimal.ZERO }
        }
      }
  WhiteBlock {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
      // The whole portfolio is the default scope and has no row of its own;
      // tapping the highlighted row again clears back to it.
      SectionTitle("持仓明细")
      orderedCategories.forEachIndexed { index, category ->
        val summary = snapshot.categories.firstOrNull { it.category.id == category.id }
        val expanded = scopeCategoryId == category.id
        if (index > 0) {
          HorizontalDivider(color = FolioDivider)
        }
        TreeNode(
            selected = expanded && selectedPosition == null,
            onClick = { onSelectCategory(category.id) },
        ) {
          Row(
              modifier = Modifier.padding(vertical = 9.dp),
              verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
                modifier = Modifier.size(7.dp).clip(CircleShape).background(categoryColor(category))
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = category.name,
                style = MaterialTheme.typography.bodyMedium,
                color = FolioInk,
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = formatPercent(summary?.share),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = formatCny(summary?.valueCny),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.width(2.dp))
            Icon(
                imageVector =
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = FolioMuted,
                modifier = Modifier.size(16.dp),
            )
          }
        }
        if (expanded) {
          if (expandedHoldings.isEmpty()) {
            Text(
                text = "该类别暂无持仓",
                modifier = Modifier.padding(start = 16.dp, top = 2.dp, bottom = 9.dp),
                style = MaterialTheme.typography.bodySmall,
                color = FolioMuted,
            )
          } else {
            expandedHoldings.forEach { (key, quantity) ->
              TreeNode(
                  modifier = Modifier.padding(start = 16.dp),
                  selected = key == selectedPosition,
                  onClick = { onSelectPosition(key) },
              ) {
                HoldingRow(
                    data = data,
                    quotes = quotes,
                    snapshot = snapshot,
                    key = key,
                    quantity = quantity,
                )
              }
            }
          }
        }
      }
    }
  }
}

/** One tappable row of [ScopeHoldingsTree]; the selected row carries a gold tint. */
@Composable
private fun TreeNode(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
  Box(
      modifier =
          modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(8.dp))
              .background(if (selected) Color(0xFFFDEFD8) else Color.Transparent)
              .clickable(onClick = onClick)
  ) {
    content()
  }
}

private fun LazyListScope.categoryPnlContent(
    historyState: HistoryUiState,
    range: DateRange,
    onRetry: () -> Unit,
) {
  val ready =
      (historyState as? HistoryUiState.Ready)?.takeIf {
        it.result.from == range.from && it.result.to == range.to
      }

  when {
    ready != null -> {
      val pnl = ready.result.categoryPnl
      val incomplete = pnl.any { it.incomplete || it.pnlCny == null }
      val totalPnl =
          if (incomplete) {
            null
          } else {
            pnl.fold(BigDecimal.ZERO) { acc, item -> acc.add(item.pnlCny ?: BigDecimal.ZERO) }
          }
      // Value of each category at the start of the range, used as the
      // denominator of the per-category range return shown below.
      val startValues = pnl.associate { row ->
        row.categoryId to
            ready.result.curve
                .firstOrNull { point -> point.categoryValues[row.categoryId] != null }
                ?.categoryValues
                ?.get(row.categoryId)
      }
      item { BigPnlHeader("类别盈亏合计", totalPnl, incomplete) }
      item {
        CategoryPnlBlock(
            rows = pnl,
            startValues = startValues,
            instruments = ready.result.instrumentPnl,
            range = range,
        )
      }
    }

    historyState is HistoryUiState.Error -> item { ErrorBlock(historyState.message, onRetry) }
    historyState is HistoryUiState.Loading -> item { LoadingBlock() }
    else -> item { LoadingBlock() }
  }
}

private fun LazyListScope.flowsContent(
    monthly: List<MonthFlow>,
    data: PortfolioData,
    fxRates: Map<String, BigDecimal>,
    range: DateRange,
    onViewRecord: (String) -> Unit,
) {
  val inflow = monthly.fold(BigDecimal.ZERO) { acc, flow -> acc.add(flow.inflow) }
  val outflow = monthly.fold(BigDecimal.ZERO) { acc, flow -> acc.add(flow.outflow) }
  val net = inflow.subtract(outflow)

  item { BigValueHeader(label = "区间净投入", value = formatCashCny(net), color = FolioInk) }
  item {
    FlowsMonthlyBlock(
        monthly = monthly,
        inflow = inflow,
        outflow = outflow,
        net = net,
        data = data,
        fxRates = fxRates,
        range = range,
        onViewRecord = onViewRecord,
    )
  }
}

@Composable
private fun FlowsMonthlyBlock(
    monthly: List<MonthFlow>,
    inflow: BigDecimal,
    outflow: BigDecimal,
    net: BigDecimal,
    data: PortfolioData,
    fxRates: Map<String, BigDecimal>,
    range: DateRange,
    onViewRecord: (String) -> Unit,
) {
  // Which month is expanded; reset whenever the range changes.
  var expandedId by remember(range) { mutableStateOf<String?>(null) }
  if (monthly.isEmpty()) {
    EmptyBlock("所选区间内没有入金/出金事件。")
    return
  }
  WhiteBlock {
    SummaryLine("累计投入", formatCashCny(inflow))
    HorizontalDivider(color = FolioDivider)
    SummaryLine("累计取出", formatCashCny(outflow))
    HorizontalDivider(color = FolioDivider)
    SummaryLine("净投入", formatCashCny(net), emphasize = true)
    monthly.asReversed().forEach { flow ->
      HorizontalDivider(color = FolioDivider)
      val id = flow.month.toString()
      val expanded = expandedId == id
      FlowRowItem(
          flow = flow,
          expanded = expanded,
          onToggle = { expandedId = if (expanded) null else id },
      )
      if (expanded && flow.records.isNotEmpty()) {
        ExternalFlowsCard(flow.records, fxRates, onViewRecord)
      }
    }
  }
}

private data class DividendBarRow(
    val id: String,
    val name: String,
    val amountCny: BigDecimal,
    val count: Int,
    val color: Color,
    /** The dividend flows that make up this row. */
    val flows: List<DividendRecord>,
)

private fun LazyListScope.dividendsContent(
    stats: DividendStats,
    range: DateRange,
    instrumentColors: Map<String, Color>,
    onViewRecord: (String) -> Unit,
) {
  item { BigValueHeader(label = "区间分红合计", value = formatCashCny(stats.totalCny), color = FolioInk) }
  if (stats.count == 0) {
    item { EmptyBlock("所选区间内没有分红事件。") }
    return
  }
  item {
    WhiteBlock {
      SummaryLine("分红笔数", "${stats.count} 笔")
      HorizontalDivider(color = FolioDivider)
      stats.averagePerMonthCny?.let { average ->
        SummaryLine("月均分红", formatCashCny(average))
        HorizontalDivider(color = FolioDivider)
      }
      stats.largest?.let { largest ->
        SummaryLine(
            "单笔最大",
            "${formatCashCny(largest.amountCny)} · ${shortDate(largest.date)}",
        )
        HorizontalDivider(color = FolioDivider)
      }
      stats.latest?.let { latest ->
        SummaryLine(
            "最近一笔",
            "${shortDate(latest.date)} · ${formatCashCny(latest.amountCny)}",
        )
      }
      if (stats.incomplete) {
        HorizontalDivider(color = FolioDivider)
        Text(
            text = "部分分红因缺少汇率未计入",
            style = MaterialTheme.typography.bodySmall,
            color = FolioCoral,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
      }
    }
  }
  item { DividendMonthlyChart(range = range, records = stats.records, onViewRecord = onViewRecord) }
  item {
    DividendBarsBlock(
        title = "来源标的",
        range = range,
        rows =
            stats.bySourceInstrument.map { group ->
              DividendBarRow(
                  id = group.id,
                  name = group.name,
                  amountCny = group.amountCny,
                  count = group.count,
                  color = instrumentColors[group.id] ?: FolioMuted,
                  flows = group.records,
              )
            },
        total = stats.totalCny,
        onViewRecord = onViewRecord,
    )
  }
  item {
    DividendBarsBlock(
        title = "去向分布",
        range = range,
        rows =
            listOf(
                    DividendBarRow(
                        id = "withdrawn",
                        name = "立即转出",
                        amountCny = stats.withdrawnCny,
                        count = stats.withdrawnCount,
                        color = FolioBlue,
                        flows = stats.records.filter { it.withdrawn },
                    ),
                    DividendBarRow(
                        id = "retained",
                        name = "留存现金",
                        amountCny = stats.retainedCny,
                        count = stats.retainedCount,
                        color = FolioGreen,
                        flows = stats.records.filter { !it.withdrawn },
                    ),
                )
                .filter { it.count > 0 },
        total = stats.totalCny,
        onViewRecord = onViewRecord,
    )
  }
}

/**
 * Dividend bars over adaptive time buckets (see [bucketGranularity]): one gold bar per bucket,
 * scaled to the largest bucket. Tapping a bar (or its column) expands a list of that bucket's
 * dividends below; each row opens the event detail.
 */
@Composable
private fun DividendMonthlyChart(
    range: DateRange,
    records: List<DividendRecord>,
    onViewRecord: (String) -> Unit,
) {
  val granularity = remember(range) { bucketGranularity(range) }
  // Buckets are oldest-first, so the chart draws left to right in calendar order.
  val buckets = remember(records, range) { bucketRecords(range, records) { it.date } }
  val amounts =
      remember(buckets) {
        buckets.map { bucket -> bucket to bucket.records.sumOf { it.amountCny } }
      }
  val maxAmount = amounts.maxOfOrNull { (_, amount) -> amount } ?: BigDecimal.ZERO
  // Which bucket is expanded into a dividend list; reset whenever the range changes.
  var expandedStart by remember(range) { mutableStateOf<LocalDate?>(null) }
  WhiteBlock {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
      SectionTitle(bucketTitle("分红", granularity))
      Canvas(
          modifier =
              Modifier.fillMaxWidth().height(150.dp).pointerInput(buckets) {
                detectTapGestures { tap ->
                  // Hit-test by column: every bucket owns an equal-width
                  // slice, so the whole column height is tappable.
                  val step = if (buckets.isEmpty()) size.width else size.width / buckets.size
                  val index = tap.x.toInt() / step.toInt().coerceAtLeast(1)
                  val bucket = buckets.getOrNull(index)
                  if (bucket != null) {
                    expandedStart = if (expandedStart == bucket.start) null else bucket.start
                  }
                }
              }
      ) {
        val bottomPad = 1.dp.toPx()
        val chartHeight = size.height - bottomPad
        val step = if (buckets.isEmpty()) size.width else size.width / buckets.size
        val barWidth = (step * 0.55f).coerceAtLeast(2.dp.toPx())
        drawLine(
            color = FolioDivider,
            start = Offset(0f, chartHeight),
            end = Offset(size.width, chartHeight),
            strokeWidth = 1.dp.toPx(),
        )
        amounts.forEachIndexed { index, (bucket, amount) ->
          if (amount.signum() <= 0 || maxAmount.signum() <= 0) return@forEachIndexed
          if (bucket.start == expandedStart) {
            // Subtle column highlight so the expanded bucket stays visible.
            drawRoundRect(
                color = FolioBlue.copy(alpha = 0.08f),
                topLeft = Offset(step * index, 0f),
                size = Size(step, chartHeight),
                cornerRadius = CornerRadius(6.dp.toPx()),
            )
          }
          val left = step * index + (step - barWidth) / 2
          val barHeight = chartHeight * (amount.toFloat() / maxAmount.toFloat())
          drawRoundedBar(
              color = FolioGold,
              left = left,
              top = chartHeight - barHeight,
              width = barWidth,
              height = barHeight,
              growDown = false,
          )
        }
      }
      Spacer(modifier = Modifier.height(6.dp))
      Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
            text = buckets.firstOrNull()?.label ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = FolioMuted,
        )
        Text(
            text = buckets.lastOrNull()?.label ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = FolioMuted,
        )
      }
      val expanded = buckets.firstOrNull { it.start == expandedStart }
      if (expanded != null) {
        Spacer(modifier = Modifier.height(10.dp))
        DividendFlowsCard(flows = expanded.records, onViewRecord = onViewRecord)
      }
    }
  }
}

@Composable
private fun DividendBarsBlock(
    title: String,
    range: DateRange,
    rows: List<DividendBarRow>,
    total: BigDecimal,
    onViewRecord: (String) -> Unit,
) {
  // Which row is expanded; reset whenever the range changes.
  var expandedId by remember(range) { mutableStateOf<String?>(null) }
  WhiteBlock {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
      SectionTitle(title)
      rows.forEachIndexed { index, row ->
        if (index > 0) {
          HorizontalDivider(color = FolioDivider)
        }
        val expanded = expandedId == row.id
        DividendBarRowItem(
            row = row,
            total = total,
            expanded = expanded,
            onToggle = { expandedId = if (expanded) null else row.id },
        )
        if (expanded && row.flows.isNotEmpty()) {
          DividendFlowsCard(row.flows, onViewRecord)
        }
      }
    }
  }
}

@Composable
private fun DividendBarRowItem(
    row: DividendBarRow,
    total: BigDecimal,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
  val share =
      if (total.signum() > 0) {
        row.amountCny.divide(total, 6, java.math.RoundingMode.HALF_UP)
      } else {
        BigDecimal.ZERO
      }
  // Two-line row so the instrument name keeps nearly the full width: line one is the name with
  // the expand arrow, line two pairs the count and share on the left with the amount on the right.
  Column(modifier = Modifier.padding(vertical = 10.dp).clickable(onClick = onToggle)) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(row.color))
      Spacer(modifier = Modifier.width(8.dp))
      Text(
          text = row.name,
          style = MaterialTheme.typography.bodyLarge,
          color = FolioInk,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
      )
      Spacer(modifier = Modifier.width(6.dp))
      Icon(
          imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
          contentDescription = if (expanded) "收起流水" else "展开流水",
          tint = FolioMuted,
          modifier = Modifier.size(18.dp),
      )
    }
    Spacer(modifier = Modifier.height(3.dp))
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Text(
          text = "${row.count} 笔 · ${formatPercent(share)}",
          style = MaterialTheme.typography.bodySmall,
          color = FolioMuted,
          modifier = Modifier.padding(start = 16.dp).weight(1f),
      )
      Text(
          text = formatCashCny(row.amountCny),
          style = MaterialTheme.typography.titleSmall,
          color = FolioInk,
      )
    }
    Spacer(modifier = Modifier.height(7.dp))
    Box(
        modifier =
            Modifier.fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xFFF1F1F1))
    ) {
      Box(
          modifier =
              Modifier.fillMaxWidth(share.toFloat().coerceIn(0f, 1f))
                  .fillMaxHeight()
                  .background(row.color)
      )
    }
  }
}

/**
 * Drill-down card below an expanded dividend row: every dividend in that slice, newest first, with
 * its paying instrument, destination account and CNY amount; immediately withdrawn ones are tagged.
 */
@Composable
private fun DividendFlowsCard(flows: List<DividendRecord>, onViewRecord: (String) -> Unit) {
  val sorted = flows.sortedByDescending { it.date }
  Column(
      modifier =
          Modifier.fillMaxWidth()
              .padding(top = 2.dp, bottom = 14.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(Color(0xFFF5F5F5))
  ) {
    sorted.forEachIndexed { index, record ->
      if (index > 0) {
        HorizontalDivider(color = FolioDivider)
      }
      DividendFlowRowItem(record) { onViewRecord(record.eventId) }
    }
  }
}

@Composable
private fun DividendFlowRowItem(record: DividendRecord, onView: () -> Unit) {
  val source =
      record.sourceInstrumentCode?.let { code -> "$code ${record.sourceInstrumentName}" }
          ?: record.sourceInstrumentName
  // Withdrawn records carry no destination account; retained ones name it.
  val accountLine =
      record.destinationInstitutionName?.let { "入账 $it · ${record.destinationInstrumentName}" }
          ?: "立即转出"
  Column(
      modifier =
          Modifier.fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 10.dp)
              .clickable(onClick = onView)
  ) {
    // Three lines so long instrument names get the full width: the paying
    // instrument, the destination account (or 立即转出), then date and CNY
    // amount.
    Text(
        text = source,
        style = MaterialTheme.typography.bodyMedium,
        color = FolioInk,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(modifier = Modifier.height(2.dp))
    Text(
        text = accountLine,
        style = MaterialTheme.typography.bodySmall,
        color = FolioMuted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(modifier = Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
          text = record.date.toString(),
          style = MaterialTheme.typography.labelSmall,
          color = FolioMuted,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
      )
      Text(
          text = formatCashCny(record.amountCny),
          style = MaterialTheme.typography.labelLarge,
          color = FolioInk,
      )
    }
  }
}

/**
 * Drill-down card below an expanded month row: every deposit or withdrawal in that month (external
 * events plus synthesized withdrawals from immediately-withdrawn income), newest first; amounts in
 * CNY at the current rate, falling back to native when no FX is available.
 */
@Composable
private fun ExternalFlowsCard(
    records: List<FlowRecord>,
    fxRates: Map<String, BigDecimal>,
    onViewRecord: (String) -> Unit,
) {
  val sorted = records.sortedByDescending { it.date }
  Column(
      modifier =
          Modifier.fillMaxWidth()
              .padding(start = 16.dp, top = 2.dp, end = 16.dp, bottom = 14.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(Color(0xFFF5F5F5))
  ) {
    sorted.forEachIndexed { index, record ->
      if (index > 0) {
        HorizontalDivider(color = FolioDivider)
      }
      ExternalFlowRowItem(record, fxRates) { onViewRecord(record.eventId) }
    }
  }
}

@Composable
private fun ExternalFlowRowItem(
    record: FlowRecord,
    fxRates: Map<String, BigDecimal>,
    onView: () -> Unit,
) {
  val amountCny =
      fxToCny(record.currency, fxRates)?.let { record.amount.multiply(it).toCnyAmount() }
  val noteSuffix = record.note.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""
  Column(
      modifier =
          Modifier.fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 10.dp)
              .clickable(onClick = onView)
  ) {
    // Three lines so long names get the full width: the cash position (or
    // income source), the direction and context, then date and amount.
    Text(
        text = record.accountLine,
        style = MaterialTheme.typography.bodyMedium,
        color = FolioInk,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(modifier = Modifier.height(2.dp))
    Text(
        text = record.contextLine,
        style = MaterialTheme.typography.bodySmall,
        color = FolioMuted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(modifier = Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
          text = record.date.toString() + noteSuffix,
          style = MaterialTheme.typography.labelSmall,
          color = FolioMuted,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
      )
      Text(
          text =
              (if (record.isIn) "+" else "-") +
                  (amountCny?.let { formatCashCny(it) }
                      ?: formatCashNative(record.amount, record.currency)),
          style = MaterialTheme.typography.labelLarge,
          color = FolioInk,
      )
    }
  }
}

private fun shortDate(date: LocalDate): String = "${date.monthValue}月${date.dayOfMonth}日"

/** The day under the user's finger on a curve: its display label and amount. */
private data class ChartProbe(val dateLabel: String, val valueCny: BigDecimal)

private fun LazyListScope.rebalanceContent(
    stats: RebalanceStats,
    range: DateRange,
    mergeRelays: Boolean,
    onSetMergeRelays: (Boolean) -> Unit,
    onViewRecord: (String) -> Unit,
) {
  if (stats.count == 0) {
    item { EmptyBlock("所选区间内没有调仓（不同标的之间的转账）。") }
    item { RebalanceMergeToggle(mergeRelays = mergeRelays, onSetMergeRelays = onSetMergeRelays) }
    item { RebalanceFootnote(stats, mergeRelays) }
    return
  }
  item {
    WhiteBlock {
      SummaryLine("调仓笔数", "${stats.count} 笔")
      HorizontalDivider(color = FolioDivider)
      SummaryLine("涉及天数", "${stats.dayCount} 天")
      HorizontalDivider(color = FolioDivider)
      SummaryLine("平均间隔", stats.averageIntervalDays?.let { "约 $it 天一次" } ?: "--")
      HorizontalDivider(color = FolioDivider)
      SummaryLine("近 30 天", "${stats.recent30DaysCount} 次")
      HorizontalDivider(color = FolioDivider)
      SummaryLine("调仓金额", formatCny(stats.amountCny))
      HorizontalDivider(color = FolioDivider)
      SummaryLine("手续费/损耗", formatCny(stats.feeLossCny))
      if (stats.incomplete) {
        Text(
            text = "部分调仓缺少价格或汇率，金额可能不完整",
            style = MaterialTheme.typography.bodySmall,
            color = FolioCoral,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
      }
    }
  }
  item {
    RebalanceMonthlyChart(range = range, records = stats.records, onViewRecord = onViewRecord)
  }
  if (stats.categoryFlows.isNotEmpty()) {
    item {
      RebalanceFlowBlock(
          flows = stats.categoryFlows,
          range = range,
          records = stats.records,
          onViewRecord = onViewRecord,
      )
    }
  }
  if (stats.topPairs.isNotEmpty()) {
    item {
      RebalancePairsBlock(
          pairs = stats.topPairs,
          range = range,
          records = stats.records,
          onViewRecord = onViewRecord,
      )
    }
  }
  item { RebalanceMergeToggle(mergeRelays = mergeRelays, onSetMergeRelays = onSetMergeRelays) }
  item { RebalanceFootnote(stats, mergeRelays) }
}

/**
 * The smart-merge toggle for rebalance stats, moved here from the settings page and placed at the
 * bottom of the page, just above the scope footnote that spells out the rule. Kept as a settings-
 * style card with an enable/disable switch, since it toggles a data rule rather than a display
 * mode.
 */
@Composable
private fun RebalanceMergeToggle(mergeRelays: Boolean, onSetMergeRelays: (Boolean) -> Unit) {
  WhiteBlock {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
          text = "调仓智能合并",
          style = MaterialTheme.typography.bodyMedium,
          modifier = Modifier.weight(1f),
      )
      FolioSwitch(checked = mergeRelays, onCheckedChange = onSetMergeRelays)
    }
  }
}

@Composable
private fun RebalanceFootnote(stats: RebalanceStats, mergeRelays: Boolean) {
  val excluded = buildList {
    if (stats.accountMoveCount > 0) add("同一标的换机构 ${stats.accountMoveCount} 笔")
    if (stats.fxSwapCount > 0) add("现金换汇 ${stats.fxSwapCount} 笔")
    if (stats.cashCategoryCount > 0) add("现金类别内互转 ${stats.cashCategoryCount} 笔")
  }
  val text = buildString {
    append("口径：只统计不同标的之间的转账，同一天多笔计 1 个调仓日")
    if (mergeRelays) {
      append("；先卖出再经现金买入其他标的、金额相近时记为一笔调仓")
    }
    if (excluded.isNotEmpty()) {
      append("；${excluded.joinToString("、")}未计入")
    }
    append("。")
  }
  Text(
      text = text,
      style = MaterialTheme.typography.bodySmall,
      color = FolioMuted,
      modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
  )
}

/**
 * Rebalance bar chart over adaptive time buckets (see [bucketGranularity]). Bars are stacked by
 * trade direction. Tapping a bar (or its column) expands a list of that bucket's rebalancing trades
 * below the legend; each row opens the trade detail.
 */
@Composable
private fun RebalanceMonthlyChart(
    range: DateRange,
    records: List<RebalanceRecord>,
    onViewRecord: (String) -> Unit,
) {
  val granularity = remember(range) { bucketGranularity(range) }
  val buckets = remember(records, range) { bucketRecords(range, records) { it.date } }
  // Direction counts per bucket, feeding the stacked segments.
  val bars =
      remember(buckets) {
        buckets.map { bucket ->
          val counts =
              Triple(
                  bucket.records.count { it.direction == RebalanceDirection.ASSET_TO_ASSET },
                  bucket.records.count { it.direction == RebalanceDirection.ASSET_TO_CASH },
                  bucket.records.count { it.direction == RebalanceDirection.CASH_TO_ASSET },
              )
          counts to bucket
        }
      }
  val maxCount =
      bars.maxOfOrNull { (counts, _) -> counts.first + counts.second + counts.third } ?: 0
  val hasAssetSwap = bars.any { (counts, _) -> counts.first > 0 }
  val swapColor = Color(0xFFB2BEC3)
  // Which bucket is expanded into a trade list; reset whenever the range changes.
  var expandedStart by remember(range) { mutableStateOf<LocalDate?>(null) }
  WhiteBlock {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
      SectionTitle(bucketTitle("调仓", granularity))
      Canvas(
          modifier =
              Modifier.fillMaxWidth().height(150.dp).pointerInput(buckets) {
                detectTapGestures { tap ->
                  // Hit-test by column: every bucket owns an equal-width
                  // slice, so the whole column height is tappable.
                  val step = if (buckets.isEmpty()) size.width else size.width / buckets.size
                  val index = tap.x.toInt() / step.toInt().coerceAtLeast(1)
                  val bucket = buckets.getOrNull(index)
                  if (bucket != null && bucket.records.isNotEmpty()) {
                    expandedStart = if (expandedStart == bucket.start) null else bucket.start
                  }
                }
              }
      ) {
        val bottomPad = 1.dp.toPx()
        val chartHeight = size.height - bottomPad
        val step = if (buckets.isEmpty()) size.width else size.width / buckets.size
        val barWidth = (step * 0.55f).coerceAtLeast(2.dp.toPx())
        drawLine(
            color = FolioDivider,
            start = Offset(0f, chartHeight),
            end = Offset(size.width, chartHeight),
            strokeWidth = 1.dp.toPx(),
        )
        bars.forEachIndexed { index, (counts, bucket) ->
          val total = counts.first + counts.second + counts.third
          if (total <= 0 || maxCount <= 0) return@forEachIndexed
          if (bucket.start == expandedStart) {
            // Subtle column highlight so the expanded bucket stays visible.
            drawRoundRect(
                color = FolioBlue.copy(alpha = 0.08f),
                topLeft = Offset(step * index, 0f),
                size = Size(step, chartHeight),
                cornerRadius = CornerRadius(6.dp.toPx()),
            )
          }
          val centerX = step * index + step / 2
          val left = centerX - barWidth / 2
          val segments =
              listOf(
                      (chartHeight * counts.first / maxCount) to swapColor,
                      (chartHeight * counts.second / maxCount) to FolioBlue,
                      (chartHeight * counts.third / maxCount) to FolioGold,
                  )
                  .filter { (height, _) -> height > 0f }
          var bottom = chartHeight
          segments.forEachIndexed { segmentIndex, (height, color) ->
            val segmentTop = bottom - height
            if (segmentIndex == segments.lastIndex) {
              // Only the top of the bar is rounded; the junctions
              // between colors and the baseline stay square.
              drawRoundedBar(
                  color = color,
                  left = left,
                  top = segmentTop,
                  width = barWidth,
                  height = height,
                  growDown = false,
              )
            } else {
              drawRect(
                  color = color,
                  topLeft = Offset(left, segmentTop),
                  size = Size(barWidth, height),
              )
            }
            bottom -= height
          }
        }
      }
      Spacer(modifier = Modifier.height(6.dp))
      Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
            text = buckets.firstOrNull()?.label ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = FolioMuted,
        )
        Text(
            text = buckets.lastOrNull()?.label ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = FolioMuted,
        )
      }
      Spacer(modifier = Modifier.height(4.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = "■ 现金→资产",
            style = MaterialTheme.typography.labelSmall,
            color = FolioGold,
        )
        Text(
            text = "■ 资产→现金",
            style = MaterialTheme.typography.labelSmall,
            color = FolioBlue,
        )
        if (hasAssetSwap) {
          Text(
              text = "■ 资产→资产",
              style = MaterialTheme.typography.labelSmall,
              color = swapColor,
          )
        }
      }
      val expanded = buckets.firstOrNull { it.start == expandedStart }
      if (expanded != null) {
        Spacer(modifier = Modifier.height(10.dp))
        RebalanceFlowsCard(flows = expanded.records, onViewRecord = onViewRecord)
      }
    }
  }
}

@Composable
private fun RebalanceFlowBlock(
    flows: List<RebalanceCategoryFlow>,
    range: DateRange,
    records: List<RebalanceRecord>,
    onViewRecord: (String) -> Unit,
) {
  // Net flow per category: positive = net bought into the category,
  // negative = net sold out of it.
  val nets = flows.map { it to it.inCny.subtract(it.outCny) }.sortedByDescending { (_, net) -> net }
  val maxGain =
      nets.map { it.second }.maxOrNull()?.coerceAtLeast(BigDecimal.ZERO) ?: BigDecimal.ZERO
  val maxLoss = nets.map { it.second }.minOrNull()?.abs() ?: BigDecimal.ZERO
  val combined = maxGain.add(maxLoss)
  val zeroFraction =
      if (combined.signum() > 0) {
        maxLoss.divide(combined, 10, RoundingMode.HALF_UP).toFloat()
      } else {
        0.5f
      }
  // Which category row is expanded; reset whenever the range changes.
  var expandedId by remember(range) { mutableStateOf<String?>(null) }
  WhiteBlock {
    Column(modifier = Modifier.padding(top = 14.dp)) {
      Box(modifier = Modifier.padding(horizontal = 16.dp)) { SectionTitle("调仓流向") }
      nets.forEachIndexed { index, (flow, net) ->
        if (index > 0) {
          HorizontalDivider(
              modifier = Modifier.padding(start = 16.dp),
              color = FolioDivider,
          )
        }
        val expanded = expandedId == flow.categoryId
        RebalanceFlowRow(
            flow = flow,
            net = net,
            maxGain = maxGain,
            maxLoss = maxLoss,
            zeroFraction = zeroFraction,
            expanded = expanded,
            onToggle = { expandedId = if (expanded) null else flow.categoryId },
        )
        if (expanded) {
          // 调仓流向 lists the trades flowing INTO the category, not out of it.
          RebalanceFlowsCard(
              flows = records.filter { it.toCategoryId == flow.categoryId },
              modifier = Modifier.padding(horizontal = 16.dp),
              onViewRecord = onViewRecord,
          )
        }
      }
    }
  }
}

@Composable
private fun RebalanceFlowRow(
    flow: RebalanceCategoryFlow,
    net: BigDecimal,
    maxGain: BigDecimal,
    maxLoss: BigDecimal,
    zeroFraction: Float,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
  // Net inflow reads green and net outflow reads coral, matching the 类别盈亏 rows.
  val color = pnlColor(net)
  Row(
      modifier =
          Modifier.fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 13.dp)
              .clickable(onClick = onToggle),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
        modifier = Modifier.size(36.dp).clip(CircleShape).background(color.copy(alpha = 0.10f)),
        contentAlignment = Alignment.Center,
    ) {
      Icon(
          imageVector = categoryIcon(flow.categoryId),
          contentDescription = null,
          tint = color,
          modifier = Modifier.size(20.dp),
      )
    }
    Spacer(modifier = Modifier.width(12.dp))
    Column(modifier = Modifier.weight(1f)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = flow.categoryName,
            style = MaterialTheme.typography.bodyLarge,
            color = FolioInk,
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = "${flow.outCount + flow.inCount} 笔",
            style = MaterialTheme.typography.bodySmall,
            color = FolioMuted,
        )
      }
      Spacer(modifier = Modifier.height(6.dp))
      Canvas(modifier = Modifier.fillMaxWidth().height(5.dp)) {
        val barHeight = size.height
        val radius = CornerRadius(barHeight / 2f)
        drawRoundRect(
            color = Color(0xFFF1F1F1),
            topLeft = Offset(0f, 0f),
            size = Size(size.width, barHeight),
            cornerRadius = radius,
        )
        val zeroX = size.width * zeroFraction
        if (net.signum() > 0 && maxGain.signum() > 0) {
          val barWidth = (net.toFloat() / maxGain.toFloat()).coerceIn(0f, 1f) * (size.width - zeroX)
          if (barWidth > 0f) {
            drawRoundRect(
                color = color,
                topLeft = Offset(zeroX, 0f),
                size = Size(barWidth, barHeight),
                cornerRadius = radius,
            )
          }
        } else if (net.signum() < 0 && maxLoss.signum() > 0) {
          val barWidth = (net.abs().toFloat() / maxLoss.toFloat()).coerceIn(0f, 1f) * zeroX
          if (barWidth > 0f) {
            drawRoundRect(
                color = color,
                topLeft = Offset(zeroX - barWidth, 0f),
                size = Size(barWidth, barHeight),
                cornerRadius = radius,
            )
          }
        }
        drawLine(
            color = FolioMuted.copy(alpha = 0.45f),
            start = Offset(zeroX, -1.dp.toPx()),
            end = Offset(zeroX, barHeight + 1.dp.toPx()),
            strokeWidth = 1.dp.toPx(),
        )
      }
    }
    Spacer(modifier = Modifier.width(12.dp))
    Text(text = signedCny(net), style = MaterialTheme.typography.titleSmall, color = color)
    Spacer(modifier = Modifier.width(6.dp))
    Icon(
        imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
        contentDescription = if (expanded) "收起流水" else "展开流水",
        tint = FolioMuted,
        modifier = Modifier.size(18.dp),
    )
  }
}

private fun signedCny(value: BigDecimal): String =
    when {
      value.signum() > 0 -> "+" + formatCny(value)
      value.signum() < 0 -> "-" + formatCny(value.abs())
      else -> formatCny(value)
    }

/**
 * A bar with only its data-end corners rounded: the top for bars growing up from the baseline, the
 * bottom for bars growing down below a zero axis. The baseline end stays square.
 */
private fun DrawScope.drawRoundedBar(
    color: Color,
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    growDown: Boolean,
) {
  val radius = 2.dp.toPx().coerceAtMost(minOf(width / 2f, height))
  val baseline = if (growDown) top else top + height
  val dataEnd = if (growDown) top + height else top
  // Straight edges stop one radius short of the data end; the quadratic then curves outward
  // to the corner, so this offset must point back toward the baseline.
  val sign = if (growDown) -1f else 1f
  val path =
      Path().apply {
        moveTo(left, baseline)
        lineTo(left, dataEnd + sign * radius)
        quadraticTo(left, dataEnd, left + radius, dataEnd)
        lineTo(left + width - radius, dataEnd)
        quadraticTo(left + width, dataEnd, left + width, dataEnd + sign * radius)
        lineTo(left + width, baseline)
        close()
      }
  drawPath(path, color = color)
}

/**
 * Time bucket for the stats bar charts. The bucket width is picked from the range length so a range
 * spanning many years still fits a readable number of columns: up to two weeks buckets by day, up
 * to two months by week, up to twelve months by month, up to thirty-six by quarter, up to
 * seventy-two by half-year, and anything longer by year.
 */
internal enum class BucketGranularity {
  DAY,
  WEEK,
  MONTH,
  QUARTER,
  HALF_YEAR,
  YEAR,
}

internal fun bucketGranularity(range: DateRange): BucketGranularity =
    when {
      range.days <= 14 -> BucketGranularity.DAY
      range.from.plusMonths(2) >= range.to -> BucketGranularity.WEEK
      range.from.plusMonths(12) >= range.to -> BucketGranularity.MONTH
      range.from.plusMonths(36) >= range.to -> BucketGranularity.QUARTER
      range.from.plusMonths(72) >= range.to -> BucketGranularity.HALF_YEAR
      else -> BucketGranularity.YEAR
    }

/** Section title for a bucketed chart: 月度调仓 when buckets are months, 调仓分布（按季） otherwise. */
private fun bucketTitle(base: String, granularity: BucketGranularity): String {
  if (granularity == BucketGranularity.MONTH) return "月度$base"
  val suffix =
      when (granularity) {
        BucketGranularity.DAY -> "天"
        BucketGranularity.WEEK -> "周"
        BucketGranularity.MONTH -> "月"
        BucketGranularity.QUARTER -> "季度"
        BucketGranularity.HALF_YEAR -> "半年"
        BucketGranularity.YEAR -> "年"
      }
  return "${base}分布（按${suffix}）"
}

/** Start date of the bucket [date] falls into. */
internal fun bucketStart(date: LocalDate, granularity: BucketGranularity): LocalDate =
    when (granularity) {
      BucketGranularity.DAY -> date
      BucketGranularity.WEEK -> date.with(DayOfWeek.MONDAY)
      BucketGranularity.MONTH -> date.withDayOfMonth(1)
      BucketGranularity.QUARTER -> LocalDate.of(date.year, (date.monthValue - 1) / 3 * 3 + 1, 1)
      BucketGranularity.HALF_YEAR -> LocalDate.of(date.year, if (date.monthValue <= 6) 1 else 7, 1)
      BucketGranularity.YEAR -> LocalDate.of(date.year, 1, 1)
    }

/** Axis-endpoint label for the bucket starting at [start]. */
internal fun bucketLabel(start: LocalDate, granularity: BucketGranularity): String =
    when (granularity) {
      BucketGranularity.DAY,
      BucketGranularity.WEEK -> "${start.monthValue}月${start.dayOfMonth}日"
      BucketGranularity.MONTH -> YearMonth.of(start.year, start.monthValue).toString()
      BucketGranularity.QUARTER -> "${start.year}Q${(start.monthValue - 1) / 3 + 1}"
      BucketGranularity.HALF_YEAR -> "${start.year}H${if (start.monthValue <= 6) 1 else 2}"
      BucketGranularity.YEAR -> "${start.year}年"
    }

/** One chart bar: a time bucket plus the records falling into it, oldest bucket first. */
private data class RecordBucket<T>(
    val start: LocalDate,
    val label: String,
    val records: List<T>,
)

/** Groups [records] into non-empty time buckets for [range]'s granularity, oldest first. */
private fun <T> bucketRecords(
    range: DateRange,
    records: List<T>,
    dateOf: (T) -> LocalDate,
): List<RecordBucket<T>> {
  val granularity = bucketGranularity(range)
  return records
      .groupBy { bucketStart(dateOf(it), granularity) }
      .toSortedMap()
      .map { (start, items) -> RecordBucket(start, bucketLabel(start, granularity), items) }
}

@Composable
private fun RebalancePairsBlock(
    pairs: List<RebalancePair>,
    range: DateRange,
    records: List<RebalanceRecord>,
    onViewRecord: (String) -> Unit,
) {
  // Which pair row is expanded; reset whenever the range changes.
  var expandedId by remember(range) { mutableStateOf<String?>(null) }
  WhiteBlock {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
      SectionTitle("最频繁的调仓方向")
      pairs.forEachIndexed { index, pair ->
        if (index > 0) {
          HorizontalDivider(color = FolioDivider)
        }
        val id = "${pair.fromCategoryId}|${pair.toCategoryId}"
        val expanded = expandedId == id
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .padding(vertical = 10.dp)
                    .clickable(onClick = { expandedId = if (expanded) null else id }),
            verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
              text = "${pair.fromName} → ${pair.toName}",
              style = MaterialTheme.typography.bodyLarge,
              color = FolioInk,
              modifier = Modifier.weight(1f),
          )
          Text(
              text = "${pair.count} 次",
              style = MaterialTheme.typography.bodySmall,
              color = FolioMuted,
          )
          Spacer(modifier = Modifier.width(10.dp))
          Text(
              text = formatCny(pair.amountCny),
              style = MaterialTheme.typography.bodySmall,
              color = FolioInk,
          )
          Spacer(modifier = Modifier.width(6.dp))
          Icon(
              imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
              contentDescription = if (expanded) "收起流水" else "展开流水",
              tint = FolioMuted,
              modifier = Modifier.size(18.dp),
          )
        }
        if (expanded) {
          RebalanceFlowsCard(
              flows =
                  records.filter {
                    it.fromCategoryId == pair.fromCategoryId && it.toCategoryId == pair.toCategoryId
                  },
              onViewRecord = onViewRecord,
          )
        }
      }
    }
  }
}

/**
 * Drill-down card below an expanded 月度调仓 bar, 调仓流向 row, or 调仓方向 row: every rebalancing trade in
 * that slice, newest first, with both instruments and the sold-leg CNY value.
 */
@Composable
private fun RebalanceFlowsCard(
    flows: List<RebalanceRecord>,
    modifier: Modifier = Modifier,
    onViewRecord: (String) -> Unit,
) {
  val sorted = flows.sortedByDescending { it.date }
  Column(
      modifier =
          modifier
              .fillMaxWidth()
              .padding(top = 2.dp, bottom = 14.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(Color(0xFFF5F5F5))
  ) {
    sorted.forEachIndexed { index, record ->
      if (index > 0) {
        HorizontalDivider(color = FolioDivider)
      }
      RebalanceFlowRowItem(record) { onViewRecord(record.eventId) }
    }
  }
}

@Composable
private fun RebalanceFlowRowItem(record: RebalanceRecord, onView: () -> Unit) {
  val amount = record.outCny ?: record.inCny
  Column(
      modifier =
          Modifier.fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 10.dp)
              .clickable(onClick = onView)
  ) {
    // Three lines so both instruments get the full width: the sold leg,
    // the bought leg, then date and CNY amount.
    Text(
        text = "转出 ${record.fromInstrumentLabel}",
        style = MaterialTheme.typography.bodyMedium,
        color = FolioInk,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(modifier = Modifier.height(2.dp))
    Text(
        text = "转入 ${record.toInstrumentLabel}",
        style = MaterialTheme.typography.bodyMedium,
        color = FolioInk,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(modifier = Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
          text =
              record.date.toString() +
                  (if (record.feeLossCny.signum() != 0) {
                    " · 损耗 " + formatCny(record.feeLossCny)
                  } else {
                    ""
                  }),
          style = MaterialTheme.typography.labelSmall,
          color = FolioMuted,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
      )
      Text(
          text = formatCny(amount),
          style = MaterialTheme.typography.labelLarge,
          color = FolioInk,
      )
    }
  }
}

private fun LazyListScope.realizedContent(
    stats: RealizedStats,
    range: DateRange,
    onViewRecord: (RealizedRecord) -> Unit,
) {
  item {
    BigValueHeader(
        label = "区间累计止盈",
        value = signedCny(stats.totalCny),
        color = realizedColor(stats.totalCny),
    )
  }
  if (stats.count == 0) {
    item { EmptyBlock("所选区间内没有已实现的止盈。") }
    return
  }
  item {
    WhiteBlock {
      SummaryLine("实现笔数", "${stats.count} 笔")
      HorizontalDivider(color = FolioDivider)
      SummaryLine("胜率", "${stats.winCount}/${stats.count}")
      HorizontalDivider(color = FolioDivider)
      SummaryLine(
          "加权收益率",
          stats.weightedPct?.let(::formatPercentSigned) ?: "--",
      )
      HorizontalDivider(color = FolioDivider)
      SummaryLine("总盈利", signedCny(stats.profitCny), color = FolioGreen)
      HorizontalDivider(color = FolioDivider)
      SummaryLine("总亏损", signedCny(stats.lossCny), color = FolioCoral)
      if (stats.incomplete) {
        Text(
            text = "部分卖出缺少价格或汇率，金额可能不完整",
            style = MaterialTheme.typography.bodySmall,
            color = FolioCoral,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
      }
    }
  }
  item { RealizedMonthlyChart(range = range, records = stats.records, onViewRecord = onViewRecord) }
  item {
    RealizedInstrumentBlock(
        instruments = stats.instruments,
        records = stats.records,
        onView = onViewRecord,
    )
  }
}

/**
 * Realized P&L bars over adaptive time buckets (see [bucketGranularity]) around a zero axis: gains
 * grow up in green, losses grow down in coral, with the two regions sharing the height in
 * proportion to the largest side. Tapping a bar (or its column) expands a list of that bucket's
 * realized trades below; each row opens the trade detail.
 */
@Composable
private fun RealizedMonthlyChart(
    range: DateRange,
    records: List<RealizedRecord>,
    onViewRecord: (RealizedRecord) -> Unit,
) {
  val granularity = remember(range) { bucketGranularity(range) }
  // Buckets are oldest-first, so the chart draws left to right in calendar order.
  val buckets = remember(records, range) { bucketRecords(range, records) { it.date } }
  val amounts =
      remember(buckets) {
        buckets.map { bucket -> bucket to bucket.records.sumOf { it.amountCny } }
      }
  val maxPos =
      amounts.maxOfOrNull { (_, amount) -> amount }?.coerceAtLeast(BigDecimal.ZERO)
          ?: BigDecimal.ZERO
  val maxNeg = amounts.minOfOrNull { (_, amount) -> amount }?.abs() ?: BigDecimal.ZERO
  val combined = maxPos.add(maxNeg)
  // Which bucket is expanded into a trade list; reset whenever the range changes.
  var expandedStart by remember(range) { mutableStateOf<LocalDate?>(null) }
  WhiteBlock {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
      SectionTitle(bucketTitle("止盈", granularity))
      Canvas(
          modifier =
              Modifier.fillMaxWidth().height(150.dp).pointerInput(buckets) {
                detectTapGestures { tap ->
                  // Hit-test by column: every bucket owns an equal-width
                  // slice, so the whole column height is tappable.
                  val step = if (buckets.isEmpty()) size.width else size.width / buckets.size
                  val index = tap.x.toInt() / step.toInt().coerceAtLeast(1)
                  val bucket = buckets.getOrNull(index)
                  if (bucket != null) {
                    expandedStart = if (expandedStart == bucket.start) null else bucket.start
                  }
                }
              }
      ) {
        val zeroFraction =
            if (combined.signum() > 0) {
              maxPos.divide(combined, 10, RoundingMode.HALF_UP).toFloat()
            } else {
              0.5f
            }
        val zeroY = size.height * zeroFraction
        val posHeight = zeroY
        val negHeight = size.height - zeroY
        val step = if (buckets.isEmpty()) size.width else size.width / buckets.size
        val barWidth = (step * 0.55f).coerceAtLeast(2.dp.toPx())
        drawLine(
            color = FolioDivider,
            start = Offset(0f, zeroY),
            end = Offset(size.width, zeroY),
            strokeWidth = 1.dp.toPx(),
        )
        amounts.forEachIndexed { index, (bucket, amount) ->
          if (amount.signum() == 0) return@forEachIndexed
          if (bucket.start == expandedStart) {
            // Subtle column highlight so the expanded bucket stays visible.
            drawRoundRect(
                color = FolioBlue.copy(alpha = 0.08f),
                topLeft = Offset(step * index, 0f),
                size = Size(step, size.height),
                cornerRadius = CornerRadius(6.dp.toPx()),
            )
          }
          val centerX = step * index + step / 2
          val left = centerX - barWidth / 2
          if (amount.signum() > 0 && maxPos.signum() > 0) {
            val barHeight = posHeight * (amount.toFloat() / maxPos.toFloat()).coerceIn(0f, 1f)
            drawRoundedBar(
                color = FolioGreen,
                left = left,
                top = zeroY - barHeight,
                width = barWidth,
                height = barHeight,
                growDown = false,
            )
          } else if (amount.signum() < 0 && maxNeg.signum() > 0) {
            val barHeight = negHeight * (amount.abs().toFloat() / maxNeg.toFloat()).coerceIn(0f, 1f)
            drawRoundedBar(
                color = FolioCoral,
                left = left,
                top = zeroY,
                width = barWidth,
                height = barHeight,
                growDown = true,
            )
          }
        }
      }
      Spacer(modifier = Modifier.height(6.dp))
      Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
            text = buckets.firstOrNull()?.label ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = FolioMuted,
        )
        Text(
            text = buckets.lastOrNull()?.label ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = FolioMuted,
        )
      }
      if (maxPos.signum() > 0 && maxNeg.signum() > 0) {
        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
          Text(
              text = "■ 盈利",
              style = MaterialTheme.typography.labelSmall,
              color = FolioGreen,
          )
          Text(
              text = "■ 亏损",
              style = MaterialTheme.typography.labelSmall,
              color = FolioCoral,
          )
        }
      }
      val expanded = buckets.firstOrNull { it.start == expandedStart }
      if (expanded != null) {
        Spacer(modifier = Modifier.height(10.dp))
        RealizedRecordListCard(records = expanded.records, onView = onViewRecord)
      }
    }
  }
}

/**
 * Drill-down card below an expanded 月度止盈 bar: every realized trade of that month, newest first,
 * with the instrument label and date on the left, the CNY amount and realized percentage on the
 * right; a row opens the trade detail.
 */
@Composable
private fun RealizedRecordListCard(
    records: List<RealizedRecord>,
    onView: (RealizedRecord) -> Unit,
) {
  Column(
      modifier =
          Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFF5F5F5))
  ) {
    records
        .sortedByDescending { it.date }
        .forEachIndexed { index, record ->
          if (index > 0) {
            HorizontalDivider(color = FolioDivider)
          }
          Row(
              modifier =
                  Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp).clickable {
                    onView(record)
                  },
              verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                  text = record.instrumentLabel,
                  style = MaterialTheme.typography.bodyMedium,
                  color = FolioInk,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
              )
              Text(
                  text = record.date.toString(),
                  style = MaterialTheme.typography.bodySmall,
                  color = FolioMuted,
              )
            }
            Column(horizontalAlignment = Alignment.End) {
              Text(
                  text = signedCny(record.amountCny),
                  style = MaterialTheme.typography.bodyMedium,
                  color = realizedColor(record.amountCny),
              )
              Text(
                  text = realizedPnlText(record.realized, record.currency),
                  style = MaterialTheme.typography.labelSmall,
                  color = FolioMuted,
              )
            }
          }
        }
  }
}

/**
 * Realized P&L per instrument, sorted by CNY amount descending. Each row expands to the
 * instrument's realized transfers (newest first), each showing the date and the disposal proceeds
 * in the native currency; a record row opens the event detail dialog.
 */
@Composable
private fun RealizedInstrumentBlock(
    instruments: List<RealizedInstrument>,
    records: List<RealizedRecord>,
    onView: (RealizedRecord) -> Unit,
) {
  val recordsByInstrument = remember(records) { records.groupBy { it.instrumentId } }
  var expandedIds by remember(records) { mutableStateOf(emptySet<String>()) }
  WhiteBlock {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
      SectionTitle("按标的排行")
      instruments.forEachIndexed { index, instrument ->
        if (index > 0) {
          HorizontalDivider(color = FolioDivider)
        }
        val expanded = instrument.instrumentId in expandedIds
        // Two-line row so the instrument name keeps nearly the full width: line one is the name
        // with the expand arrow, line two pairs the trade count with the amount and weighted pct.
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .clickable {
                      expandedIds =
                          if (expanded) {
                            expandedIds - instrument.instrumentId
                          } else {
                            expandedIds + instrument.instrumentId
                          }
                    }
                    .padding(vertical = 11.dp)
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = instrument.instrumentLabel,
                style = MaterialTheme.typography.bodyLarge,
                color = FolioInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector =
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = FolioMuted,
                modifier = Modifier.size(20.dp),
            )
          }
          Spacer(modifier = Modifier.height(3.dp))
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${instrument.count} 笔",
                style = MaterialTheme.typography.bodySmall,
                color = FolioMuted,
                modifier = Modifier.weight(1f),
            )
            Column(horizontalAlignment = Alignment.End) {
              Text(
                  text = signedCny(instrument.amountCny),
                  style = MaterialTheme.typography.titleSmall,
                  color = realizedColor(instrument.amountCny),
              )
              instrument.weightedPct?.let {
                Text(
                    text = formatPercentSigned(it),
                    style = MaterialTheme.typography.labelSmall,
                    color = FolioMuted,
                )
              }
            }
          }
        }
        if (expanded) {
          recordsByInstrument[instrument.instrumentId].orEmpty().forEach { record ->
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(start = 12.dp, end = 0.dp, top = 9.dp, bottom = 9.dp)
                        .clickable { onView(record) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = shortDate(record.date),
                    style = MaterialTheme.typography.bodySmall,
                    color = FolioMuted,
                )
                Text(
                    text =
                        "卖出 " +
                            formatNative(
                                (record.realized.cost + record.realized.amount).toMoneyAmount(),
                                record.currency,
                            ),
                    style = MaterialTheme.typography.bodySmall,
                    color = FolioMuted,
                )
              }
              Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = signedCny(record.amountCny),
                    style = MaterialTheme.typography.bodyMedium,
                    color = realizedColor(record.amountCny),
                )
                Text(
                    text = realizedPnlText(record.realized, record.currency),
                    style = MaterialTheme.typography.labelSmall,
                    color = FolioMuted,
                )
              }
            }
          }
        }
      }
    }
  }
}

private fun LazyListScope.distributionContent(
    title: String,
    rows: List<DistributionRowData>,
    total: BigDecimal,
    holdings: Map<String, List<InstitutionHolding>>? = null,
    showHeader: Boolean = false,
) {
  item {
    if (rows.isEmpty()) {
      EmptyBlock("暂无${title}数据。")
    } else {
      // Which row is expanded; only used when drill-down details exist.
      var expandedId by remember { mutableStateOf<String?>(null) }
      WhiteBlock {
        if (showHeader) {
          Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
            SectionTitle(title)
          }
        }
        Box(
            modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            PieChart(rows = rows, total = total)
        }
        rows.forEachIndexed { index, row ->
          if (index > 0) {
            HorizontalDivider(color = FolioDivider)
          }
          val detail = holdings?.get(row.id)?.takeIf { it.isNotEmpty() }
          val expanded = expandedId == row.id
          DistributionRowItem(
              row = row,
              total = total,
              detail = detail,
              expanded = expanded,
              onToggle = { expandedId = if (expanded) null else row.id },
          )
          if (expanded && detail != null) {
            InstitutionHoldingsCard(detail)
          }
        }
      }
    }
  }
}

/**
 * Currency distribution: a pie chart with legend rows below.
 */
private fun LazyListScope.currencyDistributionContent(
    rows: List<DistributionRowData>,
    total: BigDecimal,
) {
  item {
    if (rows.isEmpty()) {
      EmptyBlock("暂无币种分布数据。")
      return@item
    }
    WhiteBlock {
      Box(
          modifier = Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 14.dp),
          contentAlignment = Alignment.Center,
      ) {
          PieChart(rows = rows, total = total)
      }
      rows.forEachIndexed { index, row ->
        if (index > 0) {
          HorizontalDivider(color = FolioDivider)
        }
        CurrencyLegendRow(row = row, total = total)
      }
    }
  }
}

/**
 * Distribution pie chart: rows arrive sorted by value desc; slices are drawn clockwise from
 * 12 o'clock with a 2px surface gap between them. Direct percentage labels appear only on
 * slices wide enough to hold them.
 */
@Composable
private fun PieChart(rows: List<DistributionRowData>, total: BigDecimal) {
  val measurer = rememberTextMeasurer()
  val labelStyle = MaterialTheme.typography.labelMedium
  val density = LocalDensity.current
  // Precompute slice geometry and pre-measured labels in px. The canvas only draws the
  // arcs and gap lines; labels are overlaid as regular composables because the Compose
  // 1.7 drawscope has no drawText.
  val slices =
      remember(rows, total, labelStyle, density) {
        val sizePx = with(density) { 220.dp.toPx() }
        val center = sizePx / 2f
        val totalF = total.toFloat()
        var startAngle = -90f
        rows.map { row ->
          val sweep = if (totalF > 0f) row.value.toFloat() / totalF * 360f else 0f
          val share =
              if (total.signum() > 0) {
                row.value.divide(total, 6, RoundingMode.HALF_UP)
              } else {
                BigDecimal.ZERO
              }
          val text = formatPercent(share)
          val ink =
              if (0.299f * row.color.red + 0.587f * row.color.green + 0.114f * row.color.blue >
                  0.6f
              ) {
                FolioInk
              } else {
                Color.White
              }
          val style = labelStyle.copy(color = ink)
          val layout = measurer.measure(text, style)
          // Direct label position: mid-angle of the slice at 62% of the radius.
          val midRad = Math.toRadians((startAngle + sweep / 2f).toDouble())
          val labelR = center * 0.62f
          val labelCenter =
              Offset(
                  center + labelR * cos(midRad).toFloat(),
                  center + labelR * sin(midRad).toFloat(),
              )
          val slice =
              PieSlice(
                  color = row.color,
                  startAngle = startAngle,
                  sweep = sweep,
                  text = text,
                  style = style,
                  layout = layout,
                  labelCenter = labelCenter,
              )
          startAngle += sweep
          slice
        }
      }
  Box(modifier = Modifier.size(220.dp)) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val radius = this.size.minDimension / 2f
      val center = Offset(this.size.width / 2f, this.size.height / 2f)
      val gapPx = 2.dp.toPx()
      slices.forEach { slice ->
        if (slice.sweep > 0f) {
          drawArc(
              color = slice.color,
              startAngle = slice.startAngle,
              sweepAngle = slice.sweep,
              useCenter = true,
              topLeft = Offset(center.x - radius, center.y - radius),
              size = Size(radius * 2f, radius * 2f),
          )
          // Surface-coloured radial line at the slice boundary keeps neighbours apart.
          if (rows.size > 1) {
            val rad = Math.toRadians(slice.startAngle.toDouble())
            drawLine(
                color = Color.White,
                start = center,
                end =
                    Offset(
                        center.x + radius * cos(rad).toFloat(),
                        center.y + radius * sin(rad).toFloat(),
                    ),
                strokeWidth = gapPx,
            )
          }
        }
      }
    }
    // Direct labels only on slices wide enough to hold them.
    slices.forEach { slice ->
      if (slice.sweep >= 24f) {
        Text(
            text = slice.text,
            style = slice.style,
            modifier =
                Modifier.offset {
                  IntOffset(
                      (slice.labelCenter.x - slice.layout.size.width / 2f).roundToInt(),
                      (slice.labelCenter.y - slice.layout.size.height / 2f).roundToInt(),
                  )
                },
        )
      }
    }
  }
}

private class PieSlice(
    val color: Color,
    val startAngle: Float,
    val sweep: Float,
    val text: String,
    val style: TextStyle,
    val layout: TextLayoutResult,
    val labelCenter: Offset,
)

@Composable
private fun CurrencyLegendRow(row: DistributionRowData, total: BigDecimal) {
  val share =
      if (total.signum() > 0) {
        row.value.divide(total, 6, RoundingMode.HALF_UP)
      } else {
        BigDecimal.ZERO
      }
  Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(row.color))
    Spacer(modifier = Modifier.width(8.dp))
    Text(
        text = row.name,
        style = MaterialTheme.typography.bodyLarge,
        color = FolioInk,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
    )
    Text(
        text = formatCny(row.value),
        style = MaterialTheme.typography.titleSmall,
        color = FolioInk,
    )
    Spacer(modifier = Modifier.width(8.dp))
    Text(
        text = formatPercent(share),
        style = MaterialTheme.typography.bodySmall,
        color = FolioMuted,
    )
  }
}

@Composable
private fun HistorySummary(
    curve: List<DailyPortfolioValue>,
    adjustedCurve: List<DailyPortfolioValue>,
    flows: List<DailyFlow>,
    categoryId: String?,
) {
  val rangeReturn = adjustedReturn(adjustedCurve)
  val start = curve.firstOrNull { it.totalCny != null }?.totalCny
  val end = curve.lastOrNull { it.totalCny != null }?.totalCny
  val change = if (start != null && end != null) end.subtract(start) else null

  // Non-market flows inside the range: external money for the whole
  // portfolio, external plus cross-category movement for one category.
  var inflow = BigDecimal.ZERO
  var outflow = BigDecimal.ZERO
  flows.forEach { flow ->
    val amounts =
        if (categoryId == null) {
          flow.externalByCategory.values
        } else {
          // A day can have offsetting entries (a dividend arriving and being
          // withdrawn immediately); count both, not just their net.
          listOfNotNull(
              flow.externalByCategory[categoryId]?.takeIf { it.signum() != 0 },
              flow.internalByCategory[categoryId]?.takeIf { it.signum() != 0 },
          )
        }
    amounts.forEach { amount ->
      if (amount.signum() > 0) {
        inflow = inflow.add(amount)
      } else if (amount.signum() < 0) {
        outflow = outflow.add(amount.abs())
      }
    }
  }
  val netFlow = inflow.subtract(outflow)
  val marketPnl = change?.subtract(netFlow)
  val flowLabel = if (categoryId == null) "出入金" else "资金流"
  val flowSub =
      if (categoryId == null) {
        "入金 ${formatCashCny(inflow)} · 出金 ${formatCashCny(outflow)}"
      } else {
        "流入 ${formatCny(inflow)} · 流出 ${formatCny(outflow)}"
      }
  // Green for gains/up, coral for losses/down.
  val marketColor =
      when {
        marketPnl == null || marketPnl.signum() == 0 -> FolioInk
        marketPnl.signum() > 0 -> FolioGreen
        else -> FolioCoral
      }

  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    WhiteBlock {
      Spacer(modifier = Modifier.height(4.dp))
      SummaryLine("期初", formatCny(start))
      HorizontalDivider(color = FolioDivider)
      SummaryLine(
          label = flowLabel,
          value = if (categoryId == null) formatCashCny(netFlow) else formatCny(netFlow),
          sub = flowSub,
      )
      HorizontalDivider(color = FolioDivider)
      SummaryLine(
          label = "市场盈亏",
          value = formatCny(marketPnl),
          sub = rangeReturn?.let { "区间市场收益 " + formatPercent(it) },
          color = marketColor,
      )
      HorizontalDivider(color = FolioDivider)
      SummaryLine("期末", formatCny(end), emphasize = true)
    }
  }
}

/** How the asset curve's flow markers treat dividend income. */
enum class FlowMarkerMode {
  /** No markers. */
  NONE,

  /** Mark capital flows, but leave dividends and dividends passed straight out unmarked. */
  EX_DIVIDENDS,

  /** Mark every flow, dividends included. */
  ALL,
  ;

  /** The label the cycling marker button wears while in this mode. */
  val label: String
    get() =
        when (this) {
          NONE -> "无标记"
          EX_DIVIDENDS -> "剔除分红"
          ALL -> "全部"
        }

  /** The mode the cycling marker button steps to from this one. */
  fun cycled(): FlowMarkerMode =
      when (this) {
        NONE -> EX_DIVIDENDS
        EX_DIVIDENDS -> ALL
        ALL -> NONE
      }
}

/**
 * One arrow marker per day with a non-market change, keyed by date, or empty when [markerMode] is
 * [FlowMarkerMode.NONE]. For a single category any money arriving (from outside or from another
 * category) is an inflow, so no separate "reallocation" marker is needed; the total curve only
 * counts money crossing the portfolio boundary, where the two legs of a dividend cancel out — a
 * dividend is market income, never an external inflow, so the total curve never marks one.
 *
 * "Exclude dividends" drops the dividend legs themselves, and also the outflow that is a dividend
 * being passed straight out again: when a scope receives a dividend and transfers out at least that
 * much on the same day, that portion of the outflow is dividend money leaving, not capital. A
 * dividend withdrawn straight to an external account on receipt counts the same way.
 */
internal fun flowMarkerValues(
    flows: List<DailyFlow>,
    categoryId: String?,
    markerMode: FlowMarkerMode,
): Map<LocalDate, BigDecimal> {
  if (markerMode == FlowMarkerMode.NONE) {
    return emptyMap()
  }
  val excludeDividends = markerMode == FlowMarkerMode.EX_DIVIDENDS
  return flows
      .mapNotNull { flow -> markerFor(flow, categoryId, excludeDividends)?.let { flow.date to it } }
      .toMap()
}

/** The day's marker value for the scope, or null when the day carries none. */
private fun markerFor(
    flow: DailyFlow,
    categoryId: String?,
    excludeDividends: Boolean,
): BigDecimal? {
  if (categoryId == null) {
    // Dividends received anywhere this day, from either leg map so that
    // same-category dividends count too.
    val dividendIn =
        flow.dividendByPosition.values.fold(BigDecimal.ZERO) { acc, value ->
          if (value.signum() > 0) acc.add(value) else acc
        }
    val grossOutflow =
        flow.externalByCategory.values.fold(BigDecimal.ZERO) { acc, value ->
          if (value.signum() < 0) acc.subtract(value) else acc
        }
    // Dividend money that can fund the day's outflow: dividends received
    // into positions, plus dividends withdrawn straight out on receipt.
    val dividendMoney = dividendIn.add(flow.withdrawnOutflow)
    val funded =
        if (excludeDividends && dividendMoney.signum() > 0 && grossOutflow >= dividendMoney) {
          dividendMoney
        } else {
          BigDecimal.ZERO
        }
    val net = flow.netTotal.add(funded)
    return if (net.signum() == 0) null else net
  }
  val external = flow.externalByCategory[categoryId] ?: BigDecimal.ZERO
  val internal = flow.internalByCategory[categoryId] ?: BigDecimal.ZERO
  if (!excludeDividends) {
    val net = external.add(internal)
    return when {
      external.signum() == 0 && internal.signum() == 0 -> null
      net.signum() != 0 -> net
      // Same-day opposite entries cancel in the net; fall back to a single
      // leg so the day still shows a direction.
      external.signum() != 0 -> external
      else -> internal
    }
  }
  val dividendLeg = flow.dividendByCategory[categoryId] ?: BigDecimal.ZERO
  // The dividend leg rides inside the internal entries for a category and
  // inside the folded external entry for a holding; split it out.
  val hasInternal = flow.internalByCategory.containsKey(categoryId)
  var externalRest = if (hasInternal) external else external.subtract(dividendLeg)
  var internalRest = if (hasInternal) internal.subtract(dividendLeg) else internal
  val dividendIn = if (dividendLeg.signum() > 0) dividendLeg else BigDecimal.ZERO
  // A dividend received here and passed straight out again in full on the
  // same day: that portion of the outflow is dividend money leaving, not a
  // capital flow. Take it off the day's outflows, external legs first.
  val otherOutflow =
      externalRest.min(BigDecimal.ZERO).abs().add(internalRest.min(BigDecimal.ZERO).abs())
  if (dividendIn.signum() > 0 && otherOutflow >= dividendIn) {
    var remaining = dividendIn
    if (externalRest.signum() < 0) {
      val take = remaining.min(externalRest.abs())
      externalRest = externalRest.add(take)
      remaining = remaining.subtract(take)
    }
    if (remaining.signum() > 0 && internalRest.signum() < 0) {
      internalRest = internalRest.add(remaining.min(internalRest.abs()))
    }
  }
  val net = externalRest.add(internalRest)
  return when {
    externalRest.signum() == 0 && internalRest.signum() == 0 -> null
    net.signum() != 0 -> net
    externalRest.signum() != 0 -> externalRest
    else -> internalRest
  }
}

/**
 * The asset curve with its display toggles and flow markers. The flow toggle reads unselected while
 * the curve excludes flows (the default view); one cycling button steps through the marker modes,
 * starting at [FlowMarkerMode.NONE]. [onProbe] reports the day under the user's finger while it
 * touches the curve, and null when it lifts.
 */
@Composable
private fun AssetChartSection(
    curve: List<DailyPortfolioValue>,
    adjustedCurve: List<DailyPortfolioValue>,
    flows: List<DailyFlow>,
    categoryId: String?,
    onProbe: (ChartProbe?) -> Unit,
) {
  var marketOnly by rememberSaveable { mutableStateOf(true) }
  var markerMode by rememberSaveable { mutableStateOf(FlowMarkerMode.NONE) }
  val hasAdjusted = adjustedCurve.isNotEmpty()
  val display = if (marketOnly && hasAdjusted) adjustedCurve else curve

  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      FolioModeChip(
          label = "含资金流",
          selected = !marketOnly,
          onClick = { marketOnly = !marketOnly },
      )
      FolioModeChip(
          label = markerMode.label,
          selected = markerMode != FlowMarkerMode.NONE,
          onClick = { markerMode = markerMode.cycled() },
      )
    }
    HistoryLineChart(
        display,
        curve,
        flows,
        categoryId,
        markerMode,
        percentYAxis = marketOnly && hasAdjusted,
        onProbe = onProbe,
    )
  }
}

/** Total market return of a flow-adjusted curve, as a fraction. */
private fun adjustedReturn(curve: List<DailyPortfolioValue>): BigDecimal? {
  val first = curve.firstOrNull { it.totalCny != null }?.totalCny ?: return null
  val last = curve.lastOrNull { it.totalCny != null }?.totalCny ?: return null
  if (first.signum() <= 0) return null
  return last.subtract(first).divide(first, 6, RoundingMode.HALF_UP)
}

/**
 * Maps a Canvas-local x-position to the day index under it, settling on the nearest day that
 * actually carries a value. Returns -1 when no day does.
 */
private fun probeDayIndex(
    x: Float,
    paddingPx: Float,
    chartWidthPx: Float,
    curve: List<DailyPortfolioValue>,
): Int {
  var index =
      if (curve.size == 1) {
        0
      } else {
        val stepX = chartWidthPx / (curve.size - 1)
        ((x - paddingPx) / stepX).roundToInt().coerceIn(0, curve.size - 1)
      }
  while (index in curve.indices && curve[index].totalCny == null) {
    val left = index - 1
    val right = index + 1
    val leftOk = left in curve.indices && curve[left].totalCny != null
    val rightOk = right in curve.indices && curve[right].totalCny != null
    when {
      leftOk && rightOk -> index = if (index - left <= right - index) left else right
      leftOk -> index = left
      rightOk -> index = right
      else -> return -1
    }
  }
  return index
}

/**
 * [rawCurve] carries the actual daily value behind [curve] when [curve] is the flow-adjusted
 * ("market only") one; the probe readout reports the amount of the day under the finger, so it
 * always comes from the actual value — last day included — while the crosshair stays on the
 * displayed line.
 *
 * [percentYAxis] swaps the tick labels from amounts to the change relative to the range start: a
 * flow-adjusted line's absolute level is anchored to the range start, so only that relative change
 * is meaningful, and the ticks carry it instead.
 */
@Composable
private fun HistoryLineChart(
    curve: List<DailyPortfolioValue>,
    rawCurve: List<DailyPortfolioValue>? = null,
    flows: List<DailyFlow> = emptyList(),
    categoryId: String? = null,
    markerMode: FlowMarkerMode = FlowMarkerMode.NONE,
    percentYAxis: Boolean = false,
    onProbe: (ChartProbe?) -> Unit,
) {
  // The touch handler below keeps a stable key so a drag is never torn down
  // mid-gesture; it reads these live references so the scrub readout always
  // reflects the curve currently on screen (the total portfolio or a single
  // category) rather than whichever curve happened to be showing when the
  // handler first started.
  val liveCurve: List<DailyPortfolioValue> by rememberUpdatedState(curve)
  val liveRawCurve: List<DailyPortfolioValue>? by rememberUpdatedState(rawCurve)
  val values = curve.mapNotNull { it.totalCny }
  if (values.isEmpty()) {
    EmptyBlock("没有可用的历史价格，暂时无法绘制曲线。")
    return
  }
  val minValue = values.minOrNull() ?: BigDecimal.ZERO
  val maxValue = values.maxOrNull() ?: BigDecimal.ZERO
  // Baseline for the percentage axis: the level the displayed line started at.
  val baseValue = values.firstOrNull()
  val lineColor = FolioGold
  val gridColor = FolioDivider
  val minFloat = minValue.toFloat()
  val maxFloat = maxValue.toFloat()
  val flat = maxFloat - minFloat <= 0f
  val span = if (flat) 1f else maxFloat - minFloat
  val singlePoint = values.size == 1
  // The three grid lines carry compact amount labels: the plot's vertical
  // scale, in a gutter wide enough for the widest label.
  val measurer = rememberTextMeasurer()
  val tickStyle = MaterialTheme.typography.labelSmall.copy(color = FolioMuted)
  val tickLabels =
      remember(minValue, maxValue, baseValue, percentYAxis) {
        val mid = minValue.add(maxValue).divide(BigDecimal(2), 2, RoundingMode.HALF_UP)
        val levels = listOf(maxValue, mid, minValue)
        if (percentYAxis && baseValue != null && baseValue.signum() > 0) {
          // The absolute level of the adjusted line is only anchored to the range
          // start, so the ticks carry its change relative to that start.
          levels.map {
            formatPercentSigned(it.subtract(baseValue).divide(baseValue, 6, RoundingMode.HALF_UP))
          }
        } else {
          levels.map { formatCnyCompact(it) }
        }
      }
  val tickLayouts =
      remember(tickLabels, tickStyle) { tickLabels.map { measurer.measure(it, tickStyle) } }
  val density = LocalDensity.current
  val tickGutter =
      remember(tickLayouts, density) {
        with(density) { tickLayouts.maxOf { layout -> layout.size.width }.toDp() } + 8.dp
      }
  // The day under the user's finger, or null while the finger is lifted.
  var probeIndex by remember { mutableStateOf<Int?>(null) }
  val firstPoint = curve.firstOrNull { it.totalCny != null }
  val lastPoint = curve.lastOrNull { it.totalCny != null }
  val spansYears = firstPoint?.date?.year != lastPoint?.date?.year

  fun probeLabel(date: LocalDate): String =
      if (spansYears) "${date.year}年${shortDate(date)}" else shortDate(date)
  // One arrow marker per day with a non-market change, per the marker mode.
  val flowMarkers =
      remember(flows, categoryId, markerMode) { flowMarkerValues(flows, categoryId, markerMode) }
  val hasMarkers = flowMarkers.isNotEmpty()

  WhiteBlock {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
      BoxWithConstraints {
        // Map a touch x-position to the day under it, settling on the nearest
        // day that actually carries a value.
        fun probeAt(x: Float) {
          // x is Canvas-local; the gutter with the tick labels sits outside it.
          val paddingPx = with(density) { 6.dp.toPx() }
          val gutterPx = with(density) { tickGutter.toPx() }
          val chartWidthPx = with(density) { maxWidth.toPx() } - paddingPx * 2f - gutterPx
          val index = probeDayIndex(x, paddingPx, chartWidthPx, liveCurve)
          if (index < 0) {
            return
          }
          val point = liveCurve.getOrNull(index) ?: return
          // The readout is the actual amount on that day, not the value of
          // whatever line is currently displayed.
          val value = liveRawCurve?.getOrNull(index)?.totalCny ?: point.totalCny ?: return
          if (index != probeIndex) {
            probeIndex = index
            onProbe(ChartProbe(probeLabel(point.date), value))
          }
        }

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
          // Compact amount labels for the three grid lines, in the left gutter
          // and centred on their lines.
          Column(
              modifier = Modifier.width(tickGutter).height(210.dp).padding(end = 8.dp),
              horizontalAlignment = Alignment.End,
              verticalArrangement = Arrangement.SpaceBetween,
          ) {
            tickLabels.forEach { label -> Text(label, style = tickStyle) }
          }
          Canvas(
              modifier =
                  // Stable key: the block is never torn down mid-drag, and the
                  // scrub read pulls the live curve, so a scope switch is
                  // reflected without restarting the gesture.
                  Modifier.weight(1f).height(210.dp).pointerInput(Unit) {
                    awaitPointerEventScope {
                      var activePointer: PointerId? = null
                      while (true) {
                        val event = awaitPointerEvent()
                        for (change in event.changes) {
                          when {
                            change.changedToDown() -> {
                              if (activePointer == null) {
                                activePointer = change.id
                                probeAt(change.position.x)
                              }
                            }

                            // Up must be handled before positionChanged, which also matches Up.
                            change.changedToUp() && change.id == activePointer -> {
                              activePointer = null
                              probeIndex = null
                              onProbe(null)
                            }

                            change.positionChanged() && change.id == activePointer ->
                                probeAt(change.position.x)
                          }
                        }
                      }
                    }
                  }
          ) {
            val padding = 6.dp.toPx()
            val leftEdge = padding
            val chartWidth = size.width - padding * 2
            val chartHeight = size.height - padding * 2
            val stepX = if (curve.size > 1) chartWidth / (curve.size - 1) else 0f
            val bottom = padding + chartHeight

            repeat(3) { index ->
              val y = padding + chartHeight * (index / 2f)
              drawLine(
                  color = gridColor,
                  start = Offset(leftEdge, y),
                  end = Offset(leftEdge + chartWidth, y),
                  strokeWidth = 1.dp.toPx(),
              )
            }
            if (singlePoint) {
              val y = padding + chartHeight / 2f
              drawLine(
                  color = lineColor.copy(alpha = 0.35f),
                  start = Offset(leftEdge, y),
                  end = Offset(leftEdge + chartWidth, y),
                  strokeWidth = 1.dp.toPx(),
              )
            }

            val gradient =
                Brush.verticalGradient(
                    colors = listOf(lineColor.copy(alpha = 0.24f), Color.Transparent),
                    startY = padding,
                    endY = bottom,
                )
            val segment = mutableListOf<Offset>()

            fun flushSegment() {
              if (segment.size >= 2) {
                val line = Path()
                line.moveTo(segment.first().x, segment.first().y)
                segment.drop(1).forEach { point -> line.lineTo(point.x, point.y) }
                val fill = Path()
                fill.addPath(line)
                fill.lineTo(segment.last().x, bottom)
                fill.lineTo(segment.first().x, bottom)
                fill.close()
                drawPath(fill, brush = gradient)
                drawPath(line, color = lineColor, style = Stroke(width = 2.dp.toPx()))
              } else if (segment.size == 1) {
                drawCircle(
                    color = lineColor,
                    radius = 2.dp.toPx(),
                    center = segment.first(),
                )
              }
              segment.clear()
            }

            curve.forEachIndexed { index, point ->
              val value = point.totalCny
              if (value == null) {
                flushSegment()
                return@forEachIndexed
              }
              val x =
                  if (singlePoint) {
                    leftEdge + chartWidth / 2f
                  } else {
                    leftEdge + stepX * index
                  }
              val normalized =
                  if (flat) {
                    0.5f
                  } else {
                    (value.toFloat() - minFloat) / span
                  }
              val y = padding + chartHeight * (1f - normalized)
              segment.add(Offset(x, y))
            }
            flushSegment()

            // A quiet crosshair marks the day under the user's finger while they
            // trace the curve; it lifts with the finger.
            probeIndex?.let { index ->
              val value = curve.getOrNull(index)?.totalCny
              if (value != null) {
                val x =
                    if (singlePoint) {
                      leftEdge + chartWidth / 2f
                    } else {
                      leftEdge + stepX * index
                    }
                val normalized = if (flat) 0.5f else (value.toFloat() - minFloat) / span
                val y = padding + chartHeight * (1f - normalized)
                drawLine(
                    color = FolioInk.copy(alpha = 0.3f),
                    start = Offset(x, padding),
                    end = Offset(x, bottom),
                    strokeWidth = 1.dp.toPx(),
                )
                drawCircle(color = Color.White, radius = 4.dp.toPx(), center = Offset(x, y))
                drawCircle(color = lineColor, radius = 2.5.dp.toPx(), center = Offset(x, y))
              }
            }

            // Flow markers sit on the bottom edge so they never cover the
            // curve; an up arrow is money in, a down arrow money out.
            val markerBaseY = bottom - 2.dp.toPx()
            val arrowHeight = 7.dp.toPx()
            val arrowHalfWidth = 4.dp.toPx()
            curve.forEachIndexed { index, point ->
              val marker = flowMarkers[point.date] ?: return@forEachIndexed
              val x =
                  if (singlePoint) {
                    leftEdge + chartWidth / 2f
                  } else {
                    leftEdge + stepX * index
                  }
              if (marker.signum() > 0) {
                val path =
                    Path().apply {
                      moveTo(x, markerBaseY - arrowHeight)
                      lineTo(x + arrowHalfWidth, markerBaseY)
                      lineTo(x - arrowHalfWidth, markerBaseY)
                      close()
                    }
                drawPath(path, color = FolioGreen)
              } else {
                val path =
                    Path().apply {
                      moveTo(x, markerBaseY)
                      lineTo(x + arrowHalfWidth, markerBaseY - arrowHeight)
                      lineTo(x - arrowHalfWidth, markerBaseY - arrowHeight)
                      close()
                    }
                drawPath(path, color = FolioCoral)
              }
            }
          }
        }
      }
      Spacer(modifier = Modifier.height(10.dp))
      Row(
          modifier = Modifier.fillMaxWidth().padding(start = tickGutter),
          horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
            text = curve.firstOrNull()?.date?.toString() ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = FolioMuted,
        )
        Text(
            text = curve.lastOrNull()?.date?.toString() ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = FolioMuted,
        )
      }
      if (hasMarkers) {
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
          Text(
              text = if (categoryId == null) "▲ 入金" else "▲ 流入",
              style = MaterialTheme.typography.labelSmall,
              color = FolioGreen,
          )
          Text(
              text = if (categoryId == null) "▼ 出金" else "▼ 流出",
              style = MaterialTheme.typography.labelSmall,
              color = FolioCoral,
          )
        }
      }
    }
  }
}

@Composable
private fun BigPnlHeader(label: String, pnl: BigDecimal?, incomplete: Boolean) {
  val color = pnlColor(pnl)
  Column(modifier = Modifier.padding(top = 4.dp)) {
    Text(text = label, style = MaterialTheme.typography.labelMedium, color = FolioMuted)
    Spacer(modifier = Modifier.height(2.dp))
    Text(
        text = if (pnl != null) formatCny(pnl) else "--",
        style = MaterialTheme.typography.headlineLarge,
        fontWeight = FontWeight.SemiBold,
        color = color,
    )
    if (incomplete) {
      Spacer(modifier = Modifier.height(2.dp))
      Text(
          text = "数据不完整（缺少历史价格）",
          style = MaterialTheme.typography.bodySmall,
          color = FolioCoral,
      )
    }
  }
}

@Composable
private fun BigValueHeader(label: String, value: String, color: Color) {
  Column(modifier = Modifier.padding(top = 4.dp)) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = FolioMuted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(modifier = Modifier.height(2.dp))
    Text(
        text = value,
        style = MaterialTheme.typography.headlineLarge,
        fontWeight = FontWeight.SemiBold,
        color = color,
    )
  }
}

@Composable
private fun CategoryPnlBlock(
    rows: List<CategoryPnl>,
    startValues: Map<String, BigDecimal?>,
    instruments: List<InstrumentPnl>,
    range: DateRange,
) {
  val sorted =
      rows.sortedWith(
          compareBy<CategoryPnl> { it.pnlCny == null }
              .thenByDescending { it.pnlCny ?: BigDecimal.ZERO }
      )
  val maxGain =
      sorted.mapNotNull { it.pnlCny }.maxOrNull()?.coerceAtLeast(BigDecimal.ZERO) ?: BigDecimal.ZERO
  val maxLoss = sorted.mapNotNull { it.pnlCny }.minOrNull()?.abs() ?: BigDecimal.ZERO
  val combined = maxGain.add(maxLoss)
  val zeroFraction =
      if (combined.signum() > 0) {
        maxLoss.divide(combined, 10, java.math.RoundingMode.HALF_UP).toFloat()
      } else {
        0.5f
      }
  // Which category row is expanded; reset whenever the range changes.
  var expandedId by remember(range) { mutableStateOf<String?>(null) }
  val instrumentsByCategory = remember(instruments) { instruments.groupBy { it.categoryId } }

  WhiteBlock {
    sorted.forEachIndexed { index, row ->
      if (index > 0) {
        HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = FolioDivider)
      }
      val expanded = expandedId == row.categoryId
      CategoryPnlRow(
          pnl = row,
          maxGain = maxGain,
          maxLoss = maxLoss,
          zeroFraction = zeroFraction,
          startValue = startValues[row.categoryId],
          expanded = expanded,
          onToggle = { expandedId = if (expanded) null else row.categoryId },
      )
      if (expanded) {
        InstrumentPnlCard(instrumentsByCategory[row.categoryId].orEmpty())
      }
    }
  }
}

@Composable
private fun CategoryPnlRow(
    pnl: CategoryPnl,
    maxGain: BigDecimal,
    maxLoss: BigDecimal,
    zeroFraction: Float,
    startValue: BigDecimal?,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
  val value = pnl.pnlCny
  val color = pnlColor(value)
  // Range return: this category's P&L over its value at the start of the
  // range. Negative when the category lost money over the range.
  val share =
      if (value != null && startValue != null && startValue.signum() > 0) {
        value.divide(startValue, 6, java.math.RoundingMode.HALF_UP)
      } else {
        null
      }

  Row(
      modifier =
          Modifier.fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 13.dp)
              .clickable(onClick = onToggle),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
        modifier = Modifier.size(36.dp).clip(CircleShape).background(color.copy(alpha = 0.10f)),
        contentAlignment = Alignment.Center,
    ) {
      Icon(
          imageVector = categoryIcon(pnl.categoryId),
          contentDescription = null,
          tint = color,
          modifier = Modifier.size(20.dp),
      )
    }
    Spacer(modifier = Modifier.width(12.dp))
    Column(modifier = Modifier.weight(1f)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = pnl.categoryName,
            style = MaterialTheme.typography.bodyLarge,
            color = FolioInk,
        )
        if (share != null) {
          Spacer(modifier = Modifier.width(6.dp))
          Text(
              text = formatPercent(share),
              style = MaterialTheme.typography.bodySmall,
              color = FolioMuted,
          )
        }
      }
      Spacer(modifier = Modifier.height(6.dp))
      Canvas(modifier = Modifier.fillMaxWidth().height(5.dp)) {
        val barHeight = size.height
        val radius = CornerRadius(barHeight / 2f)
        drawRoundRect(
            color = Color(0xFFF1F1F1),
            topLeft = Offset(0f, 0f),
            size = Size(size.width, barHeight),
            cornerRadius = radius,
        )

        val zeroX = size.width * zeroFraction
        if (value != null) {
          if (value.signum() > 0 && maxGain.signum() > 0) {
            val barWidth =
                (value.toFloat() / maxGain.toFloat()).coerceIn(0f, 1f) * (size.width - zeroX)
            if (barWidth > 0f) {
              drawRoundRect(
                  color = color,
                  topLeft = Offset(zeroX, 0f),
                  size = Size(barWidth, barHeight),
                  cornerRadius = radius,
              )
            }
          } else if (value.signum() < 0 && maxLoss.signum() > 0) {
            val barWidth = (value.abs().toFloat() / maxLoss.toFloat()).coerceIn(0f, 1f) * zeroX
            if (barWidth > 0f) {
              drawRoundRect(
                  color = color,
                  topLeft = Offset(zeroX - barWidth, 0f),
                  size = Size(barWidth, barHeight),
                  cornerRadius = radius,
              )
            }
          }
        }
        drawLine(
            color = FolioMuted.copy(alpha = 0.45f),
            start = Offset(zeroX, -1.dp.toPx()),
            end = Offset(zeroX, barHeight + 1.dp.toPx()),
            strokeWidth = 1.dp.toPx(),
        )
      }
      if (pnl.incomplete) {
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "数据不完整（缺少历史价格）",
            style = MaterialTheme.typography.bodySmall,
            color = FolioCoral,
        )
      }
    }
    Spacer(modifier = Modifier.width(12.dp))
    Text(text = formatCny(value), style = MaterialTheme.typography.titleSmall, color = color)
    Spacer(modifier = Modifier.width(6.dp))
    Icon(
        imageVector =
            if (expanded) {
              Icons.Outlined.ExpandLess
            } else {
              Icons.Outlined.ExpandMore
            },
        contentDescription = if (expanded) "收起标的明细" else "展开标的明细",
        tint = FolioMuted,
        modifier = Modifier.size(18.dp),
    )
  }
}

@Composable
private fun InstrumentPnlCard(rows: List<InstrumentPnl>) {
  // Cash instruments with exactly zero P&L carry no information in the
  // drill-down; hide them. Non-cash rows and incomplete (null) P&L are kept.
  val visible = rows.filterNot { it.isCash && it.pnlCny != null && it.pnlCny.signum() == 0 }
  val sorted =
      visible.sortedWith(
          compareBy<InstrumentPnl> { it.pnlCny == null }
              .thenByDescending { it.pnlCny ?: BigDecimal.ZERO }
      )
  Column(
      modifier =
          Modifier.padding(start = 48.dp, end = 16.dp, top = 2.dp, bottom = 14.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(Color(0xFFF5F5F5))
  ) {
    if (sorted.isEmpty()) {
      Text(
          text = "该类别暂无标的明细",
          style = MaterialTheme.typography.bodySmall,
          color = FolioMuted,
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
      )
    } else {
      sorted.forEachIndexed { index, row ->
        if (index > 0) {
          HorizontalDivider(color = FolioDivider)
        }
        InstrumentPnlRow(row)
      }
    }
  }
}

@Composable
private fun InstrumentPnlRow(item: InstrumentPnl) {
  val value = item.pnlCny
  val color = pnlColor(value)
  // Range return of this instrument: P&L over its value at the range start,
  // the same denominator convention as the category row above.
  val share =
      if (value != null && item.startValue != null && item.startValue.signum() > 0) {
        value.divide(item.startValue, 6, java.math.RoundingMode.HALF_UP)
      } else {
        null
      }
  Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
    Text(
        text = item.name,
        style = MaterialTheme.typography.bodyMedium,
        color = FolioInk,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(modifier = Modifier.height(2.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
      if (item.code.isNotEmpty()) {
        Text(
            text = item.code,
            style = MaterialTheme.typography.labelSmall,
            color = FolioMuted,
        )
        if (share != null) {
          Spacer(modifier = Modifier.width(6.dp))
          Text(
              text = "·",
              style = MaterialTheme.typography.labelSmall,
              color = FolioMuted,
          )
          Spacer(modifier = Modifier.width(6.dp))
        }
      }
      if (share != null) {
        Text(
            text = formatPercent(share),
            style = MaterialTheme.typography.bodySmall,
            color = FolioMuted,
        )
      }
      Spacer(modifier = Modifier.weight(1f))
      Text(
          text = formatCny(value),
          style = MaterialTheme.typography.labelLarge,
          color = color,
      )
    }
    if (item.incomplete) {
      Spacer(modifier = Modifier.height(2.dp))
      Text(
          text = "数据不完整（缺少历史价格）",
          style = MaterialTheme.typography.labelSmall,
          color = FolioCoral,
      )
    }
  }
}

@Composable
private fun FlowRowItem(flow: MonthFlow, expanded: Boolean, onToggle: () -> Unit) {
  val net = flow.inflow.subtract(flow.outflow)
  Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle)) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
            text = "${flow.month.year} 年 ${flow.month.monthValue} 月",
            style = MaterialTheme.typography.bodyLarge,
            color = FolioInk,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "投入 ${formatCashCny(flow.inflow)} · 取出 ${formatCashCny(flow.outflow)}",
            style = MaterialTheme.typography.bodySmall,
            color = FolioMuted,
        )
      }
      Text(
          text = formatCashCny(net),
          style = MaterialTheme.typography.titleSmall,
          color = FolioInk,
      )
      Spacer(modifier = Modifier.width(6.dp))
      Icon(
          imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
          contentDescription = if (expanded) "收起流水" else "展开流水",
          tint = FolioMuted,
          modifier = Modifier.size(18.dp),
      )
    }
  }
}

@Composable
private fun DistributionRowItem(
    row: DistributionRowData,
    total: BigDecimal,
    detail: List<InstitutionHolding>?,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
  val share =
      if (total.signum() > 0) {
        row.value.divide(total, 6, java.math.RoundingMode.HALF_UP)
      } else {
        BigDecimal.ZERO
      }
  Column(
      modifier =
          Modifier.padding(horizontal = 16.dp, vertical = 13.dp)
              .then(
                  if (detail != null) {
                    Modifier.clickable(onClick = onToggle)
                  } else {
                    Modifier
                  }
              )
  ) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(row.color))
      Spacer(modifier = Modifier.width(8.dp))
      Text(
          text = row.name,
          style = MaterialTheme.typography.bodyLarge,
          color = FolioInk,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
      )
      Text(
          text = formatCny(row.value),
          style = MaterialTheme.typography.titleSmall,
          color = FolioInk,
      )
      Spacer(modifier = Modifier.width(8.dp))
      Text(
          text = formatPercent(share),
          style = MaterialTheme.typography.bodySmall,
          color = FolioMuted,
      )
      if (detail != null) {
        Spacer(modifier = Modifier.width(6.dp))
        Icon(
            imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
            contentDescription = if (expanded) "收起标的明细" else "展开标的明细",
            tint = FolioMuted,
            modifier = Modifier.size(18.dp),
        )
      }
    }
    Spacer(modifier = Modifier.height(7.dp))
    Box(
        modifier =
            Modifier.fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xFFF1F1F1))
    ) {
      Box(
          modifier =
              Modifier.fillMaxWidth(share.toFloat().coerceIn(0f, 1f))
                  .fillMaxHeight()
                  .background(row.color)
      )
    }
  }
}

/**
 * One drill-down row. [InstitutionHolding.custody], when present, is appended to the detail line
 * ("custody · quantity unit") so rows stay distinguishable when instrument names repeat across
 * custody institutions; cash rows show it on their own line under the name.
 */
@Composable
private fun InstitutionHoldingRow(holding: InstitutionHolding) {
  if (holding.isCash) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
      Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
            text = holding.name,
            style = MaterialTheme.typography.bodyMedium,
            color = FolioInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = formatCashCny(holding.valueCny),
            style = MaterialTheme.typography.labelLarge,
            color = FolioInk,
        )
      }
      val custody = holding.custody
      if (custody != null) {
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = custody,
            style = MaterialTheme.typography.bodySmall,
            color = FolioMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
      }
    }
  } else {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
      Text(
          text = holding.name,
          style = MaterialTheme.typography.bodyMedium,
          color = FolioInk,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
      )
      Spacer(modifier = Modifier.height(2.dp))
      Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
            text =
                buildString {
                  holding.custody?.let { append(it).append(" · ") }
                  append(formatQuantity(holding.quantity)).append(" ").append(holding.unit)
                },
            style = MaterialTheme.typography.bodySmall,
            color = FolioMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = formatCny(holding.valueCny),
            style = MaterialTheme.typography.labelLarge,
            color = FolioInk,
        )
      }
    }
  }
}

/**
 * Drill-down card below an expanded 机构分布 row: each position held at this institution with its
 * quantity (in the instrument's own unit) and current CNY value. Unlike the 类别盈亏 card, this shows
 * holdings, not P&L, and amounts stay neutral; cash rows carry no quantity, only the value.
 */
@Composable
private fun InstitutionHoldingsCard(holdings: List<InstitutionHolding>) {
  Column(
      modifier =
          Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 14.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(Color(0xFFF5F5F5))
  ) {
    holdings.forEachIndexed { index, holding ->
      if (index > 0) {
        HorizontalDivider(color = FolioDivider)
      }
      InstitutionHoldingRow(holding)
    }
  }
}

@Composable
private fun WhiteBlock(
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
  Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(16.dp),
      color = Color.White,
  ) {
    Column(content = content)
  }
}

@Composable
private fun SectionTitle(text: String) {
  Text(
      text = text,
      style = MaterialTheme.typography.titleMedium,
      color = FolioInk,
      modifier = Modifier.padding(bottom = 6.dp),
  )
}

@Composable
private fun SummaryLine(
    label: String,
    value: String,
    emphasize: Boolean = false,
    sub: String? = null,
    color: Color = FolioInk,
) {
  Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(
          text = label,
          style = MaterialTheme.typography.bodyMedium,
          color = if (emphasize) FolioInk else FolioMuted,
      )
      if (sub != null) {
        Text(text = sub, style = MaterialTheme.typography.labelSmall, color = FolioMuted)
      }
    }
    Text(
        text = value,
        style =
            if (emphasize) {
              MaterialTheme.typography.titleSmall
            } else {
              MaterialTheme.typography.bodyMedium
            },
        color = color,
    )
  }
}

@Composable
private fun LoadingBlock() {
  WhiteBlock {
    Row(
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
      CircularProgressIndicator(
          modifier = Modifier.size(20.dp),
          strokeWidth = 2.dp,
          color = FolioGold,
      )
    }
  }
}

@Composable
private fun ErrorBlock(message: String, onRetry: () -> Unit) {
  WhiteBlock {
    Column(modifier = Modifier.padding(16.dp)) {
      Text(text = message, style = MaterialTheme.typography.bodyMedium, color = FolioCoral)
      TextButton(onClick = onRetry) { Text("重试", color = FolioGold) }
    }
  }
}

@Composable
private fun EmptyBlock(text: String) {
  WhiteBlock {
    Text(
        text = text,
        modifier = Modifier.padding(16.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = FolioMuted,
    )
  }
}

// Green for gains/up, coral for losses/down.
private fun pnlColor(pnl: BigDecimal?): Color =
    when {
      pnl == null -> FolioMuted
      pnl.signum() > 0 -> FolioGreen
      pnl.signum() < 0 -> FolioCoral
      else -> FolioMuted
    }

private fun categoryIcon(categoryId: String): ImageVector =
    when (categoryId) {
      CategoryIds.DIVIDEND -> Icons.Outlined.Savings
      CategoryIds.GROWTH -> Icons.AutoMirrored.Outlined.TrendingUp
      CategoryIds.SATELLITE -> Icons.Outlined.SatelliteAlt
      CategoryIds.US_EQUITY -> Icons.Outlined.Public
      CategoryIds.US_BOND -> Icons.Outlined.AccountBalance
      CategoryIds.CN_BOND -> Icons.Outlined.Payments
      CategoryIds.GOLD -> Icons.Outlined.Diamond
      CategoryIds.CASH -> Icons.Outlined.AccountBalanceWallet
      else -> Icons.AutoMirrored.Outlined.ShowChart
    }

private val distributionPalette =
    listOf(
        FolioGold,
        FolioCoral,
        Color(0xFF0984E3),
        Color(0xFF6C5CE7),
        FolioGreen,
        Color(0xFFB2BEC3),
    )

/** Row name for instruments whose 标的机构 is empty. */
internal const val UNSET_INSTRUMENT_INSTITUTION = "未设置机构"

/** Display name of a custody institution: chart alias, then regular name, then the raw id. */
private fun institutionDisplayName(data: PortfolioData, institutionId: String): String =
    data.institutions.firstOrNull { it.id == institutionId }?.let { it.chartAlias ?: it.name }
        ?: institutionId

private fun institutionRows(
    snapshot: PortfolioSnapshot,
    data: PortfolioData,
): List<DistributionRowData> {
  // Institutions without any current value are noise in the distribution.
  val withNames =
      snapshot.brokerValues
          .filter { (_, value) -> value.signum() != 0 }
          .map { (id, value) -> Triple(id, institutionDisplayName(data, id), value) }
          .sortedByDescending { it.third }
  return withNames.mapIndexed { index, (id, name, value) ->
    DistributionRowData(id, name, value, distributionPalette[index % distributionPalette.size])
  }
}

/**
 * Current value grouped by each instrument's own institution (fund company, issuer, …), largest
 * first. Instruments without an institution name gather under [UNSET_INSTRUMENT_INSTITUTION];
 * positions that cannot be priced are left out.
 */
internal fun instrumentInstitutionValues(
    positionValues: Map<PositionKey, BigDecimal?>,
    data: PortfolioData,
): Map<String, BigDecimal> {
  val totals = linkedMapOf<String, BigDecimal>()
  positionValues.forEach { (key, value) ->
    if (value == null) return@forEach
    val instrument = data.instrument(key.instrumentId) ?: return@forEach
    val name = instrument.institutionName.trim().ifBlank { UNSET_INSTRUMENT_INSTITUTION }
    totals[name] = (totals[name] ?: BigDecimal.ZERO).add(value)
  }
  return totals.entries
      .filter { (_, value) -> value.signum() != 0 }
      .sortedByDescending { it.value }
      .associate { it.key to it.value }
}

private fun instrumentInstitutionRows(
    positionValues: Map<PositionKey, BigDecimal?>,
    data: PortfolioData,
): List<DistributionRowData> =
    instrumentInstitutionValues(positionValues, data).entries.mapIndexed { index, entry ->
      DistributionRowData(
          id = entry.key,
          name = entry.key,
          value = entry.value,
          color = distributionPalette[index % distributionPalette.size],
      )
    }

/**
 * Per-group position detail for the distribution drill-downs: each held instrument with its
 * quantity (in the instrument's own unit) and current CNY value. Zero-quantity positions are noise;
 * cash positions carry no quantity display, only their value. [custodyOf] fills in the custody
 * institution name for rows whose group is not itself a custody institution.
 */
private fun holdingsGrouped(
    data: PortfolioData,
    positions: Map<PositionKey, BigDecimal>,
    positionValues: Map<PositionKey, BigDecimal?>,
    groupOf: (PositionKey, Instrument) -> String,
    custodyOf: ((PositionKey) -> String)? = null,
): Map<String, List<InstitutionHolding>> {
  return positions
      .filter { (_, quantity) -> quantity.signum() != 0 }
      .mapNotNull { (key, quantity) ->
        val instrument = data.instrument(key.instrumentId) ?: return@mapNotNull null
        groupOf(key, instrument) to
            InstitutionHolding(
                name = instrument.name,
                quantity = quantity,
                unit = instrument.unit,
                valueCny = positionValues[key],
                isCash = instrument.kind == InstrumentKind.CASH,
                custody = custodyOf?.invoke(key),
            )
      }
      .groupBy { it.first }
      .mapValues { (_, pairs) ->
        pairs
            .map { it.second }
            .sortedWith(
                compareBy<InstitutionHolding> { it.valueCny == null }
                    .thenByDescending { it.valueCny ?: BigDecimal.ZERO }
            )
      }
}

/** Per-institution position detail for the 机构分布 drill-down. */
private fun holdingsByInstitution(
    data: PortfolioData,
    positions: Map<PositionKey, BigDecimal>,
    positionValues: Map<PositionKey, BigDecimal?>,
): Map<String, List<InstitutionHolding>> =
    holdingsGrouped(data, positions, positionValues, groupOf = { key, _ -> key.institutionId })

/** Per-instrument-institution position detail for the 发行机构分布 drill-down. */
private fun holdingsByInstrumentInstitution(
    data: PortfolioData,
    positions: Map<PositionKey, BigDecimal>,
    positionValues: Map<PositionKey, BigDecimal?>,
): Map<String, List<InstitutionHolding>> =
    holdingsGrouped(
        data,
        positions,
        positionValues,
        groupOf = { _, instrument ->
          instrument.institutionName.trim().ifBlank { UNSET_INSTRUMENT_INSTITUTION }
        },
        // Same instrument names can sit at different custody institutions; carry the custody
        // name so the rows stay distinguishable.
        custodyOf = { key -> institutionDisplayName(data, key.institutionId) },
    )

private fun currencyRows(snapshot: PortfolioSnapshot): List<DistributionRowData> {
  val colors =
      mapOf(
          "CNY" to FolioGold,
          "USD" to Color(0xFF0984E3),
          "HKD" to Color(0xFF6C5CE7),
          "PHYSICAL_GOLD" to Color(0xFFF9CA24),
      )
  // Currencies without any current value are noise in the distribution.
  return snapshot.currencyValues
      .filter { (_, value) -> value.signum() != 0 }
      .map { (currency, value) ->
        val name =
            when (currency) {
              "CNY" -> "人民币"
              "USD" -> "美元"
              "HKD" -> "港元"
              "PHYSICAL_GOLD" -> "实物黄金"
              else -> currency
            }
        DistributionRowData(currency, name, value, colors[currency] ?: FolioMuted)
      }
      .sortedByDescending { it.value }
}

private fun fxToCny(currency: String, fxRates: Map<String, BigDecimal>): BigDecimal? =
    when (currency.uppercase()) {
      "CNY",
      "CNH" -> BigDecimal.ONE
      else -> fxRates[currency.uppercase()]
    }

/**
 * Fingerprint of the price information in the snapshot (instrument prices and FX rates). Used to
 * detect whether a quote refresh actually changed a price, so that a refresh without changes does
 * not rebuild the history result.
 */
private fun quotesFingerprint(quotes: QuoteSnapshot): String = buildString {
  quotes.quotes.forEach { (instrumentId, quote) ->
    append(instrumentId).append('=').append(quote.price).append(';')
  }
  append('|')
  quotes.fxRates.forEach { (currency, rate) ->
    append(currency).append('=').append(rate).append(';')
  }
}

private fun monthlyFlows(
    data: PortfolioData,
    fxRates: Map<String, BigDecimal>,
    range: DateRange,
): List<MonthFlow> {
  val map = linkedMapOf<YearMonth, MutableList<FlowRecord>>()
  data.events.forEach { event ->
    val date = event.localDate()
    if (date.isBefore(range.from) || date.isAfter(range.to)) return@forEach
    val month = YearMonth.from(parseEventTime(event.date))
    val records = map.getOrPut(month) { mutableListOf() }
    when (event) {
      is ExternalEvent ->
          records +=
              FlowRecord(
                  date = date,
                  isIn = event.direction == ExternalDirection.IN,
                  amount = event.amount,
                  currency = event.currency,
                  accountLine = shortPosition(data, event.position),
                  contextLine =
                      buildString {
                        append(if (event.direction == ExternalDirection.IN) "入金" else "出金")
                        append(" · ")
                        append(
                            if (event.classification == ExternalClassification.CONSUMPTION) "消费"
                            else "本金"
                        )
                        event.counterpartyLabel?.let { append(" · 外部账户 ").append(it) }
                      },
                  note = event.note,
                  eventId = event.id,
              )
      // Immediately-withdrawn income is a single record with no destination
      // (the money never entered the portfolio); the withdrawal still shows
      // up here as an outflow so the chart matches the old two-event form.
      is IncomeEvent ->
          if (event.immediateExternalWithdrawal && event.destination == null) {
            records +=
                FlowRecord(
                    date = date,
                    isIn = false,
                    amount = event.amount,
                    currency = event.currency,
                    accountLine = event.source?.let { shortPosition(data, it) } ?: "收益转出",
                    contextLine =
                        buildString {
                          append("出金 · 消费")
                          event.externalAccountLabel?.let { append(" · 外部账户 ").append(it) }
                        },
                    note = event.note,
                    eventId = event.id,
                )
          }
      else -> Unit
    }
  }
  return map.entries
      .sortedBy { it.key }
      .map { (month, records) ->
        var inflow = BigDecimal.ZERO
        var outflow = BigDecimal.ZERO
        records.forEach { record ->
          val amountCny =
              fxToCny(record.currency, fxRates)?.let { record.amount.multiply(it).toCnyAmount() }
                  ?: return@forEach
          if (record.isIn) {
            inflow = inflow.add(amountCny)
          } else {
            outflow = outflow.add(amountCny)
          }
        }
        MonthFlow(month, inflow, outflow, records)
      }
}
