package io.github.bearyjd.metrologie.project

import io.github.bearyjd.metrologie.core.model.ModelJson
import kotlinx.serialization.json.JsonObject

/**
 * Pure per-entity up-conversion `fromV -> fromV + 1` (PROJECT_FORMAT 5.3). Applied in memory when folding; the stored
 * ledger line is never rewritten. [convert] receives and returns the payload object.
 */
public class Upconverter(public val entity: String, public val fromV: Int, public val convert: (JsonObject) -> JsonObject)

/**
 * Registry of lazy up-converters and of the current schema version per entity. Entities without an entry are at
 * [ModelJson.ENTITY_SCHEMA_VERSION]. A line written by a newer writer (`v` above current) is not converted and is
 * decoded with unknown fields ignored (MINOR compatibility).
 */
public class Migrations(
    upconverters: List<Upconverter> = emptyList(),
    private val currentVersions: Map<String, Int> = emptyMap(),
) {
    private val byKey: Map<Pair<String, Int>, Upconverter> = upconverters.associateBy { it.entity to it.fromV }

    public fun currentVersion(entity: String): Int = currentVersions[entity] ?: ModelJson.ENTITY_SCHEMA_VERSION

    /** Converts [payload] written at schema [v] to the current version. Throws if a step in the chain is missing. */
    public fun upconvert(entity: String, v: Int, payload: JsonObject): JsonObject {
        var cur = payload
        var ver = v
        val target = currentVersion(entity)
        while (ver < target) {
            val step = byKey[entity to ver] ?: throw IllegalStateException("no up-converter for $entity v$ver -> v${ver + 1}")
            cur = step.convert(cur)
            ver++
        }
        return cur
    }

    public companion object {
        /** Nothing to convert yet: entity schema v1 is the only version that has existed. */
        public val DEFAULT: Migrations = Migrations()
    }
}

/**
 * A MAJOR format change that cannot be expressed per line creates a successor project (PROJECT_FORMAT 5.3). Implement
 * this and pass it to [ProjectPackager.migrateToSuccessor]. The original project is never touched.
 */
public interface FormatMigration {
    public val fromFormat: String
    public val toFormat: String
    public val tool: String
    public val toolVersion: String

    /** Transforms one ledger entry envelope (including payload). Return it unchanged for no-ops. */
    public fun entry(ledger: String, entry: JsonObject): JsonObject = entry

    /** Optionally rewrites the manifest's format fields. */
    public fun manifest(manifest: JsonObject): JsonObject = manifest
}
