package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.evaluator.ClassConditionViolation
import io.github.archunitlens.rules.suffixConventionRule
import io.github.archunitlens.unresolvedSourcePointer

/** Pins that the reports of one visitor callback are registered with that callback only. */
class ViolationReporterTest : BasePlatformTestCase() {
    fun testReportsOfACallbackThatThrowsAreNeitherRegisteredNorCarriedOver() {
        val file = myFixture.configureByText("Order.java", "class Order { int total; }") as PsiJavaFile
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
        val reporter = ViolationReporter(holder)
        val order = file.classes.single()
        val total = order.fields.single()
        val rule = suffixConventionRule(RuleId(null, RuleMemberKind.FIELD, "entities_end_with_Entity"), "..p..", "Entity", unresolvedSourcePointer())

        try {
            reporter.collect {
                reporter.report(order.nameIdentifier!!, ArchUnitViolation.ClassConvention(rule, ClassConditionViolation.MissingSuffix("Entity")))
                throw ProcessCanceledException()
            }
            fail("The exception of the callback must propagate")
        } catch (expected: ProcessCanceledException) {
            // The callback was cancelled after its report.
        }
        assertEmpty(holder.results)

        reporter.collect { reporter.report(total.nameIdentifier, ArchUnitViolation.ClassConvention(rule, ClassConditionViolation.MissingSuffix("Entity"))) }

        assertEquals(listOf(total.nameIdentifier), holder.results.map { it.psiElement })
    }
}
