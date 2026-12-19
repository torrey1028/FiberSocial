pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "FiberSocial"
include(":app")
include(":common")
project(":common").projectDir = file("../../common/logic")
include(":lint-shared")
include(":composeApp")
project(":composeApp").projectDir = file("../../common/compose")
