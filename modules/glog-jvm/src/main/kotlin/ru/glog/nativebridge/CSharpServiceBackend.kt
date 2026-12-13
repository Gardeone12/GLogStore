package ru.glog.nativebridge

import ru.glog.backend.GlogBackendInfo

class CSharpServiceBackend : UnavailableNativeBackend() {
    override val info: GlogBackendInfo =
        GlogBackendInfo(
            id = "csharp-service",
            displayName = "C# service backend",
            language = "C#",
            platform = ".NET",
            experimental = true,
            available = false,
            reasonUnavailable = "The standalone .NET verifier exists, but the JVM-to-.NET service bridge is not implemented.",
        )
}
