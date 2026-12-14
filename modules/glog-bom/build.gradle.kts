plugins { `java-platform` }

val bomMembers: Set<String> by rootProject.extra

dependencies {
    constraints {
        bomMembers.forEach { api(project(":$it")) }
    }
}
