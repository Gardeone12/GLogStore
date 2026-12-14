import com.vanniktech.maven.publish.JavaPlatform
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinJvm
import com.vanniktech.maven.publish.MavenPublishBaseExtension
import com.vanniktech.maven.publish.VersionCatalog as CatalogPublication
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import java.security.MessageDigest

plugins {
    base
    id("com.vanniktech.maven.publish") version "0.35.0" apply false
    kotlin("jvm") version "2.0.21" apply false
    id("io.gitlab.arturbosch.detekt") version "1.23.8"
    id("org.jlleitschuh.gradle.ktlint") version "12.1.2" apply false
    id("me.champeau.jmh") version "0.7.3" apply false
    id("org.jetbrains.kotlinx.binary-compatibility-validator") version "0.17.0"
}

abstract class VerifySourceTopologyTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val legacySources: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val canonicalSources: ConfigurableFileCollection

    @get:Input
    abstract val rootSourceCompilationEnabled: Property<Boolean>

    @TaskAction
    fun verifyTopology() {
        check(!rootSourceCompilationEnabled.get()) {
            "The restored root src tree is archival and must not be compiled by the root project."
        }

        fun sourceKey(file: File): String {
            val normalized = file.absoluteFile.invariantSeparatorsPath
            val marker = normalized.lastIndexOf("/src/")
            check(marker >= 0) { "Source file is outside a recognized source set: $normalized" }
            return normalized.substring(marker + 1)
        }

        val moduleSources = canonicalSources.files.groupBy(::sourceKey)
        val duplicatedCanonicalPaths = moduleSources.filterValues { it.size > 1 }
        check(duplicatedCanonicalPaths.isEmpty()) {
            "Multiple modules own the same canonical source path: " +
                duplicatedCanonicalPaths.entries.joinToString { (path, files) ->
                    "$path -> ${files.joinToString { it.invariantSeparatorsPath }}"
                }
        }

        val archivalExemptions =
            setOf(
                "src/main/kotlin/ru/glog/android/AndroidBackendPlaceholder.kt",
                "src/main/kotlin/ru/glog/android/AndroidStorageNotes.kt",
                "src/test/kotlin/ru/glog/GlogManualBenchmarkTest.kt",
            )
        val missingSuccessors =
            legacySources.files.map(::sourceKey).filter { key ->
                key !in archivalExemptions && moduleSources[key].isNullOrEmpty()
            }
        check(missingSuccessors.isEmpty()) {
            "Legacy sources without a canonical module successor: ${missingSuccessors.sorted().joinToString()}"
        }

        logger.lifecycle(
            "Verified ${moduleSources.size} canonical source paths; restored root src remains an isolated archive.",
        )
    }
}

group = providers.gradleProperty("publishGroup").getOrElse("io.github.gardeone12")
version = providers.gradleProperty("releaseVersion")
    .orElse(providers.fileContents(layout.projectDirectory.file("VERSION")).asText.map { it.trim() })
    .get()

val libraryDescriptions = mapOf(
    "glog-api" to "Public API, records, options, and SPI for the Glog append-only binary log.",
    "glog-format" to "Binary format v1 encoder and validator for Glog.",
    "glog-jvm" to "Reference JVM file-backed storage backend for Glog (locking, durability, recovery).",
    "glog-java-api" to "Java-friendly builder and facade for Glog.",
    "glog-payload" to "Bounded payload envelopes, gzip, and experimental AES-GCM helpers for Glog.",
    "glog-export" to "Atomic JSONL and TXT export for Glog.",
    "glog-import" to "Bounded JSONL import for Glog.",
    "glog-sql" to "Transactional JDBC transfer for Glog (no bundled JDBC driver).",
    "glog-viewer" to "UI-independent paging and filtering for Glog.",
    "glog-minecraft" to "Dependency-free Minecraft log schema and adapter for Glog.",
)
val publishedLibraries = libraryDescriptions.keys
val bomMembers = publishedLibraries + "glog-cli"
val kotlinModules = bomMembers + "glog-benchmark"
val moduleDescriptions = libraryDescriptions + mapOf(
    "glog-cli" to "Standalone command-line tool (glog) for Glog.",
    "glog-bom" to "Bill of materials aligning all Glog module versions.",
    "glog-catalog" to "Gradle version catalog for Glog modules.",
)
val publishedModules = moduleDescriptions.keys
extra["bomMembers"] = bomMembers

