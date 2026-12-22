package io.github.archunitlens.ui

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.runReadAction
import com.intellij.openapi.components.service
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.RealJdkAndArchUnitProjectDescriptor
import io.github.archunitlens.inspections.ArchUnitLensInspection
import io.github.archunitlens.inspections.archUnitLensWarnings
import io.github.archunitlens.inspections.goToRuleTargets
import io.github.archunitlens.inspections.label
import io.github.archunitlens.inspections.ruleLines
import io.github.archunitlens.inspections.violationLine
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.DiscoveredArchRule
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.RuleModifier
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.assertRootsRestoredWhenDisposed
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.unresolvedSourcePointer
import java.nio.file.Path

/**
 * "Find violations of this rule" lists, for each rule, exactly the warnings that the editor inspection shows for it on
 * the same project: the files the rule applies to, the elements it warns on, and the requirement each warning names.
 */
class RuleViolationLookupTest : BasePlatformTestCase() {
    // `java.lang.SuppressWarnings` must resolve for the annotation form of suppression, as in ArchUnitLensSuppressionInspectionTest.
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkAndArchUnitProjectDescriptor

    override fun setUp() {
        super.setUp()
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", testData("realLibrary/junit/ArchTest.java"))
        myFixture.addFileToProject("com/tngtech/archunit/junit/AnalyzeClasses.java", testData("executionScope/stubs/AnalyzeClasses.java"))
        myFixture.enableInspections(ArchUnitLensInspection())
        myFixture.addFileToProject(
            "com/example/rules/ArchitectureRules.java",
            """
            package com.example.rules;

            import com.tngtech.archunit.junit.AnalyzeClasses;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

            @AnalyzeClasses(packages = "com.example.app")
            public class ArchitectureRules {
                @ArchTest
                static final ArchRule services_end_with_service =
                        classes().that().resideInAPackage("..service..").should().haveSimpleNameEndingWith("Service");

                @ArchTest
                static final ArchRule services_are_named_service =
                        classes().that().resideInAPackage("..service..").should().haveSimpleNameEndingWith("Service");

                @ArchTest
                static final ArchRule domain_does_not_use_infra =
                        noClasses().that().resideInAPackage("..domain..").should().dependOnClassesThat().resideInAPackage("..infra..");

                @ArchTest
                static final ArchRule api_types_are_interfaces =
                        classes().that().resideInAPackage("..api..").should().beInterfaces();

                @ArchTest
                static final ArchRule api_methods_are_static =
                        methods().that().areDeclaredInClassesThat().resideInAPackage("..api..").should().beStatic();

                @ArchTest
                static final ArchRule helper_is_not_evaluated =
                        classes().should().notBeMetaAnnotatedWith(proxyAnnotations());
            }
            """.trimIndent(),
        )
        TARGETS.forEach { (path, text) -> myFixture.addFileToProject(path, text.trimIndent()) }
    }

    fun testLookupOfEachRuleMatchesTheEditorWarningsOfThatRule() {
        val liveRules = liveDiscoveries()
        assertEquals(
            listOf("api_methods_are_static", "api_types_are_interfaces", "domain_does_not_use_infra", "services_are_named_service", "services_end_with_service"),
            liveRules.map { it.ruleName }.sorted(),
        )
        val editorWarnings = editorWarningsByRule(liveRules)

        liveRules.forEach { rule ->
            val found = search(rule)
            val looked = found.files.flatMapTo(HashSet()) { file ->
                file.violations.map { Warning(path(file.fileUrl), it.offset, it.detail) }
            }
            assertEquals(rule.ruleName, editorWarnings.getValue(rule.ruleName), looked)
            // Positive control: every rule of the fixture warns somewhere, so an empty lookup cannot pass.
            assertTrue(rule.ruleName, looked.isNotEmpty())
            assertEquals(rule.ruleName, found.violationCount, looked.size)
        }

        val namingWarnings = editorWarnings.getValue("services_end_with_service")
        assertEquals("the two naming rules share their warnings", namingWarnings, editorWarnings.getValue("services_are_named_service"))
        assertEquals(setOf("OrderManager.java", "Helpers.java"), namingWarnings.mapTo(HashSet()) { it.path.substringAfterLast('/') })
        assertEquals("two classes of Helpers.java", 2, namingWarnings.count { it.path.endsWith("Helpers.java") })
        assertEquals(
            "a field, a parameter, and a return type of Order, and the class literal of Invoice that no comment suppresses",
            4,
            editorWarnings.getValue("domain_does_not_use_infra").size,
        )
        assertEquals("the unsuppressed statement of Invoice", 1, editorWarnings.getValue("domain_does_not_use_infra").count { it.path.endsWith("Invoice.java") })
        assertEquals("the instance method of Endpoint", 1, editorWarnings.getValue("api_methods_are_static").size)
    }

