# Java API

Use `JavaGardeLogStore.builder(Path, name)`. The builder exposes durability,
read-only mode, payload/list bounds, verification, backend selection, and JVM
fallback without Kotlin default-argument details. Lookup is available as nullable
`readById` or `Optional`-returning `findById`; `JavaLogRecord.getPayload()` returns
a copy. Close the facade with try-with-resources.

Java compilation tests exercise source use from `javac` on Java 21. The facade
uses the same JVM lock, recovery, and format implementation as Kotlin.
