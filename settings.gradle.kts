pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("androidx.*")
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("androidx.*")
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
            }
        }
        mavenCentral()
        maven("https://jitpack.io")
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "Gemini"
include(":app")
include(":wire-proto")
include(":i18n-core", ":chat-models", ":chat-engine", ":pet-engine")
// Keep the upstream Termux source and AntiGem's Gradle/NDK configuration in separate directories.
include(":termux-terminal-emulator")
project(":termux-terminal-emulator").projectDir = file("termux-terminal-emulator-build")
// am.apk (the `am` command's Java code) from the termux-am submodule (termux/TermuxAm), built for Openagent
include(":termux-am")
project(":termux-am").projectDir = file("termux-am-build")
// Built-in Termux:X11 display host & X server compiled directly inside Openagent (no separate APK needed)
include(":termux-x11-stub")
project(":termux-x11-stub").projectDir = file("termux-x11-stub-build")
include(":termux-x11")
project(":termux-x11").projectDir = file("termux-x11-build")
