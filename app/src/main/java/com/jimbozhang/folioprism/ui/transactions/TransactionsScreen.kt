package com.jimbozhang.folioprism.ui.transactions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jimbozhang.folioprism.domain.calc.RealizedPnl
import com.jimbozhang.folioprism.domain.calc.RealizedPnlCalculator
import com.jimbozhang.folioprism.domain.calc.TransferDisplay
import com.jimbozhang.folioprism.domain.calc.eventComparator
import com.jimbozhang.folioprism.domain.calc.localDate
import com.jimbozhang.folioprism.domain.model.AdjustmentEvent
import com.jimbozhang.folioprism.domain.model.Event
import com.jimbozhang.folioprism.domain.model.ExpenseEvent
import com.jimbozhang.folioprism.domain.model.ExternalDirection
import com.jimbozhang.folioprism.domain.model.ExternalEvent
import com.jimbozhang.folioprism.domain.model.IncomeEvent
import com.jimbozhang.folioprism.domain.model.IncomeKind
import com.jimbozhang.folioprism.domain.model.Instrument
import com.jimbozhang.folioprism.domain.model.InstrumentKind
import com.jimbozhang.folioprism.domain.model.OpeningEvent
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.domain.model.PositionRef
import com.jimbozhang.folioprism.domain.model.TransferEvent
import com.jimbozhang.folioprism.domain.model.instrument
import com.jimbozhang.folioprism.domain.money.toMoneyAmount
import com.jimbozhang.folioprism.domain.quote.QuoteSnapshot
import com.jimbozhang.folioprism.ui.components.formatCashNative
import com.jimbozhang.folioprism.ui.components.formatCashNumber
import com.jimbozhang.folioprism.ui.components.formatNative
import com.jimbozhang.folioprism.ui.components.formatPercentSigned
import com.jimbozhang.folioprism.ui.components.formatQuantity
import com.jimbozhang.folioprism.ui.theme.FolioBlue
import com.jimbozhang.folioprism.ui.theme.FolioCoral
import com.jimbozhang.folioprism.ui.theme.FolioDivider
import com.jimbozhang.folioprism.ui.theme.FolioGold
import com.jimbozhang.folioprism.ui.theme.FolioGoldSoft
import com.jimbozhang.folioprism.ui.theme.FolioGreen
import com.jimbozhang.folioprism.ui.theme.FolioInk
import com.jimbozhang.folioprism.ui.theme.FolioMuted
import com.jimbozhang.folioprism.ui.theme.FolioPurple
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

private data class EventDay(val date: LocalDate, val events: List<Event>)

