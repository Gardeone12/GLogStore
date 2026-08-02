# GardeLogStore .NET

Experimental .NET 8 read-only format-v1 parser and diagnostic tool. Core uses
streaming `FileStream`, `BinaryPrimitives`, CRC32, index validation, cancellation,
lookup/range/tail APIs, nullable annotations, and safe path resolution.

```powershell
dotnet build .\GardeLogStore.Core\GardeLogStore.Core.csproj
dotnet test .\GardeLogStore.Tests\GardeLogStore.Tests.csproj
```

MSTest consumes the repository's shared vectors. NuGet metadata is configured,
but production-ready status is not claimed.
