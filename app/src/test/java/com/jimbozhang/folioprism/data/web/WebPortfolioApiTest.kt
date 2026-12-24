package com.jimbozhang.folioprism.data.web

import com.jimbozhang.folioprism.data.history.PriceHistoryRepository
import com.jimbozhang.folioprism.data.json.PortfolioJson
import com.jimbozhang.folioprism.data.store.PortfolioRepository
import com.jimbozhang.folioprism.domain.CASH_CNY
import com.jimbozhang.folioprism.domain.CASH_USD
import com.jimbozhang.folioprism.domain.FUND
import com.jimbozhang.folioprism.domain.INST_A
import com.jimbozhang.folioprism.domain.INST_B
import com.jimbozhang.folioprism.domain.assertDecimal
import com.jimbozhang.folioprism.domain.calc.SnapshotCalculator
import com.jimbozhang.folioprism.domain.cashInstrument
import com.jimbozhang.folioprism.domain.model.CategoryIds
import com.jimbozhang.folioprism.domain.model.Event
import com.jimbozhang.folioprism.domain.model.ExpenseEvent
import com.jimbozhang.folioprism.domain.model.IncomeEvent
import com.jimbozhang.folioprism.domain.model.Institution
import com.jimbozhang.folioprism.domain.model.OpeningEvent
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.domain.money.bd
import com.jimbozhang.folioprism.domain.opening
import com.jimbozhang.folioprism.domain.portfolio
import com.jimbozhang.folioprism.domain.quote.Quote
import com.jimbozhang.folioprism.domain.quote.QuoteSnapshot
import com.jimbozhang.folioprism.domain.quotedInstrument
import com.jimbozhang.folioprism.domain.ref
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPortfolioApiTest {

  private val today = LocalDate.of(2026, 11, 19)
  private val fund = quotedInstrument(FUND, CategoryIds.GROWTH, "CNY", "000001")
  private val cash = cashInstrument(CASH_CNY, "CNY")
  private val usdCash = cashInstrument(CASH_USD, "USD")
  private val quotes =
      QuoteSnapshot(
          quotes = mapOf(FUND to Quote(FUND, bd("2"), "CNY", fund.name, "", "test")),
          fxRates = mapOf("USD" to bd("7.2")),
      )

  private val tempDirs = mutableListOf<File>()

  @After
  fun tearDown() {
    tempDirs.forEach { it.deleteRecursively() }
  }

  @Test
  fun overviewComputesSnapshot() {
    val env = environment()
    val overview = runBlocking { env.api.overview() }

    assertDecimal("120", overview.totalValueCny.toBigDecimal())
    assertDecimal("120", overview.portfolioValueCny.toBigDecimal())
    assertFalse(overview.hasMissingPrices)
    assertEquals(2, overview.counts.events)

    val fundPosition = overview.positions.first { it.instrumentId == FUND }
    assertDecimal("20", fundPosition.valueCny!!.toBigDecimal())
    assertDecimal("2", fundPosition.price!!.toBigDecimal())
    assertEquals("quoted", fundPosition.kind)

    val cashCategory = overview.categories.first { it.id == CategoryIds.CASH }
    assertDecimal("100", cashCategory.valueCny.toBigDecimal())
    assertTrue(cashCategory.isCash)
    // Cash has no min/max; its target is derived from the other categories.
    assertNull(cashCategory.minPct)
    assertNull(cashCategory.maxPct)
    assertEquals(
        SnapshotCalculator.derivedCashTargetPct(env.repository.data.value!!.settings.categories)
            .plain(),
        cashCategory.targetPct,
    )
    val growthCategory = overview.categories.first { it.id == CategoryIds.GROWTH }
    assertDecimal("20", growthCategory.valueCny.toBigDecimal())
    assertTrue(overview.categories.all { it.color.isNotBlank() })
    assertEquals(1, overview.institutions.size)
    assertEquals("2026-11-19T00:00:00+08:00", overview.quote.fetchedAt)
  }

  @Test
  fun overviewKeepsDustPositionsVisible() {
    // 0.0001 USD at 7.2 CNY/USD rounds to 0.00 CNY, but the quantity is not
    // zero: the position must stay visible with its exact native quantity.
    val env = environment(baseData(opening(ref(INST_A, CASH_USD), amount = "0.0001")))
    val overview = runBlocking { env.api.overview() }

    val dust = overview.positions.first { it.instrumentId == CASH_USD }
    assertEquals("0.0001", dust.quantity)
    assertEquals("0.00", dust.valueCny)
    assertEquals(3, overview.positions.size)
    assertDecimal("120", overview.totalValueCny.toBigDecimal())
  }

  @Test
  fun portfolioReturnsStoredFile() {
    val env = environment()
    val text = runBlocking { env.api.portfolio() }
    assertTrue(text!!.contains("\"schemaVersion\""))
    assertTrue(text.contains(FUND))
  }

  @Test
  fun uploadApkSavesBytesAndOverwrites() {
    val env = environment()
    val targetDir = env.dataFile.parentFile!!
    val source =
        File.createTempFile("apk", ".apk").apply {
          parentFile?.deleteOnExit()
          writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 1, 2, 3, 4))
        }
    try {
      val first = runBlocking { env.api.uploadApk("folio-prism-0.3.0.apk", source) }
      assertTrue(first is ApkUploadResult.Ok)
      val target = File(targetDir, "folio-prism-0.3.0.apk")
      assertTrue(target.exists())
      assertArrayEquals(source.readBytes(), target.readBytes())

      // Same name with different bytes overwrites in place.
      source.writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 9, 9))
      val second = runBlocking { env.api.uploadApk("folio-prism-0.3.0.apk", source) }
      assertTrue(second is ApkUploadResult.Ok)
      assertArrayEquals(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 9, 9), target.readBytes())
      assertEquals(1, targetDir.listFiles { f -> f.name.endsWith(".apk") }!!.size)
    } finally {
      source.delete()
    }
  }

  @Test
  fun uploadApkRejectsInvalidNamesAndNonApkBytes() {
    val env = environment()
    fun expectInvalid(name: String, bytes: ByteArray?, sourceExists: Boolean = true) {
      val source =
          File.createTempFile("apk", ".tmp").apply {
            parentFile?.deleteOnExit()
            if (bytes != null && sourceExists) writeBytes(bytes)
          }
      try {
        val result = runBlocking { env.api.uploadApk(name, source) }
        assertTrue("expected Invalid for $name", result is ApkUploadResult.Invalid)
      } finally {
        source.delete()
      }
    }

    // Bad names are rejected before touching the file.
    expectInvalid("setup.exe", byteArrayOf(0x50, 0x4B, 0x03, 0x04, 1))
    expectInvalid("../evil.apk", byteArrayOf(0x50, 0x4B, 0x03, 0x04, 1))
    expectInvalid("", byteArrayOf(0x50, 0x4B, 0x03, 0x04, 1))

    // A valid name with non-APK bytes ("Hello") is rejected.
    expectInvalid("new.apk", byteArrayOf(0x48, 0x65, 0x6C, 0x6C, 0x6F))

    // Missing / empty source is rejected.
    val missing = File.createTempFile("apk", ".tmp")
    missing.delete()
    assertTrue(runBlocking { env.api.uploadApk("new.apk", missing) } is ApkUploadResult.Invalid)
  }

  @Test
  fun createUpdateDeleteExpense() {
    val env = environment()
    val created = runBlocking { env.api.createEvent(body(expenseDraft("15"))) }
    assertTrue(created is WriteResult.Ok)
    assertEquals(3, env.repository.data.value!!.events.size)
    val expense = env.repository.data.value!!.events.filterIsInstance<ExpenseEvent>().single()
    assertDecimal("15", expense.amount)
    val id = expense.id

    val updated = runBlocking { env.api.updateEvent(id, body(expenseDraft("20"))) }
    assertTrue(updated is WriteResult.Ok)
    val expenses = env.repository.data.value!!.events.filterIsInstance<ExpenseEvent>()
    assertEquals(1, expenses.size)
    assertEquals(id, expenses.single().id)
    assertDecimal("20", expenses.single().amount)

    val deleted = runBlocking { env.api.deleteEvent(id) }
    assertTrue(deleted is WriteResult.Ok)
    assertEquals(2, env.repository.data.value!!.events.size)
  }

  @Test
  fun withdrawnIncomeIsStoredAsSingleRecord() {
    val env = environment()
    val draft =
        WebEventDraft(
            type = "income",
            date = "2026-11-19 10:00",
            incomeKind = "dividend",
            incomeHasSource = true,
            sourceInstitutionId = INST_A,
            sourceInstrumentId = FUND,
            incomeAmount = "5",
            immediateWithdrawal = true,
        )
    val created = runBlocking { env.api.createEvent(body(draft)) }
    assertTrue(created is WriteResult.Ok)
    // A withdrawn dividend is a single record: no linked external event.
    assertEquals(3, env.repository.data.value!!.events.size)

    val income = env.repository.data.value!!.events.filterIsInstance<IncomeEvent>().single()
    assertTrue(income.immediateExternalWithdrawal)
    assertNull(income.destination)
    val deleted = runBlocking { env.api.deleteEvent(income.id) }
    assertTrue(deleted is WriteResult.Ok)
    assertEquals(2, env.repository.data.value!!.events.size)
  }

  @Test
  fun invalidAndMissingWritesAreReported() {
    val env = environment()
    val duplicateOpening =
        WebEventDraft(
            type = "opening",
            date = "2026-11-19 10:00",
            openingInstitutionId = INST_A,
            openingInstrumentId = CASH_CNY,
            openingValue = "50",
        )
    val invalid = runBlocking { env.api.createEvent(body(duplicateOpening)) }
    assertTrue(invalid is WriteResult.Invalid)
    assertTrue((invalid as WriteResult.Invalid).message.contains("期初"))

    val missingUpdate = runBlocking { env.api.updateEvent("missing", body(expenseDraft("1"))) }
    assertEquals(WriteResult.NotFound, missingUpdate)
    assertEquals(WriteResult.NotFound, runBlocking { env.api.deleteEvent("missing") })
  }

  @Test
  fun replaceDataRejectsIncompatibleAndStoresValid() {
    val env = environment()

    val notJson = runBlocking { env.api.replaceData("not json") }
    assertTrue(notJson is WriteResult.Invalid)
    val unknownKeys = runBlocking { env.api.replaceData("""{"bogus":1}""") }
    assertTrue(unknownKeys is WriteResult.Invalid)

    val incoming =
        portfolio(
            institutions = listOf(Institution(INST_B, "机构B")),
            instruments = listOf(cash),
            events = listOf(opening(ref(INST_B, CASH_CNY), amount = "77")),
        )
    val result = runBlocking { env.api.replaceData(PortfolioJson.encode(incoming)) }
    assertTrue(result is WriteResult.Ok)
    val stored = env.repository.data.value!!
    assertEquals(1, stored.institutions.size)
    assertEquals(INST_B, stored.institutions.single().id)
    val event = stored.events.single() as OpeningEvent
    assertDecimal("77", event.amount!!)
  }

  /** A valid upload replaces the history file and invalidates the app's snapshot. */
  @Test
  fun replacePriceHistoryStoresFileAndInvalidatesSnapshot() {
    val env = environment()
    val body =
        """{"schemaVersion":1,"updatedAt":"","quotes":{"ins_fund":{"auto":{"2026-01-02":"1.3"}}}}"""

    val result = runBlocking { env.api.replacePriceHistory(body) }

    assertTrue(result is WriteResult.Ok)
    assertEquals(1, env.invalidationCount())
    val stored = runBlocking { env.priceHistoryRepository.load() }
    assertEquals("1.3", stored.quotes["ins_fund"]?.auto?.get("2026-01-02"))
    // priceHistory() serves the raw file for the download route.
    assertTrue(runBlocking { env.api.priceHistory() }!!.contains("\"schemaVersion\": 1"))
  }

  /** Incompatible uploads are rejected before the file is touched. */
  @Test
  fun replacePriceHistoryRejectsIncompatibleFiles() {
    val env = environment()

    runBlocking {
      assertTrue(env.api.replacePriceHistory("not json") is WriteResult.Invalid)
      assertTrue(
          env.api.replacePriceHistory(
              """{"schemaVersion":1,"updatedAt":"","quotes":{},"extra":1}"""
          ) is WriteResult.Invalid
      )
      assertTrue(
          env.api.replacePriceHistory("""{"schemaVersion":2,"updatedAt":"","quotes":{}}""")
              is WriteResult.Invalid
      )
    }

    assertEquals(0, env.invalidationCount())
    assertNull(runBlocking { env.api.priceHistory() })
  }

  private fun body(draft: WebEventDraft): String = WEB_JSON.encodeToString(draft)

  private fun expenseDraft(amount: String): WebEventDraft =
      WebEventDraft(
          type = "expense",
          date = "2026-11-19 10:00",
          expenseNoPosition = true,
          expenseAmount = amount,
          expenseCategoryId = CategoryIds.CASH,
      )

  private fun baseData(vararg extra: Event): PortfolioData =
      portfolio(
          institutions = listOf(Institution(INST_A, "机构A"), Institution(INST_B, "机构B")),
          instruments = listOf(fund, cash, usdCash),
          events =
              listOf(
                  opening(ref(INST_A, FUND), quantity = "10"),
                  opening(ref(INST_A, CASH_CNY), amount = "100"),
              ) + extra,
      )

  private fun environment(initial: PortfolioData = baseData()): Env {
    val dir = Files.createTempDirectory("web-api").toFile()
    tempDirs += dir
    val dataFile = File(dir, "folio-prism.json")
    val repository = PortfolioRepository(dataFile, File(dir, "backups"), Dispatchers.Unconfined)
    runBlocking { repository.save(initial) }
    val priceHistoryRepository = PriceHistoryRepository(File(dir, "price-history.json"))
    var invalidations = 0
    val api =
        WebPortfolioApi(
            repository = repository,
            dataFile = dataFile,
            quotes = FixedQuotes(quotes),
            priceHistoryRepository = priceHistoryRepository,
            onPriceHistoryReplaced = { invalidations++ },
            today = { today },
        )
    return Env(repository, api, dataFile, priceHistoryRepository) { invalidations }
  }

  private class Env(
      val repository: PortfolioRepository,
      val api: WebPortfolioApi,
      val dataFile: File,
      val priceHistoryRepository: PriceHistoryRepository,
      val invalidationCount: () -> Int,
  )

  private class FixedQuotes(private val snapshot: QuoteSnapshot) : QuoteSource {
    override suspend fun ensure(data: PortfolioData): QuoteSnapshot = snapshot

    override fun fetchedAt(): String = "2026-11-19T00:00:00+08:00"
  }
}
