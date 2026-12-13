plugins {
    `java-library`
}

dependencies {
    api(project(":glog-api"))
    implementation(project(":glog-format"))
    testImplementation(project(":glog-jvm"))
    testImplementation(project(":glog-export"))
}
