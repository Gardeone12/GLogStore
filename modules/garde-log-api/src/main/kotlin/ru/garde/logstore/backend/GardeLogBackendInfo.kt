package ru.garde.logstore.backend

data class GardeLogBackendInfo(
    val id: String,
    val displayName: String,
    val language: String,
    val platform: String,
    val experimental: Boolean,
    val available: Boolean,
    val reasonUnavailable: String? = null,
    val status: GardeLogBackendStatus =
        when {
            !available -> GardeLogBackendStatus.UNAVAILABLE
            experimental -> GardeLogBackendStatus.EXPERIMENTAL
            else -> GardeLogBackendStatus.STABLE
        },
)
