package ru.garde.logstore.nativebridge

import ru.garde.logstore.backend.GardeLogBackendInfo

class CNativeBackend : UnavailableNativeBackend() {
    override val info: GardeLogBackendInfo =
        GardeLogBackendInfo(
            id = "c-native",
            displayName = "C ABI backend",
            language = "C",
            platform = "Native",
            experimental = true,
            available = false,
            reasonUnavailable = "The standalone C API exists, but no C native library is loaded by the JVM bridge.",
        )
}
