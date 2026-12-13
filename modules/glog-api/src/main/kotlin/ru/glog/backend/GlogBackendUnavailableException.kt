package ru.glog.backend

/** Signals that a provider cannot be used in this runtime and that an explicit fallback is safe. */
class GlogBackendUnavailableException(
    message: String,
    cause: Throwable? = null,
) : GlogBackendException(message, cause)
