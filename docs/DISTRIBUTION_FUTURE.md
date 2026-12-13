# Future distribution channels

These proposals describe possible releases after the initial distribution. The [installation guide](INSTALL.md) lists the channels configured in this checkout.

| Channel | Packaging and compatibility |
|---|---|
| Android | Publish `garde-log-android` as an AAR under `io.github.gardeone12` and add it to the BOM. Include its build only with `-PwithAndroid` so the base JVM build runs without an Android SDK. |
| Minecraft adapters | Put Paper, Fabric and NeoForge bindings in separate `garde-log-paper`, `garde-log-fabric` and `garde-log-neoforge` modules. Publish libraries on Maven Central and standalone plugins through Modrinth, Hangar or CurseForge. |
| Native JVM bridges | Package C or Rust JNI libraries in Maven Central JARs with platform classifiers such as `natives-linux-x86_64`. Preserve Java 17 support and load a bridge only when selected. |
| Web | Build `@gardeone12/glogstore-wasm` from `native/rust-core` with `wasm-pack`. The browser viewer reads files selected locally by the user. |
| Python | Wrap the Rust reader using PyO3. Build platform wheels with maturin and publish them as `glogstore` on PyPI. |
| C and C++ registries | After a stable release tag, build a vcpkg port and a Conan recipe against the installed CMake package. |
| Standalone CLI | Package verified release archives for Homebrew, Scoop and winget. Use `ghcr.io/gardeone12/glogstore-cli` for a container image. Evaluate a GraalVM native image separately. |
