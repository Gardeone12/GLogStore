package ru.garde.logstore.backend

/** Operations a backend provider can perform without falling back to another implementation. */
enum class GardeLogBackendCapability {
    READ,
    APPEND,
    VERIFY,
    REPAIR,
}
