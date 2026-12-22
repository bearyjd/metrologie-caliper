package io.github.bearyjd.metrologie.engine.constraints

import io.github.bearyjd.metrologie.core.model.AssumptionKind
import io.github.bearyjd.metrologie.core.model.FeatureKind
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The published schema and the loader must not drift apart. */
class TemplateSchemaTest {
    private val schema = Json.parseToJsonElement(File("../../schemas/template.schema.json").readText()).jsonObject
    private val defs = schema.getValue("\$defs").jsonObject

    private fun at(o: JsonObject, vararg path: String): JsonElement = path.fold(o as JsonElement) { e, k -> e.jsonObject.getValue(k) }
    private fun strings(e: JsonElement): List<String> = (e as JsonArray).map { it.jsonPrimitive.content }

    @Test fun fieldsAreThoseOfTheLoader() {
        for ((name, fields) in TemplateJson.FIELDS) {
            val o = if (name == "template") schema else defs.getValue(name).jsonObject
            assertEquals(fields.first, strings(o.getValue("required")), name)
            assertEquals((fields.first + fields.second).toSet(), o.getValue("properties").jsonObject.keys, name)
            assertEquals("false", o.getValue("additionalProperties").jsonPrimitive.content, name)
        }
    }

    @Test fun choicesAndPatternsAreThoseOfTheLoader() {
        assertEquals(AssumptionKind.entries.map { it.name }, strings(at(defs, "assumption", "properties", "kind", "enum")))
        assertEquals(TechniqueKind.entries.map { it.name }, strings(at(defs, "technique", "properties", "kind", "enum")))
        assertEquals(TemplateJson.JAWS.map { it.name }, strings(at(defs, "technique", "properties", "jaw", "enum")))
        assertEquals(FeatureKind.entries.map { it.name }, strings(at(defs, "feature", "properties", "kind", "enum")))
        for ((name, pattern) in listOf("id" to TemplateJson.ID, "featureId" to TemplateJson.FEATURE_ID)) {
            assertEquals("^${pattern.pattern}$", at(defs, name, "pattern").jsonPrimitive.content)
            assertEquals(TemplateJson.RESERVED, strings(at(defs, name, "not", "enum")).toSet())
        }
        assertEquals(TemplateJson.MAX_TEXT, at(defs, "text", "maxLength").jsonPrimitive.int)
        assertEquals(ExprReader.MAX_LENGTH, at(defs, "expr", "maxLength").jsonPrimitive.int)
        assertEquals(TemplateJson.FORMAT, at(schema, "properties", "format", "const").jsonPrimitive.content)
        assertEquals(TemplateJson.SCHEMA_VERSION, at(schema, "properties", "schemaVersion", "const").jsonPrimitive.int)
    }
}
