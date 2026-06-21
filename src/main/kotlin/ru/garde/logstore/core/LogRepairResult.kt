package ru.garde.logstore.core

data class LogRepairResult(
    val changed: Boolean,
    val recordsRecovered: Int,
    val truncatedBytes: Long,
    val issues: List<LogVerifyIssue> = emptyList(),
)