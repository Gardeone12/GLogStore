package ru.glog.backend

open class GlogBackendException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause) {
    companion object {
        fun unavailable(info: GlogBackendInfo): GlogBackendException =
            GlogBackendUnavailableException(
                info.reasonUnavailable ?: "Backend ${info.displayName} is unavailable.",
            )
    }
}
