package ru.glog.nativebridge

import ru.glog.backend.GlogBackendInfo

class CppNativeBackend : UnavailableNativeBackend() {
    override val info: GlogBackendInfo =
        GlogBackendInfo(
            id = "cpp-native",
            displayName = "C++ native backend",
            language = "C++",
            platform = "Native",
            experimental = true,
            available = false,
            reasonUnavailable = "The standalone C++ wrapper exists, but no C++ native library is loaded by the JVM bridge.",
        )
}
