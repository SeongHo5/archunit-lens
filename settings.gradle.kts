import org.jetbrains.intellij.platform.gradle.extensions.intellijPlatform

rootProject.name = "archunit-lens"

pluginManagement {
    plugins {
        id("org.jetbrains.kotlin.jvm") version "2.4.20"
        id("org.jetbrains.changelog") version "2.5.0"
        id("org.jlleitschuh.gradle.ktlint") version "14.2.0"
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
    id("org.jetbrains.intellij.platform.settings") version "2.19.0"
}

@Suppress("UnstableApiUsage")
dependencyResolutionManagement {
    // Configure all projects' repositories
    repositories {
        // Gradle asks the repositories in this order, and a rate limit of Maven Central fails the build even for a
        // coordinate that a later repository serves. So Maven Central is not asked for the IntelliJ Platform
        // coordinates below; none of them is published there.
        mavenCentral {
            content {
                // The IDE in use, its bundled modules and plugins: the local Ivy repository of the IntelliJ Platform
                // Gradle Plugin (localPlatformArtifacts()) serves these groups and no other repository can.
                excludeGroup("bundledModule")
                excludeGroup("bundledPlugin")
                excludeGroup("localIde")
                excludeGroup("localPlugin")
                excludeGroup("localJetBrainsRuntime")
                // IntelliJ IDEA installers, served by jetbrainsIdeInstallers().
                excludeGroup("idea")
                // IntelliJ Platform modules, served by the IntelliJ repository. Maven Central serves only the icons-*
                // modules of com.jetbrains.intellij.platform, so those stay.
                excludeModuleByRegex("""com\.jetbrains\.intellij\..+""", """(?!icons-).+""")
            }
        }

        // IntelliJ Platform Gradle Plugin Repositories Extension - read more: https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin-repositories-extension.html
        intellijPlatform {
            defaultRepositories()
        }
    }
}
