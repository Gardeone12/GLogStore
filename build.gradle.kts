import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import java.security.MessageDigest

plugins {
    base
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
                "src/main/kotlin/ru/garde/logstore/android/AndroidBackendPlaceholder.kt",
                "src/main/kotlin/ru/garde/logstore/android/AndroidStorageNotes.kt",
                "src/test/kotlin/ru/garde/logstore/GardeLogStoreManualBenchmarkTest.kt",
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

apiValidation {
    ignoredProjects.addAll(listOf("garde-log-cli", "garde-log-benchmark"))
}

detekt {
    source.setFrom(
        fileTree("modules") {
            include("*/src/main/kotlin/**/*.kt")
            exclude("*/build/**")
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
    gradle.gradleUserHomeDir.resolve("gardelogstore-builds/$pathHash")
} else {
    null
}

windowsUnicodeBuildRoot?.let { safeRoot ->
    layout.buildDirectory.set(safeRoot.resolve("root"))
}

subprojects {
    group = rootProject.group
    version = rootProject.version

    windowsUnicodeBuildRoot?.let { safeRoot ->
        layout.buildDirectory.set(safeRoot.resolve(project.name))
    }

    apply(plugin = "org.jetbrains.kotlin.jvm")
    apply(plugin = "java-library")
    apply(plugin = "maven-publish")
    apply(plugin = "jacoco")
    apply(plugin = "org.jlleitschuh.gradle.ktlint")

    extensions.configure<KotlinJvmProjectExtension> {
        jvmToolchain(21)
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
            allWarningsAsErrors.set(true)
            freeCompilerArgs.add("-Xjsr305=strict")
        }
    }

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(21))
        }
        withSourcesJar()
        withJavadocJar()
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

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        workingDir = rootProject.projectDir
        reports.junitXml.required.set(true)
        reports.html.required.set(true)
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

    configure<PublishingExtension> {
        publications {
            create<MavenPublication>("mavenJava") {
                from(components["java"])
                artifactId = project.name
                pom {
                    name.set(project.name)
                    description.set("A module of the GardeLogStore append-only log storage library.")
                    url.set("https://github.com/Gardeone12/GardeLogStore")
                    licenses {
                        license {
                            name.set("MIT License")
                            url.set("https://opensource.org/licenses/MIT")
                            distribution.set("repo")
                        }
                    }
                    developers {
                        developer {
                            id.set("garde")
                            name.set("GardeLogStore contributors")
                        }
                    }
                    scm {
                        connection.set("scm:git:https://github.com/Gardeone12/GardeLogStore.git")
                        developerConnection.set("scm:git:ssh://git@github.com/Gardeone12/GardeLogStore.git")
                        url.set("https://github.com/Gardeone12/GardeLogStore")
                    }
                }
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
    description = "Publishes all JVM library modules to the local Maven repository."
    dependsOn(
        subprojects
            .filter { it.name !in setOf("garde-log-cli", "garde-log-benchmark") }
            .map { it.tasks.named("publishToMavenLocal") },
    )
}

tasks.register("generateTestVectors") {
    group = "verification"
    dependsOn(":garde-log-jvm:generateTestVectors")
}

tasks.register("verifyTestVectors") {
    group = "verification"
    dependsOn(":garde-log-jvm:verifyTestVectors", ":garde-log-jvm:verifyGeneratedTestVectors")
}

tasks.register("apiCheck") {
    group = "verification"
    description = "Checks the public API snapshots for every published JVM module."
    dependsOn(
        subprojects
            .filter { it.name !in setOf("garde-log-cli", "garde-log-benchmark") }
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
