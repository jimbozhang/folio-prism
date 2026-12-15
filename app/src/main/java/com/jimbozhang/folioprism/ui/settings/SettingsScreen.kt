package com.jimbozhang.folioprism.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Diamond
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.jimbozhang.folioprism.data.web.WebDataService
import com.jimbozhang.folioprism.data.web.WebDataUiState
import com.jimbozhang.folioprism.domain.model.Instrument
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.platform.storage.StoragePaths
import com.jimbozhang.folioprism.ui.components.FolioSwitch
import com.jimbozhang.folioprism.ui.components.SingleDatePickerDialog
import com.jimbozhang.folioprism.ui.theme.FolioBlue
import com.jimbozhang.folioprism.ui.theme.FolioDivider
import com.jimbozhang.folioprism.ui.theme.FolioGold
import com.jimbozhang.folioprism.ui.theme.FolioGreen
import com.jimbozhang.folioprism.ui.theme.FolioMuted
import java.time.LocalDate

private enum class SettingsPage {
  MAIN,
  INSTITUTIONS,
  INSTRUMENTS,
  CATEGORIES,
  GOLD,
}

@Composable
fun SettingsScreen(
    data: PortfolioData,
    isRefreshing: Boolean,
    onForceRefresh: () -> Unit,
    onUpdateData: ((PortfolioData) -> PortfolioData) -> Unit,
    onLookupInstrumentName: (Instrument, (String?) -> Unit) -> Unit,
    contentPadding: PaddingValues,
) {
  var page by remember { mutableStateOf(SettingsPage.MAIN) }

  BackHandler(enabled = page != SettingsPage.MAIN) { page = SettingsPage.MAIN }
  if (page == SettingsPage.INSTITUTIONS) {
    InstitutionManagementScreen(
        data = data,
        onBack = { page = SettingsPage.MAIN },
        onUpdateData = onUpdateData,
    )
    return
  }
  if (page == SettingsPage.INSTRUMENTS) {
    InstrumentManagementScreen(
        data = data,
        onBack = { page = SettingsPage.MAIN },
        onUpdateData = onUpdateData,
        onLookupName = onLookupInstrumentName,
    )
    return
  }
  if (page == SettingsPage.CATEGORIES) {
    CategoryManagementScreen(
        data = data,
        onBack = { page = SettingsPage.MAIN },
        onUpdateData = onUpdateData,
    )
    return
  }
  if (page == SettingsPage.GOLD) {
    GoldManagementScreen(
        data = data,
        onBack = { page = SettingsPage.MAIN },
        onUpdateData = onUpdateData,
    )
    return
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
    item { Text(text = "设置", style = MaterialTheme.typography.headlineSmall) }

    item {
      SettingsCard("数据") {
        Text(
            text = StoragePaths.dataDir().absolutePath,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text =
                "机构 ${data.institutions.size} · 标的 ${data.instruments.size} · 事件 ${data.events.size}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "备份保留 ${data.settings.backup.retainCount} 份",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    item {
      SettingsCard("行情") {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(text = "强制全部刷新", style = MaterialTheme.typography.bodyMedium)
            Text(
                text = "无视价格冻结区间，立即重新请求全部行情源",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Button(
              onClick = onForceRefresh,
              enabled = !isRefreshing,
          ) {
            Text(if (isRefreshing) "刷新中…" else "刷新")
          }
        }
      }
    }

    item {
      val defaultFrom =
          data.settings.charts.defaultFrom?.let { s ->
            runCatching { LocalDate.parse(s) }.getOrNull()
          }
      ChartsSettingsCard(
          defaultFrom = defaultFrom,
          mergeRelays = data.settings.charts.mergeCashRelays,
          onSetDefaultFrom = { date ->
            onUpdateData {
              it.copy(
                  settings =
                      it.settings.copy(
                          charts = it.settings.charts.copy(defaultFrom = date?.toString())
                      )
              )
            }
          },
          onSetMergeRelays = { enabled ->
            onUpdateData {
              it.copy(
                  settings =
                      it.settings.copy(charts = it.settings.charts.copy(mergeCashRelays = enabled))
              )
            }
          },
      )
    }

    item { WebDataCard() }

    item {
      SettingsCard("管理") {
        ManagementLinkRow(
            icon = Icons.Outlined.AccountBalance,
            accent = FolioGold,
            title = "机构",
            trailing = "${data.institutions.size} 个",
            onClick = { page = SettingsPage.INSTITUTIONS },
        )
        HorizontalDivider(color = FolioDivider)
        ManagementLinkRow(
            icon = Icons.AutoMirrored.Outlined.ShowChart,
            accent = FolioBlue,
            title = "标的",
            trailing = "${data.instruments.size} 个",
            onClick = { page = SettingsPage.INSTRUMENTS },
        )
        HorizontalDivider(color = FolioDivider)
        ManagementLinkRow(
            icon = Icons.Outlined.PieChart,
            accent = FolioGreen,
            title = "类别与再平衡",
            trailing = "${data.settings.categories.size} 个",
            onClick = { page = SettingsPage.CATEGORIES },
        )
        HorizontalDivider(color = FolioDivider)
        ManagementLinkRow(
            icon = Icons.Outlined.Diamond,
            accent = FolioGold,
            title = "黄金价格修正",
            trailing = data.settings.gold.defaultSource,
            onClick = { page = SettingsPage.GOLD },
        )
      }
    }
  }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
  Card(
      modifier = Modifier.fillMaxWidth(),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
  ) {
    Column(modifier = Modifier.padding(14.dp)) {
      Text(text = title, style = MaterialTheme.typography.titleSmall)
      Spacer(modifier = Modifier.height(4.dp))
      content()
    }
  }
}

/**
 * Chart display preferences: the default start date (clearable back to the built-in defaults) and
 * the toggle for collapsing cash pass-through legs in rebalance stats.
 */
@Composable
private fun ChartsSettingsCard(
    defaultFrom: LocalDate?,
    onSetDefaultFrom: (LocalDate?) -> Unit,
    mergeRelays: Boolean,
    onSetMergeRelays: (Boolean) -> Unit,
) {
  var showPicker by remember { mutableStateOf(false) }
  val today = LocalDate.now()
  SettingsCard("图表") {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .clickable(onClick = { showPicker = true })
                .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(text = "默认起始日期", style = MaterialTheme.typography.bodyMedium)
        Text(
            text =
                defaultFrom?.let { "${it.year} 年 ${it.monthValue} 月 ${it.dayOfMonth} 日" }
                    ?: "未设置（资产走势自本年，类别盈亏自本月）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Icon(
          imageVector = Icons.Outlined.ExpandMore,
          contentDescription = null,
          tint = FolioMuted,
      )
    }
    if (defaultFrom != null) {
      Text(
          text = "恢复默认",
          style = MaterialTheme.typography.bodySmall,
          color = FolioGold,
          modifier =
              Modifier.clickable(onClick = { onSetDefaultFrom(null) }).padding(vertical = 6.dp),
      )
    }
    HorizontalDivider(color = FolioDivider)
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(text = "调仓智能合并", style = MaterialTheme.typography.bodyMedium)
        Text(
            text = "先卖出再经现金买入其他标的、金额相近时记为一笔调仓",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      FolioSwitch(checked = mergeRelays, onCheckedChange = onSetMergeRelays)
    }
  }
  if (showPicker) {
    SingleDatePickerDialog(
        initial = defaultFrom ?: today,
        maxDate = today,
        onDismiss = { showPicker = false },
        onSelected = { onSetDefaultFrom(it) },
    )
  }
}

@Composable
private fun WebDataCard() {
  val context = LocalContext.current
  val webState = WebDataService.state.collectAsState().value
  val active = webState is WebDataUiState.Running || webState is WebDataUiState.Starting
  SettingsCard("局域网数据服务") {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Column(modifier = Modifier.weight(1f)) {
        Text(text = "在电脑浏览器中查看图表、编辑流水", style = MaterialTheme.typography.bodyMedium)
        Text(
            text = "手机与电脑需在同一局域网",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      FolioSwitch(
          checked = active,
          onCheckedChange = { on ->
            if (on) WebDataService.start(context) else WebDataService.stop(context)
          },
      )
    }
    if (active) {
      Spacer(modifier = Modifier.height(8.dp))
      Text(
          text = "服务运行期间请勿在手机端编辑数据；网页端的修改需重启 app 后才能在手机上显示。",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error,
      )
    }
    when (val s = webState) {
      is WebDataUiState.Running -> {
        Spacer(modifier = Modifier.height(8.dp))
        SelectionContainer {
          Text(
              text = s.url,
              style = MaterialTheme.typography.bodySmall,
              fontFamily = FontFamily.Monospace,
          )
        }
      }
      is WebDataUiState.Failed -> {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = s.message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
      }
      else -> Unit
    }
  }
}
