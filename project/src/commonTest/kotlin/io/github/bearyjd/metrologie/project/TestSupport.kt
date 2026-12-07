package io.github.bearyjd.metrologie.project

import io.github.bearyjd.metrologie.core.model.ProjectState
import io.github.bearyjd.metrologie.core.model.ToolInfo
import io.github.bearyjd.metrologie.testing.fixtures.Fx
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProject
import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

internal val tool = ToolInfo("metrologie-project-tests", "0.0.0-test", "foss", "Pixel Test")

/** Deterministic, strictly advancing clock. */
internal fun testConfig(migrations: Migrations = Migrations.DEFAULT, maxRaw: Long = 1L shl 20): StoreConfig {
    var ms = 100_000L
    return StoreConfig(tool, { ms += 7; Fx.stamp(ms) }, migrations = migrations, maxRawSegmentBytes = maxRaw)
}

internal fun fakeFs(): FakeFileSystem = FakeFileSystem().also { it.createDirectories("/".toPath()) }

/** Writes the golden project's exact files (manifest, sidecar, ledgers, blobs) to [root]. */
internal fun FakeFileSystem.writeGolden(root: Path, g: GoldenProject) {
    for ((rel, text) in g.files) {
        val p = root / rel
        createDirectories(p.parent!!)
        write(p) { writeUtf8(text) }
    }
}

internal fun FakeFileSystem.text(p: Path): String = read(p) { readUtf8() }
internal fun FakeFileSystem.put(p: Path, s: String) { createDirectories(p.parent!!); write(p) { writeUtf8(s) } }

/** The state fields that a ledger fold can reproduce from a golden project (manifest differs in representation). */
internal fun ProjectState.comparable(): ProjectState = copy(manifest = null, readingGroups = emptyList())
