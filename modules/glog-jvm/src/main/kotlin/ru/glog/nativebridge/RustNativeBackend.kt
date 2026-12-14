package ru.glog.nativebridge

import ru.glog.backend.GlogBackendInfo

class RustNativeBackend : UnavailableNativeBackend() {
    override val info: GlogBackendInfo =
        GlogBackendInfo(
            id = "rust-native",
            displayName = "Rust native core",
            language = "Rust",
            platform = "Native/WASM",
            experimental = true,
            available = false,
            reasonUnavailable = "The standalone Rust crate exists, but no Rust native library is loaded by the JVM bridge.",
        )
}
