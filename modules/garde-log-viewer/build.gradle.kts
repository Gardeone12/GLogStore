plugins {
    `java-library`
}

dependencies {
    api(project(":garde-log-api"))
    testImplementation(project(":garde-log-jvm"))
}
