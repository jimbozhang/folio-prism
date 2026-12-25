package com.jimbozhang.folioprism.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jimbozhang.folioprism.FolioPrismApplication
import com.jimbozhang.folioprism.data.price.OkHttpFetcher
import com.jimbozhang.folioprism.data.price.QuoteCacheStore
import com.jimbozhang.folioprism.data.price.QuoteService
import com.jimbozhang.folioprism.data.price.SharedQuotes
import com.jimbozhang.folioprism.data.store.PortfolioRepository
import com.jimbozhang.folioprism.domain.calc.EventReplay
import com.jimbozhang.folioprism.domain.calc.HistoryCalculator
import com.jimbozhang.folioprism.domain.model.Instrument
import com.jimbozhang.folioprism.domain.model.InstrumentKind
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.domain.model.QuoteMode
import com.jimbozhang.folioprism.domain.model.Settings
import com.jimbozhang.folioprism.domain.quote.QuoteFailure
import com.jimbozhang.folioprism.domain.quote.QuoteFailureKind
import com.jimbozhang.folioprism.domain.quote.QuoteSnapshot
import com.jimbozhang.folioprism.platform.storage.StoragePaths
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface AppUiState {
  data object Loading : AppUiState

  data object LoadingQuotes : AppUiState

  data class Ready(
      val data: PortfolioData,
      val quotes: QuoteSnapshot,
      val refreshing: Boolean = false,
  ) : AppUiState

  data class QuoteFailed(
      val data: PortfolioData,
      val failures: List<QuoteFailure>,
      val logs: List<String>,
  ) : AppUiState

  data class Error(val message: String) : AppUiState
}

class AppViewModel(application: Application) : AndroidViewModel(application) {

  // Tighter timeouts than the default client: live quotes are small responses that must not
  // stall the startup gate for long. History fetching uses its own default-timeout fetcher.
  private val fetcher = OkHttpFetcher(OkHttpFetcher.quickClient())
  // The process-wide repository and price-history service: the UI and any
  // in-process service (web workbench upload/download included) share the
  // same in-memory state, so none can overwrite the other with stale data.
  private val app = application as FolioPrismApplication
  private val repository: PortfolioRepository = app.portfolioRepository
  private val quoteCacheStore = QuoteCacheStore(StoragePaths.quotesCacheFile())
  private val quoteService = QuoteService(fetcher, cacheStore = quoteCacheStore)
  private val historicalService = app.historicalPriceService

  private val _state = MutableStateFlow<AppUiState>(AppUiState.Loading)
  val state: StateFlow<AppUiState> = _state.asStateFlow()

  private val _historyState = MutableStateFlow<HistoryUiState>(HistoryUiState.Idle)
  val historyState: StateFlow<HistoryUiState> = _historyState.asStateFlow()

  // The in-flight history computation, if any. Superseded (cancelled) on each
  // new range request so rapid range changes don't leave an orphaned job.
  private var historyJob: Job? = null

  // The in-flight maintenance run, if any. Superseded (cancelled) when newer
  // data arrives so stale event ledgers are not maintained.
  private var maintenanceJob: Job? = null

  // The last chart range requested, so a maintenance completion can rebuild
  // the curve with the freshly maintained history.
  private var lastHistoryRange: Pair<LocalDate, LocalDate>? = null

  // Instrument ids with an in-flight on-demand quote fetch, so repeated
  // picks do not issue duplicate requests.
  private val quoteFetchesInFlight = mutableSetOf<String>()

  init {
    load()
  }

  fun load() {
    viewModelScope.launch {
      _state.value = AppUiState.Loading
      val data =
          runCatching { repository.load() }
              .getOrElse { t ->
                _state.value = AppUiState.Error(t.message ?: t::class.java.simpleName)
                return@launch
              }
      _state.value = AppUiState.LoadingQuotes
      fetchQuotes(data)
      startMaintenance(data)
    }
  }

  /** Pull-to-refresh: same reuse rules as a cold start — frozen prices skip the network. */
  fun refreshQuotes() {
    viewModelScope.launch {
      val current = _state.value
      if (current is AppUiState.Ready && current.refreshing) return@launch
      val data = currentData() ?: return@launch
      if (current is AppUiState.Ready) {
        _state.value = current.copy(refreshing = true)
      } else {
        _state.value = AppUiState.LoadingQuotes
      }
      fetchQuotes(data)
    }
  }

