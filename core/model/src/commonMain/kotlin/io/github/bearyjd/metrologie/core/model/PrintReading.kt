package io.github.bearyjd.metrologie.core.model

import kotlinx.serialization.Serializable

/** What was measured when it was not the part itself. */
@Serializable
public enum class ReadingSubject { PRINT }

/**
 * A reading of an object printed from one export. It is kept in its own ledger, never among the part's [Measurement]s:
 * it has no uncertainty, no association and no confirmation, and the estimator never sees it.
 */
@Serializable
public data class PrintReading(
    val id: String,
    val subject: ReadingSubject = ReadingSubject.PRINT,
    /** The export the object was printed from. */
    val exportId: String,
    /** What was measured: a technique id of the template, or a design dimension of the phone case. */
    val item: String,
    /** MANUAL_ENTRY or SIMULATED. */
    val source: ValueSource,
    val contactMode: ContactMode,
    /** Canonical mm. */
    val value: Quantity,
    val display: DisplayFormat? = null,
    /** The typed or received characters. */
    val rawText: String,
    /** Payloads of the frames the characters came in, when an instrument sent them. */
    val rawBytesHex: List<String> = emptyList(),
    val received: ClockStamp,
)
