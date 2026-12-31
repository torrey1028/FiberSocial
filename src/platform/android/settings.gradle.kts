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
include(":baselineprofile")
include(":common")
project(":common").projectDir = file("../../common/logic")
include(":composeApp")
project(":composeApp").projectDir = file("../../common/compose")
