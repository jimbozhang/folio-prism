package com.jimbozhang.folioprism.ui.transactions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.ui.components.FolioModeChip
import com.jimbozhang.folioprism.ui.theme.FolioDivider
import com.jimbozhang.folioprism.ui.theme.FolioGold
import com.jimbozhang.folioprism.ui.theme.FolioGoldSoft
import com.jimbozhang.folioprism.ui.theme.FolioInk
import com.jimbozhang.folioprism.ui.theme.FolioMuted
import kotlinx.coroutines.launch

/** One headed block of picker options; an empty label renders no header (used for flat lists). */
internal data class PickerGroup(val label: String, val options: List<Pair<String, String>>)

/**
 * Bottom-sheet filter for the transaction list: type stays a chip row (few options), while
 * institution and instrument use multi-select picker rows that expand into a scrollable option list
 * with check boxes — instruments grouped by category with headers, and no search box. An empty
 * selection means "all". Changes apply live; the footer button reports the result count and closes
 * the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TransactionFilterSheet(
    data: PortfolioData,
    filter: TransactionFilter,
    resultCount: Int,
    onFilterChange: (TransactionFilter) -> Unit,
    onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val scope = rememberCoroutineScope()
  // Accordion state for the pickers: only one dimension open at a time.
  var expandedPicker by remember { mutableStateOf<String?>(null) }
  // A tall filter must stop below the status bar so its rounded top and drag
  // handle stay visible; keep the list inside a scroll area below that.
  val density = LocalDensity.current
  val statusBarTop = WindowInsets.statusBars.getTop(density)
  // 72dp covers the sheet's drag handle plus breathing room under the bar.
  val maxSheetHeight =
      LocalConfiguration.current.screenHeightDp.dp - with(density) { statusBarTop.toDp() } - 72.dp
  val institutions = remember(data.institutions) { data.institutions.map { it.id to it.name } }
  val instrumentGroups =
      remember(data.instruments, data.settings.categories) {
        val categoryOrder = data.settings.categories.associate { it.id to it.order }
        val categoryName = data.settings.categories.associate { it.id to it.name }
        // groupBy keeps the sorted order, so categories appear in their configured order.
        data.instruments
            .sortedWith(compareBy({ categoryOrder[it.categoryId] ?: Int.MAX_VALUE }, { it.code }))
            .groupBy { it.categoryId }
            .map { (categoryId, items) ->
              PickerGroup(
                  label = categoryName[categoryId] ?: "其他",
                  options = items.map { it.id to "${it.code} ${it.name}" },
              )
            }
      }

  ModalBottomSheet(
      onDismissRequest = onDismiss,
      sheetState = sheetState,
      containerColor = MaterialTheme.colorScheme.surface,
      dragHandle = { BottomSheetDefaults.DragHandle(color = FolioDivider) },
  ) {
    Column(modifier = Modifier.fillMaxWidth().heightIn(max = maxSheetHeight)) {
      Row(
          modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
            text = "筛选",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = { onFilterChange(TransactionFilter()) },
            enabled = !filter.isEmpty,
        ) {
          Text(text = "重置", color = if (filter.isEmpty) FolioMuted else FolioGold)
        }
      }
      Column(
          modifier =
              Modifier.fillMaxWidth()
                  .weight(1f, fill = false)
                  .verticalScroll(rememberScrollState())
                  .padding(horizontal = 20.dp)
      ) {
        FilterChoiceSection(
            title = "类型",
            options = eventTypeFilterOptions,
            selectedId = filter.type,
            onSelected = { onFilterChange(filter.copy(type = it)) },
        )
        FilterPickerSection(
            title = "机构",
            groups = listOf(PickerGroup(label = "", options = institutions)),
            selectedIds = filter.institutionIds,
            expanded = expandedPicker == "institution",
            onToggleExpanded = {
              expandedPicker = if (expandedPicker == "institution") null else "institution"
            },
            onToggle = { id ->
              onFilterChange(
                  filter.copy(
                      institutionIds =
                          if (id in filter.institutionIds) {
                            filter.institutionIds - id
                          } else {
                            filter.institutionIds + id
                          }
                  )
              )
            },
            onClear = { onFilterChange(filter.copy(institutionIds = emptySet())) },
        )
        FilterPickerSection(
            title = "标的",
            groups = instrumentGroups,
            selectedIds = filter.instrumentIds,
            expanded = expandedPicker == "instrument",
            onToggleExpanded = {
              expandedPicker = if (expandedPicker == "instrument") null else "instrument"
            },
            onToggle = { id ->
              onFilterChange(
                  filter.copy(
                      instrumentIds =
                          if (id in filter.instrumentIds) {
                            filter.instrumentIds - id
                          } else {
                            filter.instrumentIds + id
                          }
                  )
              )
            },
            onClear = { onFilterChange(filter.copy(instrumentIds = emptySet())) },
        )
        Spacer(modifier = Modifier.height(12.dp))
      }
      HorizontalDivider(color = FolioDivider)
      Button(
          onClick = {
            scope
                .launch { sheetState.hide() }
                .invokeOnCompletion { if (!sheetState.isVisible) onDismiss() }
          },
          modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
          colors =
              ButtonDefaults.buttonColors(
                  containerColor = FolioGold,
                  contentColor = Color(0xFF2B1D0E),
              ),
      ) {
        Text(text = "查看 $resultCount 笔", style = MaterialTheme.typography.titleMedium)
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterChoiceSection(
    title: String,
    options: List<Pair<String, String>>,
    selectedId: String?,
    onSelected: (String?) -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp)) {
    Text(text = title, style = MaterialTheme.typography.labelMedium, color = FolioMuted)
    Spacer(modifier = Modifier.height(8.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      FolioModeChip(
          label = "全部",
          selected = selectedId == null,
          onClick = { onSelected(null) },
      )
      options.forEach { (id, label) ->
        FolioModeChip(label = label, selected = selectedId == id, onClick = { onSelected(id) })
      }
    }
  }
}

/**
 * Multi-select picker for dimensions with many options (institutions, instruments): a summary row
 * showing the current selection that expands into a scrollable, category-grouped option list with
 * check boxes. Tapping a row toggles it without collapsing the list; empty selection means "all".
 */
