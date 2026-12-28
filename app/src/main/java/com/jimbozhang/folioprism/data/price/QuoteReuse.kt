package com.jimbozhang.folioprism.data.price

import com.jimbozhang.folioprism.domain.quote.FxCache
import com.jimbozhang.folioprism.domain.quote.QuoteCacheEntry
import com.jimbozhang.folioprism.domain.quote.QuoteRoute
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The freshness rules that decide whether a cached quote can skip the network. Each rule mirrors a
 * source's publication schedule:
 *
 * - OTC funds: the NAV publishes once a day in the evening (Beijing) and is fixed otherwise, so a
 *   cached entry whose NAV date is not older than the latest expected publication date is reused.
 * - CN on-exchange (ETF/bond) and HK quotes: the price freezes at the close and stays frozen until
 *   the next open, so a cache fetched inside the current closed window is reused.
 * - FX: open.er-api.com republishes the rates once a day and stamps every response with its own
 *   validity window, so cached rates inside the window are reused — identical to a fresh fetch.
 * - US quotes and gold: never reused. Since 2026-12-06 the major US exchanges (Nasdaq, NYSE Arca,
 *   Cboe EDGX, MEMX, 24X) trade 23 hours a day, five days a week, with only a one-hour halt whose
 *   exact clock time is not publicly pinned down; spot XAU trades ~23h/day with a 1-hour
 *   maintenance break and SGE AU9999 has a night session. Neither has a frozen window precise
 *   enough to reuse safely — guessing one would risk a stale price.
 *
 * All rules run in Beijing time regardless of the device zone. A rule that cannot parse the cached
 * stamps answers "do not reuse" — the safe direction is always an extra request. Holiday calendars
 * are not modelled; a misjudged holiday only causes an extra fetch, never a stale price.
 */
object QuoteReuse {

  private val scheduleZone: ZoneId = ZoneId.of("Asia/Shanghai")

  /**
   * The cutoff after which the day's NAV is expected to exist (Beijing). Publication time varies by
   * fund company (regulation only requires disclosure by the next day; in practice most funds
   * publish 19:00–24:00 on the valuation day, QDII lags a day or more). The cutoff sits at the
   * earliest common publication hour on purpose: a fund that publishes later than the cutoff just
   * gets an extra fetch during the gap (its cached NAV date no longer matches), never a stale
   * reuse; a fund that published earlier is still covered by the not-older-than check below.
   */
  private val navPublishTime = LocalTime.of(19, 30)

  private val cnOpen = LocalTime.of(9, 30)
  private val cnClose = LocalTime.of(15, 0)
  private val hkOpen = LocalTime.of(9, 30)
  private val hkClose = LocalTime.of(16, 0)

  /** The cache route key for a quote route, or null when the route is never cached. */
  fun cacheableRouteKey(route: QuoteRoute): String? =
      when (route) {
        QuoteRoute.FundBatch -> "FundBatch"
        QuoteRoute.TencentEtf -> "TencentEtf"
        QuoteRoute.TencentHk -> "TencentHk"
        else -> null
      }

  /** The latest fund NAV date expected to be published at [now] (weekends roll back to Friday). */
  fun expectedNavDate(now: ZonedDateTime): LocalDate {
    val beijing = now.withZoneSameInstant(scheduleZone)
    val base =
        if (beijing.toLocalTime().isBefore(navPublishTime)) beijing.toLocalDate().minusDays(1)
        else beijing.toLocalDate()
    return lastWeekday(base)
  }

  /** The date carried by a source update stamp ("2026-11-11", "20261111", ...), or null. */
  fun navDate(updateTime: String): LocalDate? {
    val trimmed = updateTime.trim()
    val parts = Regex("^(\\d{4})[-]?(\\d{2})[-]?(\\d{2})").find(trimmed) ?: return null
    val (year, month, day) = parts.destructured
    return runCatching { LocalDate.of(year.toInt(), month.toInt(), day.toInt()) }.getOrNull()
  }

  /** Whether [entry] holds the latest published fund NAV at [now]. */
  fun canReuseFund(entry: QuoteCacheEntry, now: ZonedDateTime): Boolean {
    val date = navDate(entry.updateTime) ?: return false
    // Not older than the expected date covers funds that published before the cutoff; a NAV date
    // newer than the expectation cannot be stale (published NAVs are final, dates never run ahead
    // of the wall clock), so >= is safe where == would just trigger a wasted refetch.
    return date >= expectedNavDate(now)
  }

  /**
   * The date of the most recent market close at [now], or null while the market is open (the price
   * is moving, nothing is frozen). [open]/[close] are Beijing wall-clock session times.
   */
  fun lastClose(now: ZonedDateTime, open: LocalTime, close: LocalTime): LocalDate? {
    val beijing = now.withZoneSameInstant(scheduleZone)
    val date = beijing.toLocalDate()
    val time = beijing.toLocalTime()
    val weekend = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
    if (weekend) return lastWeekday(date)
    if (time.isBefore(open)) return lastWeekday(date.minusDays(1))
    if (!time.isBefore(close)) return date
    return null
  }

  /**
   * Whether [fx] is still inside the publisher's own validity window. open.er-api.com republishes
   * the rates once a day and includes `time_next_update_unix` in every response; until that instant
   * the cached rates are byte-identical to a fresh fetch, so skipping the request changes nothing.
   * A missing window (0) answers "do not reuse" — the safe direction is always an extra request.
   */
  fun canReuseFx(fx: FxCache, now: ZonedDateTime): Boolean =
      fx.rates.isNotEmpty() && fx.nextUpdateUnix > now.toEpochSecond()

  /** Whether the cached entry was fetched inside the same frozen window as [now] (CN session). */
  fun canReuseCnSession(entryFetchedAt: String, now: ZonedDateTime): Boolean =
      canReuseSession(entryFetchedAt, now, cnOpen, cnClose)

  /** Whether the cached entry was fetched inside the same frozen window as [now] (HK session). */
  fun canReuseHkSession(entryFetchedAt: String, now: ZonedDateTime): Boolean =
      canReuseSession(entryFetchedAt, now, hkOpen, hkClose)

  private fun canReuseSession(
      entryFetchedAt: String,
      now: ZonedDateTime,
      open: LocalTime,
      close: LocalTime,
  ): Boolean {
    val fetched = runCatching { OffsetDateTime.parse(entryFetchedAt) }.getOrNull() ?: return false
    // A fetch taken while the market was open captured a moving price: never reuse it.
    val fetchedClose =
        lastClose(fetched.atZoneSameInstant(scheduleZone), open, close) ?: return false
    // The market is open now: nothing is frozen either.
    val nowClose = lastClose(now, open, close) ?: return false
    return fetchedClose == nowClose
  }

  private fun lastWeekday(date: LocalDate): LocalDate {
    var result = date
    while (result.dayOfWeek == DayOfWeek.SATURDAY || result.dayOfWeek == DayOfWeek.SUNDAY) {
      result = result.minusDays(1)
    }
    return result
  }
}
