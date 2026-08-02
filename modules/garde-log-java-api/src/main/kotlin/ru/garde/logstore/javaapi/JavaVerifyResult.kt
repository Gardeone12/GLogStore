package ru.garde.logstore.javaapi

import java.util.Collections

class JavaVerifyResult internal constructor(
    val valid: Boolean,
    val recordCount: Int,
    val indexEntryCount: Int,
    issues: List<String>,
) {
    val issues: List<String> = Collections.unmodifiableList(issues.toList())
}
