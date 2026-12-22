package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.components.service
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiImportList
import com.intellij.psi.PsiImportStatement
import com.intellij.psi.PsiImportStatementBase
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.asDependencyRule
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.checkedHighlighting
import java.nio.file.Path

class PackageDependencyBanInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    fun testExactPackagePatternMatchesNestedAndQualifiedFieldTypes() {
        addRuleFixture("dependencyPackageExact")
        addJavaFixture("com/forbidden/Api.java", "comForbiddenApi.java")
        addJavaFixture("com/forbidden/Outer.java", "comForbiddenOuter.java")
        addJavaFixture("com/forbidden/ReferenceApi.java", "comForbiddenReferenceApi.java")

        val listClass = JavaPsiFacade.getInstance(project).findClass("java.util.List", GlobalSearchScope.allScope(project))
        assertNotNull(listClass)
        assertEquals("java.util", (listClass!!.containingFile as PsiJavaFile).packageName)

        myFixture.configureByText("ExactTarget.java", testData("javaSources/dependencyPackageMatching/exactTarget.java"))

        val warnings = archUnitWarnings(ExpectedErrors("an unresolved import of the forbidden package is no dependency", "com.forbidden.Missing"))
        assertEquals(3, warnings.size)
        assertTrue(warnings.any { it.contains("com.forbidden.Api") && it.contains(FIELD_TYPE) })
        assertTrue(warnings.any { it.contains("com.forbidden.Outer${'$'}Inner") && it.contains(FIELD_TYPE) })
        assertTrue(warnings.any { it.contains("com.forbidden.ReferenceApi") && it.contains(FIELD_TYPE) })
        assertFalse(warnings.any { it.contains("java.util.List") })
        assertFalse(warnings.any { it.contains("com.forbidden.Missing") })
    }

    fun testSuffixPackagePatternDoesNotMatchClassNameOrSubpackage() {
        addRuleFixture("dependencyPackageSuffix")
        addJavaFixture("org/forbidden/Outer.java", "orgForbiddenOuter.java")
        addJavaFixture("org/forbidden/ReferenceApi.java", "orgForbiddenReferenceApi.java")
        addJavaFixture("org/forbidden/middle/MiddleApi.java", "orgForbiddenMiddleApi.java")
        addJavaFixture("com/allowed/forbidden.java", "allowedForbidden.java")

        myFixture.configureByText("SuffixTarget.java", testData("javaSources/dependencyPackageMatching/suffixTarget.java"))

        val warnings = archUnitWarnings()
        assertEquals(2, warnings.size)
        assertTrue(warnings.any { it.contains("org.forbidden.Outer${'$'}Inner") && it.contains(FIELD_TYPE) })
        assertTrue(warnings.any { it.contains("org.forbidden.ReferenceApi") && it.contains(FIELD_TYPE) })
        assertFalse(warnings.any { it.contains("com.allowed.forbidden") })
        assertFalse(warnings.any { it.contains("org.forbidden.middle.MiddleApi") })
    }

    fun testExactPackagePatternMatchesCompiledClassFieldType() {
        addRuleFixture("dependencyPackageCompiled")
        myFixture.configureByText("CompiledTarget.java", testData("javaSources/dependencyPackageMatching/compiledTarget.java"))

        val warnings = archUnitWarnings()
        assertEquals(1, warnings.size)
        assertTrue(warnings.single().contains("java.util.List"))
        assertTrue(warnings.single().contains(FIELD_TYPE))
    }

    fun testContainsPackagePatternMatchesOnlyPackageSegments() {
        addRuleFixture("dependencyPackageContains")
        addJavaFixture("org/forbidden/middle/MiddleApi.java", "orgForbiddenMiddleApi.java")
        addJavaFixture("com/allowed/forbidden.java", "allowedForbidden.java")

        myFixture.configureByText("ContainsTarget.java", testData("javaSources/dependencyPackageMatching/containsTarget.java"))

        val warnings = archUnitWarnings()
        assertEquals(1, warnings.size)
        assertTrue(warnings.single().contains("org.forbidden.middle.MiddleApi"))
        assertFalse(warnings.any { it.contains("com.allowed.forbidden") })
    }

    fun testResolvesNothingWhenNoDependencyRuleApplies() {
        val source = "package com.example; import java.util.List; class %s { List<String> values; int size() { return values.size(); } }"
        val noRuleFile = myFixture.configureByText("NoDependencyRule.java", source.format("NoDependencyRule")) as PsiJavaFile
        assertTrue(project.service<ArchRuleProjectService>().rulesForPackage(noRuleFile.packageName).isEmpty())

        assertEquals(0, importResolutionsDuringBuildVisitor(noRuleFile))
        assertEquals(0, countInspectionResolutions(noRuleFile).total)

        addRuleFixture("dependencyPackageExact")
        val ruleFile = myFixture.configureByText("WithDependencyRule.java", source.format("WithDependencyRule")) as PsiJavaFile
        assertTrue(
            project.service<ArchRuleProjectService>().rulesForPackage(ruleFile.packageName).any { it.asDependencyRule != null },
        )

        // Imports are no dependency, so even an applicable rule resolves none of them; the code is resolved instead.
        assertEquals(0, importResolutionsDuringBuildVisitor(ruleFile))
        assertTrue(countInspectionResolutions(ruleFile).total > 0)
    }

    private fun importResolutionsDuringBuildVisitor(file: PsiJavaFile): Int {
        var resolveCount = 0
        val countingFile = object : PsiJavaFile by file {
            override fun getImportList(): PsiImportList? {
                val importList = file.importList ?: return null
                return object : PsiImportList by importList {
                    override fun getAllImportStatements(): Array<PsiImportStatementBase> = importList.allImportStatements
                        .map { statement ->
                            if (statement is PsiImportStatement) {
                                object : PsiImportStatement by statement {
                                    override fun resolve(): PsiElement? {
                                        resolveCount += 1
                                        return statement.resolve()
                                    }
                                }
                            } else {
                                statement
                            }
                        }
                        .toTypedArray()
                }
            }
        }
        val holder = ProblemsHolder(InspectionManager.getInstance(project), countingFile, false)
        ArchUnitLensInspection().buildVisitor(holder, false)
        return resolveCount
    }

    private fun addRuleFixture(name: String) {
        myFixture.addFileToProject("src/test/java/com/example/${name}Rules.java", testData("archrules/$name.java"))
    }

    private fun addJavaFixture(path: String, fixtureName: String) {
        myFixture.addFileToProject(
            "src/test/java/$path",
            testData("javaSources/dependencyPackageMatching/$fixtureName"),
        )
    }

    private fun archUnitWarnings(expected: ExpectedErrors? = null): List<String> = myFixture.checkedHighlighting(expected).archUnitLensWarnings().mapNotNull { it.description }

    private fun testData(path: String): String = Path
        .of("src/test/testData", path)
        .toFile()
        .readText()

    private companion object {
        val FIELD_TYPE = ArchUnitLensBundle.message("inspection.problem.dependency.fieldType")
    }
}
