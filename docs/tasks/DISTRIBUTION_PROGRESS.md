# Distribution progress

| Phase | Changes and verification |
|---|---|
| P1 | Root version and Maven group wired into Gradle. Rust sync/check, mismatch and tag guards passed. Gradle reported `io.github.gardeone12` and `0.2.0-dev`. |
| P2 | Built and published all 13 modules locally, verified Java 17 class files, the BOM and catalog publications, manifests and POMs. Tests passed on JDK 17 and 21. All 18 JVM packages have one owner. The only API dump change moves `GardeLogBackendSelector` into `ru.garde.logstore.jvm.backend`. Windows fixture checkouts now preserve checksum-covered bytes. |
| P3 | Ran the JitPack install command locally on JDK 17. All 13 `test-1` POMs and their internal dependencies use `com.github.Gardeone12.GLogStore`. |
| P4 | Static and shared Windows builds passed both CTest fixtures and installed their CMake targets, headers, pkg-config metadata, CLI and license. The standalone strict native script also passed. |
| P5 | The `gardelogstore` crate passed eight shared-fixture tests, Clippy and a crates.io dry run. The verified archive contains seven files. Fixture-dependent tests now live in the checkout's integration test directory. |
| P6 | Five .NET fixture tests passed. Packed Core and Tools with symbols and verified the version, license, repository and `glogstore-dotnet` command metadata. |
| P7 | All seven external consumer suites passed in strict mode on Windows. The JVM launcher now reports corruption found while opening a store as exit 3, with exit 1 reserved for operational errors. Gradle, Shadow and Maven round trips, both native import modes, the Rust reader and the installed .NET package and tool passed. |
| P8 | Both GitHub Actions workflows passed actionlint. Staged the Maven repository, both CLI archives, Windows static/shared archive, NuGet packages and Rust crate, then passed all seven consumers in prebuilt mode. Changelog extraction accepted a known section and rejected a missing one. CI uses macos-15 arm64 following the macos-14 retirement. Manual release runs verify packages only. |
| P9 | Added the installation guide, release-owner and module checklists, future channel plans, and migration notes. Validated relative links and XML examples in seven documentation files and checked all 13 JVM coordinates plus the JBang alias against the staged artifacts. |
