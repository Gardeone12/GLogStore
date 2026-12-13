plugins {
    application
    kotlin("jvm") version "2.0.21"
}

val jpms = sourceSets.create("jpms")

dependencies {
    implementation(platform(glog.bom))
    implementation("io.github.gardeone12:garde-log-jvm")
    add(jpms.implementationConfigurationName, glog.api)
}
application { mainClass.set("SmokeKt") }

val checkProviderFactories by tasks.registering(JavaExec::class) {
    classpath = jpms.runtimeClasspath
    mainModule.set("smoke.factories")
    mainClass.set("smoke.Factories")
}
tasks.named("run") { dependsOn(checkProviderFactories) }
