package ru.glog.backend

/**
 * An opened backend together with the selection decision that produced it.
 *
 * Use this result when callers need to distinguish an explicitly requested backend from a JVM
 * fallback. Closing the selection closes the owned [backend].
 */
class GlogBackendSelection
    @JvmOverloads
    constructor(
        val backend: GlogBackend,
        val requestedMode: GlogBackendMode,
        val resolvedMode: GlogBackendMode,
        val fallbackReason: String? = null,
        /** Concrete mode selected after resolving [GlogBackendMode.AUTO], before any fallback. */
        val selectedMode: GlogBackendMode =
            if (requestedMode == GlogBackendMode.AUTO) resolvedMode else requestedMode,
        val requiredCapabilities: Set<GlogBackendCapability> = emptySet(),
    ) : AutoCloseable {
        init {
            require(selectedMode != GlogBackendMode.AUTO) { "selectedMode must be concrete." }
            require(resolvedMode != GlogBackendMode.AUTO) { "resolvedMode must be concrete." }
            require(fallbackReason == null || fallbackReason.isNotBlank()) { "fallbackReason must not be blank." }
            require((selectedMode != resolvedMode) == (fallbackReason != null)) {
                "fallbackReason must be present exactly when selectedMode differs from resolvedMode."
            }
        }

        val usedFallback: Boolean
            get() = selectedMode != resolvedMode

        override fun close() = backend.close()
    }