  /**
   * Settings-page force refresh: re-requests every source, ignoring the price freeze rules. Also
   * runs price-history maintenance with the retry backoff bypassed, so a user-triggered refresh
   * probes every uncovered instrument even inside a window armed by an earlier failure.
   */
  fun forceRefreshQuotes() {
    viewModelScope.launch {
      val current = _state.value
      if (current is AppUiState.Ready && current.refreshing) return@launch
      val data = currentData() ?: return@launch
      if (current is AppUiState.Ready) {
        _state.value = current.copy(refreshing = true)
      } else {
        _state.value = AppUiState.LoadingQuotes
      }
      fetchQuotes(data, force = true)
      startMaintenance(data, force = true)
    }
  }

  fun updateData(transform: (PortfolioData) -> PortfolioData) {
    viewModelScope.launch {
      val updated =
          runCatching { repository.update(transform) }
              .getOrElse {
                _state.value = AppUiState.Error(it.message ?: it::class.java.simpleName)
                return@launch
              }
      _historyState.value = HistoryUiState.Idle
      // Keep the last fetched quotes: prices are refreshed only on startup
      // and on explicit user refresh.
      val ready = _state.value as? AppUiState.Ready
      if (ready != null) {
        _state.value = ready.copy(data = updated)
      } else {
        _state.value = AppUiState.LoadingQuotes
        fetchQuotes(updated)
      }
      // Data changed: the lifecycle windows may have moved (new position,
      // closed position, transfer), so maintain the history again.
      startMaintenance(updated)
    }
  }

  /**
   * Runs price-history maintenance in the background: fetches whatever holding windows are not
   * covered yet and stores them. Charts never fetch — they read the maintained history — so a
   * maintenance completion rebuilds the currently shown range if one exists.
   */
  private fun startMaintenance(data: PortfolioData, force: Boolean = false) {
    maintenanceJob?.cancel()
    maintenanceJob = viewModelScope.launch {
      android.util.Log.d(
          "FolioPrismHistory",
          "maintenance start: ${data.instruments.size} instruments" +
              if (force) " (forced)" else "",
      )
      // A swallowed exception here would leave maintenance silently dead: log it.
      val result =
          runCatching {
                historicalService.maintain(
                    data,
                    LocalDate.now(),
                    force = force,
                    onProgress = { line -> android.util.Log.d("FolioPrismHistory", line) },
                )
              }
              .onFailure { android.util.Log.e("FolioPrismHistory", "maintenance failed", it) }
              .getOrNull() ?: return@launch
      android.util.Log.d(
          "FolioPrismHistory",
          "maintenance logs=${result.logs.joinToString(" | ")}",
      )
      val range = lastHistoryRange
      if (range != null) {
        loadHistory(range.first, range.second)
      }
    }
  }

  /**
   * Computes the curve for a range purely from the maintained history: no network access ever
   * happens here. Fetching is the maintenance job's job; when maintenance completes it re-invokes
   * this for the last requested range.
   */
  fun loadHistory(from: LocalDate, to: LocalDate) {
    val data = currentData() ?: return
    lastHistoryRange = from to to
    // Cancel any in-flight computation for a previous range. Without this, a
    // rapid range change (e.g. left then right arrow) leaves the first job
    // running for a range the user already moved away from.
    historyJob?.cancel()
    historyJob = viewModelScope.launch {
      try {
        _historyState.value = HistoryUiState.Loading
        val startedAt = System.currentTimeMillis()
        // History scan and build run off the main thread so a range switch
        // never freezes the UI; the off-main window is also what lets the
        // loading state actually get its own frame.
        val history = historicalService.snapshot()
        val quotes = (_state.value as? AppUiState.Ready)?.quotes
        val currentFx = quotes?.fxRates ?: emptyMap()
        // End the curve at live prices when the range ends today, so it
        // matches the home screen and follows the market.
        val livePrices = quotes?.quotes?.mapValues { it.value.price } ?: emptyMap()
        val calculated =
            withContext(Dispatchers.Default) {
              HistoryCalculator.build(data, history, currentFx, from, to, livePrices)
            }
        val calcMs = System.currentTimeMillis() - startedAt
        android.util.Log.d("FolioPrismHistory", "range=$from..$to calc=${calcMs}ms")
        if (isActive) {
          _historyState.value = HistoryUiState.Ready(calculated)
        }
      } catch (e: CancellationException) {
        // Superseded by a newer range request; the replacement load owns
        // the state, so do nothing here.
      } catch (e: Exception) {
        if (isActive) {
          _historyState.value = HistoryUiState.Error(e.message ?: "历史行情计算失败")
        }
      }
    }
  }

