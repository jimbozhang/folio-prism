package com.jimbozhang.folioprism.data.history

import com.jimbozhang.folioprism.domain.history.PriceHistoryData
import com.jimbozhang.folioprism.domain.history.PriceSeries
import java.io.File
import java.time.LocalDate
import java.time.OffsetDateTime
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Reads and writes the maintained price history file (price-history.json). The file is a first
 * class part of the portfolio data, not a disposable cache: it is migrated once from the legacy
 * price-cache.json name, and it can be downloaded/uploaded through the web workbench like the main
 * data file.
 */
class PriceHistoryRepository(
    private val file: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  private val json = Json {
    // Same indented layout as the main data file: the file is small enough
    // that human readability wins over compactness. Old compact files parse
    // unchanged, so no migration is needed.
    prettyPrint = true
    encodeDefaults = true
    // Optional state (retry backoff, failure records) is only written when set:
    // a series without failures must not carry a wall of `"failedSource": null`
    // lines. Files written by older versions with explicit nulls still decode.
    explicitNulls = false
    ignoreUnknownKeys = true
  }

  /**
   * Loads the history, migrating a legacy price-cache.json file once: when the new file does not
   * exist yet but the old one does, the old file is renamed into place. The legacy name is only
   * ever read here, never written.
   */
  suspend fun load(): PriceHistoryData =
      withContext(dispatcher) {
        migrateLegacyFile()
        if (!file.exists()) {
          PriceHistoryData()
        } else {
          runCatching { json.decodeFromString<PriceHistoryData>(file.readText(Charsets.UTF_8)) }
              .getOrElse { PriceHistoryData() }
        }
      }

  private fun migrateLegacyFile() {
    if (file.exists()) return
    val legacy = File(file.parentFile, LEGACY_FILE_NAME)
    if (!legacy.exists()) return
    // Rename when possible; fall back to copy+delete across edge cases
    // (e.g. the legacy file sits on a different mount point).
    if (!legacy.renameTo(file)) {
      runCatching {
        legacy.copyTo(file, overwrite = false)
        legacy.delete()
      }
    }
  }

  /** Raw file text, or null when the file does not exist. Used by the web workbench download. */
  suspend fun raw(): String? =
      withContext(dispatcher) {
        if (!file.exists()) null else runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
      }

  suspend fun save(history: PriceHistoryData): PriceHistoryData =
      withContext(dispatcher) {
        val updated = history.copy(updatedAt = OffsetDateTime.now().toString())
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(json.encodeToString(updated), Charsets.UTF_8)
        json.decodeFromString<PriceHistoryData>(tmp.readText(Charsets.UTF_8))
        if (file.exists() && !file.delete()) error("Unable to replace ${file.path}")
        if (!tmp.renameTo(file)) {
          tmp.copyTo(file, overwrite = true)
          tmp.delete()
        }
        updated
      }

  fun mergeSeries(
      history: PriceHistoryData,
      instrumentId: String,
      prices: Map<LocalDate, java.math.BigDecimal>,
      source: String,
      fetchedAt: String = OffsetDateTime.now().toString(),
  ): PriceHistoryData {
    if (prices.isEmpty()) return history
    val existing = history.quotes[instrumentId] ?: PriceSeries()
    val auto = existing.auto.toMutableMap()
    prices.forEach { (date, value) -> auto[date.toString()] = value.toPlainString() }
    return history.copy(
        quotes =
            history.quotes +
                (instrumentId to
                    existing.copy(auto = auto, lastAutoFetchAt = fetchedAt, source = source))
    )
  }

  private companion object {
    /** The pre-rename file name; read once on load, never written again. */
    const val LEGACY_FILE_NAME = "price-cache.json"
  }
}