    /**
     * The detail of a warning is the line after its rule lines, also when the requirement takes a second line, as in
     * Korean after ArchUnit's English rule description.
     */
    fun testDetailIsTheLineAfterTheRuleLines() {
        val message = "ArchUnit rule 'R.r': classes should be interfaces\n'all'을(를) 만족해야 합니다\nType is not an interface\nReason: ADR 1"
        assertEquals("'all'을(를) 만족해야 합니다", RuleViolation("file", 0, 0, message).detail)
        assertEquals("Type is not an interface", RuleViolation("file", 0, 0, message, ruleLineCount = 2).detail)
        assertEquals("only line", RuleViolation("file", 0, 0, "only line").detail)
    }

    /** An `as(...)` text with a line break takes as many lines of the warning, which the detail skips. */
    fun testRuleLinesCountTheLinesOfAMultilineDescription() {
        val rule = ClassConventionRule(
            id = RuleId("com.example.Rules", RuleMemberKind.FIELD, "ports"),
            predicate = PredicateExpr.All,
            condition = ConditionExpr.BeInterfaces(required = true),
            sourcePointer = unresolvedSourcePointer(),
        )
        assertEquals(1, rule.ruleLineCount())

        val described = rule.copy(describedAs = RuleModifier.As("Architecture requirement\nAdditional explanation"))
        assertEquals(2, described.ruleLineCount())
        val message = (described.ruleLines(described.label) + "Type is not an interface").joinToString("\n")
        assertEquals("Type is not an interface", RuleViolation("file", 0, 0, message, described.ruleLineCount()).detail)
    }

    /**
     * The lookup checks the files that the rule applies to and leaves out the warnings that the editor suppresses and
     * the files outside the rule's scope; the editor shows no warning in either.
     */
    fun testLookupSkipsSuppressedWarningsAndFilesOutsideTheScope() {
        val naming = liveDiscoveries().single { it.ruleName == "services_end_with_service" }
        val found = search(naming)

        val suppressed = listOf("LegacyManager.java", "AnnotatedManager.java")
        suppressed.forEach { name -> assertEmpty(name, editorWarningsIn("com/example/app/service/$name")) }
        assertEmpty(editorWarningsIn("com/example/other/service/StrayManager.java"))
        val files = found.files.map { it.fileName }
        suppressed.forEach { name -> assertFalse(files.toString(), name in files) }
        assertFalse(files.toString(), "StrayManager.java" in files)
        // Positive control: OrderManager.java breaks the rule the same way as the files above.
        assertTrue(files.toString(), "OrderManager.java" in files)
        // The rule applies to the files of com.example.app.service, the suppressed ones included, and to no other file.
        assertEquals(5, found.checkedFiles)
    }

    /**
     * A dependency ban applies only to the classes of its selector package, which is narrower than the scope of the test
     * class: a class of another package of the scope that depends on the banned package gets no warning in the editor
     * and is not listed, because the lookup takes the rules of each file from the same project service as the editor.
     */
    fun testLookupOfADependencyBanSkipsFilesOutsideItsSelectorPackage() {
        val ban = liveDiscoveries().single { it.ruleName == "domain_does_not_use_infra" }
        val found = search(ban)

        assertEmpty(editorWarningsIn("com/example/app/web/OrderController.java"))
        // Positive control: Order.java depends on Db the same way as OrderController.java and is listed.
        assertEquals(listOf("Invoice.java", "Order.java"), found.files.map { it.fileName }.sorted())
        assertEquals("only the files of the domain package", 2, found.checkedFiles)
    }