  /**
   * Fetches the quote of a single instrument that has no position yet, e.g. one just added, and
   * merges it into the current snapshot so editors can prefill its price. Charts and totals are
   * unaffected: only quoted price data is added.
   */
  fun fetchQuoteFor(instrument: Instrument) {
    if (instrument.kind != InstrumentKind.QUOTED) return
    if (instrument.id in quoteFetchesInFlight) return
    val data = currentData() ?: return
    quoteFetchesInFlight += instrument.id
    viewModelScope.launch {
      try {
        val snapshot =
            runCatching {
                  quoteService.fetch(
                      data,
                      emptyMap(),
                      extraInstruments = listOf(instrument),
                  )
                }
                .getOrNull() ?: return@launch
        val ready = _state.value as? AppUiState.Ready ?: return@launch
        val merged =
            ready.quotes.copy(
                quotes = ready.quotes.quotes + snapshot.quotes,
                fxRates = ready.quotes.fxRates + snapshot.fxRates,
            )
        _state.value = ready.copy(quotes = merged)
      } finally {
        quoteFetchesInFlight -= instrument.id
      }
    }
  }

  /**
   * Looks up the display name of an instrument from its quote source so the instrument editor can
   * prefill the name field after the code is typed. Best effort: unknown codes and failed requests
   * report null.
   */
  fun lookupInstrumentName(instrument: Instrument, onResult: (String?) -> Unit) {
    val goldSource = (currentData()?.settings ?: Settings()).gold.defaultSource
    viewModelScope.launch {
      val name = runCatching { quoteService.lookupName(instrument, goldSource) }.getOrNull()
      onResult(name)
    }
  }

  fun setManualPrice(instrumentId: String, price: BigDecimal) {
    viewModelScope.launch {
      val data = currentData() ?: return@launch
      val updated =
          data.copy(
              instruments =
                  data.instruments.map { instrument ->
                    if (instrument.id == instrumentId) {
                      instrument.copy(
                          quote =
                              instrument.quote.copy(
                                  mode = QuoteMode.MANUAL,
                                  manualPrice = price,
                              )
                      )
                    } else {
                      instrument
                    }
                  }
          )
      runCatching { repository.save(updated) }
          .onSuccess {
            _state.value = AppUiState.LoadingQuotes
            fetchQuotes(it)
          }
          .onFailure { _state.value = AppUiState.Error(it.message ?: it::class.java.simpleName) }
    }
  }

  fun saveLog(onResult: (Result<String>) -> Unit) {
    val logs =
        when (val state = _state.value) {
          is AppUiState.QuoteFailed -> state.logs
          else -> emptyList()
        }
    viewModelScope.launch {
      val result =
          withContext(Dispatchers.IO) {
            runCatching {
              StoragePaths.logDir().mkdirs()
              val stamp =
                  DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH-mm-ss")
                      .format(java.time.LocalDateTime.now())
              val file = File(StoragePaths.logDir(), "folio-prism-$stamp.log")
              file.writeText(
                  logs.joinToString("\n").ifBlank { "no entries" },
                  Charsets.UTF_8,
              )
              file.absolutePath
            }
          }
      onResult(result)
    }
  }

  private suspend fun fetchQuotes(data: PortfolioData, force: Boolean = false) {
    val positions = EventReplay.replay(data.events)
    val snapshot =
        runCatching { quoteService.fetch(data, positions, force = force) }
            .getOrElse { t ->
              QuoteSnapshot(
                  failures =
                      listOf(
                          QuoteFailure(
                              instrumentId = null,
                              instrumentCode = null,
                              instrumentName = null,
                              institutionIds = emptyList(),
                              kind = QuoteFailureKind.PRICE,
                              source = "quote-service",
                              message = t.message ?: "行情服务异常",
                              timestamp = OffsetDateTime.now().toString(),
                          )
                      ),
                  logs = listOf("quote service failed: ${t.message}"),
              )
            }
    Log.d(
        "FolioPrismQuote",
        "force=$force failures=${snapshot.failures.size} " + snapshot.logs.joinToString(" | "),
    )
    // The LAN web workbench serves this snapshot instead of fetching its
    // own quotes, so it always shows the same prices as the phone.
    SharedQuotes.publish(snapshot)
    _state.value =
        if (snapshot.failures.isEmpty()) {
          AppUiState.Ready(data, snapshot)
        } else {
          AppUiState.QuoteFailed(data, snapshot.failures, snapshot.logs)
        }
  }

  private fun currentData(): PortfolioData? =
      when (val state = _state.value) {
        is AppUiState.Ready -> state.data
        is AppUiState.QuoteFailed -> state.data
        else -> repository.data.value
      }
}
