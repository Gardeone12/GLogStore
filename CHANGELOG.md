# Changelog

## 0.2.0-dev

- Split the JVM code into real API, format, storage, Java, payload, transfer,
  viewer, Minecraft, CLI, and benchmark Gradle modules.
- Declared `modules/**` the canonical implementation tree, isolated the restored
  root `src/**` archive from compilation, and added a source-topology gate.
- Added ServiceLoader-based JVM provider discovery without an API/JVM cycle.
- Added the `GlogBackendProvider` ServiceLoader SPI, registry descriptors
  with enforced `READ`/`APPEND`/`VERIFY`/`REPAIR` capabilities, and explicit
  `GlogBackendSelection` results carrying requested, AUTO-selected, actually
  resolved modes, required capabilities, and observable fallback reasons.
- Made backend-only `open` fail closed by default, limited fallback to typed
  backend unavailability, and preserved I/O, corruption, locking, permission,
  and configuration failures. Duplicate modes now raise
  `GlogBackendProviderConflictException` instead of falling back.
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

- **Pre-1.0 migration.** Glog uses Maven coordinates `io.github.gardeone12:glog-*`,
  JVM packages under `ru.glog`, and the `Glog.open` entry point. Recompile
  consumers after updating imports. The backend selector lives in
  `ru.glog.jvm.backend.GlogBackendSelector` for Java module path compatibility.
  JVM artifacts target Java 17 and run on Java 17 and 21.
- Use `glog.backend` for backend selection. JDBC transfers default to
  `glog_records`. To keep using an existing SQL table, pass its name as
  `tableName`. Existing format-v1 stores can be opened directly.
- The Rust package is `glog-core` and its library is imported as `glog`.
  The .NET packages are `Glog.Core` and `Glog.Tools`. Use `glog` for the
  JVM CLI, `glog-dotnet` for .NET and `glog-cli` for the native reader.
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
