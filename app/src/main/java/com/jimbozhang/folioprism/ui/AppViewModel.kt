package com.jimbozhang.folioprism.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.jimbozhang.folioprism.FolioPrismApplication
import androidx.lifecycle.viewModelScope
import com.jimbozhang.folioprism.data.history.HistoricalPriceService
import com.jimbozhang.folioprism.data.history.PriceCacheRepository
import com.jimbozhang.folioprism.data.price.OkHttpFetcher
import com.jimbozhang.folioprism.data.price.QuoteService
import com.jimbozhang.folioprism.data.price.SharedQuotes
import com.jimbozhang.folioprism.data.store.PortfolioRepository
import com.jimbozhang.folioprism.domain.calc.EventReplay
import com.jimbozhang.folioprism.domain.calc.HistoryCalculator
import com.jimbozhang.folioprism.domain.history.HistoryResult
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

    private val fetcher = OkHttpFetcher()
    // The process-wide repository: the UI and any in-process service observe
    // the same in-memory state, so one can never overwrite the other.
    private val repository: PortfolioRepository =
        (application as FolioPrismApplication).portfolioRepository
    private val priceCacheRepository = PriceCacheRepository(StoragePaths.priceCacheFile())
    private val quoteService = QuoteService(fetcher)
    private val historicalService = HistoricalPriceService(fetcher, priceCacheRepository)

    private val _state = MutableStateFlow<AppUiState>(AppUiState.Loading)
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    private val _historyState = MutableStateFlow<HistoryUiState>(HistoryUiState.Idle)
    val historyState: StateFlow<HistoryUiState> = _historyState.asStateFlow()

    // The in-flight history load, if any. Superseded (cancelled) on each new
    // range request so rapid range changes don't leave an orphaned network fetch
    // running for a range the user has already left.
    private var historyJob: Job? = null

    // Instrument ids with an in-flight on-demand quote fetch, so repeated
    // picks do not issue duplicate requests.
    private val quoteFetchesInFlight = mutableSetOf<String>()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.value = AppUiState.Loading
            val data = runCatching { repository.load() }.getOrElse { t ->
                _state.value = AppUiState.Error(t.message ?: t::class.java.simpleName)
                return@launch
            }
            _state.value = AppUiState.LoadingQuotes
            fetchQuotes(data)
        }
    }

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

    fun updateData(transform: (PortfolioData) -> PortfolioData) {
        viewModelScope.launch {
            val updated = runCatching { repository.update(transform) }.getOrElse {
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
        }
    }

    fun loadHistory(from: LocalDate, to: LocalDate) {
        val data = currentData() ?: return
        // Cancel any in-flight load for a previous range. Without this, a rapid
        // range change (e.g. left then right arrow) leaves the first load's
        // network fetch running for a range the user already moved away from.
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            try {
                // Match the status to what will actually happen: if everything is
                // already cached we are not "fetching" anything, so no wording is
                // needed — the spinner alone is enough.
                val fetching = historicalService.needsNetwork(data, from, to)
                _historyState.value = HistoryUiState.Loading(
                    if (fetching) MSG_FETCHING else null,
                )
                val startedAt = System.currentTimeMillis()
                // Cache scan and build run off the main thread so a range switch
                // never freezes the UI; the off-main window is also what lets the
                // loading state actually get its own frame.
                val fetched = withContext(Dispatchers.Default) {
                    historicalService.fetchAndCache(data, from, to)
                }
                val fetchedAt = System.currentTimeMillis()
                // The fetch is done: drop the "fetching" wording and keep only the
                // spinner while the result is computed.
                _historyState.value = HistoryUiState.Loading()
                val quotes = (_state.value as? AppUiState.Ready)?.quotes
                val currentFx = quotes?.fxRates ?: emptyMap()
                // End the curve at live prices when the range ends today, so it
                // matches the home screen and follows the market.
                val livePrices = quotes?.quotes?.mapValues { it.value.price }
                    ?: emptyMap()
                val calculated = withContext(Dispatchers.Default) {
                    HistoryCalculator.build(
                        data,
                        fetched.cache,
                        currentFx,
                        from,
                        to,
                        livePrices,
                    )
                }
                val calculatedAt = System.currentTimeMillis()
                android.util.Log.d(
                    "FolioPrismHistory",
                    "range=$from..$to fetch=${fetchedAt - startedAt}ms " +
                        "calc=${calculatedAt - fetchedAt}ms total=${calculatedAt - startedAt}ms",
                )
                // Per-instrument outcome (cached / fetched / failed / exhausted)
                // for on-device diagnostics of repeated "fetching" statuses.
                android.util.Log.d(
                    "FolioPrismHistory",
                    "fetching=$fetching logs=${fetched.logs.joinToString(" | ")}",
                )
                if (isActive) {
                    _historyState.value = HistoryUiState.Ready(
                        calculated.copy(logs = fetched.logs + calculated.logs),
                    )
                }
            } catch (e: CancellationException) {
                // Superseded by a newer range request; the replacement load owns
                // the state, so do nothing here.
            } catch (e: Exception) {
                if (isActive) {
                    _historyState.value = HistoryUiState.Error(
                        e.message ?: "历史行情计算失败",
                    )
                }
            }
        }
    }

    private companion object {
        const val MSG_FETCHING = "正在获取历史行情…"
    }

    /**
     * Fetches the quote of a single instrument that has no position yet, e.g.
     * one just added, and merges it into the current snapshot so editors can
     * prefill its price. Charts and totals are unaffected: only quoted price
     * data is added.
     */
    fun fetchQuoteFor(instrument: Instrument) {
        if (instrument.kind != InstrumentKind.QUOTED) return
        if (instrument.id in quoteFetchesInFlight) return
        val data = currentData() ?: return
        quoteFetchesInFlight += instrument.id
        viewModelScope.launch {
            try {
                val snapshot = runCatching {
                    quoteService.fetch(data, emptyMap(), extraInstruments = listOf(instrument))
                }.getOrNull() ?: return@launch
                val ready = _state.value as? AppUiState.Ready ?: return@launch
                val merged = ready.quotes.copy(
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
     * Looks up the display name of an instrument from its quote source so the
     * instrument editor can prefill the name field after the code is typed.
     * Best effort: unknown codes and failed requests report null.
     */
    fun lookupInstrumentName(instrument: Instrument, onResult: (String?) -> Unit) {
        val goldSource = (currentData()?.settings ?: Settings()).gold.defaultSource
        viewModelScope.launch {
            val name = runCatching { quoteService.lookupName(instrument, goldSource) }
                .getOrNull()
            onResult(name)
        }
    }

    fun setManualPrice(instrumentId: String, price: BigDecimal) {
        viewModelScope.launch {
            val data = currentData() ?: return@launch
            val updated = data.copy(
                instruments = data.instruments.map { instrument ->
                    if (instrument.id == instrumentId) {
                        instrument.copy(
                            quote = instrument.quote.copy(
                                mode = QuoteMode.MANUAL,
                                manualPrice = price,
                            ),
                        )
                    } else {
                        instrument
                    }
                },
            )
            runCatching { repository.save(updated) }
                .onSuccess {
                    _state.value = AppUiState.LoadingQuotes
                    fetchQuotes(it)
                }
                .onFailure {
                    _state.value = AppUiState.Error(it.message ?: it::class.java.simpleName)
                }
        }
    }

    fun saveLog(onResult: (Result<String>) -> Unit) {
        val logs = when (val state = _state.value) {
            is AppUiState.QuoteFailed -> state.logs
            else -> emptyList()
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    StoragePaths.logDir().mkdirs()
                    val stamp = DateTimeFormatter
                        .ofPattern("yyyy-MM-dd'T'HH-mm-ss")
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

    private suspend fun fetchQuotes(data: PortfolioData) {
        val positions = EventReplay.replay(data.events)
        val snapshot = runCatching {
            quoteService.fetch(data, positions)
        }.getOrElse { t ->
            QuoteSnapshot(
                failures = listOf(
                    QuoteFailure(
                        instrumentId = null,
                        instrumentCode = null,
                        instrumentName = null,
                        institutionIds = emptyList(),
                        kind = QuoteFailureKind.PRICE,
                        source = "quote-service",
                        message = t.message ?: "行情服务异常",
                        timestamp = OffsetDateTime.now().toString(),
                    ),
                ),
                logs = listOf("quote service failed: ${t.message}"),
            )
        }
        // The LAN web workbench serves this snapshot instead of fetching its
        // own quotes, so it always shows the same prices as the phone.
        SharedQuotes.publish(snapshot)
        _state.value = if (snapshot.failures.isEmpty()) {
            AppUiState.Ready(data, snapshot)
        } else {
            AppUiState.QuoteFailed(data, snapshot.failures, snapshot.logs)
        }
    }

    private fun currentData(): PortfolioData? = when (val state = _state.value) {
        is AppUiState.Ready -> state.data
        is AppUiState.QuoteFailed -> state.data
        else -> repository.data.value
    }
}
