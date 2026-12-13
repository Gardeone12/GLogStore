plugins {
    `java-library`
}

dependencies {
    api(project(":glog-api"))
    testImplementation(project(":glog-jvm"))
}
