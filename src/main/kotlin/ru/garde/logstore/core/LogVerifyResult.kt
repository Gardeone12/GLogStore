package ru.garde.logstore.core

data class LogVerifyResult(
    val isValid: Boolean,
    val recordCount: Int,
    val indexEntryCount: Int,
    val issues: List<LogVerifyIssue> = emptyList(),
) {
    companion object {
        fun valid(recordCount: Int, indexEntryCount: Int): LogVerifyResult =
            LogVerifyResult(
                isValid = true,
                recordCount = recordCount,
                indexEntryCount = indexEntryCount,
            )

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

enum class LogVerifyIssueKind {
    INVALID_MAGIC,
    UNSUPPORTED_VERSION,
    CORRUPTED_RECORD,
    PARTIAL_LAST_RECORD,
    INDEX_MISSING,
    INDEX_CORRUPT,
    INDEX_OUT_OF_SYNC,
    DUPLICATE_ID,
    NON_MONOTONIC_ID,
}

sealed interface LogVerifyIssue {
    val kind: LogVerifyIssueKind
    val message: String
}

data class LogFileIssue(
    override val kind: LogVerifyIssueKind,
    override val message: String,
    val offset: Long? = null,
) : LogVerifyIssue

data class IndexFileIssue(
    override val kind: LogVerifyIssueKind,
    override val message: String,
) : LogVerifyIssue

data class IndexMismatchIssue(
    val expected: LogRecordMeta?,
    val actual: LogRecordMeta?,
) : LogVerifyIssue {
    override val kind: LogVerifyIssueKind = LogVerifyIssueKind.INDEX_OUT_OF_SYNC
    override val message: String =
        "Index entry does not match the log file."
}