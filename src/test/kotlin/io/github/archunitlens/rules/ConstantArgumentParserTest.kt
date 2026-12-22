package io.github.archunitlens.rules

import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.testing.RealJdkProjectDescriptor
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.testData

/**
 * Issue #156: a DSL argument whose value is a compile-time constant expression (JLS 15.29) is read like the same
 * string literal, whether the constant is declared in the rule class, in another class, or in a library, and whether it
 * is a single constant or a concatenation of constants. Any other argument keeps the rule metadata-only with a reason
 * that names it. The real JDK is the library, so `String` constants and `JarFile.MANIFEST_NAME` resolve as in a project.
 */
class ConstantArgumentParserTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/example/shared/Layers.java", fixture("Layers.java"))
        myFixture.addFileToProject("com/example/shared/Entity.java", fixture("Entity.java"))
    }

    fun testConstantArgumentsParseToTheSameRulesAsTheirLiterals() {
        val discoveries = discover("ConstantArgumentRules.java")
        val twins = listOf("same_class", "other_class", "concatenation", "pattern", "type_name", "member", "access", "library")
        assertEquals(twins.size * 2, discoveries.size)

        twins.forEach { twin ->
            val literal = discoveries.getValue("${twin}_literal")
            val constant = discoveries.getValue("${twin}_constant")
            val literalRule = literal.liveRule ?: error("$twin literal must be live: ${literal.descriptor.supportStatus}")
            val constantRule = constant.liveRule ?: error("$twin constant must be live: ${constant.descriptor.supportStatus}")
            assertEquals(twin, literalRule, constantRule.withIdentityOf(literalRule))
            assertEquals(twin, literal.descriptor, constant.descriptor.copy(sourcePointer = literal.descriptor.sourcePointer))
        }
        assertEquals(
            ConditionExpr.HaveSimpleNameEndingWith("Controller", required = true),
            (discoveries.getValue("other_class_constant").liveRule as ClassConventionRule).condition,
        )
        assertEquals(
            listOf("com.example.web..", "com.example.persistence.."),
            discoveries.getValue("concatenation_constant").liveRule.dependencyTargetPackagePatterns,
        )
        assertEquals(
            ConditionExpr.HaveSimpleNameEndingWith("META-INF/MANIFEST.MF", required = false),
            (discoveries.getValue("library_constant").liveRule as ClassConventionRule).condition,
        )
    }

    fun testArgumentsThatAreNotCompileTimeConstantsKeepTheRuleMetadataOnlyWithTheirReason() {
        val discoveries = discover("NonConstantArgumentRules.java")
        val invalidPackage = "..domain..."

        assertEquals(
            mapOf(
                "non_final_field" to UnsupportedReason.UnsupportedArgument("haveSimpleNameEndingWith", 0, "dynamic reference"),
                "final_field_with_call_initializer" to UnsupportedReason.UnsupportedArgument("haveSimpleNameEndingWith", 0, "dynamic reference"),
                "null_constant" to UnsupportedReason.UnsupportedArgument("haveSimpleNameEndingWith", 0, "dynamic reference"),
                "method_call" to UnsupportedReason.UnsupportedArgument("haveSimpleNameEndingWith", 0, "helper call"),
                "concatenation_with_non_constant" to UnsupportedReason.UnsupportedArgument("haveSimpleNameEndingWith", 0, "custom expression"),
                // A dependency rule reads its package lists as any class rule: literals or one constant array.
                "second_argument_non_constant" to UnsupportedReason.UnsupportedArgument("resideInAnyPackage", 0, "package list must be the only argument"),
                "invalid_constant_package" to UnsupportedReason.UnsupportedArgument(
                    "resideInAPackage",
                    0,
                    "invalid package identifier '$invalidPackage': ${PackagePattern.invalidReason(invalidPackage)}",
                ),
                "string_constant_owner" to UnsupportedReason.UnsupportedArgument("callMethod", 0, "string constant"),
            ),
            discoveries.filterKeys { it != "constant_description" }.mapValues { (name, discovered) ->
                assertNull(name, discovered.liveRule)
                (discovered.descriptor.supportStatus as SupportStatus.Unsupported).reason
            },
        )
    }

    /** `as(...)` stays literal-only by design; the positive control is the `because(...)` of the same rule. */
    fun testAsDescriptionStaysLiteralOnlyWhileBecauseFoldsTheSameConstant() {
        val discovered = discover("NonConstantArgumentRules.java").getValue("constant_description")

        assertNotNull(discovered.liveRule)
        assertEquals(
            listOf(RuleModifier.As(null), RuleModifier.Because("Entities are named")),
            discovered.descriptor.ruleModifiers,
        )
        assertEquals("Entities are named", discovered.liveRule?.reason)
    }

    private fun discover(fileName: String): Map<String, DiscoveredArchRule> {
        val file = myFixture.addFileToProject("com/example/rules/$fileName", fixture(fileName))
        return ArchRuleSourceFinder.findInFile(file)
            .mapNotNull(ArchRuleParser::discover)
            .associateBy { it.ruleName }
    }

    private fun LiveArchRule.withIdentityOf(other: LiveArchRule): LiveArchRule = when (this) {
        is ClassConventionRule -> copy(id = other.id, sourcePointer = other.sourcePointer)
        is MemberConventionRule -> copy(id = other.id, sourcePointer = other.sourcePointer)
        is LayerConventionRule -> copy(id = other.id, sourcePointer = other.sourcePointer)
    }

    private fun fixture(fileName: String): String = testData("constantArguments/$fileName")
}
