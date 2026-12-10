# Backend status

| Component | Registry state | Capability profile | Shared-vector gate |
|---|---|---|---|
| Kotlin/JVM | available, reference beta | `READ`, `APPEND`, `VERIFY`, `REPAIR` | JVM suite |
| Java facade | facade over JVM, not a separate backend | inherited from JVM | JVM suite |
| C API | standalone experimental reader; JVM bridge unavailable | `READ`, `VERIFY` | CTest |
| C++ RAII | standalone experimental reader over C; JVM bridge unavailable | `READ`, `VERIFY` | CTest |
| Rust | standalone experimental reader; JVM bridge unavailable | `READ`, `VERIFY` | unit/property/concurrency tests |
| .NET 8 | standalone experimental reader; JVM service bridge unavailable | `READ`, `VERIFY` | MSTest |
| Minecraft | schema and adapter over JVM, not a runtime backend | none | JVM schema suite |
| Android | planned | none | none |
| Web/WASM | planned | none | none |

## Registry and selection

`GardeLogBackendProvider` is the ServiceLoader SPI for installed backend bridge
modules. Each provider owns one concrete `GardeLogBackendMode`, exposes a
`GardeLogBackendDescriptor`, and opens only that implementation. The descriptor
reports `info.available` separately from the `READ`, `APPEND`, `VERIFY`, and
`REPAIR` capability profile. An unavailable descriptor may document the
intended profile, but it cannot be opened until an actual provider is installed.
Capabilities are enforced, not informational: read-only `LogStoreOptions`
require `READ` and `VERIFY`, while writable options require all four.

Import `ru.garde.logstore.jvm.backend.GardeLogBackendSelector` and call `select` when choosing anything other than the
ordinary JVM default. The returned `GardeLogBackendSelection` records
`requestedMode`, `selectedMode` after resolving `AUTO`, the actually opened
`resolvedMode`, `requiredCapabilities`, `usedFallback`, and `fallbackReason`.
`select` can therefore expose an allowed JVM fallback; pass
`fallbackToJvm=false` when even an explicit fallback is forbidden.

The compatibility `open` method returns only the backend, so its
`fallbackToJvm` default is `false`. Setting it to `true` is an explicit opt-in,
but callers that permit fallback should prefer `select` so the reason is not
discarded. In either API, fallback is limited to an unavailable descriptor,
missing required capabilities, or a provider throwing the typed
`GardeLogBackendUnavailableException`. I/O, corruption, lock, permission,
configuration, and all other operational failures propagate unchanged.

Provider discovery is defensive: inspecting the registry must not eagerly load
optional native libraries. Duplicate providers for one mode throw
`GardeLogBackendProviderConflictException` even if fallback is enabled. Broken
service configuration and an invalid `gardelogstore.backend` value are likewise
propagated instead of silently using JVM. Ordinary JVM use does not load a
native reader.

## Boundaries

The C, C++, Rust, and .NET implementations are currently standalone format-v1
readers, not installed JVM bridges. They and the JVM suite consume the same
`test-vectors/manifest.tsv`, validate the manifest against `expected.json`, and
reject missing or unregistered fixture directories.

Minecraft provides payload schemas, validation/migration helpers, and
`MinecraftLogAdapter` over an already opened `GardeLogStore`. It has no game or
server dependency and is intentionally unavailable as a selectable runtime
backend. The SQL module similarly brings no JDBC driver.

The Rust reader is safe to share between threads, but its `Mutex<File>`
serializes access to the shared seek cursor. Concurrent callers are supported;
the underlying file-position reads are not executed in parallel.
