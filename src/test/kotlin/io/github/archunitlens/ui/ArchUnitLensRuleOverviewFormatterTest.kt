package io.github.archunitlens.ui

import com.intellij.openapi.components.service
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ArchRuleScanMetrics
import io.github.archunitlens.rules.ArchUnitVersion
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.DiscoveredArchRule
import io.github.archunitlens.rules.LayerConventionRule
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RuleDescriptor
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.SubjectKind
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.VerdictBaseline
import io.github.archunitlens.rules.addArchUnitArchitecturesDeclaration
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.addArchUnitJavaModifierDeclaration
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.unresolvedSourcePointer
import java.nio.file.Path

class ArchUnitLensRuleOverviewFormatterTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
    }

    fun testFormatsSupportedAndUnsupportedDiscoveriesWithScanMetrics() {
        myFixture.addFileToProject(
            "src/test/java/java/lang/System.java",
            "package java.lang; public final class System { public static Object out; public static Object err; }",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                @AnalyzeClasses(packages = "com.example")
                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule services_should_end_with_service =
                            classes().that().resideInAPackage("..service..")
                                    .should().haveSimpleNameEndingWith("Service")
                                    .because("Services stay explicit.");

                    @ArchTest
                    static final ArchRule multi_package_dependency_shape =
                            noClasses().that().resideInAPackage("..domain..")
                                    .should().dependOnClassesThat()
                                    .resideInAnyPackage("..adapter..", "..infrastructure..");

                    @ArchTest
                    static final ArchRule custom_proxy_helper_is_unsupported =
                            classes().that().areInterfaces()
                                    .should().notBeMetaAnnotatedWith(proxyAnnotations());

                    @ArchTest
                    static final ArchRule no_system_streams = noClasses()
                            .should().accessField(java.lang.System.class, "out")
                            .orShould().accessField(java.lang.System.class, "err");
                }
            """.trimIndent(),
        )

        val service = project.service<ArchRuleProjectService>()
        val output = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = service.discoveries().toOverviewItems("ArchitectureRules.java"),
            metrics = service.scanMetrics(),
        )

        assertTrue(output.contains(ArchUnitLensBundle.message("overview.title")))
        assertTrue(output.contains(scanLabelPrefix()))
        assertTrue(output.contains("services_should_end_with_service"))
        assertTrue(output.contains(ArchUnitLensBundle.message("overview.source", "ArchitectureRules.java")))
        assertTrue(output.contains(statusLine(ArchUnitLensBundle.message("overview.status.supported"))))
        assertTrue(output.contains(ArchUnitLensBundle.message("overview.reason", "Services stay explicit.")))
        assertTrue(output.contains("multi_package_dependency_shape"))
        val negativeRuleOutput = output.substringAfter("multi_package_dependency_shape").substringBefore("\n\n")
        // A package dependency ban shows its selector like any other package leaf, and its condition as before.
        assertTrue(negativeRuleOutput, negativeRuleOutput.contains(ArchUnitLensBundle.message("overview.predicate", "resideInPackages(..domain..)")))
        assertTrue(
            negativeRuleOutput,
            negativeRuleOutput.contains(
                ArchUnitLensBundle.message("overview.condition", "dependOnClassesThat(resideInPackages(..adapter.., ..infrastructure..))"),
            ),
        )
        assertTrue(
            negativeRuleOutput.contains(
                ArchUnitLensBundle.message(
                    "overview.polarity",
                    ArchUnitLensBundle.message("overview.polarity.negative"),
                ),
            ),
        )
        assertTrue(output.contains("custom_proxy_helper_is_unsupported"))
        assertTrue(output.contains("no_system_streams"))
        assertTrue(output.contains("(accessField(java.lang.System.out) OR accessField(java.lang.System.err))"))
        assertTrue(
            output.contains(
                statusLine(
                    ArchUnitLensBundle.message(
                        "overview.status.unsupported",
                        ArchUnitLensBundle.message("overview.unsupported.argument", "notBeMetaAnnotatedWith", 1, "helper call"),
                    ),
                ),
            ),
        )
        assertTrue(
            output.contains(
                ArchUnitLensBundle.message(
                    "overview.scope",
                    ArchUnitLensBundle.message("overview.scope.packages", "com.example"),
                ),
            ),
        )
    }

    fun testFormatsUnknownAnalyzeClassesScopeAsUnsupportedMetadata() {
        myFixture.addFileToProject(
            "src/test/java/com/rules/ArchitectureRules.java",
            Path.of("src/test/testData/archrules/analyzeScopeUnknownPackages.java").toFile().readText(),
        )
        val service = project.service<ArchRuleProjectService>()
        val output = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = service.discoveries().toOverviewItems("ArchitectureRules.java"),
            metrics = service.scanMetrics(),
        )
        assertTrue(output.contains("scope_rule"))
        assertTrue(output.contains(ArchUnitLensBundle.message("overview.scope.unknown")))
        assertTrue(output.contains("AnalyzeClasses"))
        assertFalse(output.contains(statusLine(ArchUnitLensBundle.message("overview.status.supported"))))
    }

    fun testFormatsSupportedMultiPackageClassConvention() {
        myFixture.addFileToProject(
            "src/test/java/com/example/ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest
                    static final ArchRule services_should_have_suffix =
                            classes().that().resideInAnyPackage("..service..", "..application..")
                                    .should().haveSimpleNameEndingWith("Service");
                }
            """.trimIndent(),
        )

        val service = project.service<ArchRuleProjectService>()
        val output = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = service.discoveries().toOverviewItems("ArchitectureRules.java"),
            metrics = service.scanMetrics(),
        )

        assertTrue(output.contains("services_should_have_suffix"))
        assertTrue(output.contains(statusLine(ArchUnitLensBundle.message("overview.status.supported"))))
        assertFalse(output.contains(ArchUnitLensBundle.message("overview.status.unsupported", "")))
    }

    fun testFormatsOrderedMethodAndConstructorSignatures() {
        myFixture.addFileToProject(
            "src/test/java/java/lang/String.java",
            "package java.lang; public final class String {}",
        )
        myFixture.addFileToProject(
            "src/test/java/java/lang/Throwable.java",
            "package java.lang; public class Throwable {}",
        )
        myFixture.addFileToProject(
            "src/test/java/java/util/List.java",
            "package java.util; public interface List<E> {}",
        )
        myFixture.addFileToProject(
            "src/test/java/org/springframework/data/domain/PageImpl.java",
            "package org.springframework.data.domain; public class PageImpl<T> { public PageImpl(java.util.List<T> items) {} }",
        )
        myFixture.addFileToProject(
            "src/test/java/org/slf4j/Logger.java",
            "package org.slf4j; public interface Logger { " +
                "void error(java.lang.String message, java.lang.Throwable failure); }",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule exact_signatures = noClasses().should()
                            .callMethod(org.slf4j.Logger.class, "error", java.lang.String.class, java.lang.Throwable.class)
                            .orShould().callConstructor(org.springframework.data.domain.PageImpl.class, java.util.List.class);
                }
            """.trimIndent(),
        )

        val service = project.service<ArchRuleProjectService>()
        val output = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = service.discoveries().toOverviewItems("ArchitectureRules.java"),
            metrics = service.scanMetrics(),
        )

        assertTrue(
            output.contains(
                "callMethod(org.slf4j.Logger.error(java.lang.String, java.lang.Throwable))",
            ),
        )
        assertTrue(
            output.contains(
                "callConstructor(org.springframework.data.domain.PageImpl(java.util.List))",
            ),
        )
    }

    fun testFormatsSupportedStaticClassFacts() {
        myFixture.addArchUnitJavaModifierDeclaration()
        myFixture.addFileToProject(
            "src/test/java/com/example/Transactional.java",
            "package com.example; public @interface Transactional {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/ArchitectureRules.java",
            """
                import com.tngtech.archunit.core.domain.JavaModifier;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    private static final String[] UTIL_PACKAGES = {"..util.."};
                    @ArchTest static final ArchRule utility_records = classes().that()
                            .resideInAnyPackage(UTIL_PACKAGES)
                            .and().areMetaAnnotatedWith("com.example.Transactional")
                            .should().beRecords().andShould().notHaveModifier(JavaModifier.FINAL);
                }
            """.trimIndent(),
        )

        val output = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = project.service<ArchRuleProjectService>().discoveries().toOverviewItems("ArchitectureRules.java"),
            metrics = project.service<ArchRuleProjectService>().scanMetrics(),
        )

        assertTrue(output.contains("areMetaAnnotatedWith(com.example.Transactional)"))
        assertTrue(output.contains("beRecords"))
        assertTrue(output.contains("notHaveModifier(FINAL)"))
        assertTrue(output.contains(statusLine(ArchUnitLensBundle.message("overview.status.supported"))))
    }

    fun testFormatsHelperBackedCustomConditionsWithoutTreatingBecauseAsCondition() {
        myFixture.addFileToProject(
            "src/test/java/com/example/HelperBackedCustomConditions.java",
            testData("archrules/helperBackedCustomConditions.java"),
        )

        val service = project.service<ArchRuleProjectService>()
        val output = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = service.discoveries().toOverviewItems("HelperBackedCustomConditions.java"),
            metrics = service.scanMetrics(),
        )
        val unsupportedStatus = statusLine(
            ArchUnitLensBundle.message(
                "overview.status.unsupported",
                ArchUnitLensBundle.message("overview.unsupported.helperBackedCustomCondition"),
            ),
        )

        assertEquals(4, output.lineSequence().count { it.trim() == unsupportedStatus })
        val expected = mapOf(
            "class_helper_condition" to
                Triple(ArchUnitLensBundle.message("overview.subject.classes"), "customClassCondition()", "class invariant"),
            "method_helper_condition" to
                Triple(ArchUnitLensBundle.message("overview.subject.methods"), "customMethodCondition()", "method invariant"),
            "constructor_helper_condition" to Triple(
                ArchUnitLensBundle.message("overview.subject.constructors"),
                "customConstructorCondition()",
                "constructor invariant",
            ),
            "field_helper_condition" to
                Triple(ArchUnitLensBundle.message("overview.subject.fields"), "customFieldCondition()", "field invariant"),
        )
        expected.forEach { (ruleName, metadata) ->
            val ruleOutput = output.substringAfter(ruleName).substringBefore("\n\n")
            assertTrue(ruleOutput.lineSequence().any { it.trim() == unsupportedStatus })
            assertTrue(
                ruleOutput.lineSequence().any {
                    it.trim() == ArchUnitLensBundle.message("overview.subject", metadata.first)
                },
            )
            assertTrue(
                ruleOutput.lineSequence().any {
                    it.trim() == ArchUnitLensBundle.message("overview.condition", metadata.second)
                },
            )
            assertTrue(
                ruleOutput.lineSequence().any {
                    it.trim() == ArchUnitLensBundle.message("overview.reason", metadata.third)
                },
            )
        }
        assertFalse(
            output.lineSequence().any {
                it.trim() == ArchUnitLensBundle.message("overview.condition", "because")
            },
        )
    }

    fun testAppliesOverviewFiltersWithoutChangingDiscoverySource() {
        myFixture.addFileToProject(
            "src/test/java/com/example/ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest
                    static final ArchRule services_should_end_with_service =
                            classes().that().resideInAPackage("..service..")
                                    .should().haveSimpleNameEndingWith("Service");

                    @ArchTest
                    static final ArchRule custom_proxy_helper_is_unsupported =
                            classes().that().areInterfaces()
                                    .should().notBeMetaAnnotatedWith(proxyAnnotations());
                }
            """.trimIndent(),
        )

        val service = project.service<ArchRuleProjectService>()
        val discoveries = service.discoveries()
        val output = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = discoveries.toOverviewItems("ArchitectureRules.java"),
            metrics = service.scanMetrics(),
            filter = RuleOverviewFilter(
                showSupported = false,
                showUnsupported = true,
                searchQuery = "proxy",
                showDiagnostics = true,
            ),
        )

        assertEquals(2, discoveries.size)
        assertFalse(output.contains("services_should_end_with_service"))
        assertTrue(output.contains("custom_proxy_helper_is_unsupported"))
        assertTrue(
            output.contains(
                ArchUnitLensBundle.message(
                    "overview.diagnostic.unsupported",
                    ArchUnitLensBundle.message("overview.unsupported.argument", "notBeMetaAnnotatedWith", 1, "helper call"),
                ),
            ),
        )
    }

    /**
     * A rule that no test class runs has a status of its own: its own group, count, filter, and search text, apart from
     * the unsupported rules, and it keeps its `Class.member` row name.
     */
    fun testUnconfirmedRulesHaveTheirOwnGroupCountAndFilter() {
        myFixture.addFileToProject(
            "src/test/java/com/example/ArchitectureRules.java",
            """
                package com.example;

                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class RunRules {
                    @ArchTest
                    static final ArchRule run_rule = classes().that().resideInAPackage("..service..").should().haveSimpleNameEndingWith("Service");
                }

                class UnrunRules {
                    @ArchTest
                    static final ArchRule unrun_rule = classes().that().resideInAPackage("..service..").should().haveSimpleNameEndingWith("Service");
                }
            """.trimIndent(),
        )
        val service = project.service<ArchRuleProjectService>()
        val items = service.discoveries().toOverviewItems("ArchitectureRules.java").withShownNames()
        val unconfirmedStatus = ArchUnitLensBundle.message("overview.status", ArchUnitLensBundle.message("overview.status.unconfirmed"))

        val all = ArchUnitLensRuleOverviewFormatter.render(items, service.scanMetrics())
        assertTrue(all, all.contains(ArchUnitLensBundle.message("overview.group.unconfirmed")))
        assertTrue(all, all.contains(ArchUnitLensBundle.message("overview.scan.unconfirmed", 1)))
        assertTrue(all, all.contains("UnrunRules.unrun_rule\n   $unconfirmedStatus"))
        // Control: the rule of the annotated class is listed as supported, not unconfirmed.
        assertTrue(all, all.contains("RunRules.run_rule\n   " + ArchUnitLensBundle.message("overview.status", ArchUnitLensBundle.message("overview.status.supported"))))
        assertEquals(1, service.scanMetrics().unconfirmedRules)
        assertEquals(0, service.scanMetrics().unsupportedRules)

        val hidden = ArchUnitLensRuleOverviewFormatter.render(items, service.scanMetrics(), RuleOverviewFilter(showUnconfirmed = false))
        assertFalse(hidden, hidden.contains("unrun_rule"))
        assertTrue(hidden, hidden.contains("run_rule"))
        val unsupportedHidden = ArchUnitLensRuleOverviewFormatter.render(items, service.scanMetrics(), RuleOverviewFilter(showUnsupported = false))
        assertTrue("hiding unsupported rules keeps unconfirmed ones", unsupportedHidden.contains("unrun_rule"))

        fun search(query: String) = ArchUnitLensRuleOverviewFormatter.filteredDiscoveries(items, RuleOverviewFilter(searchQuery = query))
            .map { it.shownName }
        assertEquals(listOf("UnrunRules.unrun_rule"), search(ArchUnitLensBundle.message("overview.status.unconfirmed")))
        // An unconfirmed rule applies in no package, so the current-package lookup leaves it out.
        assertEquals(listOf("run_rule"), service.discoveriesForPackage("com.example.service").map { it.ruleName })
    }

    fun testFormatsNegativeMemberSubjectAndPolarity() {
        myFixture.addFileToProject(
            "src/test/java/com/example/Value.java",
            "package com.example; public @interface Value {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/NegativeMemberRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class NegativeMemberRules {
                    @ArchTest static final ArchRule no_value_fields = noFields().should()
                            .beAnnotatedWith(com.example.Value.class);
                }
            """.trimIndent(),
        )

        val service = project.service<ArchRuleProjectService>()
        val output = ArchUnitLensRuleOverviewFormatter.render(
            service.discoveries().toOverviewItems("NegativeMemberRules.java"),
            service.scanMetrics(),
        )

        assertTrue(output.contains(ArchUnitLensBundle.message("overview.subject", ArchUnitLensBundle.message("overview.subject.fields"))))
        assertTrue(output.contains(ArchUnitLensBundle.message("overview.polarity", ArchUnitLensBundle.message("overview.polarity.negative"))))
    }

    fun testListsEveryTestClassThatRunsARuleWithItsScope() {
        listOf("AnalyzeClasses", "ArchTest", "ArchTests").forEach { name ->
            myFixture.addFileToProject(
                "com/tngtech/archunit/junit/$name.java",
                Path.of("src/test/testData/executionScope/stubs/$name.java").toFile().readText()
                    .replace("import java.lang.annotation.Retention;\nimport java.lang.annotation.RetentionPolicy;\n", "")
                    .replace("@Retention(RetentionPolicy.RUNTIME)\n", ""),
            )
        }
        val header = """
            package ev.tests;
            import com.tngtech.archunit.junit.AnalyzeClasses;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.junit.ArchTests;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
        """.trimIndent()
        myFixture.addFileToProject(
            "ev/tests/BaseRules.java",
            "$header\npublic class BaseRules { @ArchTest static final ArchRule base_rule = classes().should().beInterfaces(); }",
        )
        myFixture.addFileToProject(
            "ev/tests/SubTest.java",
            "$header\n@AnalyzeClasses(packages = \"ev.target.b\") public class SubTest extends BaseRules {}",
        )
        myFixture.addFileToProject(
            "ev/tests/IncludingTest.java",
            "$header\n@AnalyzeClasses(packages = \"ev.target.a\") public class IncludingTest { " +
                "@ArchTest static final ArchTests included = ArchTests.in(BaseRules.class); " +
                "@ArchTest static final ArchRule own_rule = classes().should().beInterfaces(); }",
        )
        myFixture.addFileToProject(
            "ev/tests/Unreached.java",
            "$header\npublic class Unreached { @ArchTest static final ArchRule unreached_rule = classes().should().beInterfaces(); }",
        )
        val service = project.service<ArchRuleProjectService>()
        val items = service.discoveries().toOverviewItems("Rules.java")
        val output = ArchUnitLensRuleOverviewFormatter.render(discoveries = items, metrics = service.scanMetrics())

        // Each rule is listed as `N. Class.member`.
        fun section(ruleName: String) = output.substringAfter(".$ruleName\n").substringBefore("\n\n")
        fun runBy(
            testClass: String,
            how: String,
            scope: String,
        ) = "   " + ArchUnitLensBundle.message("overview.executionPath", testClass, how, ArchUnitLensBundle.message("overview.scope.packages", scope))

        val base = section("base_rule")
        assertTrue(base, base.contains(ArchUnitLensBundle.message("overview.scope", ArchUnitLensBundle.message("overview.scope.packages", "ev.target.a,ev.target.b"))))
        assertTrue(
            base,
            base.contains(
                runBy(
                    "ev.tests.IncludingTest",
                    ArchUnitLensBundle.message("overview.executionPath.included", "IncludingTest.included"),
                    "ev.target.a",
                ),
            ),
        )
        assertTrue(base, base.contains(runBy("ev.tests.SubTest", ArchUnitLensBundle.message("overview.executionPath.inherited"), "ev.target.b")))
        val own = section("own_rule")
        assertTrue(own, own.contains(runBy("ev.tests.IncludingTest", ArchUnitLensBundle.message("overview.executionPath.declared"), "ev.target.a")))
        assertFalse(own, own.contains("ev.tests.SubTest"))
        val unreached = section("unreached_rule")
        assertTrue(unreached, unreached.contains(ArchUnitLensBundle.message("overview.executionPath.none")))
        // A rule that no test class runs is not evaluated, so it shows no scope.
        assertTrue(unreached, unreached.contains(ArchUnitLensBundle.message("overview.status", ArchUnitLensBundle.message("overview.status.unconfirmed"))))
        assertFalse(unreached, unreached.contains(ArchUnitLensBundle.message("overview.scope", ArchUnitLensBundle.message("overview.scope.all"))))

        fun search(query: String): List<String> = ArchUnitLensRuleOverviewFormatter
            .filteredDiscoveries(items, RuleOverviewFilter(searchQuery = query))
            .map { it.discovery.ruleName }
        assertEquals(listOf("base_rule"), search("ev.tests.SubTest"))
        // The inclusion field is an @ArchTest member of IncludingTest as well.
        assertEquals(listOf("base_rule", "included", "own_rule"), search("ev.tests.IncludingTest").sorted())
    }

    fun testFormatsSupportedNoClassesCodeAccessRuleWithNegativePolarity() {
        myFixture.addFileToProject(
            "src/test/java/com/example/Util.java",
            "package com.example; public class Util { public static void reset() {} }",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/CodeAccessRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class CodeAccessRules {
                    @ArchTest static final ArchRule no_reset_calls = noClasses().should()
                            .callMethod(com.example.Util.class, "reset");
                }
            """.trimIndent(),
        )

        val service = project.service<ArchRuleProjectService>()
        val output = ArchUnitLensRuleOverviewFormatter.render(
            service.discoveries().toOverviewItems("CodeAccessRules.java"),
            service.scanMetrics(),
        )

        assertTrue(output, output.contains(statusLine(ArchUnitLensBundle.message("overview.status.supported"))))
        assertTrue(output, output.contains(ArchUnitLensBundle.message("overview.polarity", ArchUnitLensBundle.message("overview.polarity.negative"))))
        assertFalse(output, output.contains(ArchUnitLensBundle.message("overview.polarity", ArchUnitLensBundle.message("overview.polarity.positive"))))
    }

    /**
     * Issue #182: the details of a live rule list the known blind spots of its leaves; a rule whose leaves name nothing
     * that javac generates, and a metadata-only rule, list none.
     */
    fun testShowsKnownBlindSpotsOnlyForAffectedRules() {
        myFixture.addFileToProject(
            "src/test/java/java/lang/Integer.java",
            "package java.lang; public final class Integer { public static Integer valueOf(int i) { return null; } }",
        )
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/junit/ArchTest.java",
            "package com.tngtech.archunit.junit; public @interface ArchTest {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/BlindSpotRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class BlindSpotRules {
                    @ArchTest static final ArchRule methods_are_public = methods().should().bePublic();
                    @ArchTest static final ArchRule methods_are_private = methods().should().bePrivate();
                    @ArchTest static final ArchRule no_boxing = noClasses().should()
                            .callMethod(java.lang.Integer.class, "valueOf", int.class);
                    @ArchTest static final ArchRule no_legacy_dependency = noClasses().that().resideInAPackage("..order..").should()
                            .dependOnClassesThat().resideInAPackage("..legacy..");
                    @ArchTest static final ArchRule services_end_with_Service = classes().that().resideInAPackage("..service..")
                            .should().haveSimpleNameEndingWith("Service");
                    @ArchTest static final ArchRule repositories_are_interfaces = classes().that().haveSimpleNameEndingWith("Repository")
                            .should().beInterfaces();
                    @ArchTest static void method_rule(Object classes) {}
                }
            """.trimIndent(),
        )
        val discoveries = project.service<ArchRuleProjectService>().discoveries().associateBy { it.id.name }
        fun details(rule: String): String {
            val discovery = discoveries.getValue(rule)
            return ArchUnitLensRuleOverviewFormatter.render(listOf(RuleOverviewItem(discovery, "BlindSpotRules.java")), ArchRuleScanMetrics())
        }
        fun spot(key: String) = ArchUnitLensBundle.message("overview.blindSpot", ArchUnitLensBundle.message(key), "139")
        val header = ArchUnitLensBundle.message("overview.blindSpots")

        val boxing = details("no_boxing")
        assertTrue(boxing, boxing.contains(header))
        assertTrue(boxing, boxing.contains(spot("blindSpot.boxing")))
        assertFalse(boxing, boxing.contains(ArchUnitLensBundle.message("blindSpot.enhancedFor")))

        val dependency = details("no_legacy_dependency")
        listOf("blindSpot.diamondAnonymousClass", "blindSpot.enclosingInstance", "blindSpot.recordPatternMerge").forEach { key ->
            assertTrue(dependency, dependency.contains(ArchUnitLensBundle.message("overview.blindSpot", ArchUnitLensBundle.message(key), "251")))
        }
        assertFalse(dependency, dependency.contains(ArchUnitLensBundle.message("blindSpot.boxing")))

        val methods = details("methods_are_public")
        assertTrue(methods, methods.contains(header))
        assertTrue(methods, methods.contains(ArchUnitLensBundle.message("overview.blindSpot", ArchUnitLensBundle.message("blindSpot.enumValuesMethod"), "159")))
        assertFalse(methods, methods.contains(ArchUnitLensBundle.message("blindSpot.enumValuesField")))

        // The class Outer$1 of an enum switch has no simple name, so it ends with no suffix and no selector of a suffix takes it.
        val services = details("services_end_with_Service")
        assertTrue(services, services.contains(ArchUnitLensBundle.message("overview.blindSpot", ArchUnitLensBundle.message("blindSpot.generatedClass"), "159")))

        listOf("repositories_are_interfaces", "methods_are_private").forEach { rule ->
            assertNotNull(rule, discoveries.getValue(rule).liveRule)
            assertFalse(rule, details(rule).contains(header))
        }
        assertNull(discoveries.getValue("method_rule").liveRule)
        assertFalse(details("method_rule").contains(header))
    }

    /** Issue #160: the selector of a supported code access rule is shown as its predicate. */
    fun testFormatsCodeAccessRuleSelectorAsItsPredicate() {
        myFixture.addFileToProject(
            "src/test/java/com/example/Util.java",
            "package com.example; public class Util { public static void reset() {} }",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/Aggregate.java",
            "package com.example; public @interface Aggregate {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/SelectorCodeAccessRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class SelectorCodeAccessRules {
                    @ArchTest static final ArchRule no_reset_calls_in_domain_aggregates = noClasses().that().resideInAPackage("..domain..")
                            .and().areAnnotatedWith(com.example.Aggregate.class)
                            .should().callMethod(com.example.Util.class, "reset");
                }
            """.trimIndent(),
        )

        val service = project.service<ArchRuleProjectService>()
        val output = ArchUnitLensRuleOverviewFormatter.render(
            service.discoveries().toOverviewItems("SelectorCodeAccessRules.java"),
            service.scanMetrics(),
        )

        assertTrue(output, output.contains(statusLine(ArchUnitLensBundle.message("overview.status.supported"))))
        assertTrue(
            output,
            output.contains(ArchUnitLensBundle.message("overview.predicate", "(resideInPackages(..domain..) AND areAnnotatedWith(com.example.Aggregate))")),
        )
        assertTrue(output, output.contains(ArchUnitLensBundle.message("overview.condition", "callMethod(com.example.Util.reset())")))
    }

    fun testFormatsMemberModifierConditionsWithTheirDslMethodNames() {
        myFixture.addFileToProject(
            "src/test/java/com/example/MemberModifierRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class MemberModifierRules {
                    @ArchTest static final ArchRule no_package_private_methods = noMethods().should().bePackagePrivate();
                    @ArchTest static final ArchRule no_non_final_methods = noMethods().should().notBeFinal();
                }
            """.trimIndent(),
        )

        val service = project.service<ArchRuleProjectService>()
        val output = ArchUnitLensRuleOverviewFormatter.render(
            service.discoveries().toOverviewItems("MemberModifierRules.java"),
            service.scanMetrics(),
        )

        assertTrue(output, output.contains(ArchUnitLensBundle.message("overview.condition", "bePackagePrivate")))
        assertTrue(output, output.contains(ArchUnitLensBundle.message("overview.condition", "notBeFinal")))
        assertFalse(output, output.contains("bePackage-private"))
    }

    fun testSearchMatchesDisplayedPredicateConditionAndSourceFileName() {
        myFixture.addFileToProject(
            "src/test/java/com/example/ServiceRules.java",
            structuredPredicateRule("ServiceRules", "svc_rule", "..svc..", "Service"),
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/ControllerRules.java",
            structuredPredicateRule("ControllerRules", "controller_rule", "..controller..", "Controller"),
        )
        val items = project.service<ArchRuleProjectService>().discoveries().map {
            RuleOverviewItem(it, it.descriptor.sourcePointer.virtualFile?.name)
        }
        fun search(query: String): List<String> = ArchUnitLensRuleOverviewFormatter
            .filteredDiscoveries(items, RuleOverviewFilter(searchQuery = query))
            .map { it.discovery.ruleName }

        assertEquals(listOf("controller_rule", "svc_rule"), search(""))
        assertEquals(listOf("svc_rule"), search("resideInPackages(..svc..)"))
        assertEquals(listOf("svc_rule"), search("haveSimpleNameEndingWith(Service)"))
        assertEquals(listOf("svc_rule"), search("servicerules.java"))
        assertEquals(listOf("controller_rule"), search("ControllerRules"))
        assertEmpty(search("ResideInPackages(patterns="))
        assertEmpty(search("HaveSimpleNameEndingWith(suffix="))
    }

    /** A layer rule has no selector, condition, or polarity, so its calls are shown and searched instead of placeholders (#168). */
    fun testALayerRuleShowsItsLayersAndConstraintsInsteadOfASelectorAndACondition() {
        myFixture.addArchUnitArchitecturesDeclaration()
        myFixture.addFileToProject(
            "src/test/java/com/example/LayerRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
                import static com.tngtech.archunit.library.Architectures.onionArchitecture;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class LayerRules {
                    @ArchTest
                    static final ArchRule layers = layeredArchitecture().consideringOnlyDependenciesInAnyPackage("com.example..")
                            .layer("Web").definedBy("..web..", "..rest..")
                            .optionalLayer("Data").definedBy("..data..")
                            .whereLayer("Web").mayNotBeAccessedByAnyLayer()
                            .whereLayer("Data").mayOnlyBeAccessedByLayers("Web")
                            .ignoreDependency("com.example.A", "com.example.B")
                            .withOptionalLayers(true);

                    @ArchTest
                    static final ArchRule blocked = layeredArchitecture().consideringAllDependencies()
                            .layer("Web").definedBy("..web..").ensureAllClassesAreContainedInArchitecture();

                    @ArchTest
                    static final ArchRule onion = onionArchitecture().adapter("rest", "..api..").domainModels("..model..", "..shared..")
                            .withOptionalLayers(true);

                    @ArchTest
                    static final ArchRule names = classes().should().haveSimpleNameEndingWith("Service");
                }
            """.trimIndent(),
        )
        val items = project.service<ArchRuleProjectService>().discoveries().toOverviewItems("LayerRules.java")

        fun details(rule: String): List<String> = ArchUnitLensRuleOverviewFormatter
            .renderDetails(items.single { it.discovery.ruleName == rule }, currentPackage = null)
            .lines().map { it.trim() }

        fun search(query: String): List<String> = ArchUnitLensRuleOverviewFormatter
            .filteredDiscoveries(items, RuleOverviewFilter(searchQuery = query))
            .map { it.discovery.ruleName }

        val selectorAndCondition = listOf("polarity", "predicate", "condition").map { ArchUnitLensBundle.message("overview.$it", "").trim() }

        val layers = details("layers")
        assertEquals(
            listOf(
                "consideringOnlyDependenciesInAnyPackage(com.example..)",
                "layer(Web).definedBy(..web.., ..rest..)",
                "optionalLayer(Data).definedBy(..data..)",
                "whereLayer(Web).mayNotBeAccessedByAnyLayer",
                "whereLayer(Data).mayOnlyBeAccessedByLayers(Web)",
                "ignoreDependency(com.example.A, com.example.B)",
                "withOptionalLayers(true)",
            ),
            layers.dropWhile { it != ArchUnitLensBundle.message("overview.layerRule") }.drop(1).take(7),
        )
        assertTrue(layers.toString(), ArchUnitLensBundle.message("overview.subject", ArchUnitLensBundle.message("overview.subject.layers")) in layers)
        assertTrue(items.single { it.discovery.ruleName == "layers" }.discovery.liveRule is LayerConventionRule)
        assertTrue(layers.toString(), ArchUnitLensBundle.message("overview.status", ArchUnitLensBundle.message("overview.status.supported")) in layers)
        assertTrue(layers.toString(), layers.none { line -> selectorAndCondition.any { line.startsWith(it) } })

        // The parts as the rule defines them, and the constraints that ArchUnit derives and a warning names.
        assertEquals(
            listOf(
                "domainModels(..model.., ..shared..)",
                "adapter(rest, ..api..)",
                "whereLayer(domain model).mayOnlyBeAccessedByLayers(domain service, application service, adapter)",
                "whereLayer(rest adapter).mayNotBeAccessedByAnyLayer",
                "withOptionalLayers(true)",
            ),
            details("onion").dropWhile { it != ArchUnitLensBundle.message("overview.layerRule") }.drop(1).take(5),
        )

        val blocked = details("blocked")
        assertFalse(blocked.toString(), ArchUnitLensBundle.message("overview.layerRule") in blocked)
        assertTrue(blocked.toString(), blocked.any { "ensureAllClassesAreContainedInArchitecture()" in it })
        assertTrue(blocked.toString(), blocked.none { line -> selectorAndCondition.any { line.startsWith(it) } })

        // Positive control: a rule of classes shows all three.
        val names = details("names")
        assertTrue(names.toString(), selectorAndCondition.all { label -> names.any { it.startsWith(label) } })

        assertEquals(listOf("layers"), search("whereLayer(Data)"))
        assertEquals(listOf("layers"), search("..rest.."))
        assertEquals(listOf("onion"), search("domainModels(..model.."))
        assertEquals(listOf("blocked", "layers", "onion"), search(ArchUnitLensBundle.message("overview.subject.layers")).sorted())
        assertEmpty(search("layerRule("))
        assertEmpty(search("unknown"))
    }

    fun testSearchSkipsThePlaceholdersOfAnEntryWithoutARuleCallChain() {
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/junit/ArchTest.java",
            "package com.tngtech.archunit.junit; public @interface ArchTest {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/MixedRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class MixedRules {
                    @ArchTest
                    static void method_rule(Object classes) {}

                    // A chain without should() shows the condition "unknown".
                    @ArchTest
                    final ArchRule instance_rule = classes().that().areInterfaces();
                }
            """.trimIndent(),
        )
        val items = project.service<ArchRuleProjectService>().discoveries().toOverviewItems("MixedRules.java")
        fun search(query: String): List<String> = ArchUnitLensRuleOverviewFormatter
            .filteredDiscoveries(items, RuleOverviewFilter(searchQuery = query))
            .map { it.discovery.ruleName }
        val methodDetails = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = items.filter { it.discovery.ruleName == "method_rule" },
            metrics = ArchRuleScanMetrics(),
            filter = RuleOverviewFilter(showDiagnostics = false),
        )

        assertEquals(listOf("instance_rule", "method_rule"), search("").sorted())
        assertTrue(methodDetails.contains(ArchUnitLensBundle.message("overview.subject.notDetermined")))
        assertFalse(methodDetails.contains("unknown", ignoreCase = true))
        val instanceDetails = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = items.filter { it.discovery.ruleName == "instance_rule" },
            metrics = ArchRuleScanMetrics(),
            filter = RuleOverviewFilter(showDiagnostics = false),
        )
        assertTrue(instanceDetails.contains(ArchUnitLensBundle.message("overview.condition", "unknown")))
        assertEquals(listOf("instance_rule"), search("unknown"))
        assertEquals(listOf("method_rule"), search(ArchUnitLensBundle.message("overview.unsupported.declaration.archTestMethod")))
        assertEquals(listOf("method_rule"), search(ArchUnitLensBundle.message("overview.hint.declaration.archTestMethod")))
    }

    private fun structuredPredicateRule(
        className: String,
        ruleName: String,
        packagePattern: String,
        suffix: String,
    ): String =
        """
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class $className {
                @ArchTest
                static final ArchRule $ruleName = classes().that().resideInAPackage("$packagePattern").and().areNotInterfaces()
                        .should().haveSimpleNameEndingWith("$suffix");
            }
        """.trimIndent()

    fun testScanDiagnosticsShowExcludedCandidateCountOnlyWhenCandidatesAreExcluded() {
        myFixture.addFileToProject("src/test/java/com/example/KeptRules.java", controllerSuffixRule("KeptRules", "kept_rule"))
        myFixture.addFileToProject(
            "src/test/java/com/example/generated/ExcludedRules.java",
            controllerSuffixRule("ExcludedRules", "excluded_rule"),
        )
        val service = project.service<ArchRuleProjectService>()
        val state = service<ArchUnitLensSettings>().state
        val excludedLine = ArchUnitLensBundle.message("overview.scan.excluded", 1, 0, 1)
        val excludedLinePrefix = ArchUnitLensBundle.message("overview.scan.excluded", "", "", "").substringBefore(':')
        fun render(showDiagnostics: Boolean = true): List<String> = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = service.discoveries().toOverviewItems("KeptRules.java"),
            metrics = service.scanMetrics(),
            filter = RuleOverviewFilter(showDiagnostics = showDiagnostics),
        ).lines()
        state.excludedPathFragments = "generated"
        val excludedOutput = render()
        assertEquals(listOf("kept_rule"), service.discoveries().map { it.ruleName })
        assertEquals(1, excludedOutput.count { it == excludedLine })
        assertEquals(excludedOutput.indexOfFirst { it.startsWith(scanLabelPrefix()) } + 1, excludedOutput.indexOf(excludedLine))
        assertFalse(render(showDiagnostics = false).any { it.startsWith(excludedLinePrefix) })

        state.excludedPathFragments = ""
        val unexcludedOutput = render()
        assertEquals(listOf("excluded_rule", "kept_rule"), service.discoveries().map { it.ruleName }.sorted())
        assertTrue(unexcludedOutput.any { it.startsWith(scanLabelPrefix()) })
        assertFalse(unexcludedOutput.any { it.startsWith(excludedLinePrefix) })
    }

    fun testEmptyCurrentPackageResultReportsProjectTotalInsteadOfNotDiscovered() {
        myFixture.addFileToProject("src/test/java/com/example/KeptRules.java", controllerSuffixRule("KeptRules", "kept_rule"))
        val service = project.service<ArchRuleProjectService>()
        fun render(packageName: String): String {
            val snapshot = service.discoverySnapshot(packageName)
            return ArchUnitLensRuleOverviewFormatter.render(
                discoveries = snapshot.discoveries.toOverviewItems("KeptRules.java"),
                metrics = snapshot.scanMetrics,
                filter = RuleOverviewFilter(currentPackage = packageName, currentPackageOnly = true),
            )
        }

        val matching = render("com.example.controller")
        assertEquals(listOf("kept_rule"), service.discoverySnapshot("com.example.controller").discoveries.map { it.ruleName })
        assertTrue(matching.contains("kept_rule"))
        assertFalse(matching.contains(ArchUnitLensBundle.message("overview.empty.packageFiltered", 1)))

        val unrelated = render("com.other")
        assertEquals(emptyList<String>(), service.discoverySnapshot("com.other").discoveries.map { it.ruleName })
        assertTrue(unrelated.lines().contains(ArchUnitLensBundle.message("overview.empty.packageFiltered", 1)))
        assertTrue(unrelated.lines().contains(ArchUnitLensBundle.message("overview.empty.packageFiltered.hint")))
        assertFalse(unrelated.contains(ArchUnitLensBundle.message("overview.empty.noRules")))
        assertFalse(unrelated.contains(ArchUnitLensBundle.message("overview.empty.guidance")))
    }

    fun testEmptyDiscoveryDescribesIndexDiscoveryWithoutAskingToOpenRuleSources() {
        val service = project.service<ArchRuleProjectService>()
        val emptyProject = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = service.discoveries().toOverviewItems(null),
            metrics = service.scanMetrics(),
            filter = RuleOverviewFilter(currentPackage = "com.example", currentPackageOnly = true),
        )
        assertTrue(emptyProject.lines().contains(ArchUnitLensBundle.message("overview.empty.noRules")))
        assertTrue(emptyProject.contains(ArchUnitLensBundle.message("overview.empty.guidance")))
        assertFalse(emptyProject.contains("Open Java"))
        assertFalse(emptyProject.contains("open rule sources", ignoreCase = true))
        assertFalse(emptyProject.contains(ArchUnitLensBundle.message("overview.empty.packageFiltered", 0)))
        assertFalse(emptyProject.contains(ArchUnitLensBundle.message("overview.empty.cause.header")))

        val withRules = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = emptyList(),
            metrics = ArchRuleScanMetrics(supportedRules = 1),
            filter = RuleOverviewFilter(currentPackage = "com.example", currentPackageOnly = true),
        )
        assertFalse(withRules.contains(ArchUnitLensBundle.message("overview.empty.guidance")))
    }

    fun testEmptyStateCauseLinesAreIndependentOfScanDiagnosticsVisibility() {
        val metrics = ArchRuleScanMetrics(
            indexedJavaCandidateFiles = 2,
            excludedGeneratedSourceFiles = 1,
            excludedDirectoryFiles = 3,
        )
        val output = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = emptyList(),
            metrics = metrics,
            filter = RuleOverviewFilter(showDiagnostics = false),
            emptyStateDiagnosis = RuleOverviewEmptyStateDiagnosis(archUnitOnClasspath = false),
        )

        val causes = listOf(
            ArchUnitLensBundle.message("overview.empty.cause.header"),
            ArchUnitLensBundle.message("overview.empty.cause.noArchUnit"),
            ArchUnitLensBundle.message("overview.empty.cause.excluded", 4, 1, 3),
            ArchUnitLensBundle.message("overview.empty.cause.formMismatch", 2),
        )
        assertEquals(causes.joinToString("\n", postfix = "\n"), output.substring(output.indexOf(causes.first())))
    }

    fun testEmptyStateNamesCandidatesIgnoredOutsideSourceRootsOnlyWhenThereAreSome() {
        val causeLine = ArchUnitLensBundle.message("overview.empty.cause.outsideSourceRoot", 2)
        fun renderEmpty(ignored: Int) = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = emptyList(),
            metrics = ArchRuleScanMetrics(ignoredOutsideSourceRootFiles = ignored),
            filter = RuleOverviewFilter(showDiagnostics = false),
            emptyStateDiagnosis = RuleOverviewEmptyStateDiagnosis(archUnitOnClasspath = true),
        )

        val withIgnored = renderEmpty(ignored = 2)
        assertEquals(1, withIgnored.lines().count { it == causeLine.lines().first() })
        assertTrue(withIgnored.contains(ArchUnitLensBundle.message("overview.empty.cause.header")))
        assertTrue(withIgnored.contains(causeLine))
        assertFalse(renderEmpty(ignored = 0).contains(ArchUnitLensBundle.message("overview.empty.cause.header")))
    }

    fun testEmptyStateCountsArchIgnoredAndUnresolvedAnnotationMembersOnlyWhenThereAreSome() {
        fun renderEmpty(metrics: ArchRuleScanMetrics) = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = emptyList(),
            metrics = metrics,
            filter = RuleOverviewFilter(showDiagnostics = false),
            emptyStateDiagnosis = RuleOverviewEmptyStateDiagnosis(archUnitOnClasspath = true),
        )
        val ignoredCause = ArchUnitLensBundle.message("overview.empty.cause.archIgnored", 3)
        val unresolvedCause = ArchUnitLensBundle.message("overview.empty.cause.unresolvedAnnotation", 2)

        val both = renderEmpty(ArchRuleScanMetrics(archIgnoredMembers = 3, unresolvedAnnotationMembers = 2))
        assertTrue(both.contains(ArchUnitLensBundle.message("overview.empty.cause.header")))
        assertEquals(listOf(ignoredCause, unresolvedCause).joinToString("\n", postfix = "\n"), both.substring(both.indexOf(ignoredCause)))

        val onlyIgnored = renderEmpty(ArchRuleScanMetrics(archIgnoredMembers = 3))
        assertTrue(onlyIgnored.contains(ignoredCause))
        assertFalse(onlyIgnored.contains(unresolvedCause))
        val onlyUnresolved = renderEmpty(ArchRuleScanMetrics(unresolvedAnnotationMembers = 2))
        assertTrue(onlyUnresolved.contains(unresolvedCause))
        assertFalse(onlyUnresolved.contains(ignoredCause))
        assertFalse(renderEmpty(ArchRuleScanMetrics()).contains(ArchUnitLensBundle.message("overview.empty.cause.header")))
    }

    fun testScanDiagnosticsCountArchIgnoredAndUnresolvedAnnotationMembersBesideListedRules() {
        myFixture.addFileToProject("src/test/java/com/example/KeptRules.java", controllerSuffixRule("KeptRules", "kept_rule"))
        val service = project.service<ArchRuleProjectService>()
        val items = service.discoveries().toOverviewItems("KeptRules.java")
        val ignoredLine = ArchUnitLensBundle.message("overview.scan.archIgnored", 3)
        val unresolvedLine = ArchUnitLensBundle.message("overview.scan.unresolvedAnnotation", 2)
        fun render(
            metrics: ArchRuleScanMetrics,
            showDiagnostics: Boolean = true,
        ): List<String> = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = items,
            metrics = metrics,
            filter = RuleOverviewFilter(showDiagnostics = showDiagnostics),
        ).lines()
        val metrics = service.scanMetrics().copy(archIgnoredMembers = 3, unresolvedAnnotationMembers = 2)

        val output = render(metrics)
        assertEquals(1, output.count { it == ignoredLine })
        assertEquals(1, output.count { it == unresolvedLine })
        assertTrue(output.any { it.contains("kept_rule") })
        assertFalse(render(metrics, showDiagnostics = false).any { it == ignoredLine || it == unresolvedLine })
        // Positive control: without left-out members neither line appears.
        val withoutLeftOut = render(service.scanMetrics())
        assertTrue(withoutLeftOut.any { it.startsWith(scanLabelPrefix()) })
        assertFalse(withoutLeftOut.any { it == ignoredLine || it == unresolvedLine })
    }

    fun testShowsTheVerdictBaselineOfALiveRuleOverAllTestClassesThatRunIt() {
        myFixture.addFileToProject("com/example/ArchitectureRules.java", controllerSuffixRule("ArchitectureRules", "controllers_end_with_controller"))
        val discovery = project.service<ArchRuleProjectService>().discoveries().single()
        val path = discovery.executionPaths.single()
        val prefix = ArchUnitLensBundle.message("overview.baseline", "", "").substringBefore(":")
        fun baselineLines(
            liveRule: Boolean,
            vararg baselines: VerdictBaseline,
        ): List<String> {
            val shown = discovery.copy(
                liveRule = discovery.liveRule?.takeIf { liveRule },
                executionPaths = baselines.map { path.copy(baseline = it) },
            )
            val output = ArchUnitLensRuleOverviewFormatter.render(listOf(RuleOverviewItem(shown, "ArchitectureRules.java")), ArchRuleScanMetrics())
            return output.lines().map { it.trim() }.filter { it.startsWith(prefix) }
        }
        fun unverified(version: String) = ArchUnitLensBundle.message("overview.baseline.unverified", version)
        val unknown = ArchUnitLensBundle.message("overview.baseline.unknown")

        assertEquals(
            listOf(ArchUnitLensBundle.message("overview.baseline", "1.5.1", "17, 21")),
            baselineLines(true, VerdictBaseline(ArchUnitVersion(1, 5, 1), listOf(17, 21))),
        )
        assertEquals(
            listOf(ArchUnitLensBundle.message("overview.baseline", "1.4.1, 1.5.1", "21")),
            baselineLines(true, VerdictBaseline(ArchUnitVersion(1, 5, 1), listOf(21)), VerdictBaseline(ArchUnitVersion(1, 4, 1), listOf(21))),
        )
        assertEquals(
            listOf(ArchUnitLensBundle.message("overview.baseline", unverified("1.6.0"), "21, ${unverified("26")}, $unknown")),
            baselineLines(true, VerdictBaseline(ArchUnitVersion(1, 6, 0), listOf(21, 26, null))),
        )
        assertEquals(listOf(ArchUnitLensBundle.message("overview.baseline", unknown, unknown)), baselineLines(true, VerdictBaseline.UNKNOWN))
        // A metadata-only rule gives no verdict, so it has no baseline.
        assertEquals(emptyList<String>(), baselineLines(false, VerdictBaseline(ArchUnitVersion(1, 5, 1), listOf(21))))
        assertEquals(
            listOf(ArchUnitLensBundle.message("overview.baseline", "1.5.1-SNAPSHOT", "21")),
            baselineLines(true, VerdictBaseline(ArchUnitVersion.parse("1.5.1-SNAPSHOT"), listOf(21))),
        )
        // The class rule is judged with every ArchUnit that runs it, also with one that a dependency rule is not evaluated for.
        assertEquals(
            listOf(ArchUnitLensBundle.message("overview.baseline", "1.0.0, 1.4.1", "17, 21")),
            baselineLines(true, VerdictBaseline(ArchUnitVersion(1, 0, 0), listOf(17)), VerdictBaseline(ArchUnitVersion(1, 4, 1), listOf(21))),
        )
    }

    private fun controllerSuffixRule(
        className: String,
        ruleName: String,
    ): String =
        """
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class $className {
                @ArchTest
                static final ArchRule $ruleName = classes().that().resideInAPackage("..controller..")
                        .should().haveSimpleNameEndingWith("Controller");
            }
        """.trimIndent()

    /**
     * Files of one name are told apart by their directory, after their module when the modules differ; a file whose name
     * no other file has shows no location.
     */
    fun testGroupByFileNamesTheModuleOfFilesOfOneNameInDifferentModules() {
        fun item(
            url: String,
            module: String?,
            name: String = "Rules.java",
        ) = RuleOverviewItem(
            DiscoveredArchRule(
                RuleId("com.example.Rules", RuleMemberKind.FIELD, url.substringAfterLast('/')),
                RuleDescriptor(SubjectKind.Classes, unresolvedSourcePointer(), AnalyzeScope.All, PredicateExpr.All, ConditionExpr.Leaf("condition"), null, SupportStatus.Supported),
                liveRule = null,
            ),
            sourceFileName = name,
            sourceFileUrl = url,
            declaringModule = module,
        )
        val app = item("file:///work/app/src/test/java/com/example/Rules.java", "app")
        val lib = item("file:///work/lib/src/test/java/com/example/Rules.java", "lib")
        val sameModule = item("file:///work/lib/src/test/java/com/other/Rules.java", "lib")
        val unique = item("file:///work/app/src/test/java/com/example/Other.java", "app", name = "Other.java")

        val modulesDiffer = ArchUnitLensRuleOverviewFormatter.groupByFile(listOf(app, lib, unique)).associate { it.fileUrl to it.location }
        assertEquals("[app] /work/app/src/test/java/com/example", modulesDiffer.getValue(app.sourceFileUrl))
        assertEquals("[lib] /work/lib/src/test/java/com/example", modulesDiffer.getValue(lib.sourceFileUrl))
        assertNull(modulesDiffer.getValue(unique.sourceFileUrl))

        // Positive control of the other branch: files of one name in the same module show their directory only.
        val oneModule = ArchUnitLensRuleOverviewFormatter.groupByFile(listOf(lib, sameModule)).associate { it.fileUrl to it.location }
        assertEquals("/work/lib/src/test/java/com/example", oneModule.getValue(lib.sourceFileUrl))
        assertEquals("/work/lib/src/test/java/com/other", oneModule.getValue(sameModule.sourceFileUrl))
    }

    private fun statusLine(status: String): String = ArchUnitLensBundle.message("overview.status", status)

    private fun List<DiscoveredArchRule>.toOverviewItems(
        sourceFileName: String?,
    ): List<RuleOverviewItem> = map { RuleOverviewItem(it, sourceFileName) }

    private fun scanLabelPrefix(): String = ArchUnitLensBundle
        .message("overview.scan", "", "", "", "", "", "", "", "", "", "", "")
        .substringBefore(" ")

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()
}
