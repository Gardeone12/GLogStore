# Install GardeLogStore

The JVM libraries require Java 17 or later. The JVM backend reads and writes format v1. The native, Rust and .NET packages provide independent read-only implementations.

The registry and release examples use `0.2.0`, the first planned release. To try the current checkout, run `./gradlew publishToMavenLocal`, put `mavenLocal()` in your consumer's repositories and use the exact value from `VERSION`. Run `./scripts/consumer-tests.sh --strict` or `.\scripts\consumer-tests.ps1 -Strict` to exercise all seven consumers from source.

## Gradle

In `build.gradle.kts`, import the bill of materials (BOM) to align every GardeLogStore dependency.

```kotlin
repositories { mavenCentral() }
dependencies {
    implementation(platform("io.github.gardeone12:garde-log-bom:0.2.0"))
    implementation("io.github.gardeone12:garde-log-jvm")
}
```

For a single dependency, `implementation("io.github.gardeone12:garde-log-jvm:0.2.0")` also works. In Groovy, use the following build.

```groovy
repositories { mavenCentral() }
dependencies {
    implementation platform('io.github.gardeone12:garde-log-bom:0.2.0')
    implementation 'io.github.gardeone12:garde-log-jvm'
}
```

### Gradle version catalogs

Import the published catalog in `settings.gradle.kts`. Its aliases include `glog.bom`, `glog.jvm`, `glog.java.api` and `glog.bundles.core`.

```kotlin
dependencyResolutionManagement {
    repositories { mavenCentral() }
    versionCatalogs {
        create("glog") { from("io.github.gardeone12:garde-log-catalog:0.2.0") }
    }
}
```

Use `implementation(glog.jvm)` in a module. To maintain your own catalog, put the following in `gradle/libs.versions.toml` and use `implementation(libs.glog.jvm)`.

```toml
[versions]
glog = "0.2.0"

[libraries]
glog-jvm = { module = "io.github.gardeone12:garde-log-jvm", version.ref = "glog" }
```

## Maven, SBT and Kotlin scripts

In `pom.xml`, import the BOM and select the Java facade. The facade brings in the file-backed JVM implementation.

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>io.github.gardeone12</groupId>
      <artifactId>garde-log-bom</artifactId>
      <version>0.2.0</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>
<dependencies>
  <dependency>
    <groupId>io.github.gardeone12</groupId>
    <artifactId>garde-log-java-api</artifactId>
  </dependency>
</dependencies>
```

In `build.sbt`, use a single percent sign for each separator. These artifacts use plain JVM coordinates.

```scala
libraryDependencies += "io.github.gardeone12" % "garde-log-jvm" % "0.2.0"
```

For a Kotlin `.main.kts` script, put the dependency before imports and run it with `kotlin example.main.kts`.

```kotlin
@file:DependsOn("io.github.gardeone12:garde-log-jvm:0.2.0")

import java.nio.file.Path
import ru.garde.logstore.GardeLogStore

GardeLogStore.open(Path.of("logs"), "history").use { println(it.verify()) }
```

### JitPack snapshots and commits

Once the distribution changes are available on GitHub, JitPack can build a branch, tag or commit. Replace `main-SNAPSHOT` with a commit hash for repeatable builds.

```kotlin
repositories {
    mavenCentral()
    maven("https://jitpack.io") {
        content { includeGroup("com.github.Gardeone12.GLogStore") }
    }
}
dependencies {
    implementation("com.github.Gardeone12.GLogStore:garde-log-jvm:main-SNAPSHOT")
}
```

## Choose a JVM module

| What you need | Artifact |
|---|---|
| Open, append, read or repair a file-backed store | `garde-log-jvm` |
| Java builder and record facade | `garde-log-java-api` |
| Export JSON Lines or text | `garde-log-export` |
| Import JSON Lines | `garde-log-import` |
| Payload envelopes, gzip or encryption helpers | `garde-log-payload` |
| Transfer records with JDBC | `garde-log-sql` and your JDBC driver |
| Page and filter records | `garde-log-viewer` |
| Encode and decode Minecraft events | `garde-log-minecraft` plus `garde-log-jvm` to open files |

`garde-log-api` provides the storage interfaces and `garde-log-format` provides the binary codec. `GardeLogStore.open` discovers its provider with `ServiceLoader`. An application that selects the JVM implementation explicitly can open it directly.

```kotlin
import java.nio.file.Path
import ru.garde.logstore.core.LogStoreOptions
import ru.garde.logstore.jvm.JvmGardeLogStoreProvider

