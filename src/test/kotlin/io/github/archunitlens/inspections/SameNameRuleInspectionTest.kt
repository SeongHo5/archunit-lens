package io.github.archunitlens.inspections

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed

/**
 * Rules of the same member name in different rule classes that report the same requirement on one element share one
 * warning, which names and navigates to each of them.
 */
class SameNameRuleInspectionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/example/rules/ZetaRules.java", ruleClass("ZetaRules", "services_are_enums", "alpha"))
        myFixture.addFileToProject("com/example/rules/AlphaRules.java", ruleClass("AlphaRules", "services_are_enums"))
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    fun testSameNameRulesOfTwoClassesShareOneWarning() {
        val target = myFixture.addFileToProject("com/example/service/OrderHandler.java", "package com.example.service;\n\npublic class OrderHandler {}\n")
        myFixture.configureFromExistingVirtualFile(target.virtualFile)

        val warning = myFixture.doHighlighting().archUnitLensWarnings().single()
        assertEquals(
            ArchUnitLensBundle.message("inspection.problem.message.multiple", "alpha, services_are_enums, services_are_enums"),
            warning.description.orEmpty().lines().first(),
        )
        assertEquals(
            listOf("alpha", "services_are_enums", "services_are_enums").map { ArchUnitLensBundle.message("quickfix.goto.name", it) },
            goToRuleFixes().map { it.text },
        )
    }

    fun testClassOutsideTheSelectedPackageGetsNoWarning() {
        val control = myFixture.addFileToProject("com/example/web/OrderHandler.java", "package com.example.web;\n\npublic class OrderHandler {}\n")
        myFixture.configureFromExistingVirtualFile(control.virtualFile)
        assertEmpty(myFixture.doHighlighting().archUnitLensWarnings())

        val target = myFixture.addFileToProject("com/example/service/OrderHandler.java", "package com.example.service;\n\npublic class OrderHandler {}\n")
        myFixture.configureFromExistingVirtualFile(target.virtualFile)
        assertSize(1, myFixture.doHighlighting().archUnitLensWarnings())
    }

    private fun goToRuleFixes() = myFixture.getAllQuickFixes().filter { it.familyName == ArchUnitLensBundle.message("quickfix.goto.family") }

    private fun ruleClass(
        className: String,
        vararg ruleNames: String,
    ): String = buildString {
        appendLine("package com.example.rules;")
        appendLine()
        appendLine("import com.tngtech.archunit.junit.AnalyzeClasses;")
        appendLine("import com.tngtech.archunit.junit.ArchTest;")
        appendLine("import com.tngtech.archunit.lang.ArchRule;")
        appendLine("import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;")
        appendLine()
        appendLine("@AnalyzeClasses(packages = \"\")")
        appendLine("public class $className {")
        ruleNames.forEach { name ->
            appendLine("    @ArchTest")
            appendLine("    static final ArchRule $name = classes().that().resideInAPackage(\"..service..\").should().beEnums();")
        }
        appendLine("}")
    }
}
