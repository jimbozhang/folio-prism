package com.jimbozhang.folioprism.data.json

import java.math.BigDecimal
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

internal fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray

internal fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.decimal(key: String): BigDecimal? =
    string(key)?.takeIf { it.isNotBlank() }?.toBigDecimalOrNull()

internal fun JsonObject.int(key: String): Int? = string(key)?.toIntOrNull()

internal fun JsonElement.stringValue(): String? = (this as? JsonPrimitive)?.contentOrNull
