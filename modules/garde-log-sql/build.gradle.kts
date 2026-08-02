plugins {
    `java-library`
}

dependencies {
    api(project(":garde-log-api"))
    api(project(":garde-log-export"))
    testImplementation(project(":garde-log-jvm"))
    testRuntimeOnly("com.h2database:h2:2.3.232")
}
