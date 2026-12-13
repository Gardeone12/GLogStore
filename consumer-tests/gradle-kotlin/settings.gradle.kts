rootProject.name = "gradle-kotlin-consumer"

dependencyResolutionManagement {
    repositories { mavenLocal(); mavenCentral() }
    versionCatalogs {
        create("glog") {
            from("io.github.gardeone12:glog-catalog:${providers.gradleProperty("glogVersion").get()}")
        }
    }
}
