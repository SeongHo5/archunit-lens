package io.github.archunitlens.testing

import com.intellij.psi.PsiFile
import com.intellij.testFramework.fixtures.CodeInsightTestFixture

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
