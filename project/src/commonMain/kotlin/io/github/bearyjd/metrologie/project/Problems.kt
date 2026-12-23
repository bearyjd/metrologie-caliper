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
    /** [torn]: the line is the unterminated last line of the file, as an interrupted append leaves it. */
    public data class LedgerUnparseable(val ledger: String, val line: Int, val torn: Boolean = false) : Problem {
        override val subject: String get() = "$ledger#$line"
        override val message: String get() = if (torn) "torn tail: the unterminated last line is not a ledger entry" else "line is not a ledger entry"
    }
    public data class LedgerSeqGap(val ledger: String, val line: Int, val expected: Long, val actual: Long) : Problem {
        override val subject: String get() = "$ledger#$line"
        override val message: String get() = "seq is $actual, expected $expected"
    }
    /**
     * The `prev` hash of [line] does not match the line before it. [changed] is that earlier line when a later entry or
     * the manifest checkpoint confirms that [line] itself is as written; then it is the failing entry.
     */
    public data class ChainBroken(val ledger: String, val line: Int, val changed: Int? = null) : Problem {
        override val subject: String get() = "$ledger#${changed ?: line}"
        override val message: String get() =
            if (changed != null) "line was changed: the prev hash of line $line no longer matches it" else "prev hash does not match the previous line"
    }
    /**
     * [line] holds the entry that fails the manifest checkpoint, or is where a missing one belongs, when one line can be
     * named. It is a line position, not a seq: the two differ after a recovered torn tail.
     */
    public data class CheckpointMismatch(val ledger: String, override val message: String, val line: Int? = null) : Problem {
        override val subject: String get() = if (line == null) ledger else "$ledger#$line"
    }
    public data class RawSequenceGap(val file: String, val session: String, val expected: Long, val actual: Long) : Problem {
        override val subject: String get() = file
        override val message: String get() = "session $session: seq $actual, expected $expected"
    }
    /** A record the typed model cannot decode (for example an unknown enum value). Preserved, quarantined from evidence. */
    public data class UndecodableRecord(
        val ledger: String, val seq: Long, val entityId: String, val reason: String, val line: Int = seq.toInt(),
    ) : Problem {
        override val severity: Severity get() = Severity.WARNING
        /** [ledger] is a ledger name, or the path of a raw log or snapshot; a ledger entry is named by line, not seq. */
        override val subject: String get() = "${if ('/' in ledger) ledger else ProjectPaths.ledger(ledger)}#$line"
        override val message: String get() = "quarantined (not used as evidence): $reason"
    }
    /**
     * An L-bracket saved before 2026-12-22 (#159): the association [subject] of its width names the feature `stock`, and the
     * app of that time wrote no record of it. The session writes the record when the project is opened.
     */
    public data class OlderRecordMissing(override val subject: String) : Problem {
        override val severity: Severity get() = Severity.WARNING
        override val message: String get() = "feature stock has no record, as L-bracket projects were saved before 2026-12-22; opening the project adds it"
    }
    /** The newest stored model rests on a reading that was replaced after it was made. The app never reads it back; it computes the model from the readings. */
    public data class ModelOutOfDate(override val subject: String) : Problem {
        override val severity: Severity get() = Severity.WARNING
        override val message: String get() = "the newest stored model $subject was made before a reading it uses was replaced; it is computed again from the readings when the project is opened"
    }
    public data class InvariantViolated(val violation: Violation) : Problem {
        override val subject: String get() = violation.subject
        override val message: String get() = "${violation.invariant}: ${violation.message}"
    }
}

public val List<Problem>.errors: List<Problem> get() = filter { it.severity == Severity.ERROR }