JvmGardeLogStoreProvider().open(Path.of("logs"), "history", LogStoreOptions()).use { store ->
    val id = store.appendText(type = 1, text = "hello")
    check(store.readById(id)?.payloadAsString() == "hello")
}
```

## Minecraft

Run the plugin or mod on a JVM supported by the game and at least Java 17. Minecraft 1.18–1.20.4 uses Java 17, and the 1.20.5 line moved to Java 21. Check the game and loader requirements for later releases. The GardeLogStore JVM tests cover 17 and 21. The Minecraft module takes plain data from your adapter. [Minecraft schema and adapter](MINECRAFT.md)

### Paper and Spigot

With a `plugin.yml` descriptor and a server supporting its `libraries` field (introduced in 1.17), declare both dependencies. Compile your plugin against the same coordinates using `compileOnly`. [Paper plugin.yml libraries](https://docs.papermc.io/paper/dev/plugin-yml/#libraries)

```yaml
libraries:
  - io.github.gardeone12:garde-log-jvm:0.2.0
  - io.github.gardeone12:garde-log-minecraft:0.2.0
```

For a Paper-native `paper-plugin.yml`, declare `loader: com.example.LogPluginLoader`. Implement `PluginLoader.classloader(PluginClasspathBuilder)`, register the two coordinates with a `MavenLibraryResolver`, add Paper's configured Central mirror, and pass the resolver to `classpathBuilder.addLibrary`. [Paper plugin loader example](https://docs.papermc.io/paper/dev/getting-started/paper-plugins/#loaders)

### Velocity, BungeeCord and shaded plugins

Bundle the JVM and Minecraft artifacts. Merge service descriptors when building the fat JAR and relocate the library under your plugin's namespace.

```kotlin
plugins { id("com.gradleup.shadow") version "8.3.11" }
repositories { mavenCentral() }
dependencies {
    implementation("io.github.gardeone12:garde-log-jvm:0.2.0")
    implementation("io.github.gardeone12:garde-log-minecraft:0.2.0")
}
tasks.shadowJar {
    mergeServiceFiles()
    relocate("ru.garde.logstore", "com.example.myplugin.shaded.glog")
}
```

`minimize()` can remove providers loaded through `META-INF/services`. Keep the provider classes and descriptors if you enable it. The shaded consumer exercises provider discovery with the thread context classloader set to the platform loader. [Relocated consumer](../consumer-tests/shadow-relocated/build.gradle.kts)

### Fabric

Loom's `include` embeds each dependency separately. Bundle all four modules and declare Fabric Language Kotlin as a runtime dependency in `fabric.mod.json`. Select a Fabric Language Kotlin release that supplies a Kotlin runtime compatible with 2.0.21 and your loader. [Fabric Loom](https://docs.fabricmc.net/develop/loom/) · [Fabric Language Kotlin](https://github.com/FabricMC/fabric-language-kotlin)

```kotlin
repositories { mavenCentral() }
dependencies {
    for (module in listOf("api", "format", "jvm", "minecraft")) {
        include(implementation("io.github.gardeone12:garde-log-$module:0.2.0")!!)
    }
}
```

### NeoForge and Forge

With NeoForge's Gradle tooling, include each module in `jarJar`. Provision the Kotlin runtime once through a compatible language provider or package `org.jetbrains.kotlin:kotlin-stdlib:2.0.21` with the same mechanism. [NeoForge jar-in-jar](https://docs.neoforged.net/toolchain/docs/dependencies/jarinjar/)

```groovy
repositories { mavenCentral() }
dependencies {
    ['api', 'format', 'jvm', 'minecraft'].each { module ->
        jarJar(implementation(group: 'io.github.gardeone12', name: "garde-log-$module") {
            version { strictly '[0.2.0]'; prefer '0.2.0' }
        })
    }
}
```

With ForgeGradle 6, enable `jarJar` before the `minecraft` block and pin each embedded dependency. Supply a compatible Kotlin runtime as described above. [ForgeGradle jar-in-jar](https://docs.minecraftforge.net/en/fg-6.x/dependencies/jarinjar/)

```groovy
jarJar.enable()
repositories { mavenCentral() }
dependencies {
    ['api', 'format', 'jvm', 'minecraft'].each { module ->
        implementation "io.github.gardeone12:garde-log-$module:0.2.0"
        jarJar(group: 'io.github.gardeone12', name: "garde-log-$module", version: '[0.2.0]') {
            jarJar.pin(it, '0.2.0')
        }
    }
}
```

### Android

Android integration is experimental and untested. The JVM reader uses `java.nio.file`, available from API 26. Use `minSdk = 26` or higher for experiments and test on the devices you support. A dedicated Android AAR is planned.

## C and C++

Use CMake 3.16 or later. C consumers link `GardeLogStore::c`. The C++17 wrapper is `GardeLogStore::cpp` and carries the C dependency. This example fetches the first release once its tag is available.

```cmake
include(FetchContent)
set(GLOGSTORE_BUILD_TESTS OFF CACHE BOOL "")
set(GLOGSTORE_BUILD_TOOLS OFF CACHE BOOL "")
FetchContent_Declare(gardelogstore
    GIT_REPOSITORY https://github.com/Gardeone12/GLogStore.git
    GIT_TAG v0.2.0
    GIT_SHALLOW TRUE)
