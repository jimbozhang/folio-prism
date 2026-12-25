package com.jimbozhang.folioprism.domain.calc

import com.jimbozhang.folioprism.domain.history.CategoryPnl
import com.jimbozhang.folioprism.domain.history.DailyFlow
import com.jimbozhang.folioprism.domain.history.DailyPortfolioValue
import com.jimbozhang.folioprism.domain.history.HistoryResult
import com.jimbozhang.folioprism.domain.history.InstrumentPnl
import com.jimbozhang.folioprism.domain.history.PriceHistoryData
import com.jimbozhang.folioprism.domain.model.AdjustmentEvent
import com.jimbozhang.folioprism.domain.model.CategoryIds
import com.jimbozhang.folioprism.domain.model.ExpenseEvent
import com.jimbozhang.folioprism.domain.model.ExternalDirection
import com.jimbozhang.folioprism.domain.model.ExternalEvent
import com.jimbozhang.folioprism.domain.model.IncomeEvent
import com.jimbozhang.folioprism.domain.model.IncomeKind
import com.jimbozhang.folioprism.domain.model.InstrumentKind
import com.jimbozhang.folioprism.domain.model.OpeningEvent
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.domain.model.PositionRef
import com.jimbozhang.folioprism.domain.model.QuoteMode
import com.jimbozhang.folioprism.domain.model.TransferEvent
import com.jimbozhang.folioprism.domain.model.instrument
import com.jimbozhang.folioprism.domain.money.toCnyAmount
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

private const val RATIO_SCALE = 10

object HistoryCalculator {

