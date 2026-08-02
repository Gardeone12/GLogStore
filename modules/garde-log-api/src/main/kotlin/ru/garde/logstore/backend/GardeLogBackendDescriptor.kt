package ru.garde.logstore.backend

/** Discoverable backend metadata and the operations implemented by that backend. */
data class GardeLogBackendDescriptor(
    val mode: GardeLogBackendMode,
    val info: GardeLogBackendInfo,
    val capabilities: Set<GardeLogBackendCapability>,
) {
    init {
        require(mode != GardeLogBackendMode.AUTO) { "AUTO is a selection policy, not a backend provider mode." }
        require(info.available == (info.status != GardeLogBackendStatus.UNAVAILABLE)) {
            "Backend ${info.id} availability and status must agree."
        }
        require(capabilities.isNotEmpty() || !info.available) {
            "Available backend ${info.id} must advertise at least one capability."
        }
    }
}