apiValidation {
    ignoredProjects.addAll(listOf("glog-cli", "glog-benchmark", "glog-bom", "glog-catalog"))
}

detekt {
    source.setFrom(
        fileTree("modules") {
            include("*/src/main/kotlin/**/*.kt")
            exclude("*/build/**", "glog-cli/**", "glog-benchmark/**")
        },
    )
    buildUponDefaultConfig = true
    config.setFrom(files("config/detekt/detekt.yml"))
    parallel = true
}

val windowsUnicodeBuildRoot: File? = if (
    File.separatorChar == '\\' && rootDir.absolutePath.any { it.code > 127 }
) {
    val pathHash = MessageDigest.getInstance("SHA-256")
        .digest(rootDir.canonicalPath.toByteArray(Charsets.UTF_8))
        .take(12)
        .joinToString("") { byte -> "%02x".format(byte) }
    gradle.gradleUserHomeDir.resolve("glog-builds/$pathHash")
} else {
    null
}

windowsUnicodeBuildRoot?.let { safeRoot ->
    layout.buildDirectory.set(safeRoot.resolve("root"))
}

subprojects {
    apply(plugin = "base")
    group = rootProject.group
    version = rootProject.version

    windowsUnicodeBuildRoot?.let { safeRoot ->
        layout.buildDirectory.set(safeRoot.resolve(project.name))
    }
}

configure(subprojects.filter { it.name in kotlinModules }) {
    apply(plugin = "org.jetbrains.kotlin.jvm")
    apply(plugin = "java-library")
    apply(plugin = "jacoco")
    apply(plugin = "org.jlleitschuh.gradle.ktlint")

    extensions.configure<KotlinJvmProjectExtension> {
        jvmToolchain(17)
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            allWarningsAsErrors.set(true)
            freeCompilerArgs.add("-Xjsr305=strict")
        }
    }

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(17))
        }
    }

    dependencies {
        "testImplementation"(kotlin("test-junit5"))
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    }

    dependencyLocking {
        lockAllConfigurations()
    }

    tasks.withType<JavaCompile>().configureEach {
        options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
        options.encoding = "UTF-8"
    }

    val testVersion = providers.gradleProperty("testJavaVersion").map { JavaLanguageVersion.of(it.toInt()) }
    val toolchains = extensions.getByType<JavaToolchainService>()
    tasks.withType<Test>().configureEach {
        if (testVersion.isPresent) {
            javaLauncher.set(toolchains.launcherFor { languageVersion.set(testVersion) })
        }
        useJUnitPlatform()
        workingDir = rootProject.projectDir
        reports.junitXml.required.set(true)
        reports.html.required.set(true)
    }

    // JaCoCo passes the execution file relative to the test working directory.
    // A relocated build on another Windows drive cannot supply that relative path.
    if (windowsUnicodeBuildRoot != null && windowsUnicodeBuildRoot.toPath().root != rootDir.toPath().root) {
        val coverageDir = layout.projectDirectory.dir("build/jacoco")
        tasks.withType<Test>().configureEach {
            val execFile = coverageDir.file("$name.exec")
            extensions.configure<JacocoTaskExtension> { destinationFile = execFile.asFile }
        }
        tasks.named<Delete>("clean") { delete(coverageDir) }
    }

    tasks.withType<AbstractArchiveTask>().configureEach {
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }

    tasks.withType<ProcessResources>().configureEach {
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    }

    tasks.named("check") {
        dependsOn("ktlintCheck", "jacocoTestReport")
    }

    if (name in publishedLibraries) {
        val suffix = when (name) {
            "glog-import" -> "importer"
            "glog-java-api" -> "javaapi"
            else -> name.removePrefix("glog-")
        }
        tasks.named<Jar>("jar") {
            manifest.attributes("Automatic-Module-Name" to "ru.glog.$suffix")
        }
    }
}

