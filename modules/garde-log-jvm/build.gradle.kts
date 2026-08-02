plugins {
    `java-library`
}

dependencies {
    api(project(":garde-log-api"))
    implementation(project(":garde-log-format"))
}

val generatedTestVectors =
    providers.gradleProperty("testVectorsOutput")
        .orElse(layout.buildDirectory.dir("generated-test-vectors").map { it.asFile.absolutePath })

tasks.register<JavaExec>("generateTestVectors") {
    group = "verification"
    description = "Generates deterministic vectors outside the committed fixture tree by default."
    dependsOn("classes")
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("ru.garde.logstore.jvm.GardeLogTestVectors")
    args("generate", generatedTestVectors.get())
    outputs.dir(generatedTestVectors)
}

tasks.register<JavaExec>("verifyTestVectors") {
    group = "verification"
    description = "Verifies checksums and JVM expectations for committed vectors."
    dependsOn("classes")
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("ru.garde.logstore.jvm.GardeLogTestVectors")
    args("verify", rootProject.layout.projectDirectory.dir("test-vectors").asFile.absolutePath)
    inputs.dir(rootProject.layout.projectDirectory.dir("test-vectors"))
}

tasks.register<JavaExec>("verifyGeneratedTestVectors") {
    group = "verification"
    description = "Regenerates vectors and compares every byte with the committed compatibility fixtures."
    dependsOn("generateTestVectors")
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("ru.garde.logstore.jvm.GardeLogTestVectors")
    args(
        "compare",
        generatedTestVectors.get(),
        rootProject.layout.projectDirectory.dir("test-vectors").asFile.absolutePath,
    )
    inputs.dir(generatedTestVectors)
    inputs.dir(rootProject.layout.projectDirectory.dir("test-vectors"))
}
