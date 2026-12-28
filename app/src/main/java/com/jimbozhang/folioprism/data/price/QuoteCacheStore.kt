package com.jimbozhang.folioprism.data.price

import com.jimbozhang.folioprism.domain.quote.QuoteCache
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Reads and writes the quote cache file (quotes-cache.json): the last successfully fetched live
 * quotes, used to skip network round-trips while a price is provably frozen (e.g. an OTC fund NAV
 * between daily publications). The cache is a disposable accelerator, so a missing, corrupt or
 * unwritable file simply means "fetch everything" and never fails a fetch.
 */
class QuoteCacheStore(
    private val file: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  private val json = Json {
    prettyPrint = true
    encodeDefaults = true
    ignoreUnknownKeys = true
  }

  /** The stored cache, or an empty one when the file is missing or unreadable. */
  suspend fun load(): QuoteCache =
      withContext(dispatcher) {
        if (!file.exists()) return@withContext QuoteCache()
        runCatching { json.decodeFromString<QuoteCache>(file.readText(Charsets.UTF_8)) }.getOrNull()
            ?: QuoteCache()
      }

  /**
   * Writes [cache] atomically (tmp file + rename). Failures are swallowed on purpose: losing the
   * cache only costs the next startup a full fetch.
   */
  suspend fun save(cache: QuoteCache) =
      withContext(dispatcher) {
        runCatching {
          file.parentFile?.mkdirs()
          val tmp = File(file.parentFile, "${file.name}.tmp")
          tmp.writeText(json.encodeToString(cache), Charsets.UTF_8)
          if (file.exists() && !file.delete()) error("Unable to replace ${file.path}")
          if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
          }
        }
      }
}
