package ru.garde.logstore.core

/**
 * Result of a repair operation.
 *
 * Repair operations may mutate `.gidx` and, when explicitly requested, truncate
 * a partial tail from `.glog`. They do not decrypt, sanitize, or reinterpret
 * payload bytes.
 */
data class LogRepairResult(
    /** True when files were changed by the repair operation. */
    val changed: Boolean,
    /** Number of valid records recovered from the data file. */
    val recordsRecovered: Int,
    /** Number of trailing bytes removed from `.glog`, if any. */
    val truncatedBytes: Long,
    /** Verification-style issues discovered during repair. */
    val issues: List<LogVerifyIssue> = emptyList(),
)
