pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "FocusOS"
include(":app", ":core", ":policy-engine", ":session-engine", ":usage-monitor", ":guard-rules", ":config")
