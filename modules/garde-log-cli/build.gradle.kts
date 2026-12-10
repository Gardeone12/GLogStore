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
    applicationName = "glogstore"
    mainClass.set("ru.garde.logstore.tools.GardeLogStoreCli")
}

distributions {
    main { distributionBaseName.set("glogstore-cli") }
}

tasks.jar {
    manifest.attributes("Main-Class" to application.mainClass.get())
}
