package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import com.intellij.openapi.projectRoots.JavaSdk
import com.intellij.openapi.projectRoots.Sdk
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.NoClassesCodeAccessRule
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedReason.UnresolvedSymbol
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import java.nio.file.Path

/** Issue #134: rule type names are JVM binary names, so `Outer$Nested` matches a nested type and `Outer.Nested` does not. */
class NestedTypeNameInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = nestedTypeNameJdkDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        nestedTypeNameSources.forEach { (path, name) -> myFixture.addFileToProject(path, testData(name)) }
    }

    fun testAnnotatedWithStringsAreBinaryNamesAndClassLiteralsUseBinaryNames() {
        assertEquals(
            setOf("selected_by_binary_name", "selected_by_class_literal", "meta_selected_by_binary_name", "tagged_needs_canonical_name"),
            warnedRules("com/example/tagged/Tagged.java"),
        )
        val predicates = liveRules<ClassConventionRule>().associate { it.ruleName to it.predicate }
        assertEquals(PredicateExpr.AreAnnotatedWith("com.example.shared.Outer\$Nested"), predicates["selected_by_class_literal"])
        assertEquals(PredicateExpr.AreAnnotatedWith("com.example.shared.Outer.Nested"), predicates["selected_by_canonical_name"])
    }

    fun testAssignableAndImplementResolveBinaryNamesOnly() {
        assertEquals(
            setOf("adapters_assignable_by_binary_name", "port_methods_are_static", "gateways_assignable_by_binary_name"),
            warnedRules("com/example/adapters/Adapters.java"),
        )
        assertEquals(
            listOf("BrokenAdapter", "serve", "OrderGateway"),
            warnings("com/example/adapters/Adapters.java").map { it.first },
        )
        val gatewayDescription = myFixture.doHighlighting()
            .single { it.description.orEmpty().contains("gateways_assignable_by_binary_name") }
            .description.orEmpty()
        assertEquals(
            ArchUnitLensBundle.message("inspection.problem.class.assignableTo", "com.example.shared.Outer\$Port"),
            gatewayDescription.lines()[1],
        )
    }

    fun testCanonicalNestedNamesThatMustResolveStayMetadataOnly() {
        val discoveries = project.service<ArchRuleProjectService>().discoveries().associateBy { it.ruleName }
        mapOf(
            "adapters_assignable_by_canonical_name" to UnresolvedSymbol("beAssignableTo", "com.example.shared.Outer.Port"),
            "gateways_assignable_by_canonical_name" to UnresolvedSymbol("beAssignableTo", "com.example.shared.Outer.Port"),
            "port_methods_by_canonical_name" to UnresolvedSymbol("implement", "com.example.shared.Outer.Port"),
            "tagged_methods_return_helper_by_canonical_name" to UnresolvedSymbol("haveRawReturnType", "com.example.shared.Outer.Helper"),
            "meta_selected_by_canonical_name" to UnresolvedSymbol("areMetaAnnotatedWith", "com.example.shared.Outer.Meta"),
        ).forEach { (ruleName, reason) ->
            val discovery = discoveries.getValue(ruleName)
            assertNull(ruleName, discovery.liveRule)
            assertEquals(ruleName, SupportStatus.Unsupported(reason), discovery.descriptor.supportStatus)
        }
        listOf("meta_selected_by_binary_name", "gateways_assignable_by_binary_name", "port_methods_are_static", "tagged_methods_return_helper")
            .forEach { ruleName -> assertNotNull(ruleName, discoveries.getValue(ruleName).liveRule) }
    }

    fun testMemberRulesMatchNestedAnnotationAndRawReturnTypeByBinaryName() {
        val warnings = warnings("com/example/members/Members.java")
        assertEquals(
            listOf(
                "describe" to "tagged_methods_are_static",
                "describe" to "tagged_methods_return_helper",
                "help" to "no_nested_helper_calls",
            ),
            warnings,
        )
    }

    fun testCodeAccessRulesStoreBinaryOwnerAndParameterNames() {
        val condition = liveRules<NoClassesCodeAccessRule>().single { it.ruleName == "no_nested_helper_calls" }.condition
        assertEquals(
            ConditionExpr.CallMethod(
                "com.example.shared.Outer\$Helper",
                "help",
                listOf("com.example.shared.Outer\$Helper"),
            ),
            condition,
        )
        assertTrue(warnedRules("com/example/members/Members.java").contains("no_nested_helper_calls"))
    }

    fun testLegacyAnnotationExclusivityMatchesBinaryNames() {
        assertEquals(
            setOf(
                "selected_by_binary_name",
                "selected_by_class_literal",
                "meta_selected_by_binary_name",
                "tagged_needs_canonical_name",
                "legacy_nested_exclusive",
            ),
            warnedRules("com/example/tagged/LegacyTagged.java"),
        )
    }

    private inline fun <reified T> liveRules(): List<T> = project.service<ArchRuleProjectService>().discoveries()
        .mapNotNull { it.liveRule as? T }

    private fun warnedRules(path: String): Set<String> = warnings(path).mapTo(mutableSetOf()) { it.second }

    /** Each rule of each warning as `highlighted text to rule`, in the order of the warnings. */
    private fun warnings(path: String): List<Pair<String, String>> {
        myFixture.configureFromTempProjectFile(path)
        val highlights = myFixture.doHighlighting()
        assertOneWarningPerElementAndRequirement(highlights)
        return highlights
            .filter { violatedRuleNames(it.description) != null }
            .sortedWith(compareBy({ it.startOffset }, { it.description }))
            .flatMap { warning ->
                val text = myFixture.file.text.substring(warning.startOffset, warning.endOffset)
                violatedRuleNames(warning.description).orEmpty().map { rule -> text to rule }
            }
    }

    private fun testData(name: String): String = Path
        .of("src/test/testData/nestedTypeNames", name)
        .toFile()
        .readText()
}

private val nestedTypeNameSources = listOf(
    "com/example/ArchitectureRules.java" to "ArchitectureRules.java",
    "com/example/shared/Outer.java" to "Outer.java",
    "com/example/tagged/Tagged.java" to "Tagged.java",
    "com/example/tagged/LegacyTagged.java" to "LegacyTagged.java",
    "com/example/adapters/Adapters.java" to "Adapters.java",
    "com/example/members/Members.java" to "Members.java",
)

private val nestedTypeNameJdkDescriptor = object : LightProjectDescriptor() {
    override fun getSdk(): Sdk = JavaSdk.getInstance().createJdk("Nested type name JDK", System.getProperty("java.home"), false)
}
