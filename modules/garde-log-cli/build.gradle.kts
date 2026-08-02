plugins {
    application
}

dependencies {
    implementation(project(":garde-log-jvm"))
    implementation(project(":garde-log-export"))
    implementation(project(":garde-log-import"))
    implementation(project(":garde-log-viewer"))
}

application {
    mainClass.set("ru.garde.logstore.tools.GardeLogStoreCli")
}

tasks.named("publishToMavenLocal") {
    enabled = false
}
