package ru.garde.logstore.backend

/**
 * An opened backend together with the selection decision that produced it.
 *
 * Use this result when callers need to distinguish an explicitly requested backend from a JVM
 * fallback. Closing the selection closes the owned [backend].
 */
class GardeLogBackendSelection
    @JvmOverloads
    constructor(
        val backend: GardeLogBackend,
        val requestedMode: GardeLogBackendMode,
        val resolvedMode: GardeLogBackendMode,
        val fallbackReason: String? = null,
        /** Concrete mode selected after resolving [GardeLogBackendMode.AUTO], before any fallback. */
        val selectedMode: GardeLogBackendMode =
            if (requestedMode == GardeLogBackendMode.AUTO) resolvedMode else requestedMode,
        val requiredCapabilities: Set<GardeLogBackendCapability> = emptySet(),
    ) : AutoCloseable {
        init {
            require(selectedMode != GardeLogBackendMode.AUTO) { "selectedMode must be concrete." }
            require(resolvedMode != GardeLogBackendMode.AUTO) { "resolvedMode must be concrete." }
            require(fallbackReason == null || fallbackReason.isNotBlank()) { "fallbackReason must not be blank." }
            require((selectedMode != resolvedMode) == (fallbackReason != null)) {
                "fallbackReason must be present exactly when selectedMode differs from resolvedMode."
            }
        }

        val usedFallback: Boolean
            get() = selectedMode != resolvedMode

        override fun close() = backend.close()
    }
