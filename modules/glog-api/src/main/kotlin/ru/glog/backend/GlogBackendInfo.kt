package ru.glog.backend

data class GlogBackendInfo(
    val id: String,
    val displayName: String,
    val language: String,
    val platform: String,
    val experimental: Boolean,
    val available: Boolean,
    val reasonUnavailable: String? = null,
    val status: GlogBackendStatus =
        when {
            !available -> GlogBackendStatus.UNAVAILABLE
            experimental -> GlogBackendStatus.EXPERIMENTAL
            else -> GlogBackendStatus.STABLE
        },
)
