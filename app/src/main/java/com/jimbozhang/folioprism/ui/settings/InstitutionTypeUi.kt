package com.jimbozhang.folioprism.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.jimbozhang.folioprism.domain.model.InstitutionType
import com.jimbozhang.folioprism.ui.theme.FolioCoral
import com.jimbozhang.folioprism.ui.theme.FolioGold
import com.jimbozhang.folioprism.ui.theme.FolioPurple

internal fun InstitutionType.label(): String =
    when (this) {
      InstitutionType.BANK -> "银行"
      InstitutionType.BROKER -> "券商"
      InstitutionType.OTHER -> "其他"
    }

internal fun InstitutionType.icon(): ImageVector =
    when (this) {
      InstitutionType.BANK -> Icons.Outlined.AccountBalance
      InstitutionType.BROKER -> Icons.AutoMirrored.Outlined.ShowChart
      InstitutionType.OTHER -> Icons.Outlined.AccountBalanceWallet
    }

internal fun InstitutionType.accent(): Color =
    when (this) {
      InstitutionType.BANK -> FolioGold
      InstitutionType.BROKER -> FolioCoral
      InstitutionType.OTHER -> FolioPurple
    }
