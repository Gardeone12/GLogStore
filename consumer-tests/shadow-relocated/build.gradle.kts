plugins {
    application
    id("com.gradleup.shadow") version "8.3.11"
}

repositories { mavenLocal(); mavenCentral() }
dependencies {
    implementation("io.github.gardeone12:garde-log-jvm:${providers.gradleProperty("glogVersion").get()}")
}
application { mainClass.set("RelocatedSmoke") }
tasks.shadowJar {
    archiveFileName.set("smoke.jar")
    mergeServiceFiles()
    relocate("ru.garde.logstore", "shaded.glog")
}
