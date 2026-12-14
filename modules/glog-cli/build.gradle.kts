plugins {
    application
}

dependencies {
    implementation(project(":glog-jvm"))
    implementation(project(":glog-export"))
    implementation(project(":glog-import"))
    implementation(project(":glog-viewer"))
}

application {
    applicationName = "glog"
    mainClass.set("ru.glog.tools.GlogCli")
}

distributions {
    main { distributionBaseName.set("glog-cli") }
}

tasks.jar {
    manifest.attributes("Main-Class" to application.mainClass.get())
}