@Composable
fun TransactionsScreen(
    data: PortfolioData,
    quotes: QuoteSnapshot,
    onUpdateData: ((PortfolioData) -> PortfolioData) -> Unit,
    onRequestQuote: (Instrument) -> Unit = {},
    contentPadding: PaddingValues,
) {
  var showEditor by remember { mutableStateOf(false) }
  var editingEvent by remember { mutableStateOf<Event?>(null) }
  var viewingEvent by remember { mutableStateOf<Event?>(null) }
  var showFilterSheet by remember { mutableStateOf(false) }
  // Saved individually so the filter survives bottom-tab switches; the id
  // lists are stored as lists since rememberSaveable saves bundle-compatible
  // types natively, and converted to sets where the filter needs them.
  var filterType by rememberSaveable { mutableStateOf<String?>(null) }
  var filterInstitutions by rememberSaveable { mutableStateOf(listOf<String>()) }
  var filterInstruments by rememberSaveable { mutableStateOf(listOf<String>()) }
  val filter = TransactionFilter(filterType, filterInstitutions.toSet(), filterInstruments.toSet())
  val updateFilter: (TransactionFilter) -> Unit = {
    filterType = it.type
    filterInstitutions = it.institutionIds.toList()
    filterInstruments = it.instrumentIds.toList()
  }
  val categoryNames =
      remember(data.settings.categories) { data.settings.categories.associate { it.id to it.name } }
  val realizedPnl = remember(data.events) { RealizedPnlCalculator.compute(data) }
  val sorted = remember(data.events) { data.events.sortedWith(eventComparator().reversed()) }
  val filtered =
      remember(sorted, filter, realizedPnl) {
        sorted.filter { filter.matches(it, realizedPnl.keys) }
      }
  val days =
      remember(filtered) {
        filtered.groupBy { it.localDate() }.map { (date, events) -> EventDay(date, events) }
      }
  val openNewEvent: () -> Unit = {
    editingEvent = null
    showEditor = true
  }

  LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding =
          PaddingValues(
              start = 16.dp,
              end = 16.dp,
              top = contentPadding.calculateTopPadding() + 16.dp,
              bottom = contentPadding.calculateBottomPadding() + 16.dp,
          ),
      verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
            text = "交易",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.weight(1f),
        )
        TransactionFilterButton(
            activeCount = filter.activeCount,
            onClick = { showFilterSheet = true },
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier =
                Modifier.minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .clickable(onClick = openNewEvent),
            contentAlignment = Alignment.Center,
        ) {
          Box(
              modifier = Modifier.size(30.dp).clip(CircleShape).background(FolioGoldSoft),
              contentAlignment = Alignment.Center,
          ) {
            Icon(
                imageVector = Icons.Outlined.Add,
                contentDescription = "记一笔",
                tint = FolioGold,
                modifier = Modifier.size(18.dp),
            )
          }
        }
      }
    }
    if (!filter.isEmpty) {
      item { ActiveFilterRow(data = data, filter = filter, onFilterChange = updateFilter) }
    }
    if (filtered.isEmpty()) {
      item {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors =
                CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
          Text(
              text =
                  if (sorted.isEmpty()) {
                    "暂无事件。"
                  } else {
                    "当前筛选下没有事件。"
                  },
              modifier = Modifier.padding(16.dp),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      items(days, key = { it.date.toString() }) { day ->
        DayGroup(
            day = day,
            data = data,
            categoryNames = categoryNames,
            realizedPnl = realizedPnl,
            onView = { event -> viewingEvent = event },
        )
      }
    }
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
          showEditor = true
        },
    )
  }

  if (showEditor) {
    EventEditorDialog(
        data = data,
        quotes = quotes,
        initial = editingEvent,
        onDismiss = { showEditor = false },
        onRequestQuote = onRequestQuote,
        onDelete =
            editingEvent?.let { event ->
              {
                val remove = linkedIdsToRemove(data, event)
                onUpdateData { current ->
                  current.copy(events = current.events.filterNot { it.id in remove })
                }
                showEditor = false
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
          showEditor = false
        },
    )
  }

  if (showFilterSheet) {
    TransactionFilterSheet(
        data = data,
        filter = filter,
        resultCount = filtered.size,
        onFilterChange = updateFilter,
        onDismiss = { showFilterSheet = false },
    )
  }
}

@Composable
private fun TransactionFilterButton(activeCount: Int, onClick: () -> Unit) {
  val active = activeCount > 0
  Surface(
      onClick = onClick,
      shape = CircleShape,
      color = if (active) FolioGold else FolioGoldSoft,
      contentColor = if (active) Color(0xFF2B1D0E) else FolioGold,
  ) {
    Row(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Icon(
          imageVector = Icons.Outlined.FilterList,
          contentDescription = null,
          modifier = Modifier.size(15.dp),
      )
      Text(
          text = if (active) "筛选 · $activeCount" else "筛选",
          style = MaterialTheme.typography.labelLarge,
          maxLines = 1,
      )
    }
  }
}

