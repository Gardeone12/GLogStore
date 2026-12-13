# .NET reader (experimental)

`dotnet/Glog.Core` targets .NET 8 with nullable annotations. It uses
`FileStream`, `BinaryPrimitives` big-endian reads, bounded record allocation,
CRC32, index verification, lookup/range/tail APIs, cancellation tokens, and
safe store-name resolution. `GlogFormatException` reports structural data
errors; `Verify` returns a result instead of throwing for ordinary corruption.

`Glog.Tests` is a real MSTest project using
`Microsoft.NET.Test.Sdk` and committed shared vectors. NuGet packing is
configured, but the reader remains experimental.
