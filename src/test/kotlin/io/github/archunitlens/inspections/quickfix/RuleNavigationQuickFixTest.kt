package io.github.archunitlens.inspections.quickfix

import com.intellij.codeInsight.intention.LowPriorityAction
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPointerManager
import com.intellij.util.ui.UIUtil
import io.github.archunitlens.inspections.ArchRuleInspectionTestCase
import io.github.archunitlens.inspections.ArchUnitViolation
import io.github.archunitlens.inspections.quickFixes
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.rules.evaluator.ClassConditionViolation
import io.github.archunitlens.rules.suffixConventionRule
import io.github.archunitlens.testing.addTestDataSources
import io.github.archunitlens.testing.testData

/** The navigation to the violated rule is offered after the fixes of the violation and opens the rule file. */
class RuleNavigationQuickFixTest : ArchRuleInspectionTestCase() {
    fun testCorrectiveQuickFixesPrecedeLowPriorityRuleNavigation() {
        val file = myFixture.addFileToProject(
            "src/test/java/com/example/ArchitectureRules.java",
            testData("javaSources/ruleNavigation/emptyRuleClass/ArchitectureRules.java"),
        )
        val sourcePointer = SmartPointerManager.createPointer<PsiElement>(file)
        val suffixRule = suffixConventionRule(
            RuleId("com.example.ArchitectureRules", RuleMemberKind.FIELD, "sample_rule"),
            "..controller..",
            "Controller",
            sourcePointer,
        )
        val annotationRule = ClassConventionRule(
            id = RuleId("com.example.ArchitectureRules", RuleMemberKind.FIELD, "sample_rule"),
            predicate = PredicateExpr.ResideInPackages(listOf("..domain..")),
            condition = ConditionExpr.BeAnnotatedWith("org.springframework.stereotype.Service", required = true),
            sourcePointer = sourcePointer,
            analyzeScope = AnalyzeScope.All,
            polarity = RulePolarity.NEGATIVE,
        )

        val suffixFixes = ArchUnitViolation.ClassConvention(
            suffixRule,
            ClassConditionViolation.MissingSuffix("Controller"),
            canAppendSuffix = true,
        ).quickFixes()
        assertTrue(suffixFixes.first().name.contains(appendControllerSuffixFixText()))
        assertTrue(suffixFixes.last() is LowPriorityAction)
        assertTrue(suffixFixes.last().name.contains(goToRuleFixText("sample_rule")))

        val annotationFixes = ArchUnitViolation.ClassConvention(
            annotationRule,
            ClassConditionViolation.ForbiddenAnnotation("org.springframework.stereotype.Service"),
            removableAnnotation = "Service",
        ).quickFixes()
        assertTrue(annotationFixes.first().name.contains(removeAnnotationFixText("Service")))
        assertTrue(annotationFixes.last() is LowPriorityAction)
        assertTrue(annotationFixes.last().name.contains(goToRuleFixText("sample_rule")))
    }

    fun testGoToArchUnitRuleQuickFixNavigatesToRuleFile() {
        myFixture.addTestDataSources("stubs/dependencyReferences")
        addArchitectureRules(testData("javaSources/ruleNavigation/ArchitectureRules.java"))

        configureJavaFixture("OrderService.java", "javaSources/packageDependencyBan/fieldType/OrderService.java")

        val fix = myFixture.getAllQuickFixes().single {
            it.text.contains(goToRuleFixText("domain_should_not_depend_on_infrastructure"))
        }
        myFixture.launchAction(fix)
        UIUtil.dispatchAllInvocationEvents()

        assertEquals("ArchitectureRules.java", FileEditorManager.getInstance(project).selectedEditor?.file?.name)
    }
}
