package ru.garde.logstore.backend

/** Raised when the runtime classpath registers more than one provider for a concrete mode. */
class GardeLogBackendProviderConflictException(
    val mode: GardeLogBackendMode,
    val providerClasses: List<String>,
) : GardeLogBackendException(
        "Multiple providers are registered for $mode: ${providerClasses.joinToString()}.",
    )
