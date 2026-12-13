# Add a published JVM module

1. Create the module under `modules/` and register its project and directory in `settings.gradle.kts`. Give its production packages a single owner so the JAR can be used on the Java module path.
2. Add the artifact name and a user-facing POM description to `libraryDescriptions` in the root build. This adds it to `publishedLibraries`, the BOM constraints, the version catalog and the local and Central publication tasks. Declare its API and implementation dependencies in the module build.
3. Check its `Automatic-Module-Name`. The root build derives this name from the artifact suffix and maps exceptions such as `garde-log-import`. Keep the name stable across releases.
4. Generate the intentional API baseline and dependency locks. Run `./gradlew apiDump`, then `./gradlew build apiCheck publishToMavenLocal --write-locks`. Review the API diff, lockfiles, POM, manifest and BOM constraint.
5. Add a row and an installation example to the [installation guide](INSTALL.md). Exercise the published artifact in [consumer-tests](../consumer-tests) and run the strict consumer suite.
6. Confirm the [release workflow](../.github/workflows/release.yml) stages the new files and the Central publication includes the module. Add the change to the current [changelog](../CHANGELOG.md) section.
