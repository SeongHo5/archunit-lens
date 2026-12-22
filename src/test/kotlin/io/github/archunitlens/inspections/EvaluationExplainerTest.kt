package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiManager
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.addArchUnitPredefinedRuleDeclarations
import io.github.archunitlens.rules.evaluator.EvaluationTrace
import io.github.archunitlens.rules.evaluator.codeOrigin
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.ui.EvaluationExplanationFormatter
import java.nio.file.Path

/**
 * "Explain ArchUnit rule evaluation" (#181): each step of a rule on a class, with its verdict and reason, and what the
 * inspection does with it. Every fixture class that gets no warning from a rule has a class in the same fixture that
 * gets a warning from it, asserted in the same test.
 */
class EvaluationExplainerTest : BasePlatformTestCase() {
    private val targets = LinkedHashMap<String, VirtualFile>()

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addJdkStubs("java.lang.String", "java.lang.System", "java.io.PrintStream")
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/junit/ArchTest.java",
            "package com.tngtech.archunit.junit; public @interface ArchTest {}",
        )
        myFixture.enableInspections(ArchUnitLensInspection())
        add("src/test/java/com/example/rules/ArchitectureRules.java", "ArchitectureRules.java")
        add("src/test/java/com/example/rules/UnconfirmedRules.java", "UnconfirmedRules.java")
        add("src/test/java/com/other/rules/OtherRules.java", "OtherRules.java")
        add("src/main/java/com/example/app/Service.java", "Service.java")
        add("src/main/java/com/example/app/Base.java", "Base.java")
        add("src/main/java/com/example/legacy/Legacy.java", "Legacy.java")
        listOf("OrderManager", "OrderHelper", "OrderWidget", "OrderEntity", "CustomerEntity", "OrderFacade", "OrderLoader", "OrderReport").forEach { name ->
            targets[name] = add("src/main/java/com/example/order/$name.java", "$name.java")
        }
    }

    fun testConditionViolationShowsTheViolatedLeafAndTheWarning() {
        assertEquals(
            listOf(
                "ArchitectureRules.services_end_with_Service",
                "  scope packages=com.example ✔ includes com.example.order",
                "  that areAnnotatedWith(com.example.app.Service) ✔",
                "  should haveSimpleNameEndingWith(Service) ✘ OrderManager",
                "  → violated: warning with 1 violation(s)",
            ),
            ruleBlock("OrderManager", "ArchitectureRules.services_end_with_Service"),
        )
        assertTrue("services_end_with_Service" in warnedRules("OrderManager"))
    }

    fun testSelectorMismatchShowsTheFalseSelector() {
        assertEquals(
            listOf(
                "ArchitectureRules.services_end_with_Service",
                "  scope packages=com.example ✔ includes com.example.order",
                "  that areAnnotatedWith(com.example.app.Service) ✘",
                "  → not selected: no warning",
            ),
            ruleBlock("OrderHelper", "ArchitectureRules.services_end_with_Service"),
        )
        assertFalse("services_end_with_Service" in warnedRules("OrderHelper"))
        assertTrue("services_end_with_Service" in warnedRules("OrderManager"))
    }

    /** An annotation that does not resolve leaves the selector undecided; a hierarchy that does not, the condition. */
    fun testResolveFailureWithholdsTheVerdict() {
        assertEquals(
            listOf(
                "ArchitectureRules.services_end_with_Service",
                "  scope packages=com.example ✔ includes com.example.order",
                "  that areAnnotatedWith(com.example.app.Service) ? an annotation does not resolve or its retention is unknown",
                "  → verdict withheld because the selector is undecided: no warning",
            ),
            ruleBlock("OrderWidget", "ArchitectureRules.services_end_with_Service"),
        )
        assertEquals(
            listOf(
                "ArchitectureRules.entities_extend_Base",
                "  scope packages=com.example ✔ includes com.example.order",
                "  that haveSimpleNameEndingWith(Entity) ✔ OrderEntity",
                "  should beAssignableTo(com.example.app.Base) ? the type or a supertype in the hierarchy does not resolve",
                "  → verdict withheld because the condition is undecided: no warning",
            ),
            ruleBlock("OrderEntity", "ArchitectureRules.entities_extend_Base"),
        )
        assertEquals(
            listOf(
                "ArchitectureRules.entities_extend_Base",
                "  scope packages=com.example ✔ includes com.example.order",
                "  that haveSimpleNameEndingWith(Entity) ✔ CustomerEntity",
                "  should beAssignableTo(com.example.app.Base) ✘",
                "  → violated: warning with 1 violation(s)",
            ),
            ruleBlock("CustomerEntity", "ArchitectureRules.entities_extend_Base"),
        )
        assertFalse("services_end_with_Service" in warnedRules("OrderWidget"))
        assertFalse("entities_extend_Base" in warnedRules("OrderEntity"))
        assertTrue("entities_extend_Base" in warnedRules("CustomerEntity"))
    }

    /** Rules that the inspection does not evaluate in the file are listed with the reason. */
    fun testSkippedRulesShowTheirReason() {
        val skipped = skippedLines("OrderHelper")
        assertTrue(skipped.toString(), "OtherRules.other_classes_are_interfaces → out of scope: packages=com.other does not include com.example.order" in skipped)
        assertTrue(skipped.toString(), "UnconfirmedRules.classes_are_interfaces → execution path unconfirmed: no test class with @AnalyzeClasses that the plugin finds runs the rule" in skipped)
        assertTrue(skipped.toString(), "ArchitectureRules.web_classes_are_public → not selected: resideInPackages(..web..) selects no class of com.example.order" in skipped)
        assertTrue(skipped.toString(), skipped.any { it.startsWith("ArchitectureRules.method_rule() → not evaluated: ") })
        assertTrue("services_end_with_Service" in warnedRules("OrderManager"))
    }

    fun testRuleFamilyTurnedOffIsListedAsSkipped() {
        val state = service<ArchUnitLensSettings>().state
        val original = state.dependencyRulesEnabled
        try {
            state.dependencyRulesEnabled = false
            assertTrue(
                "ArchitectureRules.order_must_not_call_legacy → rule family turned off in Settings | Tools | ArchUnit Lens" in skippedLines("OrderManager"),
            )
            assertFalse("order_must_not_call_legacy" in warnedRules("OrderManager"))
        } finally {
            state.dependencyRulesEnabled = original
        }
        assertTrue("order_must_not_call_legacy" in warnedRules("OrderManager"))
    }

    /**
     * Code access and dependency rules are judged per access by the inspection visitor itself; the explanation counts its
     * warnings in the own code of the class, so the access in the nested class is not counted for `OrderManager`.
     */
    fun testCodeAccessAndDependencyRulesShowTheWarningsOfTheInspection() {
        assertEquals(
            listOf(
                "ArchitectureRules.order_must_not_call_legacy",
                "  scope packages=com.example ✔ includes com.example.order",
                "  that resideInPackages(..order..) ✔ com.example.order",
                "  should callMethod(com.example.legacy.Legacy.call()) judged per access, not per class",
                "  → warnings on accesses in the own code of this class: 2 shown, 0 suppressed",
            ),
            ruleBlock("OrderManager", "ArchitectureRules.order_must_not_call_legacy"),
        )
        val dependencyBlock = ruleBlock("OrderManager", "ArchitectureRules.order_must_not_depend_on_legacy")
        val ownDependencyWarnings = ownCodeWarnings("OrderManager", "order_must_not_depend_on_legacy")
        assertTrue("The fixture has dependencies to count", ownDependencyWarnings > 0)
        assertEquals(
            listOf(
                "ArchitectureRules.order_must_not_depend_on_legacy",
                "  scope packages=com.example ✔ includes com.example.order",
                "  that resideInPackages(..order..) ✔ com.example.order",
                "  should dependOnClassesThat(resideInPackages(..legacy..)) judged per dependency, not per class",
                "  → warnings on dependencies in this class: $ownDependencyWarnings shown, 0 suppressed",
            ),
            dependencyBlock,
        )
        assertEquals(2, ownCodeWarnings("OrderManager", "order_must_not_call_legacy"))
    }

    /** Issue #167: the step of an `only` rule tells that a dependency violates it by not matching the target. */
    fun testOnlyRuleShowsThatEachDependencyThatDoesNotMatchIsAViolation() {
        assertEquals(3, ownCodeWarnings("OrderManager", "order_must_only_access_order_and_java"))
        assertEquals(
            listOf(
                "ArchitectureRules.order_must_only_access_order_and_java",
                "  scope packages=com.example ✔ includes com.example.order",
                "  that resideInPackages(..order..) ✔ com.example.order",
                "  should onlyAccessClassesThat(resideInPackages(..order.., java..)) judged per dependency, not per class: " +
                    "each one that does not match is a violation",
                "  → warnings on dependencies in this class: 3 shown, 0 suppressed",
            ),
            ruleBlock("OrderManager", "ArchitectureRules.order_must_only_access_order_and_java"),
        )
    }

    /** A predefined rule of ArchUnit is named below the field that is assigned it, above the rule that it stands for. */
    fun testPredefinedRuleShowsTheConstantAndTheRuleItStandsFor() {
        myFixture.addArchUnitPredefinedRuleDeclarations()
        add("src/test/java/com/example/rules/PredefinedRules.java", "PredefinedRules.java")
        myFixture.addFileToProject("src/main/java/org/joda/time/DateTime.java", "package org.joda.time; public class DateTime {}")
        targets["OrderCalendar"] = add("src/main/java/com/example/order/OrderCalendar.java", "OrderCalendar.java")

        assertEquals(1, ownCodeWarnings("OrderCalendar", "no_jodatime"))
        assertEquals(
            listOf(
                "PredefinedRules.no_jodatime",
                "  predefined rule com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_JODATIME",
                "  scope packages=com.example ✔ includes com.example.order",
                "  that all ✔",
                "  should dependOnClassesThat(resideInPackages(org.joda.time)) judged per dependency, not per class",
                "  → warnings on dependencies in this class: 1 shown, 0 suppressed",
            ),
            ruleBlock("OrderCalendar", "PredefinedRules.no_jodatime"),
        )
        val skipped = skippedLines("OrderCalendar")
        val upperPackages = skipped.indexOfFirst { it.startsWith("PredefinedRules.no_upper_packages") }
        assertTrue(skipped.toString(), upperPackages >= 0)
        assertEquals("predefined rule com.tngtech.archunit.library.DependencyRules.NO_CLASSES_SHOULD_DEPEND_UPPER_PACKAGES", skipped[upperPackages + 1])
    }

    fun testMemberRuleShowsEachMember() {
        assertEquals(
            listOf(
                "ArchitectureRules.order_fields_are_not_final",
                "  subject fields",
                "  scope packages=com.example ✔ includes com.example.order",
                "  count",
                "    that areDeclaredInClassesThat(resideInPackages(..order..)) ✔",
                "               resideInPackages(..order..) ✔ com.example.order",
                "    should not beFinal ✘",
                "    → satisfied: no warning",
                "  total",
                "    that areDeclaredInClassesThat(resideInPackages(..order..)) ✔",
                "               resideInPackages(..order..) ✔ com.example.order",
                "    should not beFinal ✔",
                "    → violated: warning with 1 violation(s)",
            ),
            ruleBlock("OrderManager", "ArchitectureRules.order_fields_are_not_final"),
        )
        assertTrue("order_fields_are_not_final" in warnedRules("OrderManager"))
    }

    /** A code unit rule judges the static initializer of the class, and a member rule does not. */
    fun testCodeUnitAndMemberRulesShowTheirMembers() {
        val declaringClass = listOf(
            "    that areDeclaredInClassesThat(haveSimpleNameEndingWith(Loader)) ✔",
            "               haveSimpleNameEndingWith(Loader) ✔ OrderLoader",
        )
        val scope = "  scope packages=com.example ✔ includes com.example.order"
        val warned = "    → violated: warning with 1 violation(s)"
        assertEquals(
            listOf("ArchitectureRules.loader_code_units_are_public", "  subject code units", scope) +
                listOf("  load()") + declaringClass + listOf("    should bePublic ✔", "    → satisfied: no warning") +
                listOf("  OrderLoader() (implicit)") + declaringClass + listOf("    should bePublic ✘", warned) +
                listOf("  <clinit>() (implicit)") + declaringClass + listOf("    should bePublic ✘", warned),
            ruleBlock("OrderLoader", "ArchitectureRules.loader_code_units_are_public"),
        )
        assertEquals(
            listOf("ArchitectureRules.no_loader_member_is_named_load", "  subject members", scope) +
                listOf("  load") + declaringClass + listOf("    should not haveName(load) ✔ load", warned) +
                listOf("  load()") + declaringClass + listOf("    should not haveName(load) ✔ load", warned) +
                listOf("  OrderLoader() (implicit)") + declaringClass + listOf("    should not haveName(load) ✘ <init>", "    → satisfied: no warning"),
            ruleBlock("OrderLoader", "ArchitectureRules.no_loader_member_is_named_load"),
        )
        assertEquals(
            setOf(
                "loader_code_units_are_public",
                "no_loader_member_is_named_load",
                "no_loader_is_package_private_and_top_level",
                "loaders_are_interfaces_or_enums",
            ),
            warnedRules("OrderLoader"),
        )
    }

    /** A joined condition shows the verdict of both sides, and gives one warning in both polarities (#159). */
    fun testJoinedClassConditionsShowBothSidesAndOneWarning() {
        val selector = listOf(
            "  scope packages=com.example ✔ includes com.example.order",
            "  that haveSimpleNameEndingWith(Loader) ✔ OrderLoader",
        )
        assertEquals(
            listOf("ArchitectureRules.loaders_are_interfaces_or_enums") + selector + listOf(
                "  should OR ✘",
                "             beInterfaces ✘",
                "             beEnums ✘",
                "  → violated: warning with 1 violation(s)",
            ),
            ruleBlock("OrderLoader", "ArchitectureRules.loaders_are_interfaces_or_enums"),
        )
        assertEquals(
            listOf("ArchitectureRules.no_loader_is_package_private_and_top_level") + selector + listOf(
                "  Negative rule: a selected class must satisfy the negation of the condition, which follows",
                "  should OR ✘",
                "             notBePackagePrivate ✘",
                "             notBeTopLevelClasses ✘",
                "  → violated: warning with 1 violation(s)",
            ),
            ruleBlock("OrderLoader", "ArchitectureRules.no_loader_is_package_private_and_top_level"),
        )
    }

    /**
     * javac removes a class in the branch of a constant condition, so neither the class nor its members get a warning, and
     * the outcome says why.
     */
    fun testAClassInRemovedCodeAndItsMembersAreNotEvaluated() {
        val rule = "loader_code_units_are_public"
        val classes = PsiTreeUtil.findChildrenOfType(psiClass("OrderReport"), PsiClass::class.java).associateBy { it.name }
        fun explanation(name: String) = EvaluationExplainer.explainClass(project, classes.getValue(name))
        fun outcomes(name: String) = explanation(name).rules.single { it.id.name == rule }.members.associate { it.label to it.outcome }

        val removed = explanation("RemovedLoader")
        assertEquals(mapOf("load()" to ExplanationOutcome.RemovedCode, "RemovedLoader()" to ExplanationOutcome.RemovedCode), outcomes("RemovedLoader"))
        assertTrue(EvaluationExplanationFormatter.render(removed).contains(ArchUnitLensBundle.message("explain.outcome.removedCode")))
        val reported = ExplanationOutcome.Reported(violations = 1, suppressed = false)
        assertEquals(mapOf("load()" to reported, "KeptLoader()" to reported), outcomes("KeptLoader"))
        assertEquals("the members of KeptLoader only", 2, highlightedRules("OrderReport").count { it.first == rule })

        val classRule = "loaders_are_interfaces_or_enums"
        fun classOutcome(name: String) = explanation(name).rules.single { it.id.name == classRule }.classRule?.outcome
        assertEquals(ExplanationOutcome.RemovedCode, classOutcome("RemovedLoader"))
        assertEquals(reported, classOutcome("KeptLoader"))
        assertEquals("KeptLoader only", 1, highlightedRules("OrderReport").count { it.first == classRule })
    }

    /** The rules that the explanation reports on a class are the rules that the editor warns about in its own code. */
    fun testReportedRulesAreTheRulesTheEditorWarnsAbout() {
        targets.keys.forEach { name ->
            val explanation = explanation(name)
            val reported = explanation.rules.filter { rule ->
                when (val outcome = rule.classRule?.outcome) {
                    is ExplanationOutcome.Reported -> !outcome.suppressed
                    is ExplanationOutcome.ReportedPerAccess -> outcome.warnings > 0
                    else -> rule.members.any { (it.outcome as? ExplanationOutcome.Reported)?.suppressed == false }
                }
            }.map { it.id.name }.toSet()
            assertEquals(name, ownCodeWarnedRules(name), reported)
        }
    }

    /**
     * `OrderFacade` violates a class rule and an access rule under an `@noinspection ArchUnitLens` doc comment: the explanation
     * shows the violations as suppressed, and the editor shows no warning, while `OrderManager` gets both warnings.
     */
    fun testSuppressedWarningsAreShownAsSuppressed() {
        assertEquals(
            "  → violated with 1 violation(s), but the warning is suppressed here",
            ruleBlock("OrderFacade", "ArchitectureRules.services_end_with_Service").last(),
        )
        assertEquals(
            "  → violated with 1 violation(s), but the warning is suppressed here",
            ruleBlock("OrderFacade", "ArchitectureRules.order_classes_are_not_services").last(),
        )
        assertEquals(
            "  → warnings on accesses in the own code of this class: 0 shown, 1 suppressed",
            ruleBlock("OrderFacade", "ArchitectureRules.order_must_not_call_legacy").last(),
        )
        assertEmpty(warnedRules("OrderFacade"))
        assertTrue(warnedRules("OrderManager").containsAll(setOf("services_end_with_Service", "order_classes_are_not_services", "order_must_not_call_legacy")))
    }

    /** An `andShould()` aggregate of code accesses is judged per access too; its count is the editor's. */
    fun testAggregateCodeAccessRuleCountsTheWarningsOfTheInspection() {
        val warnings = ownCodeWarnings("OrderManager", "order_must_not_call_and_open_legacy")
        assertEquals("Two calls of call() and one of open() in the own code of OrderManager", 3, warnings)
        assertEquals(
            listOf(
                "ArchitectureRules.order_must_not_call_and_open_legacy",
                "  scope packages=com.example ✔ includes com.example.order",
                "  that resideInPackages(..order..) ✔ com.example.order",
                "  should (callMethod(com.example.legacy.Legacy.call()) AND callMethod(com.example.legacy.Legacy.open())) judged per access, not per class",
                "  → warnings on accesses in the own code of this class: 3 shown, 0 suppressed",
            ),
            ruleBlock("OrderManager", "ArchitectureRules.order_must_not_call_and_open_legacy"),
        )
        assertFalse("order_must_not_call_and_open_legacy" in warnedRules("OrderHelper"))
    }

    /** A `noClasses()` declaration rule shows the negation of its condition, which a selected class must satisfy. */
    fun testNoClassesDeclarationRuleShowsTheNegatedCondition() {
        assertEquals(
            listOf(
                "ArchitectureRules.order_classes_are_not_services",
                "  scope packages=com.example ✔ includes com.example.order",
                "  that resideInPackages(..order..) ✔ com.example.order",
                "  Negative rule: a selected class must satisfy the negation of the condition, which follows",
                "  should notBeAnnotatedWith(com.example.app.Service) ✘",
                "  → violated: warning with 1 violation(s)",
            ),
            ruleBlock("OrderManager", "ArchitectureRules.order_classes_are_not_services"),
        )
        assertEquals("  → satisfied: no warning", ruleBlock("OrderHelper", "ArchitectureRules.order_classes_are_not_services").last())
        assertTrue("order_classes_are_not_services" in warnedRules("OrderManager"))
        assertFalse("order_classes_are_not_services" in warnedRules("OrderHelper"))
    }

    /** With the inspection turned off in the profile the editor warns about nothing, and the explanation says so without evaluating. */
    fun testInspectionTurnedOffInTheProfileEvaluatesNothing() {
        myFixture.disableInspections(ArchUnitLensInspection())
        val before = EvaluationTrace.createdCount()

        val explained = explanation("OrderManager")

        assertEquals(FileEvaluationStatus.INSPECTION_OFF, explained.fileStatus)
        assertEmpty(explained.rules)
        assertEquals(before, EvaluationTrace.createdCount())
        assertTrue(EvaluationExplanationFormatter.render(explained).contains(ArchUnitLensBundle.message("explain.file.inspectionOff")))
        assertEmpty(warnedRules("OrderManager"))
    }

    /** The inspection passes no trace, so highlighting creates none; the explanation creates traces. */
    fun testRegularInspectionCreatesNoTrace() {
        val before = EvaluationTrace.createdCount()
        targets.keys.forEach { warnedRules(it) }
        assertEquals("Highlighting created trace objects", before, EvaluationTrace.createdCount())
        assertTrue(targets.keys.any { warnedRules(it).isNotEmpty() })

        explanation("OrderManager")
        assertTrue("The explanation evaluates with a trace", EvaluationTrace.createdCount() > before)
    }

    private fun add(path: String, fixture: String): VirtualFile = myFixture.addFileToProject(path, testData(fixture)).virtualFile

    private fun psiClass(name: String): PsiClass = checkNotNull(
        JavaPsiFacade.getInstance(project).findClass("com.example.order.$name", GlobalSearchScope.projectScope(project)),
    )

    private fun explanation(name: String): ClassEvaluationExplanation = EvaluationExplainer.explainClass(project, psiClass(name))

    /** The lines of the block of [rule], with runs of spaces inside a line, which align the verdicts, made single. */
    private fun ruleBlock(className: String, rule: String): List<String> {
        val lines = EvaluationExplanationFormatter.render(explanation(className)).lines()
        val start = lines.indexOf(rule)
        assertTrue("No block for $rule in\n${lines.joinToString("\n")}", start >= 0)
        return lines.drop(start).takeWhile { it.isNotEmpty() }.map(::normalized)
    }

    private fun skippedLines(className: String): List<String> {
        val lines = EvaluationExplanationFormatter.render(explanation(className)).lines()
        val header = lines.indexOfFirst { it.startsWith("Rules not evaluated in this file") }
        assertTrue(lines.joinToString("\n"), header >= 0)
        return lines.drop(header + 1).map { normalized(it).trim() }
    }

    private fun normalized(line: String): String {
        val indent = line.takeWhile { it == ' ' }
        return indent + line.substring(indent.length).replace(Regex(" {2,}"), " ").trimEnd()
    }

    private fun highlightedRules(name: String) = myFixture.run {
        configureFromExistingVirtualFile(targets.getValue(name))
        checkedHighlighting(EXPECTED_ERRORS[name]).archUnitLensWarningsByRule()
    }

    private fun warnedRules(name: String): Set<String> = highlightedRules(name).map { it.first }.toSet()

    /** The warnings of [rule] on elements whose own class is the class [name], as the explanation attributes them. */
    private fun ownCodeWarnings(name: String, rule: String): Int = highlightedRules(name)
        .filter { it.first == rule }
        .count { (_, info) -> ownerOf(name, info.startOffset) == psiClass(name) }

    private fun ownCodeWarnedRules(name: String): Set<String> = highlightedRules(name)
        .filter { (_, info) -> ownerOf(name, info.startOffset) == psiClass(name) }
        .map { it.first }
        .toSet()

    private fun ownerOf(name: String, offset: Int): PsiClass? {
        val file = checkNotNull(PsiManager.getInstance(project).findFile(targets.getValue(name)))
        return file.findElementAt(offset)?.codeOrigin()
    }

    private fun testData(name: String): String = Path.of("src/test/testData/explainEvaluation", name).toFile().readText()
}

private val EXPECTED_ERRORS = mapOf(
    "OrderEntity" to ExpectedErrors("a superclass that does not resolve", "Missing"),
    "OrderWidget" to ExpectedErrors("an annotation that does not resolve", "@Service"),
)
