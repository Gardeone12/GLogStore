package ru.garde.logstore.nativebridge

import ru.garde.logstore.backend.GardeLogBackendInfo

class CSharpServiceBackend : UnavailableNativeBackend() {
    override val info: GardeLogBackendInfo =
        GardeLogBackendInfo(
            id = "csharp-service",
            displayName = "C# service backend",
            language = "C#",
            platform = ".NET",
            experimental = true,
            available = false,
            reasonUnavailable = "The standalone .NET verifier exists, but the JVM-to-.NET service bridge is not implemented.",
        )
}
