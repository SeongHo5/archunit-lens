package io.github.archunitlens.rules

import com.intellij.testFramework.fixtures.BasePlatformTestCase

/** Parses the class predicate and condition leaves of `classes().that()...should()...` rules. */
class ClassLeafParserTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addArchUnitJavaModifierDeclaration()
    }

    fun testSimpleNameLeavesParseAsPredicatesAndConditions() {
        assertParsed(
            "haveSimpleName(\"A\")" to PredicateExpr.HaveSimpleName("A", expected = true),
            "doNotHaveSimpleName(\"A\")" to PredicateExpr.HaveSimpleName("A", expected = false),
            "haveSimpleNameStartingWith(\"A\")" to PredicateExpr.HaveSimpleNameStartingWith("A", expected = true),
            "haveSimpleNameNotStartingWith(\"A\")" to PredicateExpr.HaveSimpleNameStartingWith("A", expected = false),
            "haveSimpleNameContaining(\"A\")" to PredicateExpr.HaveSimpleNameContaining("A", expected = true),
            "haveSimpleNameNotContaining(\"A\")" to PredicateExpr.HaveSimpleNameContaining("A", expected = false),
        )
        assertParsedConditions(
            "haveSimpleName(\"A\")" to ConditionExpr.HaveSimpleName("A", required = true),
            "notHaveSimpleName(\"A\")" to ConditionExpr.HaveSimpleName("A", required = false),
            "haveSimpleNameStartingWith(\"A\")" to ConditionExpr.HaveSimpleNameStartingWith("A", required = true),
            "haveSimpleNameNotStartingWith(\"A\")" to ConditionExpr.HaveSimpleNameStartingWith("A", required = false),
            "haveSimpleNameContaining(\"A\")" to ConditionExpr.HaveSimpleNameContaining("A", required = true),
            "haveSimpleNameNotContaining(\"A\")" to ConditionExpr.HaveSimpleNameContaining("A", required = false),
        )
    }

    fun testSimpleNameLeavesRejectArgumentsThatAreNotOneStringLiteral() {
        assertRejected(
            "constant" to Rejected(
                "should().haveSimpleName(NAME)",
                UnsupportedReason.UnsupportedArgument("haveSimpleName", 0, "dynamic reference"),
            ),
            "noArgument" to Rejected(
                "that().haveSimpleNameContaining().should().beInterfaces()",
                UnsupportedReason.InvalidArity("haveSimpleNameContaining", "1", 0),
            ),
            "twoArguments" to Rejected(
                "that().doNotHaveSimpleName(\"A\", \"B\").should().beInterfaces()",
                UnsupportedReason.InvalidArity("doNotHaveSimpleName", "1", 2),
            ),
            "describedPredicate" to Rejected(
                "should().haveSimpleNameNotStartingWith(prefix())",
                UnsupportedReason.UnsupportedArgument("haveSimpleNameNotStartingWith", 0, "helper call"),
            ),
            // ArchUnit names the predicate doNotHaveSimpleName and the condition notHaveSimpleName.
            "conditionNameAsPredicate" to Rejected(
                "that().notHaveSimpleName(\"A\").should().beInterfaces()",
                UnsupportedReason.UnsupportedOrAmbiguousRuleChain,
            ),
            "predicateNameAsCondition" to Rejected(
                "should().doNotHaveSimpleName(\"A\")",
                UnsupportedReason.UnsupportedOrAmbiguousRuleChain,
            ),
        )
    }

    fun testFullNameLeavesParseAsPredicatesAndConditions() {
        assertParsed(
            "haveFullyQualifiedName(\"a.B\$C\")" to PredicateExpr.HaveFullyQualifiedName("a.B\$C", expected = true),
            "doNotHaveFullyQualifiedName(\"a.B\")" to PredicateExpr.HaveFullyQualifiedName("a.B", expected = false),
            "haveNameMatching(\".*Service\")" to PredicateExpr.HaveNameMatching(".*Service", expected = true),
            "haveNameNotMatching(\".*Service\")" to PredicateExpr.HaveNameMatching(".*Service", expected = false),
        )
        assertParsedConditions(
            "haveFullyQualifiedName(\"a.B\")" to ConditionExpr.HaveFullyQualifiedName("a.B", required = true),
            "notHaveFullyQualifiedName(\"a.B\")" to ConditionExpr.HaveFullyQualifiedName("a.B", required = false),
            "haveNameMatching(\".*Service\")" to ConditionExpr.HaveNameMatching(".*Service", required = true),
            "haveNameNotMatching(\".*Service\")" to ConditionExpr.HaveNameMatching(".*Service", required = false),
        )
    }

    /** ArchUnit has no `haveNameStartingWith`, `haveNameContaining`, or `haveNameEndingWith` for classes. */
    fun testFullNameLeavesRejectInvalidPatternsAndNamesArchUnitDoesNotDeclare() {
        assertRejected(
            "invalidPatternPredicate" to Rejected(
                "that().haveNameMatching(\"[\").should().beInterfaces()",
                UnsupportedReason.UnsupportedArgument("haveNameMatching", 0, "invalid regular expression: Unclosed character class"),
            ),
            "invalidPatternCondition" to Rejected(
                "should().haveNameNotMatching(\"(\")",
                UnsupportedReason.UnsupportedArgument("haveNameNotMatching", 0, "invalid regular expression: Unclosed group"),
            ),
            "constant" to Rejected(
                "should().haveFullyQualifiedName(NAME)",
                UnsupportedReason.UnsupportedArgument("haveFullyQualifiedName", 0, "dynamic reference"),
            ),
            "classLiteral" to Rejected(
                "that().doNotHaveFullyQualifiedName(String.class).should().beInterfaces()",
                UnsupportedReason.UnsupportedArgument("doNotHaveFullyQualifiedName", 0, "class literal"),
            ),
            "conditionNameAsPredicate" to Rejected(
                "that().notHaveFullyQualifiedName(\"a.B\").should().beInterfaces()",
                UnsupportedReason.UnsupportedOrAmbiguousRuleChain,
            ),
            "memberNegationName" to Rejected(
                "should().notHaveNameMatching(\".*\")",
                UnsupportedReason.UnsupportedOrAmbiguousRuleChain,
            ),
            "nameStartingWith" to Rejected(
                "should().haveNameStartingWith(\"a\")",
                UnsupportedReason.UnsupportedOrAmbiguousRuleChain,
            ),
        )
    }

    fun testDeclarationPositionLeavesParseAsPredicatesAndConditions() {
        assertParsed(
            "areTopLevelClasses()" to PredicateExpr.HavePosition(ClassPosition.TOP_LEVEL, expected = true),
            "areNotTopLevelClasses()" to PredicateExpr.HavePosition(ClassPosition.TOP_LEVEL, expected = false),
            "areNestedClasses()" to PredicateExpr.HavePosition(ClassPosition.NESTED, expected = true),
            "areNotNestedClasses()" to PredicateExpr.HavePosition(ClassPosition.NESTED, expected = false),
            "areMemberClasses()" to PredicateExpr.HavePosition(ClassPosition.MEMBER, expected = true),
            "areNotMemberClasses()" to PredicateExpr.HavePosition(ClassPosition.MEMBER, expected = false),
            "areInnerClasses()" to PredicateExpr.HavePosition(ClassPosition.INNER, expected = true),
            "areNotInnerClasses()" to PredicateExpr.HavePosition(ClassPosition.INNER, expected = false),
            "areAnonymousClasses()" to PredicateExpr.HavePosition(ClassPosition.ANONYMOUS, expected = true),
            "areNotAnonymousClasses()" to PredicateExpr.HavePosition(ClassPosition.ANONYMOUS, expected = false),
            "areLocalClasses()" to PredicateExpr.HavePosition(ClassPosition.LOCAL, expected = true),
            "areNotLocalClasses()" to PredicateExpr.HavePosition(ClassPosition.LOCAL, expected = false),
        )
        assertParsedConditions(
            "beTopLevelClasses()" to ConditionExpr.HavePosition(ClassPosition.TOP_LEVEL, required = true),
            "notBeTopLevelClasses()" to ConditionExpr.HavePosition(ClassPosition.TOP_LEVEL, required = false),
            "beNestedClasses()" to ConditionExpr.HavePosition(ClassPosition.NESTED, required = true),
            "notBeNestedClasses()" to ConditionExpr.HavePosition(ClassPosition.NESTED, required = false),
            "beMemberClasses()" to ConditionExpr.HavePosition(ClassPosition.MEMBER, required = true),
            "notBeMemberClasses()" to ConditionExpr.HavePosition(ClassPosition.MEMBER, required = false),
            "beInnerClasses()" to ConditionExpr.HavePosition(ClassPosition.INNER, required = true),
            "notBeInnerClasses()" to ConditionExpr.HavePosition(ClassPosition.INNER, required = false),
            "beAnonymousClasses()" to ConditionExpr.HavePosition(ClassPosition.ANONYMOUS, required = true),
            "notBeAnonymousClasses()" to ConditionExpr.HavePosition(ClassPosition.ANONYMOUS, required = false),
            "beLocalClasses()" to ConditionExpr.HavePosition(ClassPosition.LOCAL, required = true),
            "notBeLocalClasses()" to ConditionExpr.HavePosition(ClassPosition.LOCAL, required = false),
        )
    }

    fun testDeclarationPositionLeavesRejectArgumentsAndConditionNamesAsPredicates() {
        assertRejected(
            "argument" to Rejected(
                "that().areNestedClasses(\"x\").should().beInterfaces()",
                UnsupportedReason.InvalidArity("areNestedClasses", "0", 1),
            ),
            "conditionNameAsPredicate" to Rejected(
                "that().beInnerClasses().should().beInterfaces()",
                UnsupportedReason.UnsupportedOrAmbiguousRuleChain,
            ),
            "predicateNameAsCondition" to Rejected(
                "should().areLocalClasses()",
                UnsupportedReason.UnsupportedOrAmbiguousRuleChain,
            ),
        )
    }

    private fun assertParsed(vararg cases: Pair<String, PredicateExpr>) {
        val mismatches = cases.mapNotNull { (predicate, expected) ->
            val rule = parse("that().$predicate.should().beInterfaces()") as? ClassConventionRule
            val expectedRule = ConditionExpr.BeInterfaces(required = true)
            if (rule?.predicate == expected && rule.condition == expectedRule) null else "$predicate: $rule"
        }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    private fun assertParsedConditions(vararg cases: Pair<String, ConditionExpr>) {
        val mismatches = cases.mapNotNull { (condition, expected) ->
            val rule = parse("should().$condition") as? ClassConventionRule
            if (rule?.predicate == PredicateExpr.All && rule.condition == expected) null else "$condition: $rule"
        }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    private fun assertRejected(vararg cases: Pair<String, Rejected>) {
        val mismatches = cases.mapNotNull { (id, case) ->
            val discovered = discover(case.chain)
            val actual = (discovered.descriptor.supportStatus as? SupportStatus.Unsupported)?.reason
            if (discovered.liveRule == null && actual == case.reason) null else "$id: expected ${case.reason} but was $actual"
        }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    private class Rejected(
        val chain: String,
        val reason: UnsupportedReason,
    )

    private fun parse(chain: String): LiveArchRule? = discover(chain).liveRule

    private fun discover(chain: String): DiscoveredArchRule {
        val file = myFixture.configureByText(
            "ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import com.tngtech.archunit.core.domain.JavaModifier;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                class ArchitectureRules {
                    private static final String NAME = "A";
                    static Object prefix() { return null; }
                    @ArchTest static final ArchRule rule = classes().$chain;
                }
            """.trimIndent(),
        )
        val source = ArchRuleSourceFinder.findInFile(file).single()
        return ArchRuleParser.discover(source) ?: error("Expected a discovered rule for $chain")
    }
}
