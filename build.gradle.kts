plugins {
    kotlin("jvm") version "2.0.21"
    `java-library`
}

group = "ru.garde"
version = "0.1.4-dev"

if (projectDir.absolutePath.any { it.code > 127 }) {
    layout.buildDirectory.set(file(System.getProperty("java.io.tmpdir")).resolve("GardeLogStore-build"))
}

kotlin {
    jvmToolchain(21)
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
    withSourcesJar()
    withJavadocJar()
}

dependencies {
    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}
