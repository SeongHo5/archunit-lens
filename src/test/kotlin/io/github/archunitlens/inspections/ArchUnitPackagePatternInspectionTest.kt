package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.addTestDataSources
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.testData
import io.github.archunitlens.ui.ArchUnitLensRuleOverviewFormatter
import io.github.archunitlens.ui.RuleOverviewItem

/**
 * Live warnings for ArchUnit package identifiers with `*`, inner `..`, capture groups, and alternations, and the
 * metadata-only fallback for identifiers that ArchUnit rejects when a rule is created.
 */
class ArchUnitPackagePatternInspectionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    fun testPackageDependencyBanMatchesWildcardCaptureAndAlternationPatterns() {
        addRules("packagePatternDependencyBan")
        myFixture.addTestDataSources("javaSources/packagePatterns")

        assertWarnings(
            "shop/service/order/OrderHandler.java",
            warning("order_types_should_not_use_infrastructure", dependency("shop.infrastructure.Database", "..infrastructure..")),
        )
        assertWarnings("shop/service/OrderRegistry.java")
        assertWarnings(
            "shop/domain/Order.java",
            warning("domain_should_not_use_example_modules", dependency("com.example.billing.Invoice", "com.example.(*)..")),
            warning("domain_should_not_use_api_or_web", dependency("shop.web.Controller", "..[api|web]..")),
        )
    }

    fun testClassNameSuffixRuleMatchesWildcardCaptureAndAlternationPatterns() {
        addRules("packagePatternClassSuffix")
        myFixture.addTestDataSources("javaSources/packagePatterns")

        assertWarnings("shop/service/order/OrderHandler.java", warning("order_types_should_end_with_service"))
        assertWarnings("shop/service/OrderRegistry.java")
        assertWarnings("com/example/billing/Invoice.java", warning("example_modules_should_end_with_component"))
        assertWarnings("com/example/Registry.java")
        assertWarnings("shop/web/Controller.java", warning("api_and_web_types_should_end_with_endpoint"))
        assertWarnings("shop/webapp/PageController.java")
    }

    fun testClassConventionMatchesWildcardCaptureAndAlternationPatterns() {
        addRules("packagePatternClassConvention")
        myFixture.addTestDataSources("javaSources/packagePatterns")

        assertWarnings(
            "shop/service/order/OrderHandler.java",
            warning("order_types_should_be_interfaces", ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface")),
        )
        val outsideExampleModules = ArchUnitLensBundle.message("inspection.problem.class.outsidePackages", "com.example.(*)..")
        assertWarnings("shop/service/OrderRegistry.java", warning("registries_should_reside_in_example_modules", outsideExampleModules))
        assertWarnings("com/example/Registry.java", warning("registries_should_reside_in_example_modules", outsideExampleModules))
        assertWarnings("com/example/billing/BillingRegistry.java")
        assertWarnings(
            "shop/web/Controller.java",
            warning(
                "api_and_web_types_should_not_be_controllers",
                ArchUnitLensBundle.message("inspection.problem.class.forbiddenSuffix", "Controller"),
            ),
        )
        assertWarnings("shop/webapp/PageController.java")
    }

    fun testResolvedPackageArrayMatchesWildcardPattern() {
        addRules("packagePatternResolvedArray")
        myFixture.addTestDataSources("javaSources/packagePatterns")

        assertWarnings(
            "shop/service/order/OrderHandler.java",
            warning("order_package_types_should_be_interfaces", ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface")),
        )
        assertWarnings("shop/service/OrderRegistry.java")
    }

    fun testInvalidPackageIdentifiersStayMetadataOnlyAndShowTheReason() {
        addRules("packagePatternInvalidIdentifiers")
        myFixture.addTestDataSources("javaSources/packagePatterns")

        val controlRule = "service_types_should_not_use_infrastructure"
        val control = warning(controlRule, dependency("shop.infrastructure.Database", "..infrastructure.."))
        assertWarnings("shop/service/OrderRegistry.java", control)
        assertWarnings("shop/service/order/OrderHandler.java", control)

        val expectedReasons = mapOf(
            "triple_dot_dependency_source" to invalidPackageIdentifier(
                "resideInAPackage",
                0,
                "shop...service",
                "Package Identifier may not contain more than two '.' in a row",
            ),
            "double_star_class_suffix" to invalidPackageIdentifier(
                "resideInAPackage",
                0,
                "shop.**",
                "Package Identifier may not contain more than one '*' in a row",
            ),
            "double_dot_capture_convention" to invalidPackageIdentifier(
                "resideInAPackage",
                0,
                "shop.(..)",
                "Package Identifier does not support capturing via (..), use (**) instead",
            ),
            "brackets_without_alternative_target" to invalidPackageIdentifier(
                "resideInAnyPackage",
                1,
                "shop.[infrastructure]",
                "Package Identifier does not allow alternation brackets '[]' without specifying any alternative via '|' inside",
            ),
        )
        val service = project.service<ArchRuleProjectService>()
        val discoveries = service.discoveries()
        val discoveriesByRule = discoveries.associateBy { it.ruleName }
        assertEquals(expectedReasons.keys + controlRule, discoveriesByRule.keys)
        expectedReasons.forEach { (ruleName, reason) ->
            val discovery = discoveriesByRule.getValue(ruleName)
            assertNull(ruleName, discovery.liveRule)
            assertEquals(ruleName, SupportStatus.Unsupported(reason), discovery.descriptor.supportStatus)
        }
        assertEquals(listOf(controlRule), service.rulesForPackage("shop.service").map { it.ruleName })

        val overview = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = discoveries.map { RuleOverviewItem(it, "ArchitectureRules.java") },
            metrics = service.scanMetrics(),
        )
        expectedReasons.values.forEach { reason ->
            val label = ArchUnitLensBundle.message("overview.unsupported.argument", reason.methodName, reason.position + 1, reason.kind)
            assertTrue("Rule Overview must show '$label'", overview.contains(label))
        }
    }

    fun testMixedUnsupportedTargetPackageListStaysMetadataOnlyInLookupAndInspection() {
        addRules("packagePatternMixedTargetList")
        myFixture.addFileToProject(
            "src/test/java/com/example/infrastructure/OrderRepository.java",
            "package com.example.infrastructure; public class OrderRepository {}",
        )
        myFixture.configureByText("OrderService.java", testData("javaSources/mixedPackageList/OrderService.java"))

        val service = project.service<ArchRuleProjectService>()
        val discoveries = service.discoveriesForPackage("com.example.domain").associateBy { it.ruleName }
        assertEquals(
            setOf("domain_should_not_depend_on_unsupported_package_list", "domain_should_not_depend_on_infrastructure"),
            discoveries.keys,
        )
        val mixedList = discoveries.getValue("domain_should_not_depend_on_unsupported_package_list")
        assertTrue(mixedList.liveRule == null)
        assertTrue(mixedList.descriptor.supportStatus is SupportStatus.Unsupported)
        assertEquals(
            listOf("domain_should_not_depend_on_infrastructure"),
            service.rulesForPackage("com.example.domain").map { it.ruleName },
        )

        val highlights = myFixture.checkedHighlighting()
        assertTrue(highlights.any { it.description?.contains("domain_should_not_depend_on_infrastructure") == true })
        assertTrue(
            highlights.none {
                it.description?.contains("domain_should_not_depend_on_unsupported_package_list") == true
            },
        )
    }

    private fun addRules(name: String) {
        myFixture.addFileToProject("src/test/java/com/example/ArchitectureRules.java", testData("archrules/$name.java"))
    }

    private fun assertWarnings(
        path: String,
        vararg expected: List<String>,
    ) {
        val file = myFixture.findFileInTempDir("src/test/java/$path") ?: error("Missing Java fixture $path")
        myFixture.configureFromExistingVirtualFile(file)
        val warnings = myFixture.checkedHighlighting().archUnitLensWarnings().mapNotNull { it.description }
        assertEquals("$path: $warnings", expected.size, warnings.size)
        expected.forEach { fragments ->
            assertTrue("$path: $warnings must contain $fragments", warnings.any { warning -> fragments.all { warning.contains(it) } })
        }
    }

    private fun warning(
        ruleName: String,
        vararg details: String,
    ): List<String> = listOf(ruleLinePrefix("ArchitectureRules.$ruleName")) + details

    /** Every dependency in the fixtures is a field type. */
    private fun dependency(
        targetQualifiedName: String,
        forbiddenPackagePattern: String,
    ): String = ArchUnitLensBundle.message(
        "inspection.problem.dependency",
        ArchUnitLensBundle.message("inspection.problem.dependency.fieldType"),
        targetQualifiedName,
        forbiddenPackagePattern,
    )

    private fun invalidPackageIdentifier(
        methodName: String,
        position: Int,
        identifier: String,
        archUnitReason: String,
    ): UnsupportedReason.UnsupportedArgument = UnsupportedReason.UnsupportedArgument(
        methodName,
        position,
        "invalid package identifier '$identifier': $archUnitReason",
    )
}
