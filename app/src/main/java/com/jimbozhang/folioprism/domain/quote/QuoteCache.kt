package com.jimbozhang.folioprism.domain.quote

import kotlinx.serialization.Serializable

/**
 * One cached live quote. The cache exists so a startup or a pull-to-refresh can skip the network
 * for prices that provably cannot have changed since the last fetch (e.g. an OTC fund NAV between
 * its daily publications), so each entry keeps the source's own [updateTime] stamp and the
 * wall-clock [fetchedAt] of the fetch that produced it — the reuse rules judge freshness by these,
 * never by the current time alone.
 */
@Serializable
data class QuoteCacheEntry(
    val price: String,
    val currency: String,
    val name: String,
    /** The source's own as-of stamp (fund NAV date, exchange quote time, ...). */
    val updateTime: String,
    val source: String,
    /**
     * The quote route key ("FundBatch", "TencentEtf", "TencentHk") the entry was cached for; reuse
     * requires the instrument's current route to match, so changing an instrument's quote source
     * invalidates its cached entry.
     */
    val route: String,
    /** OffsetDateTime of the fetch that produced this entry; kept unchanged across reuses. */
    val fetchedAt: String,
)

/**
 * The cached FX response from open.er-api.com. This source republishes the rates once a day and
 * stamps every response with its own validity window (`time_last_update_unix` /
 * `time_next_update_unix`), so [rates] are byte-identical to a fresh fetch until [nextUpdateUnix] —
 * reusing them inside the window is not a stale price, it is the currently published one.
 */
@Serializable
data class FxCache(
    /** CNY per unit of foreign currency, keyed by currency code ("USD", "HKD"). */
    val rates: Map<String, String> = emptyMap(),
    /** Epoch seconds of the response's `time_last_update_unix`; 0 when unknown. */
    val lastUpdateUnix: Long = 0,
    /** Epoch seconds of the response's `time_next_update_unix`; the rates are valid until then. */
    val nextUpdateUnix: Long = 0,
    /** OffsetDateTime of the fetch that produced these rates. */
    val fetchedAt: String = "",
)

/**
 * The persisted last-fetched live quotes (quotes-cache.json): a startup accelerator for the sources
 * with a publication schedule. It is not a price-history substitute — it only feeds an instrument
 * while its source has not published a newer value, and it is never a fallback for prices the
 * sources have moved on (see the reuse rules in QuoteReuse).
 */
@Serializable
data class QuoteCache(
    val schemaVersion: Int = 1,
    /** OffsetDateTime of the last write. */
    val updatedAt: String = "",
    /** The last successful FX fetch, reusable while the publisher's window has not elapsed. */
    val fx: FxCache? = null,
    val entries: Map<String, QuoteCacheEntry> = emptyMap(),
)
