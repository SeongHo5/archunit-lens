package io.github.archunitlens.rules

import com.intellij.openapi.components.service
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.inspections.ArchUnitLensInspection
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.ui.ArchUnitLensRuleOverviewFormatter
import io.github.archunitlens.ui.RuleOverviewItem
import io.github.archunitlens.ui.hint
import io.github.archunitlens.ui.label
import java.nio.file.Path

/**
 * Every `@ArchTest` field and method that ArchUnit runs is discovered, and the shapes that ArchUnit Lens does not
 * evaluate are listed with a reason that names the shape, without ever becoming a live rule (#173).
 */
class ArchTestDeclarationDiscoveryTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        STUBS.forEach { (path, source) -> myFixture.addFileToProject("src/test/java/$path", source) }
        myFixture.addFileToProject("src/test/java/com/example/rules/LibraryRules.java", testData("LibraryRules.java"))
    }

    fun testEveryDeclarationShapeIsDiscoveredWithItsOwnReason() {
        addArchTestAnnotation()
        addRules("DeclarationShapeRules.java")
        val service = project.service<ArchRuleProjectService>()

        val reasons = service.discoveries().associate { it.ruleName to it.declarationShape() }

        assertEquals(
            mapOf(
                "library_rule" to null,
                "live_rule" to null,
                "reference_initializer" to UnsupportedDeclarationShape.REFERENCE_INITIALIZER,
                "not_final" to UnsupportedDeclarationShape.NOT_FINAL,
                "not_static" to UnsupportedDeclarationShape.NOT_STATIC,
                "arch_rule_subtype" to UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE,
                "rule_library" to UnsupportedDeclarationShape.RULE_LIBRARY_INCLUSION,
                "method_rule" to UnsupportedDeclarationShape.ARCH_TEST_METHOD,
                "cast_initializer" to UnsupportedDeclarationShape.WRAPPED_INITIALIZER,
                "conditional_initializer" to UnsupportedDeclarationShape.WRAPPED_INITIALIZER,
                "no_initializer" to UnsupportedDeclarationShape.NO_INITIALIZER,
                "not_an_arch_rule_type" to UnsupportedDeclarationShape.NOT_AN_ARCH_RULE_TYPE,
                "other_initializer" to UnsupportedDeclarationShape.OTHER_INITIALIZER,
            ),
            reasons,
        )
        assertEquals(setOf("library_rule", "live_rule"), service.discoveries().filter { it.liveRule != null }.map { it.ruleName }.toSet())
        val metrics = service.scanMetrics()
        assertEquals(13, metrics.archRuleSources)
        assertEquals(2, metrics.supportedRules)
        assertEquals(11, metrics.unsupportedRules)
    }

    fun testShapesOfAReadableChainKeepItsMetadataAndOthersShowNoChain() {
        addArchTestAnnotation()
        addRules("DeclarationShapeRules.java")
        val discoveries = project.service<ArchRuleProjectService>().discoveries().associateBy { it.ruleName }

        listOf("not_final", "not_static", "arch_rule_subtype", "not_an_arch_rule_type").forEach { name ->
            val descriptor = discoveries.getValue(name).descriptor
            assertEquals(name, SubjectKind.Classes, descriptor.subject)
            assertEquals(name, "haveSimpleNameEndingWith", (descriptor.condition as ConditionExpr.Leaf).condition)
        }
        listOf("reference_initializer", "rule_library", "method_rule", "cast_initializer", "no_initializer", "other_initializer").forEach { name ->
            assertEquals(name, SubjectKind.NotDetermined, discoveries.getValue(name).descriptor.subject)
        }
    }

    fun testDeclarationWithSeveralShapesIsReportedWithTheFirstShapeInDeclarationOrder() {
        assertEquals(
            listOf(
                UnsupportedDeclarationShape.ARCH_TEST_METHOD,
                UnsupportedDeclarationShape.RULE_LIBRARY_INCLUSION,
                UnsupportedDeclarationShape.UNRESOLVED_RULE_LIBRARY_INCLUSION,
                UnsupportedDeclarationShape.NOT_AN_ARCH_RULE_TYPE,
                UnsupportedDeclarationShape.NOT_STATIC,
                UnsupportedDeclarationShape.NOT_FINAL,
                UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE,
                UnsupportedDeclarationShape.SHARED_ARCHITECTURE,
                UnsupportedDeclarationShape.NO_INITIALIZER,
                UnsupportedDeclarationShape.WRAPPED_INITIALIZER,
                UnsupportedDeclarationShape.REFERENCE_INITIALIZER,
                UnsupportedDeclarationShape.OTHER_INITIALIZER,
            ),
            UnsupportedDeclarationShape.entries,
        )
        addArchTestAnnotation()
        addRules("SeveralShapesRules.java")

        val reasons = project.service<ArchRuleProjectService>().discoveries()
            .filter { it.ruleName != "library_rule" }
            .associate { it.ruleName to it.declarationShape() }

        assertEquals(
            mapOf(
                // An instance ArchTests field: also not static and not final.
                "instance_library" to UnsupportedDeclarationShape.RULE_LIBRARY_INCLUSION,
                // Also not static, not final, and without an initializer.
                "instance_string" to UnsupportedDeclarationShape.NOT_AN_ARCH_RULE_TYPE,
                // Also not final, with a reference initializer.
                "instance_reference" to UnsupportedDeclarationShape.NOT_STATIC,
                // Also not final, a subtype of ArchRule, and a cast initializer.
                "instance_wrapped_subtype" to UnsupportedDeclarationShape.NOT_STATIC,
                // Also without an initializer.
                "mutable_without_initializer" to UnsupportedDeclarationShape.NOT_FINAL,
                // Also with a reference initializer.
                "subtype_reference" to UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE,
            ),
            reasons,
        )
    }

    fun testUnsupportedDeclarationsNeverReachLiveRulesOrEditorWarnings() {
        addArchTestAnnotation()
        addRules("DeclarationShapeRules.java")
        myFixture.enableInspections(ArchUnitLensInspection())
        myFixture.configureByText(
            "OrderHandler.java",
            "package com.example.service;\n\npublic class <caret>OrderHandler {\n}\n",
        )
        val service = project.service<ArchRuleProjectService>()

        assertEquals(listOf("live_rule"), service.rulesForPackage("com.example.service").map { it.ruleName })
        assertEquals(12, service.discoveriesForPackage("com.example.service").size)
        // Positive control: the live rule with the same selector and condition warns exactly once.
        val ruleNames = service.discoveries().map { it.ruleName }
        val warnings = myFixture.checkedHighlighting().filter { info -> ruleNames.any { info.description?.contains(it) == true } }
        assertEquals(warnings.map { it.description }.toString(), 1, warnings.size)
        assertTrue(warnings.single().description.orEmpty().contains("live_rule"))
    }

    fun testRuleLibraryInclusionIsDiscoveredInAFileThatNeverMentionsArchRule() {
        addArchTestAnnotation()
        val including = addRules("IncludingRules.java")
        assertFalse(including.text.contains("ArchRule"))

        val discoveries = project.service<ArchRuleProjectService>().discoveries()

        assertEquals(
            mapOf(
                "library_rule" to null,
                "included" to UnsupportedDeclarationShape.RULE_LIBRARY_INCLUSION,
                "unresolved" to UnsupportedDeclarationShape.UNRESOLVED_RULE_LIBRARY_INCLUSION,
            ),
            discoveries.associate { it.ruleName to it.declarationShape() },
        )
    }

    fun testArchIgnoreExcludesMethodsAndFieldsAndTheMembersOfIgnoredClasses() {
        addArchTestAnnotation()
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/junit/ArchIgnore.java",
            "package com.tngtech.archunit.junit; public @interface ArchIgnore { String reason() default \"\"; }",
        )
        addRules("IgnoredMemberRules.java")

        val discoveries = project.service<ArchRuleProjectService>().discoveries()

        assertEquals(
            mapOf("library_rule" to null, "active_method" to UnsupportedDeclarationShape.ARCH_TEST_METHOD),
            discoveries.associate { it.ruleName to it.declarationShape() },
        )
    }

    fun testArchIgnoredMembersAreCountedWhetherTheMemberOrEveryRunningClassIgnoresThem() {
        addArchTestAnnotation()
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/junit/ArchIgnore.java",
            "package com.tngtech.archunit.junit; public @interface ArchIgnore { String reason() default \"\"; }",
        )
        addRules("IgnoredMemberRules.java")
        val service = project.service<ArchRuleProjectService>()

        service.discoveries()

        // Two members carry @ArchIgnore themselves and two belong to an ignored class that nothing else runs.
        // The listed rules are the positive control: library_rule and active_method are not counted as ignored.
        val metrics = service.scanMetrics()
        assertEquals(4, metrics.archIgnoredMembers)
        assertEquals(2, metrics.archRuleSources)
        assertEquals(0, metrics.unresolvedAnnotationMembers)
    }

    fun testAnnotationThatDoesNotResolveToArchUnitAddsOnlyEvaluableFieldsAsBefore() {
        addRules("DeclarationShapeRules.java")
        val service = project.service<ArchRuleProjectService>()

        // Positive control: the evaluable fields are read from the written annotation name, as before.
        assertEquals(setOf("library_rule", "live_rule"), service.discoveries().map { it.ruleName }.toSet())
        assertTrue(service.discoveries().all { it.liveRule != null })
        assertEquals(2, service.scanMetrics().archRuleSources)
        // The members that the annotation would have listed are counted instead, one per member.
        assertEquals(11, service.scanMetrics().unresolvedAnnotationMembers)
        assertEquals(0, service.scanMetrics().archIgnoredMembers)

        addArchTestAnnotation()

        assertEquals(13, service.discoveries().size)
        assertEquals(0, service.scanMetrics().unresolvedAnnotationMembers)
        assertEquals(13, service.scanMetrics().archRuleSources)
    }

    fun testOverviewListsTheShapesThatWereMissingWithTheirReasonAndHint() {
        addArchTestAnnotation()
        addRules("DeclarationShapeRules.java")
        val discoveries = project.service<ArchRuleProjectService>().discoveries()
        val text = ArchUnitLensRuleOverviewFormatter.render(
            discoveries.map { RuleOverviewItem(it, "DeclarationShapeRules.java") },
            project.service<ArchRuleProjectService>().scanMetrics(),
        )

        mapOf(
            "reference_initializer" to UnsupportedDeclarationShape.REFERENCE_INITIALIZER,
            "not_final" to UnsupportedDeclarationShape.NOT_FINAL,
            "not_static" to UnsupportedDeclarationShape.NOT_STATIC,
        ).forEach { (name, shape) ->
            val reason = UnsupportedReason.UnsupportedDeclaration(shape)
            val details = ArchUnitLensRuleOverviewFormatter.renderDetails(
                RuleOverviewItem(discoveries.single { it.ruleName == name }, "DeclarationShapeRules.java"),
                currentPackage = null,
            )
            assertTrue(details, details.contains(ArchUnitLensBundle.message("overview.status.unsupported", reason.label())))
            assertTrue(details, details.contains(ArchUnitLensBundle.message("overview.hint", reason.hint().orEmpty())))
            assertTrue(text, text.contains(ArchUnitLensBundle.message("overview.group.unsupported", reason.label())))
            assertTrue(text, text.lines().any { it.endsWith(". DeclarationShapeRules.$name") })
        }
        val methodDetails = ArchUnitLensRuleOverviewFormatter.renderDetails(
            RuleOverviewItem(discoveries.single { it.ruleName == "method_rule" }, "DeclarationShapeRules.java"),
            currentPackage = null,
        )
        assertTrue(methodDetails, methodDetails.contains(ArchUnitLensBundle.message("overview.subject", ArchUnitLensBundle.message("overview.subject.notDetermined"))))
        assertFalse(methodDetails, methodDetails.contains(ArchUnitLensBundle.message("overview.polarity", "").trim()))
        assertFalse(methodDetails, methodDetails.contains(ArchUnitLensBundle.message("overview.predicate", "").trim()))
        // Positive control: a rule with a call chain shows its polarity and predicate.
        val liveDetails = ArchUnitLensRuleOverviewFormatter.renderDetails(
            RuleOverviewItem(discoveries.single { it.ruleName == "live_rule" }, "DeclarationShapeRules.java"),
            currentPackage = null,
        )
        assertTrue(liveDetails, liveDetails.contains(ArchUnitLensBundle.message("overview.polarity", "").trim()))
        assertFalse(liveDetails, liveDetails.contains(ArchUnitLensBundle.message("overview.hint", "").trim()))
    }

    private fun addArchTestAnnotation() {
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/junit/ArchTest.java",
            "package com.tngtech.archunit.junit; public @interface ArchTest {}",
        )
    }

    private fun addRules(fileName: String) = myFixture.addFileToProject("src/test/java/com/example/rules/$fileName", testData(fileName))

    private fun DiscoveredArchRule.declarationShape(): UnsupportedDeclarationShape? = when (val status = descriptor.supportStatus) {
        SupportStatus.Supported -> null
        is SupportStatus.Unsupported -> (status.reason as? UnsupportedReason.UnsupportedDeclaration)?.shape
            ?: error("$ruleName has an unexpected reason ${status.reason}")
    }

    private fun testData(fileName: String): String = Path.of("src/test/testData/declarationShapes", fileName).toFile().readText()

    private companion object {
        val STUBS = mapOf(
            "com/tngtech/archunit/junit/ArchTests.java" to
                "package com.tngtech.archunit.junit; public final class ArchTests { public static ArchTests in(Class<?> c) { return null; } }",
            "com/tngtech/archunit/core/domain/JavaClasses.java" to
                "package com.tngtech.archunit.core.domain; public final class JavaClasses {}",
            "com/tngtech/archunit/lang/syntax/elements/ClassesShouldConjunction.java" to
                "package com.tngtech.archunit.lang.syntax.elements; public interface ClassesShouldConjunction extends com.tngtech.archunit.lang.ArchRule {}",
            "com/tngtech/archunit/library/GeneralCodingRules.java" to
                "package com.tngtech.archunit.library; public final class GeneralCodingRules { " +
                "public static final com.tngtech.archunit.lang.ArchRule NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS = null; }",
        )
    }
}