configure(subprojects.filter { it.name in publishedModules }) {
    val moduleName = name
    val repoUrl = "https://github.com/Gardeone12/GLogStore"
    when (moduleName) {
        "glog-bom" -> apply(plugin = "java-platform")
        "glog-catalog" -> apply(plugin = "version-catalog")
    }
    apply(plugin = "com.vanniktech.maven.publish")
    extensions.configure<MavenPublishBaseExtension> {
        configure(when (moduleName) {
            "glog-bom" -> JavaPlatform()
            "glog-catalog" -> CatalogPublication()
            else -> KotlinJvm(javadocJar = JavadocJar.Empty(), sourcesJar = true)
        })
        coordinates(project.group.toString(), moduleName, project.version.toString())
        publishToMavenCentral()
        if (providers.gradleProperty("signingInMemoryKey").isPresent) signAllPublications()
        pom {
            name.set(moduleName)
            description.set(moduleDescriptions.getValue(moduleName))
            url.set(repoUrl)
            licenses {
                license {
                    name.set("MIT License")
                    url.set("https://opensource.org/licenses/MIT")
                    distribution.set("repo")
                }
            }
            developers {
                developer {
                    id.set("gardeone12")
                    name.set("Garde1")
                    url.set("https://github.com/Gardeone12")
                }
            }
            scm {
                connection.set("scm:git:$repoUrl.git")
                developerConnection.set("scm:git:ssh://git@github.com/Gardeone12/GLogStore.git")
                url.set(repoUrl)
            }
            issueManagement {
                system.set("GitHub Issues")
                url.set("$repoUrl/issues")
            }
        }
    }
}

tasks.named("clean") {
    dependsOn(subprojects.map { it.tasks.named("clean") })
}

tasks.named("check") {
    dependsOn("detekt", "verifySourceTopology", "verifyTestVectors", subprojects.map { it.tasks.named("check") })
}

tasks.named("build") {
    dependsOn(subprojects.map { it.tasks.named("build") })
}

tasks.register("publishToMavenLocal") {
    group = "publishing"
    description = "Publishes the libraries, CLI, BOM, and catalog to the local Maven repository."
    dependsOn(
        subprojects
            .filter { it.name in publishedModules }
            .map { it.tasks.named("publishToMavenLocal") },
    )
}

tasks.register("generateTestVectors") {
    group = "verification"
    dependsOn(":glog-jvm:generateTestVectors")
}

tasks.register("verifyTestVectors") {
    group = "verification"
    dependsOn(":glog-jvm:verifyTestVectors", ":glog-jvm:verifyGeneratedTestVectors")
}

tasks.register("apiCheck") {
    group = "verification"
    description = "Checks the public API snapshots for every published JVM module."
    dependsOn(
        subprojects
            .filter { it.name in publishedLibraries }
            .map { it.tasks.named("apiCheck") },
    )
}

tasks.register<VerifySourceTopologyTask>("verifySourceTopology") {
    group = "verification"
    description = "Checks that restored root sources stay isolated and have canonical module successors."
    legacySources.from(
        fileTree("src") {
            include("main/kotlin/**/*.kt", "test/kotlin/**/*.kt", "test/java/**/*.java")
        },
    )
    canonicalSources.from(
        fileTree("modules") {
            include("*/src/main/kotlin/**/*.kt", "*/src/test/kotlin/**/*.kt", "*/src/test/java/**/*.java")
        },
    )
    rootSourceCompilationEnabled.set(
        plugins.hasPlugin("org.jetbrains.kotlin.jvm") || plugins.hasPlugin("java"),
    )
}

tasks.register("verifyIntegration") {
    group = "verification"
    description = "Runs the canonical JVM/API/vector integration gate. Native and .NET gates are added by check-all scripts."
    dependsOn("check", "apiCheck", "build")
}
