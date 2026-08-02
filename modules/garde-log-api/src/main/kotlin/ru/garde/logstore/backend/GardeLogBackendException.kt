package ru.garde.logstore.backend

open class GardeLogBackendException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause) {
    companion object {
        fun unavailable(info: GardeLogBackendInfo): GardeLogBackendException =
            GardeLogBackendUnavailableException(
                info.reasonUnavailable ?: "Backend ${info.displayName} is unavailable.",
            )
    }
}
