pluginManagement {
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
        // Only the SPAKE2 pairing crypto used by the adb code comes from JitPack.
        maven {
            url = uri("https://jitpack.io")
            content { includeGroup("com.github.MuntashirAkon.spake2-java") }
        }
    }
}

rootProject.name = "SimpleModdingADB"
include(":app")
