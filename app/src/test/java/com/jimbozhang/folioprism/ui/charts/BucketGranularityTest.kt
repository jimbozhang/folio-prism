package com.jimbozhang.folioprism.ui.charts

import com.jimbozhang.folioprism.domain.history.DateRange
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

/** Boundary tests for the adaptive time-bucket rules used by the stats bar charts. */
class BucketGranularityTest {

  private fun range(from: String, to: String) =
      DateRange(LocalDate.parse(from), LocalDate.parse(to))

  @Test
  fun `up to two weeks buckets by day`() {
    assertEquals(BucketGranularity.DAY, bucketGranularity(range("2026-01-01", "2026-01-14")))
  }

  @Test
  fun `just over two weeks buckets by week`() {
    assertEquals(BucketGranularity.WEEK, bucketGranularity(range("2026-01-01", "2026-01-15")))
  }

  @Test
  fun `up to two months buckets by week`() {
    assertEquals(BucketGranularity.WEEK, bucketGranularity(range("2026-01-01", "2026-03-01")))
  }

  @Test
  fun `just over two months buckets by month`() {
    assertEquals(BucketGranularity.MONTH, bucketGranularity(range("2026-01-01", "2026-03-02")))
  }

  @Test
  fun `up to twelve months buckets by month`() {
    assertEquals(BucketGranularity.MONTH, bucketGranularity(range("2026-01-01", "2026-12-29")))
  }

  @Test
  fun `just over twelve months buckets by quarter`() {
    assertEquals(BucketGranularity.QUARTER, bucketGranularity(range("2026-01-01", "2027-01-02")))
  }

  @Test
  fun `up to thirty-six months buckets by quarter`() {
    assertEquals(BucketGranularity.QUARTER, bucketGranularity(range("2024-01-01", "2026-12-29")))
  }

  @Test
  fun `just over thirty-six months buckets by half year`() {
    assertEquals(BucketGranularity.HALF_YEAR, bucketGranularity(range("2024-01-01", "2027-02-01")))
  }

  @Test
  fun `up to seventy-two months buckets by half year`() {
    assertEquals(BucketGranularity.HALF_YEAR, bucketGranularity(range("2020-01-01", "2026-01-01")))
  }

  @Test
  fun `longer than seventy-two months buckets by year`() {
    assertEquals(BucketGranularity.YEAR, bucketGranularity(range("2015-01-01", "2026-12-29")))
  }

  @Test
  fun `bucket start anchors each granularity`() {
    val date = LocalDate.of(2026, 12, 29)
    assertEquals(date, bucketStart(date, BucketGranularity.DAY))
    assertEquals(LocalDate.of(2026, 12, 28), bucketStart(date, BucketGranularity.WEEK))
    assertEquals(LocalDate.of(2026, 12, 1), bucketStart(date, BucketGranularity.MONTH))
    assertEquals(LocalDate.of(2026, 10, 1), bucketStart(date, BucketGranularity.QUARTER))
    assertEquals(LocalDate.of(2026, 7, 1), bucketStart(date, BucketGranularity.HALF_YEAR))
    assertEquals(LocalDate.of(2026, 1, 1), bucketStart(date, BucketGranularity.YEAR))
  }

  @Test
  fun `bucket labels follow the granularity`() {
    val start = LocalDate.of(2026, 12, 1)
    assertEquals("12月1日", bucketLabel(start, BucketGranularity.DAY))
    assertEquals("12月1日", bucketLabel(start, BucketGranularity.WEEK))
    assertEquals("2026-12", bucketLabel(start, BucketGranularity.MONTH))
    assertEquals("2026Q4", bucketLabel(start, BucketGranularity.QUARTER))
    assertEquals("2026H2", bucketLabel(start, BucketGranularity.HALF_YEAR))
    assertEquals("2026年", bucketLabel(start, BucketGranularity.YEAR))
  }
}