FetchContent_MakeAvailable(gardelogstore)
target_link_libraries(my_app PRIVATE GardeLogStore::cpp)
```

To use an installed package, download the native archive for your platform, verify it against `SHA256SUMS.txt`, and extract it. It contains `static/` and `shared/` prefixes, with headers, libraries, CMake files, pkg-config metadata, and the native `gardelogstore-cli`. Configure your application with `-DCMAKE_PREFIX_PATH=/absolute/path/to/static` or point it at `shared`. [Release downloads](https://github.com/Gardeone12/GLogStore/releases)

```cmake
find_package(GardeLogStore CONFIG REQUIRED COMPONENTS c cpp)
target_link_libraries(my_app PRIVATE GardeLogStore::cpp)
```

To build a prefix from a checkout, select the C library's linkage with `BUILD_SHARED_LIBS`. Set `GLOGSTORE_BUILD_CPP=OFF` for a C-only build.

```sh
cmake -S . -B out/build-native -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=OFF -DCMAKE_INSTALL_LIBDIR=lib
cmake --build out/build-native --config Release
cmake --install out/build-native --config Release --prefix "$PWD/out/prefix"
export PKG_CONFIG_PATH="$PWD/out/prefix/lib/pkgconfig${PKG_CONFIG_PATH:+:$PKG_CONFIG_PATH}"
cc reader.c $(pkg-config --cflags --libs gardelogstore-c) -o reader
```

On Windows, place the DLL from `shared/bin` beside the application executable or put that directory on `PATH`. For manual static C linkage, define `GARDE_LOG_STATIC` when compiling the consumer. The exported CMake targets supply that definition automatically.

## Rust

Add the crates.io package after publication.

```sh
cargo add gardelogstore
```

To consume a Git tag, use the following dependency in `Cargo.toml`. For a local checkout, specify `path = "../GLogStore/native/rust-core"`.

```toml
[dependencies]
gardelogstore = { git = "https://github.com/Gardeone12/GLogStore", tag = "v0.2.0" }
```

```rust
use gardelogstore::GardeLogReader;
let reader = GardeLogReader::open("logs/history.glog")?;
```

## .NET

Applications targeting .NET 8 or later can install the reader and the CLI independently.

```sh
dotnet add package GardeLogStore.Core --version 0.2.0
dotnet tool install -g GardeLogStore.Tools --version 0.2.0
glogstore-dotnet verify logs history
```

For a local feed, pack the Core and Tools projects with `dotnet pack <project> -c Release -o out/nuget`. Use the version in `VERSION`. Pass the feed to `dotnet add package` with `--source`. For `dotnet tool install`, use `--configfile consumer-tests/dotnet/nuget.config` from the repository root. [Local feed consumer](../consumer-tests/dotnet/nuget.config)

## Standalone JVM CLI

After a release, unpack `glogstore-cli-0.2.0.zip` or `glogstore-cli-0.2.0.tar` and run `bin/glogstore verify logs history`. Windows uses `bin\glogstore.bat`. JBang resolves the same CLI and its runtime dependencies from Maven Central. [Release downloads](https://github.com/Gardeone12/GLogStore/releases)

```sh
jbang glogstore@Gardeone12/GLogStore --help
jbang io.github.gardeone12:garde-log-cli:0.2.0 verify logs history
```

## Troubleshooting

| Symptom | What to check |
|---|---|
| Provider discovery fails | Include `garde-log-jvm` at runtime and retain the service descriptors when shading. Use `JvmGardeLogStoreProvider` to select the file provider directly. |
| JPMS reports a split package | Remove older GardeLogStore JARs from the module path. The selector now lives in `ru.garde.logstore.jvm.backend`. |
| A method or class is missing at runtime | Import the BOM, use one group and inspect the resolved versions of all modules and Kotlin. |
| Windows cannot load the native DLL | Match the archive architecture and put `shared/bin` on the executable's DLL search path. |
| WinLibs pkgconf splits a path at a space | Use `find_package(GardeLogStore CONFIG REQUIRED)` directly or choose a prefix without spaces for pkgconf. |
