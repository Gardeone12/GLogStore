# GardeLogStore .NET

Experimental .NET 8 read-only format-v1 parser and diagnostic tool. Core uses
streaming `FileStream`, `BinaryPrimitives`, CRC32, index validation, cancellation,
lookup/range/tail APIs, nullable annotations, and safe path resolution.

```sh
dotnet add package GardeLogStore.Core
dotnet tool install -g GardeLogStore.Tools
glogstore-dotnet verify logs history
```

In C#, `new GardeLogStoreClient("logs", "history").Verify()` reads
`logs/history.glog` and its index. Import the `GardeLogStore.Core` namespace.

Run the source build and fixture tests from the repository's `dotnet` directory.

```powershell
dotnet build .\GardeLogStore.Core\GardeLogStore.Core.csproj
dotnet test .\GardeLogStore.Tests\GardeLogStore.Tests.csproj
```

MSTest consumes the repository's shared format-v1 vectors.
