package ru.glog.backend

/** Raised when the runtime classpath registers more than one provider for a concrete mode. */
class GlogBackendProviderConflictException(
    val mode: GlogBackendMode,
    val providerClasses: List<String>,
) : GlogBackendException(
        "Multiple providers are registered for $mode: ${providerClasses.joinToString()}.",
    )
