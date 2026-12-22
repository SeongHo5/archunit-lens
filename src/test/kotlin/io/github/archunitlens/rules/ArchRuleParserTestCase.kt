package io.github.archunitlens.rules

import com.intellij.psi.PsiFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.addArchUnitJavaModifierDeclaration
import io.github.archunitlens.testing.addTestDataSources

/**
 * The fixture of a test that parses rules. The project has the ArchUnit entry points and the types of `stubs/ruleTypes`
 * that the rules name; interface naming, for example, resolves its `beAssignableTo` target at parse time.
 */
abstract class ArchRuleParserTestCase : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addTestDataSources("stubs/ruleTypes")
        myFixture.addArchUnitJavaModifierDeclaration()
    }

    protected fun parseSingleRule(code: String): LiveArchRule {
        val source = findSingleSource(code)
        val discovery = ArchRuleParser.discover(source)
        return discovery?.liveRule ?: error("Expected supported ArchUnit Lens rule: ${discovery?.descriptor}")
    }

    protected fun discoverSingleRule(code: String): DiscoveredArchRule {
        val source = findSingleSource(code)
        return ArchRuleParser.discover(source) ?: error("Expected discovered ArchUnit Lens rule")
    }

    protected fun findSingleSource(code: String): ArchRuleSource {
        val file = configureJava(code)
        val sources = ArchRuleSourceFinder.findInFile(file)
        assertEquals(1, sources.size)
        return sources.single() as ArchRuleSource
    }

    protected fun configureJava(code: String): PsiFile = myFixture.configureByText("ArchitectureRules.java", code)

    protected fun exactRule(
        initializer: String,
        entryPoint: String,
    ): String = """
        import com.tngtech.archunit.junit.ArchTest;
        import com.tngtech.archunit.lang.ArchRule;
        import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.$entryPoint;
        class ArchitectureRules {
            @ArchTest static final ArchRule rule = $initializer;
        }
    """.trimIndent()

    protected fun classConventionRule(
        predicate: String,
        condition: String,
    ): String = """
        import com.tngtech.archunit.junit.ArchTest;
        import com.tngtech.archunit.lang.ArchRule;
        import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
        class ArchitectureRules {
            @ArchTest static final ArchRule rule = classes().that().$predicate.should().$condition;
        }
    """.trimIndent()

    protected fun DiscoveredArchRule.unsupportedReason(): UnsupportedReason = (descriptor.supportStatus as SupportStatus.Unsupported).reason

    protected fun assertReasons(cases: List<ReasonCase>) {
        val mismatches = cases.mapNotNull { case ->
            val discovered = discoverSingleRule(exactRule(case.initializer, case.entryPoint))
            val actual = (discovered.descriptor.supportStatus as? SupportStatus.Unsupported)?.reason
            if (discovered.liveRule == null && actual == case.expected) {
                null
            } else {
                "${case.id}: expected ${case.expected} but was $actual (liveRule=${discovered.liveRule})"
            }
        }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    protected class ReasonCase(
        val id: String,
        val initializer: String,
        val entryPoint: String,
        val expected: UnsupportedReason,
    )

    protected fun invalidPackageIdentifier(
        methodName: String,
        position: Int,
        identifier: String,
    ): UnsupportedReason = UnsupportedReason.UnsupportedArgument(
        methodName,
        position,
        "invalid package identifier '$identifier': ${PackagePattern.invalidReason(identifier)}",
    )

    protected fun addSignatureCodeAccessTypeStubs() {
        myFixture.addTestDataSources("stubs/signatureParameterTypes")
    }

    protected fun addMemberConventionStubs() {
        myFixture.addTestDataSources("stubs/memberRuleTypes")
    }
}