/**
 * Removable chips for the filters currently in force, so the list never hides why it is short.
 * Wraps instead of scrolling so no chip or action is cut off.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveFilterRow(
    data: PortfolioData,
    filter: TransactionFilter,
    onFilterChange: (TransactionFilter) -> Unit,
) {
  FlowRow(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    filter.type?.let { type ->
      val label = eventTypeFilterOptions.firstOrNull { it.first == type }?.second ?: type
      ActiveFilterChip(label) { onFilterChange(filter.copy(type = null)) }
    }
    filter.institutionIds.forEach { id ->
      val label = data.institutions.firstOrNull { it.id == id }?.name ?: id
      ActiveFilterChip(label) {
        onFilterChange(filter.copy(institutionIds = filter.institutionIds - id))
      }
    }
    filter.instrumentIds.forEach { id ->
      val label = data.instrument(id)?.let { "${it.code} ${it.name}" } ?: id
      ActiveFilterChip(label) {
        onFilterChange(filter.copy(instrumentIds = filter.instrumentIds - id))
      }
    }
    if (filter.activeCount > 1) {
      Text(
          text = "清除",
          style = MaterialTheme.typography.labelLarge,
          color = FolioGold,
          modifier =
              Modifier.clip(RoundedCornerShape(6.dp))
                  .clickable { onFilterChange(TransactionFilter()) }
                  .padding(horizontal = 6.dp, vertical = 5.dp),
      )
    }
  }
}

@Composable
private fun ActiveFilterChip(label: String, onClear: () -> Unit) {
  Surface(
      onClick = onClear,
      shape = CircleShape,
      color = FolioGoldSoft,
      contentColor = FolioGold,
  ) {
    Row(
        modifier = Modifier.padding(start = 10.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Text(
          text = label,
          style = MaterialTheme.typography.labelLarge,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
      )
      Icon(
          imageVector = Icons.Outlined.Close,
          contentDescription = "移除筛选",
          modifier = Modifier.size(14.dp),
      )
    }
  }
}

@Composable
private fun DayGroup(
    day: EventDay,
    data: PortfolioData,
    categoryNames: Map<String, String>,
    realizedPnl: Map<String, RealizedPnl>,
    onView: (Event) -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
          text = dayLabel(day.date),
          style = MaterialTheme.typography.labelMedium,
          color = FolioMuted,
          modifier = Modifier.weight(1f),
      )
      Text(
          text = "${day.events.size} 笔",
          style = MaterialTheme.typography.labelSmall,
          color = FolioMuted,
      )
    }
    Spacer(modifier = Modifier.height(5.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
      Column {
        day.events.forEachIndexed { index, event ->
          if (index > 0) {
            HorizontalDivider(color = FolioDivider)
          }
          EventRow(
              event = event,
              data = data,
              categoryNames = categoryNames,
              realizedPnl = realizedPnl[event.id],
              onClick = { onView(event) },
          )
        }
      }
    }
  }
}

@Composable
private fun EventRow(
    event: Event,
    data: PortfolioData,
    categoryNames: Map<String, String>,
    realizedPnl: RealizedPnl?,
    onClick: () -> Unit,
) {
  val accent = eventAccent(event)
  val secondary = eventSecondaryLine(data, event, realizedPnl)
  Row(
      modifier =
          Modifier.fillMaxWidth()
              .clickable(onClick = onClick)
              .padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
        modifier = Modifier.size(36.dp).clip(CircleShape).background(accent.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
      Icon(
          imageVector = eventIcon(event),
          contentDescription = null,
          tint = accent,
          modifier = Modifier.size(19.dp),
      )
    }
    Spacer(modifier = Modifier.width(10.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(
          text = eventDisplayName(data, event),
          style = MaterialTheme.typography.bodyMedium,
          color = FolioInk,
          maxLines = 1,
      )
      Spacer(modifier = Modifier.height(1.dp))
      Text(
          text = eventSubtitle(data, categoryNames, event),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
      )
      if (event.note.isNotBlank()) {
        Text(
            text = event.note,
            style = MaterialTheme.typography.bodySmall,
            color = FolioMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
      }
    }
    Spacer(modifier = Modifier.width(8.dp))
    Column(horizontalAlignment = Alignment.End) {
      Text(
          text = eventAmount(data, event),
          style = MaterialTheme.typography.bodyMedium,
          color = FolioInk,
          maxLines = 1,
      )
      secondary?.let { (text, color) ->
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1,
        )
      }
    }
    Spacer(modifier = Modifier.width(2.dp))
    Icon(
        imageVector = Icons.Outlined.ChevronRight,
        contentDescription = null,
        tint = FolioMuted,
        modifier = Modifier.size(15.dp),
    )
  }
}

internal fun eventIcon(event: Event): ImageVector =
    when (event) {
      is TransferEvent -> Icons.Outlined.SwapHoriz
      is IncomeEvent -> Icons.Outlined.Payments
      is ExternalEvent -> Icons.Outlined.AccountBalanceWallet
      is ExpenseEvent -> Icons.AutoMirrored.Outlined.ReceiptLong
      is OpeningEvent -> Icons.Outlined.Flag
      is AdjustmentEvent -> Icons.Outlined.Tune
    }

internal fun eventAccent(event: Event): Color =
    when (event) {
      is TransferEvent -> FolioGold
      is IncomeEvent -> FolioCoral
      is ExternalEvent -> FolioBlue
      is ExpenseEvent -> FolioGreen
      is OpeningEvent -> FolioPurple
      is AdjustmentEvent -> FolioMuted
    }

internal fun eventTypeLabel(event: Event): String =
    when (event) {
      is TransferEvent -> "转账"
      is IncomeEvent -> if (event.kind == IncomeKind.DIVIDEND) "分红" else "利息"
      is ExternalEvent -> if (event.direction == ExternalDirection.IN) "外部入金" else "外部出金"
      is ExpenseEvent -> "损耗"
      is OpeningEvent -> "期初"
      is AdjustmentEvent -> "调整"
    }

/**
 * The label the list row shows. Transfers read by what they do to the portfolio (buy, sell,
 * rebalance, ...); the detail dialog keeps the plain event type.
 */
