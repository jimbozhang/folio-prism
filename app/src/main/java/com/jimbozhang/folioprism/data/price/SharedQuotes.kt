package com.jimbozhang.folioprism.data.price

import com.jimbozhang.folioprism.domain.quote.QuoteSnapshot
import java.time.OffsetDateTime

/**
 * The latest quote snapshot fetched by the app, shared in-process with the
 * LAN web server. The phone is the single quote source: the web page serves
 * this snapshot instead of fetching on its own, and its "refresh" button
 * re-reads whatever the app last fetched.
 */
object SharedQuotes {

    @Volatile
    var snapshot: QuoteSnapshot? = null
        private set

    /** When the app published [snapshot]; null before the first fetch. */
    @Volatile
    var fetchedAt: String? = null
        private set

    fun publish(quotes: QuoteSnapshot) {
        snapshot = quotes
        fetchedAt = OffsetDateTime.now().toString()
    }
}