    /** With the `ArchUnitLens` inspection off in the inspection profile, the editor shows no warning, and the lookup checks no file. */
    fun testLookupWithTheInspectionOffInTheProfileChecksNoFile() {
        val naming = liveDiscoveries().single { it.ruleName == "services_end_with_service" }
        // Positive control: with the inspection on, the rule warns.
        assertTrue(search(naming).violationCount > 0)

        myFixture.disableInspections(ArchUnitLensInspection())
        val found = search(naming)

        assertEquals(0, found.checkedFiles)
        assertEmpty(found.files)
        assertEmpty(editorWarningsIn("com/example/app/service/OrderManager.java"))
    }

    /**
     * The package filter of a rule run with a package scope keeps the packages of that scope and drops the others, so the
     * lookup reads no tree of a file outside it; the equivalence test above shows that it drops no warning.
     */
    fun testPackageFilterKeepsOnlyThePackagesOfTheScope() {
        val ban = liveDiscoveries().single { it.ruleName == "domain_does_not_use_infra" }
        val filter = runReadAction { rulePackageFilter(project, key(ban)) }

        assertNotNull(filter)
        filter!!
        assertTrue(filter("com.example.app"))
        assertTrue(filter("com.example.app.web"))
        assertFalse(filter("com.example.other.service"))
        assertFalse(filter("com.example.application"))
        assertNull("a rule that is gone", runReadAction { rulePackageFilter(project, RuleOverviewSelectionKey("temp:///Missing.java", ban.id)) })
    }

    /** The search reads PSI, so it refuses to run on the EDT, where a test method runs. */
    fun testSearchRefusesToRunOnTheEdt() {
        val naming = liveDiscoveries().single { it.ruleName == "services_end_with_service" }
        val expiry = Disposer.newDisposable(testRootDisposable)
        val error = runCatching { searchRuleViolations(project, key(naming), EmptyProgressIndicator(), expiry) }.exceptionOrNull()

        assertNotNull("searchRuleViolations ran on the EDT", error)
    }

    /** With the family of a rule turned off, the editor shows none of its warnings, and the lookup checks no file. */
    fun testLookupOfARuleWhoseFamilyIsTurnedOffChecksNoFile() {
        val naming = liveDiscoveries().single { it.ruleName == "services_end_with_service" }
        // Positive control: with the family on, the rule warns.
        assertTrue(search(naming).violationCount > 0)

        service<ArchUnitLensSettings>().update { it.classNamingRulesEnabled = false }
        val found = search(naming)

        assertEquals(0, found.checkedFiles)
        assertEmpty(found.files)
        assertEmpty(editorWarningsIn("com/example/app/service/OrderManager.java"))
    }

    /** A rule that the editor does not evaluate applies to no file. */
    fun testLookupOfAMetadataOnlyRuleChecksNoFile() {
        val discovery = project.service<ArchRuleProjectService>().discoveries().single { it.ruleName == "helper_is_not_evaluated" }
        assertNull(discovery.liveRule)
        val found = runSearch(RuleOverviewSelectionKey(discovery.descriptor.sourcePointer.virtualFile?.url, discovery.id))

        assertEquals(0, found.checkedFiles)
    }

    private fun liveDiscoveries(): List<DiscoveredArchRule> = project.service<ArchRuleProjectService>().discoveries().filter { it.liveRule != null }

    private fun search(rule: DiscoveredArchRule): RuleViolationSearchResult = runSearch(key(rule))

    private fun key(rule: DiscoveredArchRule) = RuleOverviewSelectionKey(rule.descriptor.sourcePointer.virtualFile?.url, rule.id)

