plugins {
    `java-library`
}

dependencies {
    api(project(":glog-api"))
    api(project(":glog-export"))
    testImplementation(project(":glog-jvm"))
    testRuntimeOnly("com.h2database:h2:2.3.232")
}