internal fun eventDisplayName(data: PortfolioData, event: Event): String =
    when (event) {
      is TransferEvent -> TransferDisplay.label(data, event)
      else -> eventTypeLabel(event)
    }

private fun eventSubtitle(
    data: PortfolioData,
    categoryNames: Map<String, String>,
    event: Event,
): String =
    when (event) {
      is TransferEvent ->
          when (TransferDisplay.label(data, event)) {
            // Buys and sells name only the side that matters; the cash account stays out of the
            // list.
            TransferDisplay.BUY -> shortPosition(data, event.to)
            TransferDisplay.SELL -> shortPosition(data, event.from)
            else -> "${shortPosition(data, event.from)} → ${shortPosition(data, event.to)}"
          }

      is IncomeEvent -> {
        val destination = event.destination?.let { shortPosition(data, it) }
        if (event.immediateExternalWithdrawal) {
          val source = event.source?.let { shortPosition(data, it) } ?: "外部"
          "$source · 已转出"
        } else if (event.kind == IncomeKind.DIVIDEND && event.source != null) {
          // Interest carries no source: it is a plain deposit.
          "${shortPosition(data, event.source!!)} → $destination"
        } else {
          destination ?: "外部"
        }
      }

      is ExternalEvent -> shortPosition(data, event.position)

      is ExpenseEvent -> {
        val position = event.position?.let { shortPosition(data, it) } ?: "非现金损耗"
        val category = categoryNames[event.categoryId] ?: event.categoryId
        "$position · $category"
      }

      is OpeningEvent -> shortPosition(data, event.position)

      is AdjustmentEvent -> "${shortPosition(data, event.position)} · ${event.reason}"
    }

internal fun eventAmount(data: PortfolioData, event: Event): String =
    when (event) {
      is TransferEvent -> {
        val instrument = data.instrument(event.to.instrumentId)
        when {
          instrument == null -> "--"
          instrument.kind == InstrumentKind.CASH ->
              formatCashNative(event.toQuantity, instrument.currency)
          event.toPrice != null ->
              formatNative(
                  event.toQuantity.multiply(event.toPrice).toMoneyAmount(),
                  instrument.currency,
              )
          else -> formatQuantity(event.toQuantity) + " " + instrument.unit
        }
      }

      is IncomeEvent -> "+" + formatCashNative(event.amount, event.currency)

      is ExternalEvent -> {
        val sign = if (event.direction == ExternalDirection.IN) "+" else "-"
        sign + formatCashNative(event.amount.abs(), event.currency)
      }

      is ExpenseEvent -> {
        val sign = if (event.amount.signum() >= 0) "-" else "+"
        sign + formatCashNative(event.amount.abs(), event.currency)
      }

      is OpeningEvent -> {
        val instrument = data.instrument(event.position.instrumentId)
        val unit = instrument?.unit ?: "份"
        val isCash = instrument?.kind == InstrumentKind.CASH
        event.quantity?.let { quantity ->
          (if (isCash) formatCashNumber(quantity) else formatQuantity(quantity)) + " " + unit
        }
            ?: event.amount?.let { amount ->
              if (isCash) {
                formatCashNative(amount, instrument.currency)
              } else {
                formatNative(amount, instrument?.currency ?: "CNY")
              }
            }
            ?: "--"
      }

      is AdjustmentEvent -> {
        val instrument = data.instrument(event.position.instrumentId)
        val unit = instrument?.unit ?: "份"
        val isCash = instrument?.kind == InstrumentKind.CASH
        when {
          event.deltaQuantity != null ->
              if (isCash) signedCashQuantity(event.deltaQuantity, unit)
              else signedQuantity(event.deltaQuantity, unit)
          event.deltaAmount != null ->
              if (isCash) signedCashNative(event.deltaAmount, instrument?.currency ?: "CNY")
              else signedNative(event.deltaAmount, instrument?.currency ?: "CNY")
          else -> "--"
        }
      }
    }

