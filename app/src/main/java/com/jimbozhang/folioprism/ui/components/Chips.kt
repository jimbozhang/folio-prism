package com.jimbozhang.folioprism.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.jimbozhang.folioprism.ui.theme.FolioGold
import com.jimbozhang.folioprism.ui.theme.FolioGoldSoft
import com.jimbozhang.folioprism.ui.theme.FolioInk
import com.jimbozhang.folioprism.ui.theme.FolioMuted

@Composable
fun FolioFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    enabled: Boolean = true,
) {
  FilterChip(
      selected = selected,
      onClick = onClick,
      label = { Text(label) },
      enabled = enabled,
      colors =
          FilterChipDefaults.filterChipColors(
              containerColor = Color.White,
              labelColor = FolioInk,
              selectedContainerColor = FolioGoldSoft,
              selectedLabelColor = FolioInk,
              selectedLeadingIconColor = FolioGold,
          ),
  )
}

/**
 * Compact mode chip: a rounded rectangle that warms to gold when selected. Used for the small
 * toggles and mode pickers that sit above charts and inside the range picker.
 */
@Composable
fun FolioModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
  Box(
      modifier =
          Modifier.clip(RoundedCornerShape(8.dp))
              .background(if (selected) Color(0xFFFDEFD8) else Color(0xFFF3F4F3))
              .clickable(onClick = onClick)
              .padding(horizontal = 10.dp, vertical = 5.dp)
  ) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = if (selected) FolioGold else FolioMuted,
    )
  }
}

@Composable
fun <T> OptionChips(
    options: List<Pair<T, String>>,
    selected: T,
    onSelected: (T) -> Unit,
    enabled: Boolean = true,
) {
  Row(
      modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    options.forEach { (value, label) ->
      FolioFilterChip(
          selected = value == selected,
          onClick = { onSelected(value) },
          label = label,
          enabled = enabled,
      )
    }
  }
}
