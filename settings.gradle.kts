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
        mavenCentral()
    }
}

// Also the Maven artifactId
rootProject.name = "xmlplayer"

// To build against a local haptics-engine instead of the published one, set the Gradle property
// hapticsEngineDir to a checkout of the android-haptics-engine repository, which Gradle then
// substitutes io.hapticlabs:haptics-engine with. Builds including this one choose the engine
// themselves
val hapticsEngineDir = providers.gradleProperty("hapticsEngineDir").orNull
if (hapticsEngineDir != null && gradle.parent == null) {
    includeBuild(hapticsEngineDir)
}

// Likewise, while haptics-engine pins a hapticlabsplayer-core version that isn't released yet,
// set hapticlabsAndroidPackageDir to a checkout of the HapticlabsAndroidPackage repository, for
// its hapticlabsplayer-core submodule
val hapticlabsAndroidPackageDir = providers.gradleProperty("hapticlabsAndroidPackageDir").orNull
if (hapticlabsAndroidPackageDir != null && gradle.parent == null) {
    includeBuild("$hapticlabsAndroidPackageDir/hapticlabsplayer-core")
}
