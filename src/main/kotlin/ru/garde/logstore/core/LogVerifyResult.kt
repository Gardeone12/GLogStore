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

sealed interface LogVerifyIssue {
    val message: String
}

data class LogFileIssue(
    override val message: String,
    val offset: Long? = null,
) : LogVerifyIssue

data class IndexFileIssue(
    override val message: String,
) : LogVerifyIssue

data class IndexMismatchIssue(
    val expected: LogRecordMeta?,
    val actual: LogRecordMeta?,
) : LogVerifyIssue {
    override val message: String =
        "Index entry does not match the log file."
}
