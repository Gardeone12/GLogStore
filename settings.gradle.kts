pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}

rootProject.name = "GardeLogStore"

include(
    ":garde-log-api",
    ":garde-log-format",
    ":garde-log-jvm",
    ":garde-log-java-api",
    ":garde-log-payload",
    ":garde-log-export",
    ":garde-log-import",
    ":garde-log-sql",
    ":garde-log-viewer",
    ":garde-log-minecraft",
    ":garde-log-cli",
    ":garde-log-benchmark",
)

project(":garde-log-api").projectDir = file("modules/garde-log-api")
project(":garde-log-format").projectDir = file("modules/garde-log-format")
project(":garde-log-jvm").projectDir = file("modules/garde-log-jvm")
project(":garde-log-java-api").projectDir = file("modules/garde-log-java-api")
project(":garde-log-payload").projectDir = file("modules/garde-log-payload")
project(":garde-log-export").projectDir = file("modules/garde-log-export")
project(":garde-log-import").projectDir = file("modules/garde-log-import")
project(":garde-log-sql").projectDir = file("modules/garde-log-sql")
project(":garde-log-viewer").projectDir = file("modules/garde-log-viewer")
project(":garde-log-minecraft").projectDir = file("modules/garde-log-minecraft")
project(":garde-log-cli").projectDir = file("modules/garde-log-cli")
project(":garde-log-benchmark").projectDir = file("modules/garde-log-benchmark")
