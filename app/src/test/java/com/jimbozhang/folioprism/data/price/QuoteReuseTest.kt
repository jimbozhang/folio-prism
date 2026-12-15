package com.jimbozhang.folioprism.data.price

import com.jimbozhang.folioprism.domain.quote.FxCache
import com.jimbozhang.folioprism.domain.quote.QuoteCacheEntry
import com.jimbozhang.folioprism.domain.quote.QuoteRoute
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuoteReuseTest {

  private fun at(iso: String): ZonedDateTime = ZonedDateTime.parse(iso)

  private val cnOpen = LocalTime.of(9, 30)
  private val cnClose = LocalTime.of(15, 0)
  private val hkClose = LocalTime.of(16, 0)

  private fun fundEntry(updateTime: String) =
      QuoteCacheEntry(
          price = "1.0",
          currency = "CNY",
          name = "Fund",
          updateTime = updateTime,
          source = "eastmoney fundmobapi (batch)",
          route = "FundBatch",
          fetchedAt = "2026-12-15T20:00:00+08:00",
      )

  @Test
  fun onlyFrozenSourcesGetCacheRouteKeys() {
    assertEquals("FundBatch", QuoteReuse.cacheableRouteKey(QuoteRoute.FundBatch))
    assertEquals("TencentEtf", QuoteReuse.cacheableRouteKey(QuoteRoute.TencentEtf))
    assertEquals("TencentHk", QuoteReuse.cacheableRouteKey(QuoteRoute.TencentHk))
    assertNull(QuoteReuse.cacheableRouteKey(QuoteRoute.TencentUs))
    assertNull(QuoteReuse.cacheableRouteKey(QuoteRoute.GoldSge))
    assertNull(QuoteReuse.cacheableRouteKey(QuoteRoute.GoldXau))
    assertNull(QuoteReuse.cacheableRouteKey(QuoteRoute.Manual))
    assertNull(QuoteReuse.cacheableRouteKey(QuoteRoute.None))
  }

  @Test
  fun navDateParsesSourceStamps() {
    assertEquals(LocalDate.of(2026, 11, 11), QuoteReuse.navDate("2026-11-11"))
    assertEquals(LocalDate.of(2026, 11, 11), QuoteReuse.navDate("20261111"))
    assertEquals(LocalDate.of(2026, 11, 11), QuoteReuse.navDate("2026-11-11 19:00:00"))
    assertNull(QuoteReuse.navDate(""))
    assertNull(QuoteReuse.navDate("n/a"))
    assertNull(QuoteReuse.navDate("2026-13-45"))
  }

  @Test
  fun expectedNavDateFlipsAtPublishCutoff() {
    // Before 19:30 Beijing time the newest NAV is still yesterday's.
    assertEquals(
        LocalDate.of(2026, 12, 14),
        QuoteReuse.expectedNavDate(at("2026-12-15T19:29:00+08:00")),
    )
    // At 19:30 today's NAV is expected.
    assertEquals(
        LocalDate.of(2026, 12, 15),
        QuoteReuse.expectedNavDate(at("2026-12-15T19:30:00+08:00")),
    )
  }

  @Test
  fun expectedNavDateRollsWeekendsBackToFriday() {
    // Monday morning: only Friday's NAV has published.
    assertEquals(
        LocalDate.of(2026, 12, 11),
        QuoteReuse.expectedNavDate(at("2026-12-14T08:00:00+08:00")),
    )
    // Saturday evening: Friday's NAV is still the latest.
    assertEquals(
        LocalDate.of(2026, 12, 11),
        QuoteReuse.expectedNavDate(at("2026-12-12T20:00:00+08:00")),
    )
  }

  @Test
  fun canReuseFundRequiresTheLatestNavDate() {
    val now = at("2026-12-15T20:00:00+08:00")
    assertTrue(QuoteReuse.canReuseFund(fundEntry("2026-12-15"), now))
    assertFalse(QuoteReuse.canReuseFund(fundEntry("2026-12-14"), now))
    assertFalse(QuoteReuse.canReuseFund(fundEntry(""), now))
  }

  @Test
  fun canReuseFundAcceptsNavsPublishedBeforeTheCutoff() {
    // 18:00 Beijing, before the 19:30 cutoff: yesterday's NAV is the expected latest. A fund that
    // published today's NAV early is still the freshest holder, so its entry stays reusable.
    val now = at("2026-12-15T18:00:00+08:00")
    assertTrue(QuoteReuse.canReuseFund(fundEntry("2026-12-15"), now))
    assertTrue(QuoteReuse.canReuseFund(fundEntry("2026-12-14"), now))
    assertFalse(QuoteReuse.canReuseFund(fundEntry("2026-12-13"), now))
  }

  @Test
  fun lastCloseIsNullWhileTheMarketIsOpen() {
    assertNull(QuoteReuse.lastClose(at("2026-12-15T14:00:00+08:00"), cnOpen, cnClose))
  }

  @Test
  fun lastCloseIsTodayOnceTheMarketHasClosed() {
    assertEquals(
        LocalDate.of(2026, 12, 15),
        QuoteReuse.lastClose(at("2026-12-15T15:00:00+08:00"), cnOpen, cnClose),
    )
  }

  @Test
  fun lastCloseBeforeOpenIsThePreviousWeekday() {
    assertEquals(
        LocalDate.of(2026, 12, 14),
        QuoteReuse.lastClose(at("2026-12-15T08:00:00+08:00"), cnOpen, cnClose),
    )
    // Monday morning rolls back to Friday.
    assertEquals(
        LocalDate.of(2026, 12, 11),
        QuoteReuse.lastClose(at("2026-12-14T08:00:00+08:00"), cnOpen, cnClose),
    )
  }

  @Test
  fun lastCloseOnWeekendIsFriday() {
    assertEquals(
        LocalDate.of(2026, 12, 11),
        QuoteReuse.lastClose(at("2026-12-12T10:00:00+08:00"), cnOpen, cnClose),
    )
  }

  @Test
  fun cnSessionReuseSpansTheOvernightFreeze() {
    val fetched = "2026-12-15T16:30:00+08:00" // Tuesday, after the CN close
    // Same evening: still Tuesday's close.
    assertTrue(QuoteReuse.canReuseCnSession(fetched, at("2026-12-15T20:00:00+08:00")))
    // Wednesday before the open: Tuesday's close is still the latest.
    assertTrue(QuoteReuse.canReuseCnSession(fetched, at("2026-12-16T08:00:00+08:00")))
    // Wednesday after the close: a new frozen window, the entry is stale.
    assertFalse(QuoteReuse.canReuseCnSession(fetched, at("2026-12-16T16:30:00+08:00")))
  }

  @Test
  fun entriesFetchedWhileTheMarketWasOpenAreNeverReused() {
    val intraday = "2026-12-15T14:00:00+08:00" // Tuesday, inside both sessions
    assertFalse(QuoteReuse.canReuseCnSession(intraday, at("2026-12-15T20:00:00+08:00")))
    assertFalse(QuoteReuse.canReuseHkSession(intraday, at("2026-12-15T15:45:00+08:00")))
  }

  @Test
  fun hkStaysUnfrozenAfterCnHasClosed() {
    // 15:45: CN is closed (a 15:30 fetch is frozen) but HK is still trading.
    assertTrue(
        QuoteReuse.canReuseCnSession("2026-12-15T15:30:00+08:00", at("2026-12-15T15:45:00+08:00"))
    )
    assertFalse(
        QuoteReuse.canReuseHkSession("2026-12-15T15:30:00+08:00", at("2026-12-15T15:45:00+08:00"))
    )
    // 16:30: both closed; a post-HK-close fetch is reusable.
    assertTrue(
        QuoteReuse.canReuseHkSession("2026-12-15T16:30:00+08:00", at("2026-12-15T16:30:00+08:00"))
    )
  }

  @Test
  fun unparseableStampsAnswerDoNotReuse() {
    assertFalse(QuoteReuse.canReuseCnSession("not a timestamp", at("2026-12-15T20:00:00+08:00")))
    assertFalse(QuoteReuse.canReuseHkSession("", at("2026-12-15T20:00:00+08:00")))
  }

  @Test
  fun canReuseFxWithinThePublisherWindow() {
    val now = at("2026-12-15T20:00:00+08:00")
    val fx =
        FxCache(
            rates = mapOf("USD" to "7.1", "HKD" to "0.9"),
            lastUpdateUnix = now.toEpochSecond() - 3600,
            nextUpdateUnix = now.toEpochSecond() + 3600,
            fetchedAt = "2026-12-15T19:00:00+08:00",
        )
    assertTrue(QuoteReuse.canReuseFx(fx, now))
    // The window has elapsed: a fresh fetch is required.
    assertFalse(QuoteReuse.canReuseFx(fx.copy(nextUpdateUnix = now.toEpochSecond() - 1), now))
    // Unknown window (stamps missing): the safe direction is an extra request.
    assertFalse(QuoteReuse.canReuseFx(fx.copy(nextUpdateUnix = 0), now))
    // Empty rates never reuse.
    assertFalse(QuoteReuse.canReuseFx(fx.copy(rates = emptyMap()), now))
  }

  @Test
  fun rulesRunInBeijingTimeRegardlessOfDeviceZone() {
    // 2026-12-15T20:00Z is 2026-12-16T04:00 in Beijing: Wednesday, before the CN open.
    val nowUtc = ZonedDateTime.parse("2026-12-15T20:00:00Z")
    // Tuesday's close is still the latest frozen window.
    assertTrue(QuoteReuse.canReuseCnSession("2026-12-15T16:30:00+08:00", nowUtc))
    // And the newest expected NAV date is Tuesday's, not Wednesday's.
    assertEquals(LocalDate.of(2026, 12, 15), QuoteReuse.expectedNavDate(nowUtc))
  }
}
