package com.jimbozhang.folioprism.data.web

import com.jimbozhang.folioprism.data.price.SharedQuotes
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.domain.quote.QuoteFailure
import com.jimbozhang.folioprism.domain.quote.QuoteFailureKind
import com.jimbozhang.folioprism.domain.quote.QuoteSnapshot
import java.time.OffsetDateTime

/**
 * Quote access for the web module, backed by the phone app's latest snapshot. The web never fetches
 * from online sources: every request (including a page reload) re-reads whatever the app last
 * fetched, so the browser always shows the same prices as the phone.
 */
class WebQuoteStore(
    private val snapshotProvider: () -> QuoteSnapshot? = { SharedQuotes.snapshot },
    private val fetchedAtProvider: () -> String? = { SharedQuotes.fetchedAt },
) : QuoteSource {

  override suspend fun ensure(data: PortfolioData): QuoteSnapshot =
      snapshotProvider() ?: missingSnapshot()

  override fun fetchedAt(): String? = fetchedAtProvider()

  private fun missingSnapshot(): QuoteSnapshot =
      QuoteSnapshot(
          failures =
              listOf(
                  QuoteFailure(
                      instrumentId = null,
                      instrumentCode = null,
                      instrumentName = null,
                      institutionIds = emptyList(),
                      kind = QuoteFailureKind.PRICE,
                      source = "phone",
                      message = "手机端尚未获取行情，请先在 App 内刷新行情",
                      timestamp = OffsetDateTime.now().toString(),
                  )
              ),
          logs = listOf("no quote snapshot from the app yet"),
      )
}
