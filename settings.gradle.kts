pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.10.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}

rootProject.name = "Glog"

include(
    ":glog-api",
    ":glog-format",
    ":glog-jvm",
    ":glog-java-api",
    ":glog-payload",
    ":glog-export",
    ":glog-import",
    ":glog-sql",
    ":glog-viewer",
    ":glog-minecraft",
    ":glog-cli",
    ":glog-benchmark",
    ":glog-bom",
    ":glog-catalog",
)

project(":glog-api").projectDir = file("modules/glog-api")
project(":glog-format").projectDir = file("modules/glog-format")
project(":glog-jvm").projectDir = file("modules/glog-jvm")
project(":glog-java-api").projectDir = file("modules/glog-java-api")
project(":glog-payload").projectDir = file("modules/glog-payload")
project(":glog-export").projectDir = file("modules/glog-export")
project(":glog-import").projectDir = file("modules/glog-import")
project(":glog-sql").projectDir = file("modules/glog-sql")
project(":glog-viewer").projectDir = file("modules/glog-viewer")
project(":glog-minecraft").projectDir = file("modules/glog-minecraft")
project(":glog-cli").projectDir = file("modules/glog-cli")
project(":glog-benchmark").projectDir = file("modules/glog-benchmark")
project(":glog-bom").projectDir = file("modules/glog-bom")
project(":glog-catalog").projectDir = file("modules/glog-catalog")
