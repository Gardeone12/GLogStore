package ru.garde.logstore.core

/**
 * Result of verifying `.glog` data and `.gidx` index files.
 *
 * Verification reads record payload bytes from `.glog` to validate lengths and
 * CRC32 checksums, but it does not mutate either file. A valid result is not a
 * security attestation and does not mean payloads are encrypted or trusted.
 */
data class LogVerifyResult(
    /** True when no verification issues were found. */
    val isValid: Boolean,
    /** Number of records found while scanning `.glog`. */
    val recordCount: Int,
    /** Number of entries found in `.gidx`. */
    val indexEntryCount: Int,
    /** Problems found during verification. */
    val issues: List<LogVerifyIssue> = emptyList(),
) {
    companion object {
        /** Creates a successful verification result. */
        fun valid(
            recordCount: Int,
            indexEntryCount: Int,
        ): LogVerifyResult =
            LogVerifyResult(
                isValid = true,
                recordCount = recordCount,
                indexEntryCount = indexEntryCount,
            )

        /** Creates a failed verification result with [issues]. */
        fun invalid(
            recordCount: Int,
            indexEntryCount: Int,
            issues: List<LogVerifyIssue>,
        ): LogVerifyResult =
            LogVerifyResult(
                isValid = false,
                recordCount = recordCount,
                indexEntryCount = indexEntryCount,
                issues = issues,
            )
    }
}

/** Kinds of file or index issues reported by verification and repair APIs. */
enum class LogVerifyIssueKind {
    INVALID_MAGIC,
    UNSUPPORTED_VERSION,
    INVALID_ID,
    INVALID_LENGTH,
    CRC_MISMATCH,
    CORRUPTED_RECORD,
    PARTIAL_LAST_RECORD,
    INDEX_MISSING,
    INDEX_CORRUPT,
    INDEX_OUT_OF_SYNC,
    DUPLICATE_ID,
    NON_MONOTONIC_ID,
}

/** Describes one verification or repair issue. */
sealed interface LogVerifyIssue {
    val kind: LogVerifyIssueKind
    val message: String
}

/** Issue associated with the `.glog` data file. */
data class LogFileIssue(
    override val kind: LogVerifyIssueKind,
    override val message: String,
    /** Byte offset in `.glog`, when known. */
    val offset: Long? = null,
) : LogVerifyIssue

/** Issue associated with the `.gidx` index file. */
data class IndexFileIssue(
    override val kind: LogVerifyIssueKind,
    override val message: String,
) : LogVerifyIssue

/** Mismatch between one expected `.glog` metadata entry and one `.gidx` entry. */
data class IndexMismatchIssue(
    val expected: LogRecordMeta?,
    val actual: LogRecordMeta?,
) : LogVerifyIssue {
    override val kind: LogVerifyIssueKind = LogVerifyIssueKind.INDEX_OUT_OF_SYNC
    override val message: String =
        "Index entry does not match the log file."
}
