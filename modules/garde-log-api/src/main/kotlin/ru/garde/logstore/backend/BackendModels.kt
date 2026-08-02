package ru.garde.logstore.backend

class BackendAppendRecord(
    val timestampMillis: Long = System.currentTimeMillis(),
    val type: Int,
    val flags: Int = 0,
    payload: ByteArray,
) {
    val payload: ByteArray = payload.copyOf()
}

class BackendLogRecord(
    val id: Long,
    val timestampMillis: Long,
    val type: Int,
    val flags: Int,
    payload: ByteArray,
) {
    val payload: ByteArray = payload.copyOf()
}

data class BackendIssue(
    val code: String,
    val message: String,
    val source: String,
    val offset: Long? = null,
)

data class BackendVerifyResult(
    val ok: Boolean,
    val recordCount: Int,
    val indexEntryCount: Int,
    val issues: List<BackendIssue> = emptyList(),
)

data class BackendRepairResult(
    val changed: Boolean,
    val recordsRecovered: Int,
    val truncatedBytes: Long = 0,
    val issues: List<BackendIssue> = emptyList(),
)
