package ru.garde.logstore.nativebridge

import ru.garde.logstore.backend.GardeLogBackendInfo

class CppNativeBackend : UnavailableNativeBackend() {
    override val info: GardeLogBackendInfo =
        GardeLogBackendInfo(
            id = "cpp-native",
            displayName = "C++ native backend",
            language = "C++",
            platform = "Native",
            experimental = true,
            available = false,
            reasonUnavailable = "The standalone C++ wrapper exists, but no C++ native library is loaded by the JVM bridge.",
        )
}