  /**
   * [currentPrices] are live quote prices in each instrument's native currency. When [to] is today,
   * the final curve point uses them so the curve ends at the value the home screen shows; for
   * earlier range ends they are ignored to keep the curve purely historical.
   */
  fun build(
      data: PortfolioData,
      history: PriceHistoryData,
      currentFxRates: Map<String, BigDecimal>,
      from: LocalDate,
      to: LocalDate,
      currentPrices: Map<String, BigDecimal> = emptyMap(),
  ): HistoryResult {
    val eventPrices = buildEventPrices(data, to)
    val livePrices = if (to == LocalDate.now()) currentPrices else emptyMap()
    val provider =
        HistoricalPriceProvider(
            history = history,
            currentFxRates = currentFxRates,
            eventPrices = eventPrices,
            currentPrices = livePrices,
            currentAsOf = if (livePrices.isNotEmpty()) to else null,
        )
    val logs = mutableListOf<String>()
    val days = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.toList()
    val sortedEvents = data.events.sortedWith(eventComparator())
    val positions = linkedMapOf<PositionKey, BigDecimal>()
    var eventIndex = 0
    while (eventIndex < sortedEvents.size && sortedEvents[eventIndex].localDate().isBefore(from)) {
      EventReplay.applyEvent(positions, sortedEvents[eventIndex])
      eventIndex++
    }
    // Position snapshots at the range edges, used for the per-instrument
    // P&L drill-down. Captured after the events of that day are applied,
    // matching the first/last curve point used for category P&L.
    var startPositions: Map<PositionKey, BigDecimal>? = null
    var endPositions: Map<PositionKey, BigDecimal>? = null
    val curve = days.mapIndexed { index, day ->
      while (eventIndex < sortedEvents.size && !sortedEvents[eventIndex].localDate().isAfter(day)) {
        EventReplay.applyEvent(positions, sortedEvents[eventIndex])
        eventIndex++
      }
      if (index == 0) startPositions = positions.toMap()
      if (index == days.lastIndex) endPositions = positions.toMap()
      dailyValue(data, provider, day, positions)
    }
    if (provider.usedInterpolation) {
      logs += "部分日期缺少线上历史价格，已用已知价格点线性插值"
    }
    val fromPoint = curve.firstOrNull()
    val toPoint = curve.lastOrNull()

    val flows = mutableMapOf<String, BigDecimal>()
    val losses = mutableMapOf<String, BigDecimal>()
    val attribution = mutableMapOf<String, BigDecimal>()
    // Instrument-level mirrors of [flows] and [losses]; they cover
    // same-category movement as well, so each category's instruments sum
    // to the category P&L.
    val instFlows = mutableMapOf<String, BigDecimal>()
    val instLosses = mutableMapOf<String, BigDecimal>()
    // Old data records transfer fees/losses as linked expenses. Do not
    // count the embedded value difference twice when those exist.
    val linkedFeeTransfers =
        data.events
            .filterIsInstance<ExpenseEvent>()
            .filter { it.linkedTransferId != null && it.note in setOf("转账手续费", "转账损耗") }
            .mapNotNull { it.linkedTransferId }
            .toSet()

    fun add(map: MutableMap<String, BigDecimal>, key: String, value: BigDecimal) {
      map[key] = (map[key] ?: BigDecimal.ZERO).add(value)
    }

    // Per-day non-market changes back the curve's flow markers and the
    // flow-adjusted ("market only") curve.
    val dailyExternal = linkedMapOf<LocalDate, MutableMap<String, BigDecimal>>()
    val dailyInternal = linkedMapOf<LocalDate, MutableMap<String, BigDecimal>>()
    // Per-position movement of each day.
    val dailyPositions = linkedMapOf<LocalDate, MutableMap<PositionKey, BigDecimal>>()
    // Gross inflows of each day, the denominator side of the flow-adjusted
    // curve (see DailyFlow.categoryInflows).
    val dailyCategoryInflow = linkedMapOf<LocalDate, MutableMap<String, BigDecimal>>()
    val dailyPositionInflow = linkedMapOf<LocalDate, MutableMap<PositionKey, BigDecimal>>()
    val dailyTotalInflow = linkedMapOf<LocalDate, BigDecimal>()
    // The dividend part of each day's category and position movements, so the
    // chart can optionally keep dividend days out of its flow markers.
    val dailyDividend = linkedMapOf<LocalDate, MutableMap<String, BigDecimal>>()
    val dailyDividendPosition = linkedMapOf<LocalDate, MutableMap<PositionKey, BigDecimal>>()
    // Dividend income withdrawn straight to an external account each day.
    val dailyWithdrawn = linkedMapOf<LocalDate, BigDecimal>()

    fun addDaily(
        target: MutableMap<LocalDate, MutableMap<String, BigDecimal>>,
        date: LocalDate,
        categoryId: String,
        value: BigDecimal,
    ) {
      val byCategory = target.getOrPut(date) { linkedMapOf() }
      byCategory[categoryId] = (byCategory[categoryId] ?: BigDecimal.ZERO).add(value)
    }

    fun addDailyPosition(date: LocalDate, position: PositionRef, value: BigDecimal) {
      val byPosition = dailyPositions.getOrPut(date) { linkedMapOf() }
      val key = PositionKey(position.institutionId, position.instrumentId)
      byPosition[key] = (byPosition[key] ?: BigDecimal.ZERO).add(value)
    }

    fun addDailyDividendPosition(date: LocalDate, position: PositionRef, value: BigDecimal) {
      val byPosition = dailyDividendPosition.getOrPut(date) { linkedMapOf() }
      val key = PositionKey(position.institutionId, position.instrumentId)
      byPosition[key] = (byPosition[key] ?: BigDecimal.ZERO).add(value)
    }

    fun addCategoryInflow(date: LocalDate, categoryId: String, value: BigDecimal) {
      if (value.signum() > 0) addDaily(dailyCategoryInflow, date, categoryId, value)
    }

    fun addPositionInflow(date: LocalDate, position: PositionRef, value: BigDecimal) {
      if (value.signum() <= 0) return
      val key = PositionKey(position.institutionId, position.instrumentId)
      val byPosition = dailyPositionInflow.getOrPut(date) { linkedMapOf() }
      byPosition[key] = (byPosition[key] ?: BigDecimal.ZERO).add(value)
    }

    fun addTotalInflow(date: LocalDate, value: BigDecimal) {
      if (value.signum() > 0) {
        dailyTotalInflow[date] = (dailyTotalInflow[date] ?: BigDecimal.ZERO).add(value)
      }
    }

    data.events.forEach { event ->
      val date = event.localDate()
      if (!date.isAfter(from) || date.isAfter(to)) return@forEach
      when (event) {
        is TransferEvent -> {
          val fromInstrument = data.instrument(event.from.instrumentId)
          val toInstrument = data.instrument(event.to.instrumentId)
          val fromFx = fromInstrument?.let { fx(it.currency, provider) }
          val toFx = toInstrument?.let { fx(it.currency, provider) }
          val values =
              EventValues.transferValues(
                  fromQuantity = event.fromQuantity,
                  toQuantity = event.toQuantity,
                  fromPrice = event.fromPrice,
                  toPrice = event.toPrice,
              )
          val fromValueCny = fromFx?.let { values.fromNative.multiply(it).toCnyAmount() }
          val toValueCny = toFx?.let { values.toNative.multiply(it).toCnyAmount() }
          val fromCategory = fromInstrument?.categoryId
          val toCategory = toInstrument?.categoryId
          if (
              fromValueCny != null &&
                  toValueCny != null &&
                  fromCategory != null &&
                  toCategory != null
          ) {
            add(instFlows, event.from.instrumentId, fromValueCny.negate())
            add(instFlows, event.to.instrumentId, toValueCny)
            addDailyPosition(date, event.from, fromValueCny.negate())
            addDailyPosition(date, event.to, toValueCny)
            addPositionInflow(date, event.to, toValueCny)
            if (fromCategory != toCategory) {
              add(flows, fromCategory, fromValueCny.negate())
              add(flows, toCategory, toValueCny)
              addDaily(dailyInternal, date, fromCategory, fromValueCny.negate())
              addDaily(dailyInternal, date, toCategory, toValueCny)
              addCategoryInflow(date, toCategory, toValueCny)
            }
          }
          // The embedded fee/loss is stored in its native currency.
          // An extra fee paid from a separate cash account is already
          // reflected in that cash balance, so it is not added here.
          val lossFx = fx(event.lossCurrency, provider)
          val embeddedLoss = lossFx?.let { event.lossAmount.multiply(it).toCnyAmount() }
          if (
              embeddedLoss != null && event.id !in linkedFeeTransfers && embeddedLoss.signum() != 0
          ) {
            val lossCat =
                transferLossCategory(
                    data,
                    event.from.instrumentId,
                    event.to.instrumentId,
                )
            // The loss is only a value change inside one category
            // for same-category transfers, where the position drop
            // already reflects it; counting it in [losses] there
            // would double-count it. Cross-category transfers move
            // value across the category border, so the loss must be
            // subtracted from the destination category.
            if (fromCategory != null && toCategory != null && fromCategory != toCategory) {
              add(losses, lossCat, embeddedLoss)
            }
            // Attribute the loss to one instrument, mirroring
            // [transferLossCategory].
            when {
              lossCat == toCategory -> add(instLosses, event.to.instrumentId, embeddedLoss)
              lossCat == fromCategory -> add(instLosses, event.from.instrumentId, embeddedLoss)
              else -> add(instLosses, event.to.instrumentId, embeddedLoss)
            }
          }
        }

        is IncomeEvent -> {
          val sourceCategory = event.source?.let { data.instrument(it.instrumentId)?.categoryId }
          val destination = event.destination
          val destinationCategory = destination?.let {
            data.instrument(it.instrumentId)?.categoryId
          }
          val amountCny =
              fx(event.currency, provider)?.let { event.amount.multiply(it).toCnyAmount() }
          if (amountCny != null) {
            val source = event.source
            val isDividend = event.kind == IncomeKind.DIVIDEND
            source?.let {
              add(instFlows, it.instrumentId, amountCny.negate())
              addDailyPosition(date, it, amountCny.negate())
              if (isDividend) addDailyDividendPosition(date, it, amountCny.negate())
            }
            // With a source the amount moves between instruments,
            // so it is a flow for the destination. Without a
            // source (e.g. interest) the destination position
            // grows and the amount is a P&L gain for that
            // instrument, so no flow is recorded — mirroring the
            // category level, which only records cross-category
            // flows and lets source-less income land in P&L.
            // A null destination means the income was withdrawn
            // immediately to an external account: the money never
            // entered the portfolio, so nothing is recorded on the
            // destination side (the source-side deduction above
            // keeps category P&L identical to the old two-event
            // representation).
            if (source != null && destination != null) {
              add(instFlows, destination.instrumentId, amountCny)
              addDailyPosition(date, destination, amountCny)
              addPositionInflow(date, destination, amountCny)
              if (isDividend) addDailyDividendPosition(date, destination, amountCny)
            }
            if (
                sourceCategory != null &&
                    destinationCategory != null &&
                    sourceCategory != destinationCategory
            ) {
              add(flows, sourceCategory, amountCny.negate())
              add(flows, destinationCategory, amountCny)
              addDaily(dailyInternal, date, sourceCategory, amountCny.negate())
              addDaily(dailyInternal, date, destinationCategory, amountCny)
              addCategoryInflow(date, destinationCategory, amountCny)
              if (isDividend) {
                addDaily(dailyDividend, date, sourceCategory, amountCny.negate())
                addDaily(dailyDividend, date, destinationCategory, amountCny)
              }
            }
            // Immediately withdrawn income (destination == null): the money
            // never entered the portfolio, so there is no destination side.
            // Book the source category's outflow on the external map — the
            // money leaves the portfolio, and internal entries must cancel
            // across categories, which a one-sided withdrawal cannot. The
            // range-total flows entry keeps the category P&L gain (P&L = MV
            // change - flows), matching the source leg of the old two-event
            // representation.
            if (destination == null && source != null && sourceCategory != null) {
              add(flows, sourceCategory, amountCny.negate())
              addDaily(dailyExternal, date, sourceCategory, amountCny.negate())
              if (isDividend) {
                addDaily(dailyDividend, date, sourceCategory, amountCny.negate())
                dailyWithdrawn[date] = (dailyWithdrawn[date] ?: BigDecimal.ZERO).add(amountCny)
              }
            }
          }
        }

        is ExternalEvent -> {
          val category = data.instrument(event.position.instrumentId)?.categoryId
          val amountCny =
              fx(event.currency, provider)?.let { event.amount.multiply(it).toCnyAmount() }
          if (category != null && amountCny != null) {
            val signed =
                if (event.direction == ExternalDirection.IN) {
                  amountCny
                } else {
                  amountCny.negate()
                }
            add(instFlows, event.position.instrumentId, signed)
            add(flows, category, signed)
            addDaily(dailyExternal, date, category, signed)
            addDailyPosition(date, event.position, signed)
            addCategoryInflow(date, category, signed)
            addPositionInflow(date, event.position, signed)
            addTotalInflow(date, signed)
          }
        }

        is ExpenseEvent -> {
          val amountCny =
              fx(event.currency, provider)?.let { event.amount.multiply(it).toCnyAmount() }
          if (amountCny == null) {
            return@forEach
          }
          if (event.position == null) {
            add(losses, event.categoryId, amountCny)
          } else {
            // No instrument-level entry: a position's expense is
            // already reflected in that position's value change.
            // Cross-category attribution below keeps the
            // category-level convention, so instruments of a
            // category with a cross-category expense paid do not
            // exactly sum to the category P&L.
            val cashCategory = data.instrument(event.position.instrumentId)?.categoryId
            if (cashCategory != null && cashCategory != event.categoryId) {
              add(attribution, cashCategory, amountCny)
              add(attribution, event.categoryId, amountCny.negate())
              addDaily(dailyInternal, date, cashCategory, amountCny)
              addDaily(dailyInternal, date, event.categoryId, amountCny.negate())
            }
          }
        }

        is AdjustmentEvent -> {
          val instrument = data.instrument(event.position.instrumentId)
          val category = instrument?.categoryId
          val rate = instrument?.let { fx(it.currency, provider) }
          val value =
              when {
                rate == null -> null
                event.deltaAmount != null -> event.deltaAmount.multiply(rate).toCnyAmount()
                event.deltaQuantity != null && event.price != null ->
                    event.deltaQuantity.multiply(event.price).multiply(rate).toCnyAmount()
                else -> null
              }
          if (category != null && value != null) {
            add(instFlows, event.position.instrumentId, value)
            add(flows, category, value)
            addDaily(dailyExternal, date, category, value)
            addDailyPosition(date, event.position, value)
            addCategoryInflow(date, category, value)
            addPositionInflow(date, event.position, value)
            addTotalInflow(date, value)
          }
        }

        is OpeningEvent -> {
          // An opening inside the range adds holdings out of
          // nowhere; treat its value as capital inflow so it never
          // shows up as profit.
          val instrument = data.instrument(event.position.instrumentId)
          val category = instrument?.categoryId
          val rate = instrument?.let { fx(it.currency, provider) }
          if (instrument != null && category != null && rate != null) {
            val native =
                when {
                  instrument.kind == InstrumentKind.CASH -> event.amount ?: event.quantity

                  event.quantity != null -> {
                    val price = event.price ?: provider.price(instrument.id, date)
                    price?.let { event.quantity.multiply(it) }
                  }

                  else -> event.amount
                }
            if (native != null) {
              val value = native.multiply(rate).toCnyAmount()
              add(instFlows, event.position.instrumentId, value)
              add(flows, category, value)
              addDaily(dailyExternal, date, category, value)
              addDailyPosition(date, event.position, value)
              addCategoryInflow(date, category, value)
              addPositionInflow(date, event.position, value)
              addTotalInflow(date, value)
            }
          }
        }
      }
    }

    val categoryPnl =
        data.settings.categories
            .sortedBy { it.order }
            .map { category ->
              val fromValue = fromPoint?.categoryValues?.get(category.id)
              val toValue = toPoint?.categoryValues?.get(category.id)
              val incomplete =
                  fromPoint == null || toPoint == null || fromValue == null || toValue == null
              val pnl =
                  if (fromValue != null && toValue != null) {
                    toValue
                        .subtract(fromValue)
                        .subtract(flows[category.id] ?: BigDecimal.ZERO)
                        .subtract(losses[category.id] ?: BigDecimal.ZERO)
                        .subtract(attribution[category.id] ?: BigDecimal.ZERO)
                  } else {
                    null
                  }
              CategoryPnl(
                  categoryId = category.id,
                  categoryName = category.name,
                  pnlCny = pnl,
                  incomplete = incomplete,
              )
            }

    // Per-instrument P&L: value at the range edges (each summed across
    // institutions) minus the instrument-level flows and losses, so the
    // instruments of a category sum to the category P&L.
    val candidateInstruments = linkedSetOf<String>()
    startPositions?.keys?.forEach { candidateInstruments += it.instrumentId }
    endPositions?.keys?.forEach { candidateInstruments += it.instrumentId }
    candidateInstruments += instFlows.keys
    candidateInstruments += instLosses.keys
    val instrumentPnl = candidateInstruments.mapNotNull { instrumentId ->
      val startValue = startPositions?.let {
        instrumentValue(data, provider, from, it, instrumentId)
      }
      val endValue = endPositions?.let { instrumentValue(data, provider, to, it, instrumentId) }
      val pnlCny =
          if (startValue != null && endValue != null) {
            endValue
                .subtract(startValue)
                .subtract(instFlows[instrumentId] ?: BigDecimal.ZERO)
                .subtract(instLosses[instrumentId] ?: BigDecimal.ZERO)
          } else {
            null
          }
      val instrument = data.instrument(instrumentId)
      val heldAtEdge =
          (startValue == null || startValue.signum() != 0) ||
              (endValue == null || endValue.signum() != 0)
      val hadPnl = pnlCny != null && pnlCny.signum() != 0
      if (!heldAtEdge && !hadPnl) {
        null
      } else {
        InstrumentPnl(
            categoryId = instrument?.categoryId ?: CategoryIds.CASH,
            instrumentId = instrumentId,
            name = instrument?.name ?: instrumentId,
            code = instrument?.code.orEmpty(),
            startValue = startValue,
            pnlCny = pnlCny,
            incomplete = startValue == null || endValue == null,
            isCash = instrument?.kind == InstrumentKind.CASH,
        )
      }
    }

    val dailyFlows = days.mapNotNull { day ->
      val external = dailyExternal[day]
      val internal = dailyInternal[day]
      val positionMovements = dailyPositions[day]
      if (external == null && internal == null && positionMovements == null) {
        null
      } else {
        DailyFlow(
            date = day,
            externalByCategory = external.orEmpty(),
            internalByCategory = internal.orEmpty(),
            positionFlows = positionMovements.orEmpty(),
            categoryInflows = dailyCategoryInflow[day].orEmpty(),
            positionInflows = dailyPositionInflow[day].orEmpty(),
            totalInflow = dailyTotalInflow[day] ?: BigDecimal.ZERO,
            dividendByCategory = dailyDividend[day].orEmpty(),
            dividendByPosition = dailyDividendPosition[day].orEmpty(),
            withdrawnOutflow = dailyWithdrawn[day] ?: BigDecimal.ZERO,
        )
      }
    }
    val adjustedCurve =
        adjustedCurve(
            curve = curve,
            dailyFlows = dailyFlows,
            categoryIds = data.settings.categories.map { it.id },
        )

    if (curve.any { it.incomplete }) {
      logs += "部分日期缺少历史价格，曲线/盈亏可能不完整"
    }
    return HistoryResult(
        from = from,
        to = to,
        curve = curve,
        categoryPnl = categoryPnl,
        instrumentPnl = instrumentPnl,
        logs = logs,
        dailyFlows = dailyFlows,
        adjustedCurve = adjustedCurve,
    )
  }

