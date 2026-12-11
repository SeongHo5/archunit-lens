package io.github.archunitlens.inspections

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.assertSamplesCoverSealedLeaves
import io.github.archunitlens.rules.ClassModifier
import io.github.archunitlens.rules.ClassNameSuffixRule
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.LiveArchRule
import io.github.archunitlens.rules.evaluator.ClassConditionViolation
import io.github.archunitlens.rules.evaluator.MemberConditionViolation
import io.github.archunitlens.unresolvedSourcePointer

/**
 * Pins that every violation node type maps to a resolvable bundle message. Concrete violation types are
 * enumerated from the sealed hierarchies, so a new violation without a sample fails the coverage check, and a
 * violation whose message key is missing from the bundle fails the rendering check.
 */
class ArchUnitViolationMessageContractTest : BasePlatformTestCase() {
    private val rule: LiveArchRule = ClassNameSuffixRule(
        ruleName = "rule_name",
        sourcePackagePattern = "..p..",
        requiredSuffix = "Suffix",
        sourcePointer = unresolvedSourcePointer(),
    )

    fun testEveryClassConditionViolationHasADistinctResolvedMessage() {
        val violations = listOf(
            ClassConditionViolation.MissingAnnotation("com.example.A"),
            ClassConditionViolation.ForbiddenAnnotation("com.example.A"),
            ClassConditionViolation.OutsidePackages(listOf("..p..")),
            ClassConditionViolation.MissingSuffix("Suffix"),
            ClassConditionViolation.ForbiddenSuffix("Suffix"),
            ClassConditionViolation.MustBeInterface,
            ClassConditionViolation.MustNotBeInterface,
            ClassConditionViolation.MustBeEnum,
            ClassConditionViolation.MustNotBeEnum,
            ClassConditionViolation.MustBeRecord,
            ClassConditionViolation.MustNotBeRecord,
            ClassConditionViolation.MissingModifier(ClassModifier.FINAL),
            ClassConditionViolation.ForbiddenModifier(ClassModifier.FINAL),
            ClassConditionViolation.MissingMetaAnnotation("com.example.A"),
            ClassConditionViolation.ForbiddenMetaAnnotation("com.example.A"),
            ClassConditionViolation.MissingAssignableType("com.example.A"),
        )
        assertSamplesCoverSealedLeaves(ClassConditionViolation::class.java, violations)

        assertDistinctResolvedMessages(violations.map { it to ArchUnitViolation.ClassConvention(rule, it) })
    }

    fun testEveryMemberConditionViolationHasADistinctResolvedMessage() {
        val violations = listOf(
            MemberConditionViolation.MustBePrivate,
            MemberConditionViolation.MustBeStatic,
            MemberConditionViolation.WrongRawReturnType("java.lang.String"),
            MemberConditionViolation.MissingAnnotation("com.example.A"),
            MemberConditionViolation.ForbiddenAnnotation("com.example.A"),
            MemberConditionViolation.RequiredModifier("final"),
            MemberConditionViolation.ForbiddenModifier("final"),
            MemberConditionViolation.RequiredName("name"),
            MemberConditionViolation.ForbiddenName("name"),
            MemberConditionViolation.RequiredNamePattern("n.*"),
            MemberConditionViolation.ForbiddenNamePattern("n.*"),
            MemberConditionViolation.ForbiddenCondition("description"),
        )
        assertSamplesCoverSealedLeaves(MemberConditionViolation::class.java, violations)

        assertDistinctResolvedMessages(violations.map { it to ArchUnitViolation.MemberConvention(rule, it) })
    }

    fun testEveryArchUnitViolationTypeResolvesItsMessage() {
        val violations = listOf(
            ArchUnitViolation.ForbiddenDependency(rule, "com.example.Target", "..p..", "import"),
            ArchUnitViolation.MissingClassNameSuffix(rule, "Suffix"),
            ArchUnitViolation.ForbiddenAnnotation(rule, "com.example.A"),
            ArchUnitViolation.MissingInterface(rule),
            ArchUnitViolation.MissingAssignableType(rule, "com.example.A"),
            ArchUnitViolation.ClassConvention(rule, ClassConditionViolation.MustBeEnum),
            ArchUnitViolation.ForbiddenFieldAccess(rule, ConditionExpr.AccessField("com.example.A", "field")),
            ArchUnitViolation.ForbiddenMethodCall(
                rule,
                ConditionExpr.CallMethod("com.example.A", "method", listOf("java.lang.String")),
            ),
            ArchUnitViolation.ForbiddenConstructorCall(
                rule,
                ConditionExpr.CallConstructor("com.example.A", listOf("java.lang.String")),
            ),
            ArchUnitViolation.MemberConvention(rule, MemberConditionViolation.MustBeStatic),
        )
        assertSamplesCoverSealedLeaves(ArchUnitViolation::class.java, violations)

        val genericOnly = ArchUnitLensBundle.message("inspection.problem.message", rule.ruleName)
        val withoutDetail = violations.filter { it.problemMessage() == genericOnly }.map { it.javaClass.simpleName }
        assertEquals(
            "Violation types that report only the generic rule message (no detail key); extend the bundle and " +
                "ArchUnitViolation.detailMessage() before adding a type here",
            listOf("MissingClassNameSuffix", "ForbiddenAnnotation", "MissingInterface", "MissingAssignableType"),
            withoutDetail,
        )
        violations.forEach { assertNoUnresolvedKey(it, it.problemMessage()) }
    }

    private fun assertDistinctResolvedMessages(violations: List<Pair<Any, ArchUnitViolation>>) {
        val detailLines = violations.associate { (detail, violation) ->
            val lines = violation.problemMessage().lines()
            assertTrue("No detail message for $detail: $lines", lines.size >= 2)
            assertNoUnresolvedKey(detail, lines[1])
            detail to lines[1]
        }
        val duplicates = detailLines.entries.groupBy({ it.value }, { it.key }).filterValues { it.size > 1 }
        assertTrue("Distinct violations share a message: $duplicates", duplicates.isEmpty())
    }

    private fun assertNoUnresolvedKey(subject: Any, message: String) {
        assertFalse("Blank message for $subject", message.isBlank())
        assertFalse("Unresolved bundle key in message for $subject: '$message'", message.contains("!inspection."))
    }
}
