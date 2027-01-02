pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android(\\..*)?")
                includeGroupByRegex("com\\.google\\.android(\\..*)?")
                includeGroupByRegex("androidx(\\..*)?")
                includeGroup("com.google.testing.platform")
                includeGroupByRegex("com\\.google\\.android\\.gms(\\..*)?")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

// Kotlin 2.4 metadata requires R8 9.1.29 or newer. Remove the override when AGP bundles it.
buildscript {
    repositories { google() }
    dependencies { classpath("com.android.tools:r8:9.1.57") }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        System.getenv("SINGLE_SHOW_OFFLINE_MAVEN")?.let { maven { url = uri(it) } }
        google {
            content {
                includeGroupByRegex("com\\.android(\\..*)?")
                includeGroupByRegex("com\\.google\\.android(\\..*)?")
                includeGroupByRegex("androidx(\\..*)?")
                includeGroup("com.google.testing.platform")
                includeGroupByRegex("com\\.google\\.android\\.gms(\\..*)?")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "Ramble"
include(":app")
