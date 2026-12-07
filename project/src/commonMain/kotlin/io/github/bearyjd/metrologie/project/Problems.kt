package io.github.bearyjd.metrologie.project

import io.github.bearyjd.metrologie.core.model.Violation

public enum class Severity { ERROR, WARNING, INFO }

/**
 * A typed integrity finding from [ProjectStore.verify]. Nothing is ever repaired silently: a problem names the exact
 * file or entry (PROJECT_FORMAT section 6). Only [Severity.ERROR] problems make an import fail.
 */
public sealed interface Problem {
    public val severity: Severity get() = Severity.ERROR
    public val subject: String
    public val message: String

    public data class ManifestUnreadable(override val message: String) : Problem { override val subject: String get() = ProjectPaths.MANIFEST }
    public data class ManifestSidecarMissing(override val message: String = "manifest.sha256 is missing") : Problem { override val subject: String get() = ProjectPaths.MANIFEST_SHA256 }
    public data class ManifestHashMismatch(val expected: String, val actual: String) : Problem {
        override val subject: String get() = ProjectPaths.MANIFEST
        override val message: String get() = "manifest.json hash $actual differs from manifest.sha256 $expected"
    }
    public data class UnsupportedFormat(override val message: String) : Problem { override val subject: String get() = ProjectPaths.MANIFEST }
    public data class MissingFile(val path: String) : Problem { override val subject: String get() = path; override val message: String get() = "listed in manifest but missing" }
    public data class SizeMismatch(val path: String, val expected: Long, val actual: Long) : Problem {
        override val subject: String get() = path
        override val message: String get() = "size $actual differs from manifest $expected"
    }
    public data class HashMismatch(val path: String, val expected: String, val actual: String) : Problem {
        override val subject: String get() = path
        override val message: String get() = "sha256 $actual differs from manifest $expected"
    }
    public data class UnlistedFile(val path: String) : Problem {
        override val severity: Severity get() = Severity.WARNING
        override val subject: String get() = path
        override val message: String get() = "file present but not listed in manifest"
    }
    public data class UnsafePath(val path: String, val reason: String) : Problem { override val subject: String get() = path; override val message: String get() = "unsafe path: $reason" }
    public data class CaseCollision(val paths: List<String>) : Problem { override val subject: String get() = paths.first(); override val message: String get() = "paths differ only by case: $paths" }
    public data class LedgerUnparseable(val ledger: String, val line: Int) : Problem { override val subject: String get() = "$ledger#$line"; override val message: String get() = "line is not a ledger entry" }
    public data class LedgerSeqGap(val ledger: String, val line: Int, val expected: Long, val actual: Long) : Problem {
        override val subject: String get() = "$ledger#$line"
        override val message: String get() = "seq is $actual, expected $expected"
    }
    public data class ChainBroken(val ledger: String, val line: Int) : Problem { override val subject: String get() = "$ledger#$line"; override val message: String get() = "prev hash does not match the previous line" }
    public data class CheckpointMismatch(val ledger: String, override val message: String) : Problem { override val subject: String get() = ledger }
    public data class RawSequenceGap(val file: String, val session: String, val expected: Long, val actual: Long) : Problem {
        override val subject: String get() = file
        override val message: String get() = "session $session: seq $actual, expected $expected"
    }
    /** A record the typed model cannot decode (for example an unknown enum value). Preserved, quarantined from evidence. */
    public data class UndecodableRecord(val ledger: String, val seq: Long, val entityId: String, val reason: String) : Problem {
        override val severity: Severity get() = Severity.WARNING
        override val subject: String get() = "$ledger#$seq"
        override val message: String get() = "quarantined (not used as evidence): $reason"
    }
    public data class InvariantViolated(val violation: Violation) : Problem {
        override val subject: String get() = violation.subject
        override val message: String get() = "${violation.invariant}: ${violation.message}"
    }
}

public val List<Problem>.errors: List<Problem> get() = filter { it.severity == Severity.ERROR }
