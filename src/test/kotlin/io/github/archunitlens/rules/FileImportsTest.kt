package io.github.archunitlens.rules

import com.intellij.openapi.application.ReadAction
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.ui.label

/**
 * A path imports a file only when its module is known. After discovery every test class lies in a module's source
 * root, so a path without a module is left only by a file that left its module between two reads; it adds no file and
 * says so in the Rule Overview.
 */
class FileImportsTest : BasePlatformTestCase() {
    fun testPathWhoseModuleIsNotDeterminedImportsNoFileAndSaysSo() {
        val file = myFixture.addFileToProject("com/example/Target.java", "package com.example; class Target {}").virtualFile
        val determined = ExecutionPath(
            runnableClass = "com.example.ArchitectureTest",
            via = ExecutionVia.DECLARED,
            inclusions = emptyList(),
            scope = AnalyzeScope.Packages(listOf("com.example")),
            module = module.name,
        )
        val undetermined = determined.copy(module = null)
        val classpaths = ModuleClasspaths(project)

        ReadAction.run<RuntimeException> {
            val context = fileContextOf(project, file, "com.example")
            assertTrue(determined.importsFile(context, classpaths))
            assertFalse(undetermined.importsFile(context, classpaths))
            val outside = fileContextOf(project, file, "com.other")
            assertFalse(determined.importsFile(outside, classpaths))
        }
        val notDetermined = ArchUnitLensBundle.message("overview.module.notDetermined")
        assertEquals("${determined.label()}, $notDetermined", undetermined.label())
        assertFalse(determined.label().contains(notDetermined))
        assertEquals(determined.label(), determined.label(showModule = false))
    }
}
