package com.jimbozhang.folioprism.data.store

import com.jimbozhang.folioprism.data.json.DefaultData
import com.jimbozhang.folioprism.data.json.PortfolioJson
import com.jimbozhang.folioprism.domain.calc.eventComparator
import com.jimbozhang.folioprism.domain.model.PortfolioData
import java.io.File
import java.time.OffsetDateTime
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

class PortfolioRepository(
    private val dataFile: File,
    private val backupDir: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  private val _data = MutableStateFlow<PortfolioData?>(null)
  val data: StateFlow<PortfolioData?> = _data.asStateFlow()

  suspend fun load(): PortfolioData =
      withContext(dispatcher) {
        dataFile.parentFile?.mkdirs()
        val loaded =
            if (dataFile.exists()) {
              PortfolioJson.load(dataFile)
            } else {
              DefaultData.empty().also { PortfolioJson.saveAtomic(dataFile, it) }
            }
        val sortedEvents = loaded.events.sortedWith(eventComparator())
        if (sortedEvents == loaded.events) {
          _data.value = loaded
          loaded
        } else {
          // The file can be maintained outside the app (scripts, raw copies),
          // which may leave events out of chronological order. Normalize once
          // on load so the stored file, the web download (raw file bytes) and
          // memory all agree on the order. save() bumps meta.updatedAt as a
          // side effect; that only happens while the file is actually out of
          // order.
          save(loaded)
        }
      }

  suspend fun save(data: PortfolioData): PortfolioData =
      withContext(dispatcher) {
        val updated =
            data.copy(
                meta = data.meta.copy(updatedAt = OffsetDateTime.now().toString()),
                // The file is rewritten in full on every save, so the stored ledger
                // can always be kept in chronological order. Calculations sort
                // independently, so this is purely for the raw file's readability.
                events = data.events.sortedWith(eventComparator()),
            )
        BackupManager(backupDir)
            .backupBeforeWrite(
                file = dataFile,
                retainCount = updated.settings.backup.retainCount,
            )
        PortfolioJson.saveAtomic(dataFile, updated)
        _data.value = updated
        updated
      }

  suspend fun update(transform: (PortfolioData) -> PortfolioData): PortfolioData {
    val current = _data.value ?: load()
    return save(transform(current))
  }
}