  /**
   * Restates [curve] without the effect of capital flows: each day's market return (value change
   * minus that day's flow, over that day's opening capital — the previous value plus the gross
   * inflow) is applied to the previous adjusted value. The adjusted line therefore only reflects
   * prices, dividends and fees.
   *
   * Dividend outflows are special: the value is only expected to drop by the dividend on the
   * ex-date when the instrument's price actually reflects it (fund NAV). Each stream nets its
   * outflow legs against the drop visible in its own values ([unreflectedDividends]); the total
   * stream is blind to the source legs (internal dividend transfers cancel there), so it offsets
   * only the money the position-level verdicts left unreflected.
   */
  private fun adjustedCurve(
      curve: List<DailyPortfolioValue>,
      dailyFlows: List<DailyFlow>,
      categoryIds: List<String>,
  ): List<DailyPortfolioValue> {
    val flowByDate = dailyFlows.associateBy { it.date }
    val categories = categoryIds.associateWith { categoryId ->
      val values = curve.map { it.categoryValues[categoryId] }
      val dividends = curve.map {
        dividendOutflow(flowByDate[it.date]?.dividendByCategory?.get(categoryId))
      }
      adjustStream(
          values = values,
          flows = curve.map { flowByDate[it.date]?.netFor(categoryId) ?: BigDecimal.ZERO },
          inflows =
              curve.map {
                flowByDate[it.date]?.categoryInflows?.get(categoryId) ?: BigDecimal.ZERO
              },
          dividends = unreflectedDividends(values, dividends),
      )
    }
    val positionKeys = linkedSetOf<PositionKey>()
    curve.forEach { positionKeys += it.positionValues.keys }
    val positionUnreflected = positionKeys.associateWith { key ->
      val values = curve.map { it.positionValues[key] }
      val dividends = curve.map {
        dividendOutflow(flowByDate[it.date]?.dividendByPosition?.get(key))
      }
      unreflectedDividends(values, dividends)
    }
    val positionStreams = positionKeys.associateWith { key ->
      adjustStream(
          values = curve.map { it.positionValues[key] },
          flows = curve.map { flowByDate[it.date]?.positionFlows?.get(key) ?: BigDecimal.ZERO },
          inflows = curve.map { flowByDate[it.date]?.positionInflows?.get(key) ?: BigDecimal.ZERO },
          dividends = positionUnreflected.getValue(key),
      )
    }
    val total =
        adjustStream(
            values = curve.map { it.totalCny },
            flows = curve.map { flowByDate[it.date]?.netTotal ?: BigDecimal.ZERO },
            inflows = curve.map { flowByDate[it.date]?.totalInflow ?: BigDecimal.ZERO },
            dividends =
                curve.indices.map { day ->
                  positionUnreflected.values.fold(BigDecimal.ZERO) { acc, list ->
                    acc.add(list[day])
                  }
                },
        )
    return curve.mapIndexed { index, point ->
      DailyPortfolioValue(
          date = point.date,
          totalCny = total[index],
          categoryValues = categoryIds.associateWith { categories.getValue(it)[index] },
          positionValues = positionKeys.associateWith { positionStreams.getValue(it)[index] },
          incomplete = point.incomplete,
      )
    }
  }

