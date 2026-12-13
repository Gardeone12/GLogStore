plugins {
    application
    kotlin("jvm") version "2.0.21"
}

dependencies {
    implementation(platform(glog.bom))
    implementation("io.github.gardeone12:garde-log-jvm")
}
application { mainClass.set("SmokeKt") }
