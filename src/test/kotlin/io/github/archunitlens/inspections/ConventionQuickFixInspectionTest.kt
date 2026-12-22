package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.inspections.quickfix.AppendClassSuffixQuickFix
import io.github.archunitlens.inspections.quickfix.GoToArchRuleQuickFix
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.evaluator.ClassConditionViolation
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.unresolvedSourcePointer
import java.nio.file.Path

/**
 * Pins where convention rules report a forbidden annotation and which quick fixes their warnings offer: a warning is
 * reported on each annotation that carries the forbidden annotation, and a rename or removal is offered only when
 * applying it alone resolves the violation without failing another condition of the same rule.
 */
class ConventionQuickFixInspectionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addJdkStubs("java.lang.Deprecated")
        myFixture.enableInspections(ArchUnitLensInspection())
        myFixture.addFileToProject("com/example/fixes/Marker.java", "package com.example.fixes; public @interface Marker {}")
        myFixture.addFileToProject("com/example/fixes/Audit.java", "package com.example.fixes; public @interface Audit {}")
        myFixture.addFileToProject("com/example/fixes/Audited.java", "package com.example.fixes; @Audit public @interface Audited {}")
        myFixture.addFileToProject("com/example/fixes/Logged.java", "package com.example.fixes; @Audit public @interface Logged {}")
        myFixture.addFileToProject("src/test/java/com/example/ArchitectureRules.java", testData("archrules/conventionQuickFixes.java"))
        val discoveries = project.service<ArchRuleProjectService>().discoveries()
        assertEquals(discoveries.toString(), 9, discoveries.count { it.liveRule != null })
    }

    fun testForbiddenAnnotationIsReportedOnTheAnnotationAndRemovable() {
        assertEquals(
            listOf(Warning("@Marker", "unmarked", forbidden("com.example.fixes.Marker"), setOf(remove("Marker"), goTo("unmarked")))),
            warnings("Unmarked.java"),
        )
    }

    fun testRemovalIsNotOfferedWhenAnotherConditionRequiresAnAnnotation() {
        assertEquals(
            listOf(Warning("@Marker", "unmarked_but_audited", forbidden("com.example.fixes.Marker"), setOf(goTo("unmarked_but_audited")))),
            warnings("Audited.java"),
        )
    }

    fun testEveryAnnotationThatCarriesAForbiddenMetaAnnotationGetsItsOwnWarning() {
        val detail = ArchUnitLensBundle.message("inspection.problem.class.forbiddenMetaAnnotation", "com.example.fixes.Audit")
        assertEquals(
            listOf(
                Warning("@Audited", "not_audited", detail, setOf(remove("Audited"), goTo("not_audited"))),
                Warning("@Logged", "not_audited", detail, setOf(remove("Logged"), goTo("not_audited"))),
            ),
            warnings("Meta.java"),
        )
    }

    /** With another condition, removing one of two such annotations alone leaves the class in violation. */
    fun testCompoundRuleOffersRemovalOnlyForTheOnlyOffendingAnnotation() {
        val detail = ArchUnitLensBundle.message("inspection.problem.class.forbiddenMetaAnnotation", "com.example.fixes.Audit")
        assertEquals(
            listOf(
                Warning("@Audited", "not_audited_and_named", detail, setOf(goTo("not_audited_and_named"))),
                Warning("@Logged", "not_audited_and_named", detail, setOf(goTo("not_audited_and_named"))),
                Warning("@Audited", "not_audited_and_named", detail, setOf(remove("Audited"), goTo("not_audited_and_named"))),
            ),
            warnings("MetaAnd.java"),
        )
    }

    fun testMissingSuffixOffersTheRenameUnlessAnotherConditionReadsTheName() {
        val missingSuffix = ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Service")
        assertEquals(
            listOf(
                Warning("Payment", "service_interfaces", missingSuffix, setOf(append("Service"), goTo("service_interfaces"))),
                Warning("Payment", "service_interfaces", ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface"), setOf(goTo("service_interfaces"))),
            ),
            warnings("Suffix.java"),
        )
        assertEquals(
            listOf(
                Warning("Payment", "order_services", missingSuffix, setOf(goTo("order_services"))),
                Warning("Payment", "order_services", ArchUnitLensBundle.message("inspection.problem.class.missingPrefix", "Order"), setOf(goTo("order_services"))),
            ),
            warnings("Prefixed.java"),
        )
    }

    fun testNegativeMemberRuleWithOnlyAnAnnotationConditionIsReportedOnTheAnnotation() {
        val marked = warnings("Members.java")
        assertEquals(listOf("@Marker"), marked.map { it.text })
        assertEquals(listOf(setOf(remove("Marker"), goTo("no_marked_methods"))), marked.map { it.fixes })

        val compound = warnings("MemberOr.java")
        assertEquals(listOf("marked"), compound.map { it.text })
        assertEquals(listOf(setOf(goTo("no_marked_or_static_methods"))), compound.map { it.fixes })
    }

    /**
     * The second variable of `@Marker int first, second;` shares the modifier list of the first, which lies outside it: its
     * warning stays on its name with navigation only, so no element gets the warning twice. ArchUnit reports both fields.
     */
    fun testFieldThatSharesTheModifierListOfAnotherIsReportedOnItsName() {
        val detail = ArchUnitLensBundle.message("inspection.problem.member.forbiddenCondition", "beAnnotatedWith(com.example.fixes.Marker)")
        assertEquals(
            listOf(
                Warning("@Marker", "no_marked_fields", detail, setOf(remove("Marker"), goTo("no_marked_fields"))),
                Warning("second", "no_marked_fields", detail, setOf(goTo("no_marked_fields"))),
            ),
            warnings("Fields.java"),
        )
    }

    /**
     * A violation built without the reported annotation offers navigation only, and a suffix violation offers the rename
     * only when it states that the suffix can be appended.
     */
    fun testFixesOfAConventionViolationFollowTheFailedCondition() {
        val rule = ClassConventionRule(
            id = RuleId(null, RuleMemberKind.FIELD, "services"),
            predicate = PredicateExpr.All,
            condition = ConditionExpr.HaveSimpleNameEndingWith("Service", required = true),
            sourcePointer = unresolvedSourcePointer(),
        )
        val missingSuffix = ArchUnitViolation.ClassConvention(rule, ClassConditionViolation.MissingSuffix("Service"))
        assertEquals(
            listOf(AppendClassSuffixQuickFix::class.java, GoToArchRuleQuickFix::class.java),
            missingSuffix.copy(canAppendSuffix = true).quickFixes().map { it.javaClass },
        )
        assertEquals(listOf(GoToArchRuleQuickFix::class.java), missingSuffix.quickFixes().map { it.javaClass })
        listOf(
            ArchUnitViolation.ClassConvention(rule, ClassConditionViolation.ForbiddenAnnotation("com.example.A")),
            ArchUnitViolation.ClassConvention(rule, ClassConditionViolation.ForbiddenMetaAnnotation("com.example.A")),
            ArchUnitViolation.UndeclaredTarget(
                ArchUnitViolation.ClassConvention(rule, ClassConditionViolation.MissingSuffix("Service"), canAppendSuffix = true),
                ViolationTarget.PackageInfo("com.example"),
            ),
        ).forEach { violation ->
            assertEquals(violation.toString(), listOf(GoToArchRuleQuickFix::class.java), violation.quickFixes().map { it.javaClass })
        }
    }

    /** [fixes] are compared as a set because the platform may list quick fixes in another order than they were registered. */
    private data class Warning(val text: String, val rule: String, val detail: String, val fixes: Set<String>)

    /** The warnings of [fileName], in the order of the file, each with the names of its quick fixes. */
    private fun warnings(fileName: String): List<Warning> {
        myFixture.configureByText(fileName, testData("javaSources/conventionQuickFixes/$fileName"))
        return myFixture.checkedHighlighting()
            .archUnitLensWarnings()
            .sortedWith(compareBy({ it.startOffset }, { it.description }))
            .map { info ->
                val fixes = mutableListOf<String>()
                info.findRegisteredQuickFix { descriptor, _ ->
                    fixes += descriptor.action.text
                    null
                }
                Warning(
                    text = myFixture.file.text.substring(info.startOffset, info.endOffset),
                    rule = violatedRuleNames(info.description).orEmpty().joinToString(),
                    detail = violationLine(info.description).orEmpty(),
                    fixes = fixes.toSet(),
                )
            }
    }

    private fun forbidden(annotation: String) = ArchUnitLensBundle.message("inspection.problem.class.forbiddenAnnotation", annotation)

    private fun remove(annotation: String) = ArchUnitLensBundle.message("quickfix.removeAnnotation.name", annotation)

    private fun append(suffix: String) = ArchUnitLensBundle.message("quickfix.appendSuffix.name", suffix)

    private fun goTo(rule: String) = ArchUnitLensBundle.message("quickfix.goto.name", "ArchitectureRules.$rule")

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()
}
