package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.components.service
import com.intellij.psi.JavaElementVisitor
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiJavaCodeReferenceElement
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.util.PsiTreeUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.asDependencyRule
import io.github.archunitlens.rules.requiredSuffix
import io.github.archunitlens.testing.testData

/** A rule that requires a simple name suffix, with its rename fix. */
class ClassNameSuffixInspectionTest : ArchRuleInspectionTestCase() {
    fun testClassNameSuffixHighlightsMissingSuffix() {
        addArchitectureRulesFixture("controllerSuffix")

        configureJavaFixture("UserApi.java", "javaSources/classNameSuffix/UserApi.java")

        val warnings = warningDescriptions()
        assertEquals(
            listOf(
                problemMessage(
                    "controller_classes_should_end_with_controller",
                    ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Controller"),
                ),
            ),
            warnings,
        )
        assertTrue(myFixture.getAllQuickFixes().any { it.text.contains(appendControllerSuffixFixText()) })
        assertCorrectiveFixAndNavigationAvailable(
            appendControllerSuffixFixText(),
            goToRuleFixText("controller_classes_should_end_with_controller"),
        )
    }

    fun testClassNameSuffixIgnoresCompliantAndOutsidePackageClasses() {
        addArchitectureRulesFixture("controllerSuffix")

        configureJavaFixture("UserController.java", "javaSources/classNameSuffix/UserController.java")
        assertTrue(warningDescriptions().isEmpty())

        configureJavaFixture("UserApi.java", "javaSources/classNameSuffix/outsidePackage/UserApi.java")
        assertTrue(warningDescriptions().isEmpty())
    }

    fun testClassNameSuffixQuickFixAppendsRequiredSuffix() {
        addArchitectureRulesFixture("controllerSuffix")

        configureJavaFixture("UserApi.java", "javaSources/classNameSuffix/UserApi.java")

        val fix = myFixture.getAllQuickFixes().single { it.text.contains(appendControllerSuffixFixText()) }
        myFixture.launchAction(fix)

        myFixture.checkResult(testData("javaSources/classNameSuffix/UserApi.after.java"))
    }

    fun testClassOnlyRulesDoNotResolveJavaReferences() {
        addArchitectureRulesFixture("controllerSuffix")
        val file = configureJavaFixture("OrderController.java", "javaSources/classNameSuffix/OrderController.java") as PsiJavaFile
        val activeRules = project
            .service<ArchRuleProjectService>()
            .rulesForPackage(file.packageName)
        assertTrue(activeRules.any { it.requiredSuffix == "Controller" })
        assertFalse(activeRules.any { it.asDependencyRule != null })

        val references = PsiTreeUtil.findChildrenOfType(file, PsiJavaCodeReferenceElement::class.java)
        assertTrue(references.isNotEmpty())

        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, false) as JavaElementVisitor
        var resolutionCount = 0
        references.forEach { reference ->
            val countingReference = object : PsiJavaCodeReferenceElement by reference {
                override fun resolve(): PsiElement? {
                    resolutionCount += 1
                    return reference.resolve()
                }
            }
            visitor.visitReferenceElement(countingReference)
        }

        assertEquals(0, resolutionCount)
        assertEquals(0, countInspectionResolutions(file).total)
    }
}
