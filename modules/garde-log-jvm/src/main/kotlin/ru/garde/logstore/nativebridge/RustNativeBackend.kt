package ru.garde.logstore.nativebridge

import ru.garde.logstore.backend.GardeLogBackendInfo

class RustNativeBackend : UnavailableNativeBackend() {
    override val info: GardeLogBackendInfo =
        GardeLogBackendInfo(
            id = "rust-native",
            displayName = "Rust native core",
            language = "Rust",
            platform = "Native/WASM",
            experimental = true,
            available = false,
            reasonUnavailable = "The standalone Rust crate exists, but no Rust native library is loaded by the JVM bridge.",
        )
}
