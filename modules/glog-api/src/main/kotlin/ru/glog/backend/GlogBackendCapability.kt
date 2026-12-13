package ru.glog.backend

/** Operations a backend provider can perform without falling back to another implementation. */
enum class GlogBackendCapability {
    READ,
    APPEND,
    VERIFY,
    REPAIR,
}
