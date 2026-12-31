package com.jimbozhang.folioprism.domain.calc

import com.jimbozhang.folioprism.data.json.PortfolioJson
import com.jimbozhang.folioprism.domain.CASH_CNY
import com.jimbozhang.folioprism.domain.DATE1
import com.jimbozhang.folioprism.domain.FUND
import com.jimbozhang.folioprism.domain.INST_A
import com.jimbozhang.folioprism.domain.assertDecimal
import com.jimbozhang.folioprism.domain.cashInstrument
import com.jimbozhang.folioprism.domain.model.AdjustmentEvent
import com.jimbozhang.folioprism.domain.model.CategoryIds
import com.jimbozhang.folioprism.domain.model.Event
import com.jimbozhang.folioprism.domain.model.ExpenseEvent
import com.jimbozhang.folioprism.domain.model.ExternalDirection
import com.jimbozhang.folioprism.domain.model.ExternalEvent
import com.jimbozhang.folioprism.domain.model.IncomeEvent
import com.jimbozhang.folioprism.domain.model.IncomeKind
import com.jimbozhang.folioprism.domain.model.TransferEvent
import com.jimbozhang.folioprism.domain.money.bd
import com.jimbozhang.folioprism.domain.opening
import com.jimbozhang.folioprism.domain.portfolio
import com.jimbozhang.folioprism.domain.quotedInstrument
import com.jimbozhang.folioprism.domain.ref
import com.jimbozhang.folioprism.domain.transfer
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonTest {

  private fun sampleEvents(): List<Event> =
      listOf(
          opening(ref(INST_A, CASH_CNY), amount = "1000"),
          transfer(
              from = ref(INST_A, CASH_CNY),
              to = ref(INST_A, FUND),
              fromQuantity = "1000",
              toQuantity = "100",
              toPrice = "10",
          ),
          IncomeEvent(
              kind = IncomeKind.DIVIDEND,
              source = ref(INST_A, FUND),
              destination = ref(INST_A, CASH_CNY),
              amount = bd("50"),
              currency = "CNY",
              date = DATE1,
          ),
          ExpenseEvent(
              amount = bd("10"),
              currency = "CNY",
              categoryId = CategoryIds.CASH,
              position = ref(INST_A, CASH_CNY),
              date = DATE1,
          ),
          ExternalEvent(
              direction = ExternalDirection.IN,
              position = ref(INST_A, CASH_CNY),
              amount = bd("500"),
              currency = "CNY",
              date = DATE1,
          ),
          AdjustmentEvent(
              position = ref(INST_A, CASH_CNY),
              reason = "reconcile",
              deltaAmount = bd("-1"),
              date = DATE1,
          ),
      )

  private fun sampleData() =
      portfolio(
          instruments =
              listOf(cashInstrument(CASH_CNY, "CNY"), quotedInstrument(FUND, CategoryIds.GROWTH)),
          events = sampleEvents(),
      )

  @Test
  fun roundTripKeepsEventTypesAndDecimals() {
    val data = sampleData()
    val encoded = PortfolioJson.encode(data)
    val decoded = PortfolioJson.decode(encoded)

    assertEquals(data.schemaVersion, decoded.schemaVersion)
    assertEquals(data.events.size, decoded.events.size)
    assertTrue(decoded.events[1] is TransferEvent)
    assertEquals(6, decoded.events.size)
    assertTrue(encoded.contains("\"type\": \"transfer\""))
    assertTrue(encoded.contains("\"fromQuantity\": \"1000\""))
    assertTrue(encoded.contains("\"targetPct\": \"32\""))
    assertFalse(encoded.contains("\"fxToCny\""))
    assertFalse(encoded.contains("\"fromFxToCny\""))
    assertFalse(encoded.contains("\"amountCny\""))
    assertFalse(encoded.contains("\"fromValueCny\""))
    assertFalse(encoded.contains("\"lossValueCny\""))
  }

  @Test
  fun saveAtomicWritesReadableFile() {
    val dir = Files.createTempDirectory("folio-prism-json").toFile()
    val file = File(dir, "folio-prism.json")
    val data = sampleData()

    PortfolioJson.saveAtomic(file, data)
    val loaded = PortfolioJson.load(file)

    assertEquals(data.events.size, loaded.events.size)
    assertTrue(file.exists())
    assertTrue(file.readText().contains("\"schemaVersion\": 1"))
    dir.deleteRecursively()
  }

  @Test
  fun transferFeeFieldsRoundTrip() {
    val withFee =
        transfer(
                from = ref(INST_A, CASH_CNY),
                to = ref(INST_A, FUND),
                fromQuantity = "100",
                toQuantity = "99",
                toPrice = "1",
            )
            .copy(
                lossAmount = bd("1"),
                feePosition = ref(INST_A, CASH_CNY),
                feeAmount = bd("1"),
                feeCurrency = "CNY",
            )
    val data =
        portfolio(
            instruments =
                listOf(
                    cashInstrument(CASH_CNY, "CNY"),
                    quotedInstrument(FUND, CategoryIds.GROWTH),
                ),
            events = listOf(withFee),
        )
    val decoded = PortfolioJson.decode(PortfolioJson.encode(data))
    val out = decoded.events.single() as TransferEvent

    assertDecimal("1", out.lossAmount)
    assertEquals(ref(INST_A, CASH_CNY), out.feePosition)
    assertDecimal("1", out.feeAmount)
    assertEquals("CNY", out.feeCurrency)
  }

  @Test
  fun legacyExternalClassificationIsDroppedOnDecode() {
    // Files written before the classification removal still carry the key on
    // external events, and decoding is strict about unknown keys.
    val data = sampleData()
    val legacy =
        PortfolioJson.encode(data)
            .replace(
                "\"type\": \"external\",",
                "\"type\": \"external\",\n    \"classification\": \"consumption\",",
            )
    assertTrue(legacy.contains("\"classification\""))

    val decoded = PortfolioJson.decode(legacy)
    val event = decoded.events.filterIsInstance<ExternalEvent>().single()
    assertEquals(ExternalDirection.IN, event.direction)

    // The next save writes the file back without the legacy key.
    assertFalse(PortfolioJson.encode(decoded).contains("\"classification\""))
  }

  @Test
  fun invalidJsonFails() {
    assertThrows(Exception::class.java) { PortfolioJson.decode("{not json}") }
  }
}
