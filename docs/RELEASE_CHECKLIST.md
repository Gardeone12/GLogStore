# Release checklist

## Configure publishing accounts

- In GitHub, create the `release` environment with a required reviewer and protect `v*` tags with a tag ruleset. Store the publishing credentials below as environment secrets.
- Sign into the Central Portal with the project owner's GitHub account, confirm the verified namespace `io.github.gardeone12`, and generate a publishing user token. Store its username and password as `MAVEN_CENTRAL_USERNAME` and `MAVEN_CENTRAL_PASSWORD`. [Namespaces](https://central.sonatype.org/register/namespace/) · [Portal tokens](https://central.sonatype.org/publish/generate-portal-token/)
- Generate a signing key locally and publish its public key to a Central-supported keyserver such as `keyserver.ubuntu.com`. Store the ASCII-armored private signing key in `SIGNING_KEY` and its passphrase in `SIGNING_KEY_PASSWORD`. [Central signing requirements](https://central.sonatype.org/publish/requirements/gpg/)
- Create a NuGet API key with permission to push the `GardeLogStore.*` packages and store it as `NUGET_API_KEY`. Create a crates.io token for the first publication and subsequent releases of `gardelogstore`, then store it as `CARGO_REGISTRY_TOKEN`. [NuGet scoped keys](https://learn.microsoft.com/en-us/nuget/nuget-org/scoped-api-keys) · [Cargo publishing](https://doc.rust-lang.org/cargo/reference/publishing.html)

## Prepare and publish a version

1. Set `VERSION` to the release version, for example `0.2.0`. Run `./scripts/version.sh sync` or `.\scripts\version.ps1 sync` to update Cargo and the JBang release alias. Rename the corresponding changelog heading to `## 0.2.0` and finish the release notes.
2. Complete the checks below. Run `./scripts/version.sh check --tag v0.2.0`, review the diff, and commit the exact revision to release.
3. In GitHub Actions, dispatch **Release** at that revision's branch with `dry_run=true`. Inspect the CLI, three native archives, NuGet packages, Rust crate and the consumer-smoke result. Manual runs only build and verify artifacts.
4. Once the rehearsal passes, tag the verified commit `v0.2.0` and push that tag. Approve the `release` environment. Separate jobs publish to Central, NuGet and crates.io. The GitHub Release then attaches the archives, packages and `SHA256SUMS.txt`.
5. Install the released versions using the [installation guide](INSTALL.md). Confirm the BOM and catalog resolve on Central, install the .NET tool, fetch the crate, and check the GitHub assets against their checksums. Request the tag build on [JitPack](https://jitpack.io/#Gardeone12/GLogStore) and resolve one module.
6. Set `VERSION` to the next development version, run the sync and check commands, start a new changelog section, and commit. The JBang alias continues to point to the last release.

## Checks for each release

1. Review the component status, changelog and intentional API dump changes.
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
   .\scripts\consumer-tests.ps1 -Strict
   ```

5. Run the strict Unix gate in CI or a Unix checkout:

   ```sh
   ./scripts/check-all.sh --strict
   ./gradlew publishToMavenLocal
   ./scripts/consumer-tests.sh --strict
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