/**
 * Secondary readout under the row amount: the realized P&L of a transfer whose out leg is an asset.
 * Fees and losses live on the detail dialog only.
 */
private fun eventSecondaryLine(
    data: PortfolioData,
    event: Event,
    realizedPnl: RealizedPnl?,
): Pair<String, Color>? {
  if (event !is TransferEvent || realizedPnl == null) return null
  val currency = data.instrument(event.from.instrumentId)?.currency ?: "CNY"
  return "止盈 ${realizedPnlText(realizedPnl, currency)}" to realizedColor(realizedPnl.amount)
}

/**
 * "+¥774.40 (+12.3%)" or "-¥12.50 (-1.6%)"; the percentage is dropped when the disposed cost is
 * unknown.
 */
internal fun realizedPnlText(realized: RealizedPnl, currency: String): String = buildString {
  when {
    realized.amount.signum() > 0 -> append("+")
    realized.amount.signum() < 0 -> append("-")
  }
  append(formatNative(realized.amount.abs().toMoneyAmount(), currency))
  realized.pct?.let { append(" (").append(formatPercentSigned(it)).append(")") }
}

/** Gains read green and losses coral, matching the P&L rows on the charts tab. */
internal fun realizedColor(amount: BigDecimal): Color =
    when {
      amount.signum() > 0 -> FolioGreen
      amount.signum() < 0 -> FolioCoral
      else -> FolioMuted
    }

private fun dayLabel(date: LocalDate): String {
  val today = LocalDate.now()
  val base =
      when {
        date == today -> "今天 · ${date.monthValue}月${date.dayOfMonth}日"
        date == today.minusDays(1) -> "昨天 · ${date.monthValue}月${date.dayOfMonth}日"
        date.year == today.year -> "${date.monthValue}月${date.dayOfMonth}日"
        else -> "${date.year}年${date.monthValue}月${date.dayOfMonth}日"
      }
  val weekday = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.CHINA)
  return "$base · $weekday"
}

internal fun shortPosition(data: PortfolioData, ref: PositionRef): String {
  val institution =
      data.institutions.firstOrNull { it.id == ref.institutionId }?.name ?: ref.institutionId
  val instrument = data.instrument(ref.instrumentId)
  val code = instrument?.code ?: ref.instrumentId
  return "$institution $code"
}

internal fun signedNative(value: BigDecimal, currency: String): String =
    (if (value.signum() < 0) "-" else "+") + formatNative(value.abs(), currency)

/** Signed display for fee/loss: "-" for negatives, no "+" for positives. */
internal fun unsignedNative(value: BigDecimal, currency: String): String =
    if (value.signum() < 0) "-" + formatNative(value.abs(), currency)
    else formatNative(value, currency)

internal fun signedQuantity(value: BigDecimal, unit: String): String =
    (if (value.signum() < 0) "-" else "+") + formatQuantity(value.abs()) + " " + unit

internal fun signedCashQuantity(value: BigDecimal, unit: String): String =
    (if (value.signum() < 0) "-" else "+") + formatCashNumber(value.abs()) + " " + unit

internal fun signedCashNative(value: BigDecimal, currency: String): String =
    (if (value.signum() < 0) "-" else "+") + formatCashNative(value.abs(), currency)

internal fun linkedIdsToRemove(data: PortfolioData, event: Event): Set<String> {
  val ids = mutableSetOf(event.id)
  when (event) {
    is TransferEvent ->
        data.events
            .filterIsInstance<ExpenseEvent>()
            .filter { it.linkedTransferId == event.id }
            .forEach { ids += it.id }

    else -> Unit
  }
  return ids
}
