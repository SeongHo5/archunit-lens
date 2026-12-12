package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.LocalQuickFix
import com.intellij.codeInspection.ProblemDescriptorUtil
import com.intellij.codeInspection.ProblemHighlightType
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.assertSamplesCoverSealedLeaves
import io.github.archunitlens.inspections.quickfix.GoToArchRuleQuickFix
import io.github.archunitlens.rules.ClassModifier
import io.github.archunitlens.rules.ClassNameSuffixRule
import io.github.archunitlens.rules.ClassPosition
import io.github.archunitlens.rules.ClassVisibility
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.LiveArchRule
import io.github.archunitlens.rules.evaluator.ClassConditionViolation
import io.github.archunitlens.rules.evaluator.DependencyCategory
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

    private val renderTarget by lazy { myFixture.configureByText("Rendered.java", "class Rendered {}") }

    fun testEveryClassConditionViolationHasADistinctResolvedMessage() {
        val violations = listOf(
            ClassConditionViolation.MissingAnnotation("com.example.A"),
            ClassConditionViolation.ForbiddenAnnotation("com.example.A"),
            ClassConditionViolation.OutsidePackages(listOf("..p..")),
            ClassConditionViolation.InsidePackages(listOf("..p..")),
            ClassConditionViolation.MissingSuffix("Suffix"),
            ClassConditionViolation.ForbiddenSuffix("Suffix"),
            ClassConditionViolation.MissingSimpleName("Name"),
            ClassConditionViolation.ForbiddenSimpleName("Name"),
            ClassConditionViolation.MissingPrefix("Prefix"),
            ClassConditionViolation.ForbiddenPrefix("Prefix"),
            ClassConditionViolation.MissingInfix("Infix"),
            ClassConditionViolation.ForbiddenInfix("Infix"),
            ClassConditionViolation.MissingFullyQualifiedName("a.B"),
            ClassConditionViolation.ForbiddenFullyQualifiedName("a.B"),
            ClassConditionViolation.MissingNamePattern(".*B"),
            ClassConditionViolation.ForbiddenNamePattern(".*B"),
            ClassConditionViolation.MissingPosition(ClassPosition.TOP_LEVEL),
            ClassConditionViolation.ForbiddenPosition(ClassPosition.TOP_LEVEL),
            ClassConditionViolation.MissingPosition(ClassPosition.NESTED),
            ClassConditionViolation.ForbiddenPosition(ClassPosition.NESTED),
            ClassConditionViolation.MissingPosition(ClassPosition.MEMBER),
            ClassConditionViolation.ForbiddenPosition(ClassPosition.MEMBER),
            ClassConditionViolation.MissingPosition(ClassPosition.INNER),
            ClassConditionViolation.ForbiddenPosition(ClassPosition.INNER),
            ClassConditionViolation.MissingPosition(ClassPosition.ANONYMOUS),
            ClassConditionViolation.ForbiddenPosition(ClassPosition.ANONYMOUS),
            ClassConditionViolation.MissingPosition(ClassPosition.LOCAL),
            ClassConditionViolation.ForbiddenPosition(ClassPosition.LOCAL),
            ClassConditionViolation.MissingVisibility(ClassVisibility.PUBLIC),
            ClassConditionViolation.ForbiddenVisibility(ClassVisibility.PUBLIC),
            ClassConditionViolation.MissingVisibility(ClassVisibility.PROTECTED),
            ClassConditionViolation.ForbiddenVisibility(ClassVisibility.PROTECTED),
            ClassConditionViolation.MissingVisibility(ClassVisibility.PACKAGE_PRIVATE),
            ClassConditionViolation.ForbiddenVisibility(ClassVisibility.PACKAGE_PRIVATE),
            ClassConditionViolation.MissingVisibility(ClassVisibility.PRIVATE),
            ClassConditionViolation.ForbiddenVisibility(ClassVisibility.PRIVATE),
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
            ClassConditionViolation.ForbiddenAssignableType("com.example.A"),
            ClassConditionViolation.MissingAssignableFrom("com.example.A"),
            ClassConditionViolation.ForbiddenAssignableFrom("com.example.A"),
            ClassConditionViolation.MissingImplementation("com.example.A"),
            ClassConditionViolation.ForbiddenImplementation("com.example.A"),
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

    fun testEveryDependencyCategoryHasADistinctResolvedMessage() {
        assertDistinctResolvedMessages(
            DependencyCategory.entries.map { it to ArchUnitViolation.ForbiddenDependency(rule, "com.example.Target", "..p..", it) },
        )
    }

    fun testEveryArchUnitViolationTypeResolvesItsMessage() {
        val violations = listOf(
            ArchUnitViolation.ForbiddenDependency(rule, "com.example.Target", "..p..", DependencyCategory.METHOD_CALL),
            ArchUnitViolation.MissingClassNameSuffix(rule, "Suffix"),
            ArchUnitViolation.ForbiddenAnnotation(rule, "com.example.A", ForbiddenAnnotationKind.CLASS_ANNOTATION, "com.example.A"),
            ArchUnitViolation.ForbiddenAnnotation(rule, "com.example.A", ForbiddenAnnotationKind.CLASS_META_ANNOTATION, "com.example.Meta"),
            ArchUnitViolation.ForbiddenAnnotation(rule, "com.example.A", ForbiddenAnnotationKind.METHOD_META_ANNOTATION, "com.example.Meta"),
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
            ArchUnitViolation.UndeclaredTarget(
                ArchUnitViolation.MissingClassNameSuffix(rule, "Suffix"),
                ViolationTarget.AnonymousClass("Runnable", "com.example.A"),
            ),
        )
        assertSamplesCoverSealedLeaves(ArchUnitViolation::class.java, violations)
        assertEquals(
            ForbiddenAnnotationKind.entries.toSet(),
            violations.filterIsInstance<ArchUnitViolation.ForbiddenAnnotation>().map { it.kind }.toSet(),
        )

        violations.forEach { violation ->
            val lines = violation.renderedMessage().lines()
            assertEquals("Rule line for $violation", ArchUnitLensBundle.message("inspection.problem.message", rule.ruleName), lines[0])
            // An undeclared target adds one line that names the target after the wrapped detail.
            val expectedLines = if (violation is ArchUnitViolation.UndeclaredTarget) 3 else 2
            assertEquals("Detail lines for $violation: $lines", expectedLines, lines.size)
            lines.drop(1).forEach { assertNoUnresolvedKey(violation, it) }
        }
    }

    fun testExactHandlerViolationsNameTheirRequirement() {
        val expectedDetails = listOf(
            ArchUnitViolation.MissingClassNameSuffix(rule, "Controller") to
                ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Controller"),
            ArchUnitViolation.MissingInterface(rule) to ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface"),
            ArchUnitViolation.MissingAssignableType(rule, "com.example.QueryMapper") to
                ArchUnitLensBundle.message("inspection.problem.class.assignableTo", "com.example.QueryMapper"),
            ArchUnitViolation.ForbiddenAnnotation(
                rule,
                "com.example.Service",
                ForbiddenAnnotationKind.CLASS_ANNOTATION,
                "com.example.Service",
            ) to ArchUnitLensBundle.message("inspection.problem.class.forbiddenAnnotation", "com.example.Service"),
            ArchUnitViolation.ForbiddenAnnotation(
                rule,
                "com.example.Transactional",
                ForbiddenAnnotationKind.CLASS_META_ANNOTATION,
                "com.example.Proxy",
            ) to ArchUnitLensBundle.message("inspection.problem.class.forbiddenMetaAnnotation", "com.example.Proxy"),
            ArchUnitViolation.ForbiddenAnnotation(
                rule,
                "com.example.Transactional",
                ForbiddenAnnotationKind.METHOD_META_ANNOTATION,
                "com.example.Proxy",
            ) to ArchUnitLensBundle.message("inspection.problem.member.forbiddenMetaAnnotation", "com.example.Proxy"),
        )

        expectedDetails.forEach { (violation, detail) ->
            assertEquals(
                violation.toString(),
                listOf(ArchUnitLensBundle.message("inspection.problem.message", rule.ruleName), detail),
                violation.renderedMessage().lines(),
            )
        }
        assertEquals(
            "Each forbidden-annotation kind needs its own detail",
            3,
            expectedDetails.filter { it.first is ArchUnitViolation.ForbiddenAnnotation }.map { it.second }.distinct().size,
        )
    }

    fun testEveryViolationTargetAddsADistinctResolvedLineAfterTheWrappedDetail() {
        val targets = listOf(
            ViolationTarget.AnonymousClass("Runnable", "com.example.A"),
            ViolationTarget.PackageInfo("com.example"),
            ViolationTarget.ImplicitMember("values()"),
        )
        assertSamplesCoverSealedLeaves(ViolationTarget::class.java, targets)

        val wrapped = ArchUnitViolation.MemberConvention(rule, MemberConditionViolation.MustBePrivate)
        val targetLines = targets.associateWith { target ->
            val lines = ArchUnitViolation.UndeclaredTarget(wrapped, target).renderedMessage().lines()
            assertEquals(wrapped.renderedMessage().lines(), lines.dropLast(1))
            assertNoUnresolvedKey(target, lines.last())
            lines.last()
        }
        assertEquals("Distinct targets share a message: $targetLines", targets.size, targetLines.values.toSet().size)
        assertTrue(ArchUnitViolation.UndeclaredTarget(wrapped, targets.first()).quickFixes().all { it is GoToArchRuleQuickFix })
    }

    private fun assertDistinctResolvedMessages(violations: List<Pair<Any, ArchUnitViolation>>) {
        val detailLines = violations.associate { (detail, violation) ->
            val lines = violation.renderedMessage().lines()
            assertTrue("No detail message for $detail: $lines", lines.size >= 2)
            assertNoUnresolvedKey(detail, lines[1])
            detail to lines[1]
        }
        val duplicates = detailLines.entries.groupBy({ it.value }, { it.key }).filterValues { it.size > 1 }
        assertTrue("Distinct violations share a message: $duplicates", duplicates.isEmpty())
    }

    /** Message as the platform displays it, so samples with template markers are compared by what users see. */
    private fun ArchUnitViolation.renderedMessage(): String {
        val element = renderTarget
        val descriptor = InspectionManager.getInstance(project).createProblemDescriptor(
            element,
            problemMessage(),
            null as LocalQuickFix?,
            ProblemHighlightType.GENERIC_ERROR_OR_WARNING,
            true,
        )
        return ProblemDescriptorUtil.renderDescriptionMessage(descriptor, element)
    }

    private fun assertNoUnresolvedKey(subject: Any, message: String) {
        assertFalse("Blank message for $subject", message.isBlank())
        assertFalse("Unresolved bundle key in message for $subject: '$message'", message.contains("!inspection."))
    }
}
