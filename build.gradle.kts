@file:Suppress("UnstableApiUsage")

import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.intellij.platform.gradle.performanceTest.ProfilerName
import org.jetbrains.intellij.platform.gradle.tasks.PublishPluginTask
import org.jetbrains.intellij.platform.gradle.tasks.SignPluginTask
import org.jetbrains.intellij.platform.gradle.tasks.TestIdePerformanceTask
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.intellij.platform")
    id("org.jetbrains.changelog")
    id("org.jlleitschuh.gradle.ktlint")
}

group = "io.github.archunitlens"

kotlin {
    jvmToolchain(21)

    compilerOptions {
        // The plugin ships without a Kotlin stdlib (kotlin.stdlib.default.dependency = false) and runs on the one
        // bundled with the IDE. Keep the API version at the stdlib of the lowest supported platform (IntelliJ IDEA
        // 2025.2 bundles kotlin-stdlib 2.2.0) and raise it only together with the intellijIdea(...) target below.
        apiVersion = KotlinVersion.KOTLIN_2_2
    }
}

val archUnitReferenceVersion = providers.gradleProperty("archUnit.reference.version")
val archUnitReferenceSources by configurations.creating {
    description = "ArchUnit source JAR for local DSL reference only; not used on plugin compile/runtime classpaths."
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

dependencies {
    archUnitReferenceSources("com.tngtech.archunit:archunit:${archUnitReferenceVersion.get()}:sources@jar")

    testImplementation("junit:junit:4.13.2")

    // IntelliJ Platform Gradle Plugin Dependencies Extension - read more: https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin-dependencies-extension.html
    intellijPlatform {
        intellijIdea("2025.2.6.2")
        bundledPlugin("com.intellij.java")
        javaCompiler()
        testFramework(TestFrameworkType.Platform)
    }
}

/**
 * Unpacks selected ArchUnit source files for local DSL analysis without adding
 * ArchUnit to the plugin compile or runtime classpaths.
 */
tasks.register<Copy>("unpackArchUnitReferenceSources") {
    group = "documentation"
    description = "Unpack ArchUnit source reference into build/reference-sources/archunit/<version>."

    from({ archUnitReferenceSources.files.map { zipTree(it) } })
    include(
        "com/tngtech/archunit/lang/syntax/**",
        "com/tngtech/archunit/lang/conditions/**",
        "com/tngtech/archunit/lang/ArchRule*.java",
    )
    into(layout.buildDirectory.dir("reference-sources/archunit/${archUnitReferenceVersion.get()}"))
}

val testIdePerformanceArtifacts = layout.buildDirectory.dir("reports/testIdePerformance")

tasks.named<TestIdePerformanceTask>("testIdePerformance") {
    testDataDirectory.set(layout.projectDirectory.dir("src/test/performance"))
    artifactsDirectory.set(testIdePerformanceArtifacts)
    profilerName.set(ProfilerName.ASYNC)
}

/**
 * Always publishes the archive produced by signPlugin and fails before the upload when it is missing.
 *
 * By default the IntelliJ Platform Gradle Plugin publishes the signed archive only when signPlugin
 * reports work in the same Gradle invocation. It falls back to the unsigned archive without failing
 * when signPlugin is up to date, restored from the build cache, or when the configuration cache is
 * enabled, and a published Marketplace version cannot be replaced.
 */
tasks.named<PublishPluginTask>("publishPlugin") {
    val signedArchive = tasks.named<SignPluginTask>("signPlugin").flatMap { it.signedArchiveFile }
    archiveFiles.setFrom(signedArchive)
    doFirst {
        val signed = signedArchive.get().asFile
        if (!signed.isFile) {
            throw GradleException(
                "publishPlugin requires the signed archive ${signed.name}, but signPlugin did not produce it. " +
                    "Set the signing credentials before publishing.",
            )
        }
        logger.lifecycle("Publishing signed archive: ${signed.name}")
    }
}