    /** Runs the search off the EDT, as the overview does, while the EDT keeps dispatching events. */
    private fun runSearch(key: RuleOverviewSelectionKey): RuleViolationSearchResult {
        val expiry = Disposer.newDisposable(testRootDisposable)
        try {
            val future = ApplicationManager.getApplication().executeOnPooledThread<RuleViolationSearchResult> {
                val indicator = EmptyProgressIndicator()
                ProgressManager.getInstance().runProcess<RuleViolationSearchResult>({ searchRuleViolations(project, key, indicator, expiry) }, indicator)
            }
            return PlatformTestUtil.waitForFuture(future, SEARCH_TIMEOUT_MILLIS)
        } finally {
            Disposer.dispose(expiry)
        }
    }

    /**
     * The warnings that the editor shows in every target file, by the member name of each rule that a warning names: a
     * warning that several rules share counts for each of them.
     */
    private fun editorWarningsByRule(rules: List<DiscoveredArchRule>): Map<String, Set<Warning>> {
        val namesByDeclaration = rules.associate { rule ->
            val pointer = rule.liveRule!!.sourcePointer
            (pointer.virtualFile?.path to pointer.range?.startOffset) to rule.ruleName
        }
        val byRule = rules.associate { it.ruleName to HashSet<Warning>() }
        var sharedWarnings = 0
        TARGETS.keys.forEach { path ->
            myFixture.configureFromTempProjectFile(path)
            myFixture.checkedHighlighting().archUnitLensWarnings().forEach { info ->
                val targets = info.goToRuleTargets()
                if (targets.size > 1) sharedWarnings++
                targets.forEach { target ->
                    val name = namesByDeclaration.getValue(target)
                    byRule.getValue(name) += Warning(myFixture.file.virtualFile.path, info.startOffset, violationLine(info.description)!!)
                }
            }
        }
        assertTrue("a warning that names both naming rules", sharedWarnings > 0)
        return byRule
    }

    private fun editorWarningsIn(path: String): List<String?> {
        myFixture.configureFromTempProjectFile(path)
        return myFixture.checkedHighlighting().archUnitLensWarnings().map { it.description }
    }

    private fun path(url: String): String = VirtualFileManager.extractPath(url)

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()

    /** A warning by the path of its file, the offset of its element, and the violation it states. */
    private data class Warning(
        val path: String,
        val offset: Int,
        val detail: String,
    )

    private companion object {
        const val SEARCH_TIMEOUT_MILLIS = 60_000L

        val TARGETS = linkedMapOf(
            "com/example/app/service/OrderManager.java" to """
                package com.example.app.service;

                public class OrderManager {}
            """,
            "com/example/app/service/PaymentService.java" to """
                package com.example.app.service;

                public class PaymentService {}
            """,
            "com/example/app/service/Helpers.java" to """
                package com.example.app.service;

                public class Helpers {}

                class Util {}
            """,
            "com/example/app/service/LegacyManager.java" to """
                package com.example.app.service;

                /** @noinspection ArchUnitLens */
                public class LegacyManager {}
            """,

            "com/example/app/service/AnnotatedManager.java" to """
                package com.example.app.service;

                @SuppressWarnings("ArchUnitLens")
                public class AnnotatedManager {}
            """,
            "com/example/app/infra/Db.java" to """
                package com.example.app.infra;

                public class Db {}
            """,
            "com/example/app/domain/Order.java" to """
                package com.example.app.domain;

                import com.example.app.infra.Db;

                public class Order {
                    private Db db;

                    Db replace(Db next) {
                        return next;
                    }
                }
            """,
            "com/example/app/web/OrderController.java" to """
                package com.example.app.web;

                import com.example.app.infra.Db;

                public class OrderController {
                    private Db db;
                }
            """,
            "com/example/app/domain/Invoice.java" to """
                package com.example.app.domain;

                import com.example.app.infra.Db;

                public class Invoice {
                    void print() {
                        //noinspection ArchUnitLens
                        System.out.println(Db.class);
                    }

                    void log() {
                        System.out.println(Db.class);
                    }
                }
            """,
            "com/example/app/api/Endpoint.java" to """
                package com.example.app.api;

                public class Endpoint {
                    void handle() {}

                    static void create() {}
                }

                interface Port {}
            """,
            "com/example/other/service/StrayManager.java" to """
                package com.example.other.service;

                public class StrayManager {}
            """,
        )
    }
}
