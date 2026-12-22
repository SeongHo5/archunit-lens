package io.github.archunitlens.rules

import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import java.nio.file.Path

/**
 * Installs only the declarations needed to resolve genuine ArchUnit roots in PSI fixtures. These are minimal stubs
 * of the ArchUnit 1.4.1 types; `RealLibraryInspectionTest` covers the real compiled signatures.
 */
fun CodeInsightTestFixture.addArchUnitEntryPointDeclarations() {
    listOf(
        "lang/ArchRule.java",
        "lang/Priority.java",
        "lang/syntax/ArchRuleDefinition.java",
        "lang/syntax/elements/GivenClasses.java",
    ).forEach(::addArchUnitStub)
}

/** Installs the shared `JavaModifier` stub with the constants of ArchUnit 1.4.1. */
fun CodeInsightTestFixture.addArchUnitJavaModifierDeclaration() {
    addArchUnitStub("core/domain/JavaModifier.java")
}

/** Installs the `ImportOption` stub with the built-in option classes of ArchUnit 1.4.1. */
fun CodeInsightTestFixture.addArchUnitImportOptionDeclaration() {
    addArchUnitStub("core/importer/ImportOption.java")
}

/** Installs the `GeneralCodingRules` and `DependencyRules` stubs with the predefined rule names of ArchUnit 1.4.1. */
fun CodeInsightTestFixture.addArchUnitPredefinedRuleDeclarations() {
    addArchUnitStub("library/GeneralCodingRules.java")
    addArchUnitStub("library/DependencyRules.java")
}

/** Installs the `Architectures` stub with the methods of a layer rule of ArchUnit 1.4.1. */
fun CodeInsightTestFixture.addArchUnitArchitecturesDeclaration() {
    addArchUnitStub("library/Architectures.java")
}

private fun CodeInsightTestFixture.addArchUnitStub(relativePath: String) {
    addFileToProject(
        "com/tngtech/archunit/$relativePath",
        Path.of("src/test/testData/archunitEntryPoints/$relativePath").toFile().readText(),
    )
}
