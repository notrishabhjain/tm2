pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // v1.42: Google's mirror of Maven Central first. Maven Central itself
        // started answering CI with "429 Too Many Requests", which failed
        // builds before a line of code compiled. Same artifacts; Central
        // stays as the fallback for anything the mirror lacks.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}

rootProject.name = "TaskMind"
include(":app")
