package com.jimbozhang.folioprism.domain.model

import com.jimbozhang.folioprism.domain.money.BigDecimalAsStringSerializer
import java.math.BigDecimal
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Meta(
    val createdAt: String = "",
    val updatedAt: String = "",
    val appVersion: String = "0.5.0",
)

/**
 * Marks an asset class that counts in total assets but stands outside the rebalancing strategy: no
 * target/range, excluded from every target base and from rebalancing suggestions and statistics.
 */
const val SATELLITE_RULE = "satellite"

@Serializable
data class Category(
    val id: String,
    val name: String,
    val order: Int,
    val color: String,
    @Serializable(with = BigDecimalAsStringSerializer::class) val targetPct: BigDecimal,
    @Serializable(with = BigDecimalAsStringSerializer::class) val minPct: BigDecimal,
    @Serializable(with = BigDecimalAsStringSerializer::class) val maxPct: BigDecimal,
    val specialRule: String? = null,
)

val Category.isSatellite: Boolean
  get() = specialRule == SATELLITE_RULE

/**
 * Built-in display names of the asset classes: names are fixed product concepts, never
 * user-editable. A category outside the known set keeps the name stored in the JSON file.
 */
object CategoryNames {
  const val SATELLITE = "卫星"

  private val BUILT_IN =
      mapOf(
          CategoryIds.DIVIDEND to "红利",
          CategoryIds.GROWTH to "成长",
          CategoryIds.US_EQUITY to "美股",
          CategoryIds.US_BOND to "美债",
          CategoryIds.CN_BOND to "中债",
          CategoryIds.GOLD to "黄金",
          CategoryIds.CASH to "现金",
      )

  fun builtIn(category: Category): String =
      BUILT_IN[category.id]
          ?: if (category.specialRule == SATELLITE_RULE) SATELLITE else category.name
}

/**
 * Adds the built-in satellite category when the data has none, so the user can pick it while
 * creating an instrument without hand-editing JSON.
 */
fun PortfolioData.withSatelliteCategory(): PortfolioData {
  if (settings.categories.any { it.specialRule == SATELLITE_RULE }) return this
  if (settings.categories.any { it.id == CategoryIds.SATELLITE }) return this
  val satellite =
      Category(
          id = CategoryIds.SATELLITE,
          name = CategoryNames.SATELLITE,
          order = (settings.categories.maxOfOrNull { it.order } ?: 0) + 1,
          color = "#00b894",
          targetPct = BigDecimal.ZERO,
          minPct = BigDecimal.ZERO,
          maxPct = BigDecimal.ZERO,
          specialRule = SATELLITE_RULE,
      )
  return copy(settings = settings.copy(categories = settings.categories + satellite))
}

@Serializable
data class GoldPremium(
    val institutionId: String,
    @Serializable(with = BigDecimalAsStringSerializer::class) val premiumCnyPerGram: BigDecimal,
)

@Serializable
data class GoldSettings(
    val defaultSource: String = "XAU",
    val premiums: List<GoldPremium> = emptyList(),
)

@Serializable data class BackupSettings(val retainCount: Int = 5)

@Serializable
data class QuoteSettings(
    val timeoutMs: Long = 8_000,
    val retryCount: Int = 1,
    val maxConcurrency: Int = 6,
)

/**
 * Chart defaults. [defaultFrom] is a "yyyy-MM-dd" string; null means the built-in defaults
 * (year-to-date, or month-to-date for category P&L).
 */
@Serializable
data class ChartSettings(
    val defaultFrom: String? = null,
    /**
     * Legacy key from earlier data files (always "YTD"); deserialized for compatibility but never
     * read. Stays off the wire once dropped: encoding skips defaults.
     */
    @SerialName("defaultRange") val legacyDefaultRange: String = "YTD",
    /**
     * When true (default), rebalance stats collapse cash pass-through legs into a single A -> B
     * record; when false each leg counts as its own rebalance.
     */
    val mergeCashRelays: Boolean = true,
)

@Serializable
data class Settings(
    val baseCurrency: String = "CNY",
    val categories: List<Category> = emptyList(),
    val gold: GoldSettings = GoldSettings(),
    val backup: BackupSettings = BackupSettings(),
    val quote: QuoteSettings = QuoteSettings(),
    val charts: ChartSettings = ChartSettings(),
)

@Serializable
enum class InstitutionType {
  @SerialName("bank") BANK,
  @SerialName("broker") BROKER,
  @SerialName("other") OTHER,
}

@Serializable
data class Institution(
    val id: String,
    val name: String,
    val type: InstitutionType = InstitutionType.OTHER,
    val chartAlias: String? = null,
    val notes: String = "",
)

@Serializable
enum class InstrumentKind {
  @SerialName("cash") CASH,
  @SerialName("quoted") QUOTED,
}

@Serializable
enum class QuoteMode {
  @SerialName("auto") AUTO,
  @SerialName("manual") MANUAL,
  @SerialName("none") NONE,
}

@Serializable
data class QuoteConfig(
    val mode: QuoteMode = QuoteMode.AUTO,
    val source: String = "auto",
    @Serializable(with = BigDecimalAsStringSerializer::class) val manualPrice: BigDecimal? = null,
)

@Serializable data class Precision(val priceDecimals: Int = 2, val quantityDecimals: Int = 2)

@Serializable
data class Instrument(
    val id: String,
    val categoryId: String,
    val code: String,
    val name: String,
    val currency: String,
    val unit: String,
    val kind: InstrumentKind,
    val quote: QuoteConfig = QuoteConfig(),
    val precision: Precision = Precision(),
    val currencyExposure: String = "auto",
    /**
     * The instrument's own institution (fund company, issuer, …) as free text. Used only by the
     * instrument-institution distribution card; blank means unset.
     */
    val institutionName: String = "",
    val notes: String = "",
)

@Serializable data class PositionRef(val institutionId: String, val instrumentId: String)

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
@Serializable
data class PortfolioData(
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val schemaVersion: Int = 1,
    val meta: Meta = Meta(),
    val settings: Settings = Settings(),
    val institutions: List<Institution> = emptyList(),
    val instruments: List<Instrument> = emptyList(),
    val events: List<Event> = emptyList(),
)

fun PortfolioData.institution(id: String): Institution? = institutions.firstOrNull { it.id == id }

fun PortfolioData.instrument(id: String): Instrument? = instruments.firstOrNull { it.id == id }

fun PortfolioData.category(id: String): Category? = settings.categories.firstOrNull { it.id == id }

fun PortfolioData.categoryOf(instrumentId: String): Category? =
    instrument(instrumentId)?.let { category(it.categoryId) }

fun PortfolioData.goldPremium(institutionId: String): BigDecimal =
    settings.gold.premiums.firstOrNull { it.institutionId == institutionId }?.premiumCnyPerGram
        ?: BigDecimal.ZERO
