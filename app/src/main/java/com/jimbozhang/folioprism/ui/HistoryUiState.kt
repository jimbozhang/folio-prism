package com.jimbozhang.folioprism.ui

import com.jimbozhang.folioprism.domain.history.HistoryResult

sealed interface HistoryUiState {
  data object Idle : HistoryUiState

  /**
   * A history computation is in flight. It never touches the network (that is the maintenance job's
   * role), so the UI shows only the spinner.
   */
  data object Loading : HistoryUiState

  data class Ready(val result: HistoryResult) : HistoryUiState

  data class Error(val message: String) : HistoryUiState
}
