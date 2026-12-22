package io.github.archunitlens.rules

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.testData

class TrailingRuleModifierParserTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        // Expression references resolve package members by directory, so constant owners live at the source root.
        myFixture.addJdkStubs("java.lang.String")
        myFixture.addFileToProject(
            "com/example/Reasons.java",
            "package com.example; public class Reasons { public static final String SHARED = \"shared reason\"; }",
        )
        listOf(
            "java/lang/Throwable.java" to "package java.lang; public class Throwable { public void printStackTrace() {} }",
            "com/example/Service.java" to "package com.example; public @interface Service {}",
            "com/example/Value.java" to "package com.example; public @interface Value {}",
            "com/example/Mapper.java" to "package com.example; public interface Mapper {}",
            "com/example/Proxy.java" to "package com.example; public @interface Proxy {}",
        ).forEach { (path, code) -> myFixture.addFileToProject("src/test/java/$path", code) }
    }

    fun testIssueShapesKeepEverySupportedBaseRuleLive() {
        val shapes = listOf(
            ".because(\"a\" + \"b\")" to ExpectedModifiers("ab", RuleModifier.Because("ab")),
            ".because(REASON)" to ExpectedModifiers("constant reason", RuleModifier.Because("constant reason")),
            ".allowEmptyShould(true)" to ExpectedModifiers(null, RuleModifier.AllowEmptyShould(true)),
            ".as(\"Services keep their suffix\")" to
                ExpectedModifiers(null, RuleModifier.As("Services keep their suffix")),
            ".because(\"x\").allowEmptyShould(true)" to
                ExpectedModifiers("x", RuleModifier.Because("x"), RuleModifier.AllowEmptyShould(true)),
        )

        supportedBaseRules.forEach { (family, base) ->
            val plain = discover(base)
            assertEquals(family, SupportStatus.Supported, plain.descriptor.supportStatus)
            shapes.forEach { (suffix, expected) ->
                val modified = discover(base + suffix)
                assertSameVerdict("$family$suffix", plain, modified)
                assertEquals("$family$suffix", expected.reason, modified.descriptor.reason)
                assertEquals("$family$suffix", expected.reason, modified.liveRule?.reason)
                assertEquals("$family$suffix", expected.modifiers, modified.descriptor.ruleModifiers)
            }
        }
    }

    fun testEveryModifierOrderStaysLiveAndKeepsEveryModifierInSourceOrder() {
        val modifiers = listOf(
            ".because(\"r\")" to RuleModifier.Because("r"),
            ".as(\"d\")" to RuleModifier.As("d"),
            ".allowEmptyShould(true)" to RuleModifier.AllowEmptyShould(true),
        )
        val orders = modifiers.permutations()
        assertEquals(6, orders.size)

        supportedBaseRules.forEach { (family, base) ->
            val plain = discover(base)
            orders.forEach { order ->
                val suffix = order.joinToString(separator = "") { it.first }
                val modified = discover(base + suffix)
                val becauseFollowsAs = order.indexOfFirst { it.second is RuleModifier.Because } >
                    order.indexOfFirst { it.second is RuleModifier.As }
                val expectedReason = "r".takeIf { becauseFollowsAs }
                assertSameVerdict("$family$suffix", plain, modified)
                assertEquals("$family$suffix", expectedReason, modified.descriptor.reason)
                assertEquals("$family$suffix", expectedReason, modified.liveRule?.reason)
                assertEquals("$family$suffix", order.map { it.second }, modified.descriptor.ruleModifiers)
            }
        }
    }

    fun testReasonIsTheBecauseTextAfterTheLastDescriptionOverride() {
        val base = supportedBaseRules.first().second
        val plain = discover(base)
        mapOf(
            ".because(\"a\").because(\"b\")" to "a, because b",
            ".because(\"a\").as(\"X\")" to null,
            ".because(\"a\").as(\"X\").because(\"b\")" to "b",
            ".as(\"X\").because(\"a\").allowEmptyShould(true).because(\"b\")" to "a, because b",
            ".because(\"a\").as(\"first\").because(\"b\").as(\"second\").because(\"c\")" to "c",
            ".because(reasonHelper()).as(\"X\").because(\"b\")" to "b",
            ".because(\"a\").as(descriptionHelper()).because(\"b\")" to "b",
            ".as(\"X\").because(\"a\").because(reasonHelper())" to null,
        ).forEach { (suffix, reason) ->
            val discovered = discover(base + suffix)
            assertSameVerdict(suffix, plain, discovered)
            assertEquals(suffix, reason, discovered.descriptor.reason)
            assertEquals(suffix, reason, discovered.liveRule?.reason)
        }

        val repeated = discover(
            base + ".because(\"a\").as(\"first\").allowEmptyShould(false).because(\"b\").as(\"second\").allowEmptyShould(true)",
        )
        assertSameVerdict("repeated", plain, repeated)
        assertNull(repeated.liveRule?.reason)
        assertEquals(
            listOf(
                RuleModifier.Because("a"),
                RuleModifier.As("first"),
                RuleModifier.AllowEmptyShould(false),
                RuleModifier.Because("b"),
                RuleModifier.As("second"),
                RuleModifier.AllowEmptyShould(true),
            ),
            repeated.descriptor.ruleModifiers,
        )
    }

    fun testRootCallNamedLikeAModifierIsNeverStripped() {
        listOf("otherRule.because(\"x\")", "because(\"x\")").forEach { initializer ->
            val discovered = discover(initializer)
            assertNull(initializer, discovered.liveRule)
            assertEquals(
                initializer,
                SupportStatus.Unsupported(UnsupportedReason.UnsupportedEntryPoint("because")),
                discovered.descriptor.supportStatus,
            )
            assertEquals(initializer, SubjectKind.CustomTransformer("because"), discovered.descriptor.subject)
            assertTrue(initializer, discovered.descriptor.ruleModifiers.isEmpty())
            assertNull(initializer, discovered.descriptor.reason)
        }
    }

    fun testSubjectRootIsKeptWhenOnlyModifiersFollowIt() {
        val discovered = discover("classes().because(\"x\").as(\"y\")")

        assertNull(discovered.liveRule)
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.UnsupportedCall("classes", 0, UnsupportedCallKind.INCOMPLETE_CHAIN)),
            discovered.descriptor.supportStatus,
        )
        assertEquals(SubjectKind.Classes, discovered.descriptor.subject)
        assertEquals(
            listOf(RuleModifier.Because("x"), RuleModifier.As("y")),
            discovered.descriptor.ruleModifiers,
        )
        assertNull(discovered.descriptor.reason)
    }

    fun testBecauseConstantFoldsAndNonConstantReasonKeepsTheRuleLiveWithoutText() {
        val base = supportedBaseRules.first().second
        mapOf(
            "\"a\" + \"b\"" to "ab",
            "REASON" to "constant reason",
            "\"Reason: \" + REASON + '!'" to "Reason: constant reason!",
            "com.example.Reasons.SHARED" to "shared reason",
            "(\"parenthesized\")" to "parenthesized",
        ).forEach { (argument, reason) ->
            val discovered = discover("$base.because($argument)")
            assertEquals(argument, SupportStatus.Supported, discovered.descriptor.supportStatus)
            assertEquals(argument, reason, discovered.descriptor.reason)
            assertEquals(argument, reason, discovered.liveRule?.reason)
        }

        listOf("reasonHelper()", "mutableReason", "\"Reason: \" + mutableReason", "null").forEach { argument ->
            val discovered = discover("$base.because($argument)")
            assertEquals(argument, SupportStatus.Supported, discovered.descriptor.supportStatus)
            assertNotNull(argument, discovered.liveRule)
            assertNull(argument, discovered.descriptor.reason)
            assertNull(argument, discovered.liveRule?.reason)
            assertEquals(argument, listOf(RuleModifier.Because(null)), discovered.descriptor.ruleModifiers)
        }

        val partlyUnknown = discover("$base.because(\"a\").because(reasonHelper())")
        assertEquals(SupportStatus.Supported, partlyUnknown.descriptor.supportStatus)
        assertNull(partlyUnknown.liveRule?.reason)
    }

    fun testDescriptionAndEmptyShouldValuesAreMetadataOnly() {
        val base = supportedBaseRules.first().second
        val discovered = discover("$base.as(descriptionHelper()).allowEmptyShould(emptyShouldAllowed())")

        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
        assertNull(discovered.liveRule?.reason)
        assertEquals(
            listOf(RuleModifier.As(null), RuleModifier.AllowEmptyShould(null)),
            discovered.descriptor.ruleModifiers,
        )
    }

    fun testCallAfterAModifierKeepsTheWholeRuleMetadataOnly() {
        // The reason names the first modifier that a call follows, at its index in the chain.
        listOf(
            "classes().that().resideInAPackage(\"..service..\").should().haveSimpleNameEndingWith(\"Service\")" +
                ".because(\"x\").andShould().notBeInterfaces()" to ("because" to 5),
            "classes().that().resideInAPackage(\"..service..\").as(\"d\").should().haveSimpleNameEndingWith(\"Service\")" to ("as" to 3),
            "classes().that().resideInAPackage(\"..service..\").should().allowEmptyShould(true)" +
                ".haveSimpleNameEndingWith(\"Service\")" to ("allowEmptyShould" to 4),
            "noClasses().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat().as(\"d\")" +
                ".resideInAPackage(\"..adapter..\")" to ("as" to 5),
            "noClasses().should().callMethod(java.lang.Throwable.class, \"printStackTrace\").because(\"x\")" +
                ".orShould().callMethod(java.lang.Throwable.class, \"printStackTrace\")" to ("because" to 3),
            "methods().that().areDeclaredInClassesThat().resideInAPackage(\"..util..\").should().beStatic()" +
                ".allowEmptyShould(true).andShould().beStatic()" to ("allowEmptyShould" to 6),
            "noFields().should().beAnnotatedWith(com.example.Value.class).as(\"d\")" +
                ".orShould().beAnnotatedWith(com.example.Value.class)" to ("as" to 3),
            "classes().should(customCondition()).because(\"x\").andShould().notBeInterfaces()" to ("because" to 2),
        ).forEach { (initializer, modifier) ->
            val discovered = discover(initializer)
            val (name, index) = modifier
            assertNull(initializer, discovered.liveRule)
            assertEquals(
                initializer,
                SupportStatus.Unsupported(UnsupportedReason.UnsupportedCall(name, index, UnsupportedCallKind.MISPLACED_RULE_MODIFIER)),
                discovered.descriptor.supportStatus,
            )
        }
    }

    fun testModifierWithWrongArityKeepsTheRuleMetadataOnly() {
        val base = supportedBaseRules.first().second
        mapOf(
            ".because()" to UnsupportedReason.InvalidArity("because", "1", 0),
            ".because(\"a\", \"b\")" to UnsupportedReason.InvalidArity("because", "1", 2),
            ".as()" to UnsupportedReason.InvalidArity("as", "1", 0),
            ".allowEmptyShould(true).as(\"a\", \"b\")" to UnsupportedReason.InvalidArity("as", "1", 2),
            ".allowEmptyShould()" to UnsupportedReason.InvalidArity("allowEmptyShould", "1", 0),
        ).forEach { (suffix, reason) ->
            val discovered = discover(base + suffix)
            assertNull(suffix, discovered.liveRule)
            assertEquals(suffix, SupportStatus.Unsupported(reason), discovered.descriptor.supportStatus)
        }
    }

    fun testModifiersOnAnIncompleteChainCannotMakeTheRuleLive() {
        listOf(
            "classes().should().because(\"x\")",
            "classes().that().resideInAPackage(\"..service..\").because(\"x\")",
            "noClasses().allowEmptyShould(true)",
        ).forEach { initializer ->
            val discovered = discover(initializer)
            assertNull(initializer, discovered.liveRule)
            assertTrue(initializer, discovered.descriptor.supportStatus is SupportStatus.Unsupported)
        }
    }

    fun testHelperBackedConditionKeepsModifierMetadataWithoutBecomingLive() {
        val discovered = discover(
            "classes().that().resideInAPackage(\"..domain..\").should(customCondition())" +
                ".as(\"Domain invariant\").allowEmptyShould(true).because(\"invariant\")",
        )

        assertNull(discovered.liveRule)
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.HelperBackedCustomCondition),
            discovered.descriptor.supportStatus,
        )
        assertEquals(ConditionExpr.Leaf("customCondition()"), discovered.descriptor.condition)
        assertEquals("invariant", discovered.descriptor.reason)
        assertEquals(
            listOf(
                RuleModifier.As("Domain invariant"),
                RuleModifier.AllowEmptyShould(true),
                RuleModifier.Because("invariant"),
            ),
            discovered.descriptor.ruleModifiers,
        )
    }

    fun testUnsupportedEntryPointsKeepTheirReasonAndBecauseText() {
        val layered = discover(
            "layeredArchitecture().consideringAllDependencies().layer(\"Service\").definedBy(\"..service..\")" +
                ".whereLayer(\"Service\").mayNotBeAccessedByAnyLayer().because(REASON)",
        )
        assertNull(layered.liveRule)
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.UnsupportedEntryPoint("layeredArchitecture")),
            layered.descriptor.supportStatus,
        )
        assertEquals("constant reason", layered.descriptor.reason)

        val slices = discover("slices().matching(\"..(*)..\").as(\"Modules\").should().beFreeOfCycles()")
        assertNull(slices.liveRule)
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.UnsupportedEntryPoint("slices")),
            slices.descriptor.supportStatus,
        )
        assertTrue(slices.descriptor.ruleModifiers.isEmpty())
    }

    private data class ExpectedModifiers(
        val reason: String?,
        val modifiers: List<RuleModifier>,
    ) {
        constructor(reason: String?, vararg modifiers: RuleModifier) : this(reason, modifiers.toList())
    }

    private val supportedBaseRules = listOf(
        "class name suffix" to
            "classes().that().resideInAPackage(\"..service..\").should().haveSimpleNameEndingWith(\"Service\")",
        "package dependency ban" to
            "noClasses().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat()" +
            ".resideInAPackage(\"..adapter..\")",
        "forbidden annotation" to
            "noClasses().that().resideInAPackage(\"..domain..\").should().beAnnotatedWith(com.example.Service.class)",
        "annotation exclusivity" to
            "classes().that().areAnnotatedWith(\"com.example.Mapper\").should().notBeAnnotatedWith(\"com.example.Secondary\")",
        "interface naming" to
            "classes().that().haveSimpleNameEndingWith(\"Mapper\").should().beInterfaces().andShould()" +
            ".beAssignableTo(\"com.example.Mapper\")",
        "class meta-annotation" to
            "classes().that().areInterfaces().should().notBeMetaAnnotatedWith(\"com.example.Proxy\")",
        "method meta-annotation" to
            "methods().that().areDeclaredInClassesThat().areInterfaces().should()" +
            ".notBeMetaAnnotatedWith(\"com.example.Proxy\")",
        "code access" to
            "noClasses().should().callMethod(java.lang.Throwable.class, \"printStackTrace\")",
        "class convention" to
            "classes().that().resideInAPackage(\"..service..\").should().notBeInterfaces().andShould()" +
            ".haveSimpleNameNotEndingWith(\"Impl\")",
        "positive member convention" to
            "methods().that().areDeclaredInClassesThat().resideInAPackage(\"..util..\").should().beStatic()",
        "negative member convention" to
            "noFields().should().beAnnotatedWith(com.example.Value.class)",
    )

    private fun assertSameVerdict(
        message: String,
        plain: DiscoveredArchRule,
        modified: DiscoveredArchRule,
    ) {
        assertEquals(message, SupportStatus.Supported, modified.descriptor.supportStatus)
        assertEquals(message, plain.liveRule?.javaClass, modified.liveRule?.javaClass)
        assertEquals(
            message,
            plain.descriptor,
            modified.descriptor.copy(
                sourcePointer = plain.descriptor.sourcePointer,
                reason = plain.descriptor.reason,
                ruleModifiers = plain.descriptor.ruleModifiers,
            ),
        )
    }

    private fun discover(initializer: String): DiscoveredArchRule {
        val file = myFixture.configureByText(
            "ArchitectureRules.java",
            ruleTemplate.replace("RULE_INITIALIZER", initializer),
        )
        val source = ArchRuleSourceFinder.findInFile(file).single()
        return ArchRuleParser.discover(source) ?: error("Expected discovered ArchUnit Lens rule for $initializer")
    }

    private val ruleTemplate = testData("archrules/trailingModifierRuleTemplate.java")

    private fun <T> List<T>.permutations(): List<List<T>> = if (size <= 1) {
        listOf(this)
    } else {
        flatMap { head -> (this - head).permutations().map { tail -> listOf(head) + tail } }
    }
}