  /**
   * Time-weighted restatement of one value stream. A stream that is still empty is seeded by its
   * first positive value; missing (null) days are kept as gaps and do not change the running index.
   * Each day's growth divides by its opening capital — the previous value plus that day's gross
   * inflow — so a day pushing money through a near-empty balance cannot explode the percentage.
   *
   * [dividends] carries the day's dividend money that never showed up as a value drop (see
   * [unreflectedDividends]); subtracting it keeps a coupon whose price did not drop (clean-price
   * bonds, missing history) out of the market return.
   */
  private fun adjustStream(
      values: List<BigDecimal?>,
      flows: List<BigDecimal>,
      inflows: List<BigDecimal>,
      dividends: List<BigDecimal>,
  ): List<BigDecimal?> {
    var previous: BigDecimal? = null
    var index: BigDecimal? = null
    return values.mapIndexed { day, value ->
      if (value == null) return@mapIndexed null
      val current = index
      index =
          when {
            current == null -> value.takeIf { it.signum() > 0 }
            previous != null && previous.signum() > 0 -> {
              val growth =
                  value
                      .subtract(previous)
                      .subtract(flows[day])
                      .subtract(dividends[day])
                      .divide(previous.add(inflows[day]), RATIO_SCALE, RoundingMode.HALF_UP)
              current.multiply(BigDecimal.ONE.add(growth))
            }
            // The stream rested at zero and is being refilled (e.g. a fund
            // sold out and bought again): the new value is capital, not
            // market gain, so the running index must keep its level.
            else -> current
          }
      previous = value
      index?.setScale(2, RoundingMode.HALF_UP)
    }
  }

