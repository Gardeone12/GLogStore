package ru.glog.nativebridge

import ru.glog.backend.GlogBackendInfo

class CNativeBackend : UnavailableNativeBackend() {
    override val info: GlogBackendInfo =
        GlogBackendInfo(
            id = "c-native",
            displayName = "C ABI backend",
            language = "C",
            platform = "Native",
            experimental = true,
            available = false,
            reasonUnavailable = "The standalone C API exists, but no C native library is loaded by the JVM bridge.",
        )
}
