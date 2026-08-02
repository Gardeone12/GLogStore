package ru.garde.logstore.backend

/** Signals that a provider cannot be used in this runtime and that an explicit fallback is safe. */
class GardeLogBackendUnavailableException(
    message: String,
    cause: Throwable? = null,
) : GardeLogBackendException(message, cause)
