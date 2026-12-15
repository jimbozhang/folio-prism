package com.jimbozhang.folioprism.domain.model

object CategoryIds {
  const val DIVIDEND = "cat_dividend"
  const val GROWTH = "cat_growth"
  const val US_EQUITY = "cat_us_equity"
  const val US_BOND = "cat_us_bond"
  const val CN_BOND = "cat_cn_bond"
  const val GOLD = "cat_gold"
  const val CASH = "cat_cash"
  /** Id used when the app creates the built-in satellite category on demand. */
  const val SATELLITE = "cat_satellite"
}

/**
 * Id convention for instruments: `ins_` plus the code lowercased, with non-alphanumeric characters
 * replaced by `_`. Returns null when the code is blank or the candidate id is already taken;
 * callers then fall back to a random UUID so collisions never silently merge two instruments.
 */
fun suggestedInstrumentId(code: String, existingIds: Set<String>): String? {
  val slug =
      code
          .trim()
          .lowercase()
          .map { if (it.isLetterOrDigit()) it else '_' }
          .joinToString("")
          .trim('_')
  if (slug.isEmpty()) return null
  val candidate = "ins_$slug"
  return if (candidate in existingIds) null else candidate
}
