# Glog .NET

Experimental .NET 8 read-only format-v1 parser and diagnostic tool. Core uses
streaming `FileStream`, `BinaryPrimitives`, CRC32, index validation, cancellation,
lookup/range/tail APIs, nullable annotations, and safe path resolution.

```sh
dotnet add package Glog.Core
dotnet tool install -g Glog.Tools
glog-dotnet verify logs history
```

In C#, `new GlogClient("logs", "history").Verify()` reads
`logs/history.glog` and its index. Import the `Glog.Core` namespace.

Run the source build and fixture tests from the repository's `dotnet` directory.

```powershell
dotnet build .\Glog.Core\Glog.Core.csproj
dotnet test .\Glog.Tests\Glog.Tests.csproj
```

MSTest consumes the repository's shared format-v1 vectors.
