package io.github.archunitlens.rules

import com.intellij.psi.PsiFile
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.testing.RealJdkAndArchUnitProjectDescriptor
import io.github.archunitlens.testing.addArchUnitJUnitDeclarations

/**
 * The fixture of a test that parses layer and onion rules. Their chains resolve against the real ArchUnit JAR, and a reason
 * names the index of its call in the chain.
 */
abstract class LayerRuleParserTestCase : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkAndArchUnitProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitJUnitDeclarations()
        myFixture.addFileToProject("com/example/Order.java", "package com.example; public class Order { public static class Line {} }")
        myFixture.addFileToProject(
            "com/example/Names.java",
            "package com.example; public class Names { public static final String SERVICE = \"Service\"; static final String ROOT = \"com.example\"; " +
                "static String mutable = \"Service\"; static final boolean OPTIONAL = true; }",
        )
    }

    protected fun layerRule(initializer: String): LayerRule {
        val discovered = discover("rule" to initializer).second.getValue("rule")
        assertNull(initializer, discovered.unsupportedReason())
        val rule = discovered.liveRule as? LayerConventionRule ?: error("$initializer is no live layer rule: $discovered")
        assertEquals(rule.layerRule, discovered.descriptor.layerRule)
        return rule.layerRule
    }

    /** Each rule has its reason and no layer rule, and is not live. */
    protected fun assertReasons(vararg shapes: Pair<String, Pair<String, UnsupportedReason>>) {
        val discoveries = discover(*shapes.map { (name, shape) -> name to shape.first }.toTypedArray()).second
        val mismatches = shapes.mapNotNull { (name, shape) ->
            val discovered = discoveries.getValue(name)
            val actual = discovered.unsupportedReason()
            val consistent = discovered.liveRule == null && discovered.descriptor.layerRule == null
            "$name: expected ${shape.second}, actual $actual (${discovered.descriptor.layerRule})".takeIf { actual != shape.second || !consistent }
        }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    protected fun discover(vararg rules: Pair<String, String>): Pair<PsiFile, Map<String, DiscoveredArchRule>> = discover(
        rules.toList(),
        LAYERED_IMPORT,
        "static String name() { return \"Name\"; } static final com.tngtech.archunit.base.DescribedPredicate<com.tngtech.archunit.core.domain.JavaClass> PREDICATE = null;",
    )

    protected fun discover(
        rules: List<Pair<String, String>>,
        imports: String,
        members: String,
    ): Pair<PsiFile, Map<String, DiscoveredArchRule>> {
        val file = rulesFile(rules.joinToString("\n") { (name, initializer) -> "@ArchTest static final ArchRule $name = $initializer;" } + "\n" + members, imports)
        val discoveries = ArchRuleSourceFinder.findInFile(file).associate { it.ruleName to ArchRuleParser.discover(it) }
        return file to rules.associate { (name, _) -> name to checkNotNull(discoveries[name]) { "$name was not discovered" } }
    }

    protected fun rulesFile(
        members: String,
        imports: String,
        otherClass: String = "",
    ): PsiFile = myFixture.configureByText(
        "Rules.java",
        """
            package com.example;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            $imports
            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class Rules {
            $members
            }
            $otherClass
        """.trimIndent(),
    )

    protected fun DiscoveredArchRule.unsupportedReason(): UnsupportedReason? = (descriptor.supportStatus as? SupportStatus.Unsupported)?.reason

    protected fun argument(
        methodName: String,
        position: Int,
        kind: String,
        callIndex: Int,
    ): UnsupportedReason = UnsupportedReason.UnsupportedArgument(methodName, position, kind, callIndex)

    protected fun call(
        methodName: String,
        callIndex: Int,
        kind: UnsupportedCallKind,
    ): UnsupportedReason = UnsupportedReason.UnsupportedCall(methodName, callIndex, kind)

    protected companion object {
        const val LAYERED_IMPORT = "import static com.tngtech.archunit.library.Architectures.layeredArchitecture;"
        const val ALL = "layeredArchitecture().consideringAllDependencies()"
        const val ONION = "com.tngtech.archunit.library.Architectures.onionArchitecture()"
        const val TWO_LAYERS = "$ALL.layer(\"Web\").definedBy(\"..web..\").layer(\"Service\").definedBy(\"..service..\")"
    }
}
