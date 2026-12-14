plugins {
    `java-library`
}

dependencies {
    api(project(":glog-api"))
    implementation(project(":glog-format"))
}

// JavaExec starts in this module. Avoid passing the Unicode checkout path through java.exe.
val committedTestVectors = relativePath(rootProject.file("test-vectors"))
val generatedTestVectors =
    providers.gradleProperty("testVectorsOutput")
        .orElse(layout.buildDirectory.dir("generated-test-vectors").map { it.asFile.absolutePath })

tasks.register<JavaExec>("generateTestVectors") {
    group = "verification"
    description = "Generates deterministic vectors outside the committed fixture tree by default."
    dependsOn("classes")
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("ru.glog.jvm.GlogTestVectors")
    args("generate", generatedTestVectors.get())
    outputs.dir(generatedTestVectors)
}

tasks.register<JavaExec>("verifyTestVectors") {
    group = "verification"
    description = "Verifies checksums and JVM expectations for committed vectors."
    dependsOn("classes")
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("ru.glog.jvm.GlogTestVectors")
    args("verify", committedTestVectors)
    inputs.dir(committedTestVectors)
}

tasks.register<JavaExec>("verifyGeneratedTestVectors") {
    group = "verification"
    description = "Regenerates vectors and compares every byte with the committed compatibility fixtures."
    dependsOn("generateTestVectors")
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("ru.glog.jvm.GlogTestVectors")
    args("compare", generatedTestVectors.get(), committedTestVectors)
    inputs.dir(generatedTestVectors)
    inputs.dir(committedTestVectors)
}
