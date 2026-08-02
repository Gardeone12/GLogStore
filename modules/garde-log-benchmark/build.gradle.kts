plugins {
    id("me.champeau.jmh")
}

dependencies {
    implementation(project(":garde-log-java-api"))
}

jmh {
    warmupIterations.set(3)
    iterations.set(5)
    fork.set(1)
    timeOnIteration.set("1s")
    resultFormat.set("JSON")
    resultsFile.set(layout.buildDirectory.file("reports/jmh/results.json"))
}

tasks.register<JavaExec>("smokeJmh") {
    group = "verification"
    description = "Runs bounded JMH smoke scenarios (maximum estimated fixture: 134226960 bytes)."
    dependsOn("jmhJar")
    classpath(files(tasks.named<Jar>("jmhJar").flatMap { it.archiveFile }))
    mainClass.set("org.openjdk.jmh.Main")
    args(".*smokeVerify.*", "-wi", "0", "-i", "1", "-f", "1", "-r", "200ms")
}

tasks.named("publishToMavenLocal") {
    enabled = false
}