  /** The day's dividend outflow leg (positive), zero when the leg is absent or an inflow. */
  private fun dividendOutflow(leg: BigDecimal?): BigDecimal =
      if (leg != null && leg.signum() < 0) leg.negate() else BigDecimal.ZERO

  /**
   * Nets each day's dividend outflow against the value drop actually visible in the stream: max(0,
   * outflow − drop), tracking the last non-null value so a missing day does not reset the
   * comparison (same semantics as [adjustStream]'s growth). A fund's NAV drops by the dividend on
   * the ex-date, so its outflow is fully reflected and contributes nothing; a coupon on a
   * clean-price bond (or on a position whose history never loaded) never drops, so the whole
   * outflow stays unreflected and keeps the coupon out of the market return.
   */
  private fun unreflectedDividends(
      values: List<BigDecimal?>,
      dividends: List<BigDecimal>,
  ): List<BigDecimal> {
    val result = MutableList(values.size) { BigDecimal.ZERO }
    var previous: BigDecimal? = null
    values.forEachIndexed { day, value ->
      if (value == null) return@forEachIndexed
      val prev = previous
      previous = value
      if (prev == null) return@forEachIndexed
      val drop = prev.subtract(value).coerceAtLeast(BigDecimal.ZERO)
      result[day] = dividends[day].subtract(drop).coerceAtLeast(BigDecimal.ZERO)
    }
    return result
  }

