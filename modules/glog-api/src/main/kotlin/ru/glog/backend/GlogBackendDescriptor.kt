package ru.glog.backend

/** Discoverable backend metadata and the operations implemented by that backend. */
data class GlogBackendDescriptor(
    val mode: GlogBackendMode,
    val info: GlogBackendInfo,
    val capabilities: Set<GlogBackendCapability>,
) {
    init {
        require(mode != GlogBackendMode.AUTO) { "AUTO is a selection policy, not a backend provider mode." }
        require(info.available == (info.status != GlogBackendStatus.UNAVAILABLE)) {
            "Backend ${info.id} availability and status must agree."
        }
        require(capabilities.isNotEmpty() || !info.available) {
            "Available backend ${info.id} must advertise at least one capability."
        }
    }
}
