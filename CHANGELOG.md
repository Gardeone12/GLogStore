# Changelog

## 0.2.0-dev

- Split the JVM code into real API, format, storage, Java, payload, transfer,
  viewer, Minecraft, CLI, and benchmark Gradle modules.
- Declared `modules/**` the canonical implementation tree, isolated the restored
  root `src/**` archive from compilation, and added a source-topology gate.
- Added ServiceLoader-based JVM provider discovery without an API/JVM cycle.
- Added the `GardeLogBackendProvider` ServiceLoader SPI, registry descriptors
  with enforced `READ`/`APPEND`/`VERIFY`/`REPAIR` capabilities, and explicit
  `GardeLogBackendSelection` results carrying requested, AUTO-selected, actually
  resolved modes, required capabilities, and observable fallback reasons.
- Made backend-only `open` fail closed by default, limited fallback to typed
  backend unavailability, and preserved I/O, corruption, locking, permission,
  and configuration failures. Duplicate modes now raise
  `GardeLogBackendProviderConflictException` instead of falling back.
- Added writer file locking and a non-mutating read-only mode.
- Made append rollback-aware and added explicit durability modes.
- Replaced in-memory index duplication with fixed-entry binary search.
- Added checked length/offset/id arithmetic, contiguous-offset index validation,
  atomic index replacement, and explicit corrupt-tail recovery.
- Bounded JSONL import, gzip expansion, payload envelopes, viewer results, and
  list-returning APIs; added cancellation/progress hooks where appropriate.
- Added atomic export, strict/compatible import modes, transactional JDBC
  transfer, Minecraft validation/migration, and a fuller CLI.
- Kept Minecraft as a dependency-free schema/adapter over JVM rather than a
  selectable runtime backend.
- Added a canonical `test-vectors/manifest.tsv`, shared manifest-driven JVM, C,
  C++, Rust, and .NET tests, and byte-for-byte fixture regeneration checks.
- Replaced magic-only native/.NET placeholders with format-v1 read-only parsers.
- Added MSTest, Rust property/fuzz harnesses, CTest, JMH, Ktlint, Detekt, JaCoCo,
  API dumps, dependency locking configuration, reproducible archives, CI matrix,
  and a separate release workflow.
- Added strict `check-all` orchestration that fails on missing native/.NET
  toolchains, plus concurrent Rust reader tests; Rust cursor access is safely
  serialized through its file mutex.
- Kept restored Android placeholder sources archival-only; Android and Web remain
  documented roadmap work rather than runtime artifacts.

### Distribution

- **Pre-1.0 migration.** Change Maven coordinates from `ru.garde` to
  `io.github.gardeone12`. JVM artifacts now target Java 17 and run on Java
  17 and 21. Update imports of `ru.garde.logstore.backend.GardeLogBackendSelector`
  to `ru.garde.logstore.jvm.backend.GardeLogBackendSelector` to use the JVM
  selector on the module path. Its members are unchanged.
- The Rust package `gardelogstore-rust-core` and library `gardelogstore_rust_core`
  are now both named `gardelogstore`.
- Added a Maven BOM and version catalog, a JitPack build, JVM CLI archives
  and a JBang alias. Shaded applications can discover the JVM provider even
  with an isolated thread context classloader.
- Added installable CMake targets and pkg-config metadata, standalone Rust
  packaging, and NuGet reader and tool packages with symbols. JVM, CMake,
  Rust and .NET derive their package versions from the root `VERSION`.
- Release CI builds platform archives, tests package consumers, and publishes
  verified version tags with checksums. The JVM CLI returns exit 3 for invalid
  file headers found during verification.

## 0.1.x

Initial append-only JVM storage, repair, export/import, payload helpers, JDBC
foundation, viewer, CLI, and Minecraft schema work.
