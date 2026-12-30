package com.jimbozhang.folioprism.data.json

import com.jimbozhang.folioprism.domain.model.CategoryNames
import com.jimbozhang.folioprism.domain.model.PortfolioData
import com.jimbozhang.folioprism.domain.model.withoutLegacyCreatedAt
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.encodeToString

object PortfolioJson {

  val json: Json = Json {
    prettyPrint = true
    encodeDefaults = false
    ignoreUnknownKeys = false
    classDiscriminator = "type"
  }

  fun encode(data: PortfolioData): String = json.encodeToString(data)

  /**
   * Decoding also drops the legacy per-event recording timestamp, the legacy external-event
   * classification, and applies the built-in category names, so files written by older versions
   * lose those on their next save instead of keeping them until every event happens to be edited.
   */
  fun decode(text: String): PortfolioData {
    val root = json.parseToJsonElement(text).jsonObject
    val events = root["events"]?.jsonArray
    val cleaned =
        if (events == null) root
        else {
          val map = root.toMutableMap()
          map["events"] = JsonArray(events.map { stripLegacyEventFields(it) })
          JsonObject(map)
        }
    return json.decodeFromJsonElement<PortfolioData>(cleaned).let { data ->
      data.copy(
          events = data.events.map { it.withoutLegacyCreatedAt() },
          settings =
              data.settings.copy(
                  categories =
                      data.settings.categories.map { it.copy(name = CategoryNames.builtIn(it)) }
              ),
      )
    }
  }

  /**
   * Withdrawals no longer carry a classification. Older files still have the key on external
   * events, and decoding is strict about unknown keys, so drop it here; the next save writes the
   * file back without it.
   */
  private fun stripLegacyEventFields(element: JsonElement): JsonObject {
    val obj = element.jsonObject
    val type = obj["type"]?.let { (it as? JsonPrimitive)?.content }
    if (type != "external" || !obj.containsKey("classification")) return obj
    val filtered = obj.toMutableMap()
    filtered.remove("classification")
    return JsonObject(filtered)
  }

  fun load(file: File): PortfolioData = decode(file.readText(Charsets.UTF_8))

  /**
   * Writes the file via a temporary file and verifies it before replacing the target. Backup
   * rotation is handled by a higher-level repository.
   */
  fun saveAtomic(file: File, data: PortfolioData) {
    file.parentFile?.mkdirs()
    val tmp = File(file.parentFile, "${file.name}.tmp")
    val text = encode(data)
    tmp.writeText(text, Charsets.UTF_8)

    // Verify the serialized payload before touching the real file.
    decode(tmp.readText(Charsets.UTF_8))

    if (file.exists() && !file.delete()) {
      error("Unable to replace ${file.path}")
    }
    if (!tmp.renameTo(file)) {
      tmp.copyTo(file, overwrite = true)
      tmp.delete()
    }
  }
}