  /**
   * Value of one instrument on [date], summed across all institutions. Null when a nonzero position
   * of the instrument could not be priced; zero when it is not held.
   */
  private fun instrumentValue(
      data: PortfolioData,
      provider: PriceProvider,
      date: LocalDate,
      positions: Map<PositionKey, BigDecimal>,
      instrumentId: String,
  ): BigDecimal? {
    var total = BigDecimal.ZERO
    var unpriceable = false
    positions.forEach { (key, quantity) ->
      if (key.instrumentId != instrumentId || quantity.signum() == 0) {
        return@forEach
      }
      val value = Valuation.valuePosition(data, key, quantity, provider, date)
      if (value == null) {
        unpriceable = true
      } else {
        total = total.add(value)
      }
    }
    return if (unpriceable) null else total
  }

  /**
   * Known native prices from events. Manual-price instruments also get their current manual price
   * at the range end, so the curve ends at the value the home screen shows.
   */
  private fun buildEventPrices(
      data: PortfolioData,
      to: LocalDate,
  ): Map<String, List<PricePoint>> {
    val byInstrument = linkedMapOf<String, MutableMap<LocalDate, BigDecimal>>()

    fun put(instrumentId: String, date: LocalDate, price: BigDecimal) {
      byInstrument.getOrPut(instrumentId) { linkedMapOf() }[date] = price
    }

    data.events.forEach { event ->
      when (event) {
        is OpeningEvent ->
            event.price?.let { put(event.position.instrumentId, event.localDate(), it) }

        is TransferEvent -> {
          event.fromPrice?.let { put(event.from.instrumentId, event.localDate(), it) }
          event.toPrice?.let { put(event.to.instrumentId, event.localDate(), it) }
        }

        is AdjustmentEvent ->
            event.price?.let { put(event.position.instrumentId, event.localDate(), it) }

        else -> Unit
      }
    }

    data.instruments.forEach { instrument ->
      if (instrument.quote.mode == QuoteMode.MANUAL) {
        instrument.quote.manualPrice?.let { put(instrument.id, to, it) }
      }
    }

    return byInstrument.mapValues { (_, points) ->
      points.entries.sortedBy { it.key }.map { PricePoint(it.key, it.value) }
    }
  }

