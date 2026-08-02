# Release checklist

1. Update the project/package version, changelog, component status, and API
   dumps. Confirm a release tag will match the packaged version.
2. Confirm `modules/**` contains every maintained JVM change. The root-level
   `src/**` is a restored archive: do not compile, package, publish, or patch it.
   Run `verifySourceTopology` through the integration gate.
3. Review `test-vectors/manifest.tsv` whenever fixtures change. Every real
   fixture directory must be registered with the correct validity/error, and no
   planned placeholder may be presented as a real fixture.
4. Run the strict Windows gate from the repository root:

   ```powershell
   .\scripts\check-all.ps1 -Strict
   .\gradlew.bat publishToMavenLocal
   ```

5. Run the strict Unix gate in CI or a Unix checkout:

   ```sh
   ./scripts/check-all.sh --strict
   ./gradlew publishToMavenLocal
   ```

   Strict mode must fail if Cargo, CMake, or .NET is unavailable. Both scripts
   run `clean verifyIntegration`; that Gradle gate includes source topology, API
   compatibility, committed-vector validation, and byte-for-byte regeneration.
6. Confirm JVM, C, C++, Rust, and .NET fixture tests all consume
   `manifest.tsv`, reject missing/unregistered fixtures, and report the declared
   issue for every invalid fixture.
7. Review backend SPI metadata: each `GardeLogBackendProvider` service entry must
   own one concrete mode, advertise only its `READ`/`APPEND`/`VERIFY`/`REPAIR`
   capabilities, and avoid eager native loading. Verify read-only selection
   requires `READ` plus `VERIFY`, while writable selection requires all four.
   Exercise `GardeLogBackendSelection` so `requestedMode`, `selectedMode`,
   `resolvedMode`, `requiredCapabilities`, and any `fallbackReason` are visible.
   Confirm backend-only `open` defaults `fallbackToJvm` to `false`.
8. Verify the fallback safety boundary: only
   `GardeLogBackendUnavailableException` or an equivalent pre-open unavailable
   descriptor/capability mismatch may fall back. I/O, corruption, locking,
   permission, configuration, and broken-provider failures must propagate and
   must not create JVM store files. Duplicate modes must throw
   `GardeLogBackendProviderConflictException` even when fallback is enabled.
9. Confirm Minecraft remains a schema/adapter module over JVM, not an available
   runtime backend and not a dependency on a game/server API.
10. Run Rust format, Clippy with `-D warnings`, and tests, including the concurrent
   reader test. Remember that its shared seek cursor is mutex-serialized.
11. Confirm format verification rejects non-contiguous index offsets, gaps,
    overlaps, unsafe lengths, and final index/data disagreement.
12. Test a checkout path containing spaces and Unicode. Inspect Maven POMs,
    sources/Javadoc jars, CLI distributions, NuGet metadata, reproducibility,
    checksums, and absence of credentials.
13. Inspect `git status` for untracked source/infrastructure and for
    build/target/bin/obj/report artifacts. Run JMH separately when storage hot
    paths changed; benchmarks do not run during the normal gate.
14. Use the release workflow only after the strict gates pass. Signing and
    remote publication require external secrets and are never enabled by
    repository defaults.
