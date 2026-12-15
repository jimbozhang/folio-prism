package com.jimbozhang.folioprism

import android.app.Application
import com.jimbozhang.folioprism.data.history.HistoricalPriceService
import com.jimbozhang.folioprism.data.history.PriceHistoryRepository
import com.jimbozhang.folioprism.data.price.OkHttpFetcher
import com.jimbozhang.folioprism.data.store.PortfolioRepository
import com.jimbozhang.folioprism.platform.storage.StoragePaths

class FolioPrismApplication : Application() {
  /**
   * The single data repository for the whole process. The UI and any in-process service (such as
   * the LAN data browser) must observe and write through the same in-memory state so one of them
   * can never overwrite the other with stale data.
   */
  val portfolioRepository: PortfolioRepository by lazy {
    PortfolioRepository(
        dataFile = StoragePaths.dataFile(),
        backupDir = StoragePaths.backupDir(),
    )
  }

  /**
   * The single price-history store and maintenance service for the whole process: the UI, the
   * maintenance triggers and the LAN data browser (upload/download) must all go through the same
   * in-memory history snapshot, so a web upload can invalidate exactly the copy the UI reads.
   */
  val priceHistoryRepository: PriceHistoryRepository by lazy {
    PriceHistoryRepository(file = StoragePaths.priceHistoryFile())
  }

  val historicalPriceService: HistoricalPriceService by lazy {
    HistoricalPriceService(
        fetcher = OkHttpFetcher(),
        historyRepository = priceHistoryRepository,
    )
  }
}
