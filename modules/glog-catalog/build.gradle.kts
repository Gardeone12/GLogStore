plugins { `version-catalog` }

val bomMembers: Set<String> by rootProject.extra

catalog {
    versionCatalog {
        version("glog", project.version.toString())
        (bomMembers + "glog-bom").forEach { artifact ->
            library(artifact.removePrefix("glog-"), project.group.toString(), artifact).versionRef("glog")
        }
        bundle("core", listOf("api", "jvm"))
    }
}
