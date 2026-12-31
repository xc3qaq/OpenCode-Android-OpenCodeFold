pluginManagement {
    includeBuild("mobile/build-logic")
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

rootProject.name = "OpenCode-Android-OpenCodeFold"

include(
    ":app",
    ":core",
    ":server",
    ":feature:session",
    ":feature:transcript",
    ":feature:composer",
    ":feature:drawer",
    ":feature:settings",
    ":feature:voice",
    ":feature:media",
    ":feature:system",
    ":devtools",
)

project(":feature").projectDir = file("mobile/feature")
project(":app").projectDir = file("mobile/app")
project(":core").projectDir = file("mobile/core")
project(":server").projectDir = file("mobile/server")
project(":feature:session").projectDir = file("mobile/feature/session")
project(":feature:transcript").projectDir = file("mobile/feature/transcript")
project(":feature:composer").projectDir = file("mobile/feature/composer")
project(":feature:drawer").projectDir = file("mobile/feature/drawer")
project(":feature:settings").projectDir = file("mobile/feature/settings")
project(":feature:voice").projectDir = file("mobile/feature/voice")
project(":feature:media").projectDir = file("mobile/feature/media")
project(":feature:system").projectDir = file("mobile/feature/system")
project(":devtools").projectDir = file("mobile/devtools")
