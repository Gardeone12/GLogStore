plugins {
    `java-library`
}

dependencies {
    api(project(":garde-log-api"))
    implementation(project(":garde-log-format"))
    testImplementation(project(":garde-log-jvm"))
    testImplementation(project(":garde-log-export"))
}