  private fun dailyValue(
      data: PortfolioData,
      provider: PriceProvider,
      date: LocalDate,
      positions: Map<PositionKey, BigDecimal>,
  ): DailyPortfolioValue {
    var total = BigDecimal.ZERO
    var incomplete = false
    val categoryValues = linkedMapOf<String, BigDecimal?>()
    data.settings.categories.forEach { categoryValues[it.id] = BigDecimal.ZERO }
    val positionValues = linkedMapOf<PositionKey, BigDecimal?>()

    positions.forEach { (key, quantity) ->
      val instrument = data.instrument(key.instrumentId)
      if (instrument == null) {
        if (quantity.signum() != 0) incomplete = true
        return@forEach
      }
      val value = Valuation.valuePosition(data, key, quantity, provider, date)
      if (value == null) {
        if (quantity.signum() != 0) {
          incomplete = true
          categoryValues[instrument.categoryId] = null
          positionValues[key] = null
        }
        return@forEach
      }
      total = total.add(value)
      val current = categoryValues[instrument.categoryId]
      if (current != null) {
        categoryValues[instrument.categoryId] = current.add(value)
      }
      positionValues[key] = value
    }

    return DailyPortfolioValue(
        date = date,
        totalCny = if (incomplete) null else total,
        categoryValues = categoryValues,
        positionValues = positionValues,
        incomplete = incomplete,
    )
  }

  private fun fx(currency: String, provider: PriceProvider): BigDecimal? =
      when (currency.uppercase()) {
        "CNY",
        "CNH" -> BigDecimal.ONE
        else -> provider.fxRate(currency.uppercase())
      }

  private fun transferLossCategory(
      data: PortfolioData,
      fromInstrumentId: String,
      toInstrumentId: String,
  ): String {
    val from = data.instrument(fromInstrumentId)
    val to = data.instrument(toInstrumentId)
    return when {
      to?.kind != InstrumentKind.CASH -> to?.categoryId ?: CategoryIds.CASH
      from?.kind != InstrumentKind.CASH -> from?.categoryId ?: CategoryIds.CASH
      else -> CategoryIds.CASH
    }
  }
}
