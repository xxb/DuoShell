/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
import java.util.Properties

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
        maven {
            name = "duoimeStaticMaven"
            url = uri("https://xxb.github.io/duoime-maven")
            content {
                includeGroup("dev.duoime")
            }
        }
        google {
            content {
                excludeGroup("dev.duoime")
            }
        }
        mavenCentral {
            content {
                excludeGroup("dev.duoime")
            }
        }
    }
}

rootProject.name = "DuoShell"
include(":app")
include(":terminal-view")
include(":shared")

val localProperties = Properties().apply {
    val file = File(rootDir, "local.properties")
    if (file.isFile) {
        file.inputStream().use { load(it) }
    }
}

val useLocalDuoIme = providers.gradleProperty("useLocalDuoIme")
    .orNull
    ?.trim()
    ?.equals("true", ignoreCase = true)
    ?: localProperties.getProperty("useLocalDuoIme")
        ?.trim()
        ?.equals("true", ignoreCase = true)
    ?: false

if (useLocalDuoIme) {
    val localDuoImePath = providers.gradleProperty("duoimeLocalPath")
        .orNull
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: localProperties.getProperty("duoimeLocalPath")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        ?: "../DuoIME"
    val duoimeDir = rootDir.resolve(localDuoImePath)
    require(duoimeDir.isDirectory) {
        "useLocalDuoIme=true requires a valid DuoIME checkout directory (resolved: ${duoimeDir.absolutePath})"
    }
    includeBuild(duoimeDir) {
        dependencySubstitution {
            substitute(module("dev.duoime:core")).using(project(":core"))
            substitute(module("dev.duoime:engine-lite")).using(project(":engine-lite"))
            substitute(module("dev.duoime:keyboard-ui")).using(project(":keyboard-ui"))
            substitute(module("dev.duoime:duoime-embed")).using(project(":duoime-embed"))
            substitute(module("dev.duoime:duoime-runtime")).using(project(":duoime-runtime"))
            substitute(module("dev.duoime:duoime-settings")).using(project(":duoime-settings"))
            substitute(module("dev.duoime:engine-rime")).using(project(":engine-rime"))
            substitute(module("dev.duoime:engine-handwriting")).using(project(":engine-handwriting"))
            substitute(module("dev.duoime:engine-voice-offline")).using(project(":engine-voice-offline"))
            substitute(module("dev.duoime:engine-voice-online")).using(project(":engine-voice-online"))
            substitute(module("dev.duoime:model-download")).using(project(":model-download"))
        }
    }
}
