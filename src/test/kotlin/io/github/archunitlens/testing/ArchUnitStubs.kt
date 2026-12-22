package io.github.archunitlens.testing

import com.intellij.psi.PsiFile
import com.intellij.testFramework.fixtures.CodeInsightTestFixture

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

/**
 * Installs source stubs of `@ArchTest` and `@AnalyzeClasses`. They come from the `archunit-junit` artifacts, which no
 * fixture attaches as a library.
 */
fun CodeInsightTestFixture.addArchUnitJUnitDeclarations() {
    listOf("ArchTest.java", "AnalyzeClasses.java").forEach { name ->
        addFileToProject("com/tngtech/archunit/junit/$name", testData("realLibrary/junit/$name"))
    }
}

/** Declares `@ArchTest` alone, in the source root of the rule files that the test adds below `src/test/java`. */
fun CodeInsightTestFixture.addArchTestDeclaration(): PsiFile = addFileToProject(
    "src/test/java/com/tngtech/archunit/junit/ArchTest.java",
    "package com.tngtech.archunit.junit; public @interface ArchTest {}",
)

/** Declares `@ArchIgnore`, in the source root of the rule files that the test adds below `src/test/java`. */
fun CodeInsightTestFixture.addArchIgnoreDeclaration(): PsiFile = addFileToProject(
    "src/test/java/com/tngtech/archunit/junit/ArchIgnore.java",
    testData("archIgnore/ArchIgnore.java"),
)

private fun CodeInsightTestFixture.addArchUnitStub(relativePath: String) {
    addFileToProject(
        "com/tngtech/archunit/$relativePath",
        testData("archunitEntryPoints/$relativePath"),
    )
}
