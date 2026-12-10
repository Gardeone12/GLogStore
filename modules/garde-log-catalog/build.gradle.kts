plugins { `version-catalog` }

val bomMembers: Set<String> by rootProject.extra

catalog {
    versionCatalog {
        version("glogstore", project.version.toString())
        (bomMembers + "garde-log-bom").forEach { artifact ->
            library(artifact.removePrefix("garde-log-"), project.group.toString(), artifact).versionRef("glogstore")
        }
        bundle("core", listOf("api", "jvm"))
    }
}