@Composable
private fun FilterPickerSection(
    title: String,
    groups: List<PickerGroup>,
    selectedIds: Set<String>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onToggle: (String) -> Unit,
    onClear: () -> Unit,
) {
  val allOptions = remember(groups) { groups.flatMap { it.options } }
  val selectedLabels = allOptions.filter { it.first in selectedIds }.map { it.second }
  val summary =
      when {
        selectedIds.isEmpty() -> "全部"
        selectedLabels.size == 1 -> selectedLabels.single()
        else -> "${selectedIds.size} 项已选"
      }

  Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable { onToggleExpanded() }
                .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(text = title, style = MaterialTheme.typography.labelMedium, color = FolioMuted)
      Spacer(modifier = Modifier.width(12.dp))
      Text(
          text = summary,
          style = MaterialTheme.typography.bodyMedium,
          color = if (selectedIds.isEmpty()) FolioInk else FolioGold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
      )
      Icon(
          imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
          contentDescription = null,
          tint = FolioMuted,
          modifier = Modifier.size(18.dp),
      )
    }
    if (expanded) {
      Column(
          modifier =
              Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())
      ) {
        PickerOptionRow(label = "全部", checked = selectedIds.isEmpty(), onClick = onClear)
        groups.forEach { group ->
          if (group.label.isNotEmpty()) {
            Text(
                text = group.label,
                style = MaterialTheme.typography.labelMedium,
                color = FolioMuted,
                modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 2.dp),
            )
          }
          group.options.forEach { (id, label) ->
            PickerOptionRow(
                label = label,
                checked = id in selectedIds,
                onClick = { onToggle(id) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun PickerOptionRow(label: String, checked: Boolean, onClick: () -> Unit) {
  Row(
      modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    PickerCheckIndicator(checked = checked)
    Spacer(modifier = Modifier.width(10.dp))
    Text(
        text = label,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal,
        color = if (checked) FolioGold else FolioInk,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
    )
  }
}

/** Small square check indicator: filled gold box with a check when selected, outline otherwise. */
@Composable
private fun PickerCheckIndicator(checked: Boolean) {
  Box(
      modifier =
          Modifier.size(18.dp)
              .clip(RoundedCornerShape(4.dp))
              .background(if (checked) FolioGoldSoft else Color.Transparent)
              .border(
                  width = if (checked) 0.dp else 1.5.dp,
                  color = if (checked) FolioGold else FolioDivider,
                  shape = RoundedCornerShape(4.dp),
              ),
      contentAlignment = Alignment.Center,
  ) {
    if (checked) {
      Icon(
          imageVector = Icons.Outlined.Check,
          contentDescription = null,
          tint = FolioGold,
          modifier = Modifier.size(14.dp),
      )
    }
  }
}
