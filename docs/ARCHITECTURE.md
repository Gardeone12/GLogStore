# Architecture

## Source ownership

`modules/**` is the canonical implementation tree. The root-level `src/**` is a
restored source archive and is intentionally outside every compiled source set;
it must not receive fixes or new features. `verifySourceTopology` fails if the
root project starts compiling that archive, if two modules claim the same source
path, or if a non-exempt archived source has no canonical module successor.

## JVM module graph

The dependency direction is deliberately one-way:

```text
api <- format <- jvm <- java-api
              ^  ^
              |  +-- CLI / transfer / viewer adapters
              +----- reference format implementation
```

`garde-log-api` does not reference filesystem code. `GardeLogStore.open` finds a
`GardeLogStoreProvider` through `ServiceLoader`; the JVM module supplies it.
Format encoding is isolated in `garde-log-format`. Optional modules depend on
the smallest useful lower layer and do not create cycles.

Backend selection uses a second, deliberately separate SPI.
`GardeLogBackendProvider` implementations are discovered through
`ServiceLoader` and publish `GardeLogBackendDescriptor` metadata for one
concrete mode. Descriptors expose availability plus `READ`, `APPEND`, `VERIFY`,
and `REPAIR` capabilities. Provider construction and descriptor inspection must
not eagerly load optional native libraries. Before opening a provider, the
selector derives required capabilities from `LogStoreOptions`: read-only mode
requires `READ` and `VERIFY`, while writable mode requires all four. A provider
missing any required capability is treated as unavailable for that selection.

`GardeLogBackendSelector.select` returns `GardeLogBackendSelection`, retaining
`requestedMode`, `selectedMode` after resolving `AUTO`, the actually opened
`resolvedMode`, `requiredCapabilities`, and an explicit `fallbackReason`.
Providers open only their own implementation; fallback policy belongs to the
selector. The backend-only `open` API defaults `fallbackToJvm` to `false`, while
the auditable `select` API can return an explicit fallback decision.

Only backend unavailability is a fallback signal. A provider must use
`GardeLogBackendUnavailableException` when runtime probing proves it cannot run.
I/O, corruption, locking, permission, service configuration, and other
operational failures propagate instead of opening or mutating a JVM store.
Duplicate providers for one mode throw
`GardeLogBackendProviderConflictException` and never fall back. `AUTO` is a
policy and defaults to JVM unless a valid `gardelogstore.backend` property
selects another concrete mode.

## Storage invariants and concurrency

The JVM store keeps open data/index channels but does not copy all metadata into
maps or lists. It reads fixed index entries and performs binary search by ID.
A read/write lock permits concurrent reads on one instance and serializes every
mutation and close. A separate OS file lock prevents multiple writers across
processes; read-only handles do not acquire that writer lock.

Append writes data first and index second because an unindexed complete record
is recoverable. Original sizes are retained for best-effort rollback. Repair is
explicit, and index replacement is copy-on-rebuild rather than in-place
truncate. Public list APIs are bounded; lazy sequences and streaming transfer
loops avoid unbounded materialization.

Index entries are not sparse pointers. Their record ranges must be contiguous
from the first byte after the GLOG header, with no gap or overlap, and the final
range must agree with the data file when a store is verified. IDs remain
strictly increasing and every index entry must match the referenced GLOG record.

## Cross-language boundary

The C, C++, Rust, and .NET trees are independent experimental readers. They do
not load through the normal JVM path and share the documented format plus the
fixtures registered in `test-vectors/manifest.tsv`. The JVM generator is run in
a separate output tree and every registered generated file is compared
byte-for-byte with the committed tree. All language-specific fixture tests read
the same manifest and reject missing or unregistered real fixture directories.

The Rust reader stores immutable parsed metadata beside a `Mutex<File>`.
Multiple threads may call lookup, range, tail, and iteration APIs safely, but
access to the shared seek cursor is serialized; it is not concurrent positional
I/O.

Minecraft contains schemas and an adapter over an opened `GardeLogStore`, never
a runtime backend or platform API. Android and Web contain documentation, not
runtime claims.
