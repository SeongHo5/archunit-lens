package io.github.archunitlens.rules

import com.intellij.psi.PsiField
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
            "nonFinalField" to Rejected(
                "should().haveSimpleName(name)",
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
                UnsupportedReason.UnsupportedCall("notHaveSimpleName", 2, UnsupportedCallKind.UNSUPPORTED_AT_POSITION),
            ),
            "predicateNameAsCondition" to Rejected(
                "should().doNotHaveSimpleName(\"A\")",
                UnsupportedReason.UnsupportedCall("doNotHaveSimpleName", 2, UnsupportedCallKind.UNSUPPORTED_AT_POSITION),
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
            "nonFinalField" to Rejected(
                "should().haveFullyQualifiedName(name)",
                UnsupportedReason.UnsupportedArgument("haveFullyQualifiedName", 0, "dynamic reference"),
            ),
            "classLiteral" to Rejected(
                "that().doNotHaveFullyQualifiedName(String.class).should().beInterfaces()",
                UnsupportedReason.UnsupportedArgument("doNotHaveFullyQualifiedName", 0, "class literal"),
            ),
            "conditionNameAsPredicate" to Rejected(
                "that().notHaveFullyQualifiedName(\"a.B\").should().beInterfaces()",
                UnsupportedReason.UnsupportedCall("notHaveFullyQualifiedName", 2, UnsupportedCallKind.UNSUPPORTED_AT_POSITION),
            ),
            "memberNegationName" to Rejected(
                "should().notHaveNameMatching(\".*\")",
                UnsupportedReason.UnsupportedCall("notHaveNameMatching", 2, UnsupportedCallKind.UNKNOWN_METHOD),
            ),
            // A member selector after methods().that() (#166), so the parser takes the name at another position.
            "nameStartingWith" to Rejected(
                "should().haveNameStartingWith(\"a\")",
                UnsupportedReason.UnsupportedCall("haveNameStartingWith", 2, UnsupportedCallKind.UNSUPPORTED_AT_POSITION),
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
                UnsupportedReason.UnsupportedCall("beInnerClasses", 2, UnsupportedCallKind.UNSUPPORTED_AT_POSITION),
            ),
            "predicateNameAsCondition" to Rejected(
                "should().areLocalClasses()",
                UnsupportedReason.UnsupportedCall("areLocalClasses", 2, UnsupportedCallKind.UNSUPPORTED_AT_POSITION),
            ),
        )
    }

    fun testVisibilityAndModifierLeavesParseAsPredicatesAndConditions() {
        assertParsed(
            "arePublic()" to PredicateExpr.HaveVisibility(ClassVisibility.PUBLIC, expected = true),
            "areNotPublic()" to PredicateExpr.HaveVisibility(ClassVisibility.PUBLIC, expected = false),
            "areProtected()" to PredicateExpr.HaveVisibility(ClassVisibility.PROTECTED, expected = true),
            "areNotProtected()" to PredicateExpr.HaveVisibility(ClassVisibility.PROTECTED, expected = false),
            "arePackagePrivate()" to PredicateExpr.HaveVisibility(ClassVisibility.PACKAGE_PRIVATE, expected = true),
            "areNotPackagePrivate()" to PredicateExpr.HaveVisibility(ClassVisibility.PACKAGE_PRIVATE, expected = false),
            "arePrivate()" to PredicateExpr.HaveVisibility(ClassVisibility.PRIVATE, expected = true),
            "areNotPrivate()" to PredicateExpr.HaveVisibility(ClassVisibility.PRIVATE, expected = false),
            "haveModifier(JavaModifier.PUBLIC)" to PredicateExpr.HaveModifier(ClassModifier.PUBLIC, expected = true),
            "doNotHaveModifier(JavaModifier.PUBLIC)" to PredicateExpr.HaveModifier(ClassModifier.PUBLIC, expected = false),
            "haveModifier(JavaModifier.PROTECTED)" to PredicateExpr.HaveModifier(ClassModifier.PROTECTED, expected = true),
            "doNotHaveModifier(JavaModifier.PROTECTED)" to PredicateExpr.HaveModifier(ClassModifier.PROTECTED, expected = false),
            "haveModifier(JavaModifier.PRIVATE)" to PredicateExpr.HaveModifier(ClassModifier.PRIVATE, expected = true),
            "doNotHaveModifier(JavaModifier.PRIVATE)" to PredicateExpr.HaveModifier(ClassModifier.PRIVATE, expected = false),
            "haveModifier(JavaModifier.STATIC)" to PredicateExpr.HaveModifier(ClassModifier.STATIC, expected = true),
            "doNotHaveModifier(JavaModifier.STATIC)" to PredicateExpr.HaveModifier(ClassModifier.STATIC, expected = false),
            "haveModifier(JavaModifier.FINAL)" to PredicateExpr.HaveModifier(ClassModifier.FINAL, expected = true),
            "doNotHaveModifier(JavaModifier.FINAL)" to PredicateExpr.HaveModifier(ClassModifier.FINAL, expected = false),
            "haveModifier(JavaModifier.ABSTRACT)" to PredicateExpr.HaveModifier(ClassModifier.ABSTRACT, expected = true),
            "doNotHaveModifier(JavaModifier.ABSTRACT)" to PredicateExpr.HaveModifier(ClassModifier.ABSTRACT, expected = false),
            "haveModifier(JavaModifier.SYNTHETIC)" to PredicateExpr.HaveModifier(ClassModifier.SYNTHETIC, expected = true),
            "doNotHaveModifier(JavaModifier.SYNTHETIC)" to PredicateExpr.HaveModifier(ClassModifier.SYNTHETIC, expected = false),
        )
        assertParsedConditions(
            "bePublic()" to ConditionExpr.HaveVisibility(ClassVisibility.PUBLIC, required = true),
            "notBePublic()" to ConditionExpr.HaveVisibility(ClassVisibility.PUBLIC, required = false),
            "beProtected()" to ConditionExpr.HaveVisibility(ClassVisibility.PROTECTED, required = true),
            "notBeProtected()" to ConditionExpr.HaveVisibility(ClassVisibility.PROTECTED, required = false),
            "bePackagePrivate()" to ConditionExpr.HaveVisibility(ClassVisibility.PACKAGE_PRIVATE, required = true),
            "notBePackagePrivate()" to ConditionExpr.HaveVisibility(ClassVisibility.PACKAGE_PRIVATE, required = false),
            "bePrivate()" to ConditionExpr.HaveVisibility(ClassVisibility.PRIVATE, required = true),
            "notBePrivate()" to ConditionExpr.HaveVisibility(ClassVisibility.PRIVATE, required = false),
            "haveModifier(JavaModifier.PUBLIC)" to ConditionExpr.HaveModifier(ClassModifier.PUBLIC, required = true),
            "notHaveModifier(JavaModifier.PUBLIC)" to ConditionExpr.HaveModifier(ClassModifier.PUBLIC, required = false),
            "haveModifier(JavaModifier.PROTECTED)" to ConditionExpr.HaveModifier(ClassModifier.PROTECTED, required = true),
            "notHaveModifier(JavaModifier.PROTECTED)" to ConditionExpr.HaveModifier(ClassModifier.PROTECTED, required = false),
            "haveModifier(JavaModifier.PRIVATE)" to ConditionExpr.HaveModifier(ClassModifier.PRIVATE, required = true),
            "notHaveModifier(JavaModifier.PRIVATE)" to ConditionExpr.HaveModifier(ClassModifier.PRIVATE, required = false),
            "haveModifier(JavaModifier.STATIC)" to ConditionExpr.HaveModifier(ClassModifier.STATIC, required = true),
            "notHaveModifier(JavaModifier.STATIC)" to ConditionExpr.HaveModifier(ClassModifier.STATIC, required = false),
            "haveModifier(JavaModifier.FINAL)" to ConditionExpr.HaveModifier(ClassModifier.FINAL, required = true),
            "notHaveModifier(JavaModifier.FINAL)" to ConditionExpr.HaveModifier(ClassModifier.FINAL, required = false),
            "haveModifier(JavaModifier.ABSTRACT)" to ConditionExpr.HaveModifier(ClassModifier.ABSTRACT, required = true),
            "notHaveModifier(JavaModifier.ABSTRACT)" to ConditionExpr.HaveModifier(ClassModifier.ABSTRACT, required = false),
            "haveModifier(JavaModifier.SYNTHETIC)" to ConditionExpr.HaveModifier(ClassModifier.SYNTHETIC, required = true),
            "notHaveModifier(JavaModifier.SYNTHETIC)" to ConditionExpr.HaveModifier(ClassModifier.SYNTHETIC, required = false),
        )
    }

    /** ArchUnit reads only the class modifiers of `JavaModifier` for a class; the others are never present. */
    fun testModifierLeavesRejectModifiersThatDoNotApplyToClassesAndNonConstantArguments() {
        assertRejected(
            "fieldModifierPredicate" to Rejected(
                "that().doNotHaveModifier(JavaModifier.VOLATILE).should().beInterfaces()",
                UnsupportedReason.UnsupportedArgument("doNotHaveModifier", 0, "ArchUnit JavaModifier.VOLATILE is not supported for classes"),
            ),
            "methodModifierCondition" to Rejected(
                "should().haveModifier(JavaModifier.NATIVE)",
                UnsupportedReason.UnsupportedArgument("haveModifier", 0, "ArchUnit JavaModifier.NATIVE is not supported for classes"),
            ),
            "string" to Rejected(
                "that().haveModifier(\"STATIC\").should().beInterfaces()",
                UnsupportedReason.UnsupportedArgument("haveModifier", 0, "modifier is not an enum constant"),
            ),
            "visibilityArgument" to Rejected(
                "should().bePublic(\"x\")",
                UnsupportedReason.InvalidArity("bePublic", "0", 1),
            ),
        )
    }

    fun testTypeKindAndInheritanceLeavesParseAsPredicatesAndConditions() {
        myFixture.addFileToProject("src/main/java/com/example/Api.java", "package com.example; public interface Api { interface Inner {} }")
        myFixture.addFileToProject("src/main/java/com/example/Base.java", "package com.example; public class Base {}")
        assertParsed(
            "areAnnotations()" to PredicateExpr.AreAnnotations(expected = true),
            "areNotAnnotations()" to PredicateExpr.AreAnnotations(expected = false),
            "areAssignableTo(com.example.Api.class)" to PredicateExpr.AreAssignableTo("com.example.Api", expected = true),
            "areNotAssignableTo(\"com.example.Api\")" to PredicateExpr.AreAssignableTo("com.example.Api", expected = false),
            "areAssignableFrom(com.example.Api.Inner.class)" to PredicateExpr.AreAssignableFrom("com.example.Api\$Inner", expected = true),
            "areNotAssignableFrom(\"com.example.Api\$Inner\")" to PredicateExpr.AreAssignableFrom("com.example.Api\$Inner", expected = false),
            "implement(com.example.Api.class)" to PredicateExpr.Implement("com.example.Api", expected = true),
            "implement(\"com.example.Base\")" to PredicateExpr.Implement("com.example.Base", expected = true),
            "doNotImplement(\"com.example.Api\")" to PredicateExpr.Implement("com.example.Api", expected = false),
        )
        assertParsedConditions(
            "beAssignableTo(com.example.Api.class)" to ConditionExpr.BeAssignableTo("com.example.Api", required = true),
            "notBeAssignableTo(\"com.example.Api\")" to ConditionExpr.BeAssignableTo("com.example.Api", required = false),
            "beAssignableFrom(com.example.Api.class)" to ConditionExpr.BeAssignableFrom("com.example.Api", required = true),
            "notBeAssignableFrom(\"com.example.Api\")" to ConditionExpr.BeAssignableFrom("com.example.Api", required = false),
            "implement(com.example.Api.class)" to ConditionExpr.Implement("com.example.Api", required = true),
            "notImplement(\"com.example.Api\")" to ConditionExpr.Implement("com.example.Api", required = false),
        )
    }

    /**
     * ArchUnit has no `beAnnotations()` condition. A type argument must resolve, as for `beAssignableTo`, and ArchUnit
     * rejects `implement` with a class literal that is not an interface when the rule is created.
     */
    fun testTypeKindAndInheritanceLeavesRejectUnresolvedTypesAndConditionNamesArchUnitDoesNotDeclare() {
        myFixture.addFileToProject("src/main/java/com/example/Base.java", "package com.example; public class Base {}")
        assertRejected(
            "unresolvedString" to Rejected(
                "that().areAssignableFrom(\"com.example.Missing\").should().beInterfaces()",
                UnsupportedReason.UnresolvedSymbol("areAssignableFrom", "com.example.Missing"),
            ),
            "unresolvedClassLiteral" to Rejected(
                "should().notImplement(Missing.class)",
                UnsupportedReason.UnresolvedSymbol("notImplement", "Missing"),
            ),
            "describedPredicate" to Rejected(
                "should().notBeAssignableFrom(prefix())",
                UnsupportedReason.UnsupportedArgument("notBeAssignableFrom", 0, "helper call"),
            ),
            "implementClass" to Rejected(
                "that().implement(com.example.Base.class).should().beInterfaces()",
                UnsupportedReason.UnsupportedArgument("implement", 0, "com.example.Base is not an interface"),
            ),
            "doNotImplementClass" to Rejected(
                "that().doNotImplement(com.example.Base.class).should().beInterfaces()",
                UnsupportedReason.UnsupportedArgument("doNotImplement", 0, "com.example.Base is not an interface"),
            ),
            "implementClassCondition" to Rejected(
                "should().implement(com.example.Base.class)",
                UnsupportedReason.UnsupportedArgument("implement", 0, "com.example.Base is not an interface"),
            ),
            "notImplementClassCondition" to Rejected(
                "should().notImplement(com.example.Base.class)",
                UnsupportedReason.UnsupportedArgument("notImplement", 0, "com.example.Base is not an interface"),
            ),
            "beAnnotations" to Rejected(
                "should().beAnnotations()",
                UnsupportedReason.UnsupportedCall("beAnnotations", 2, UnsupportedCallKind.UNKNOWN_METHOD),
            ),
        )
    }

    fun testResideOutsideOfPackageLeavesParseAsPredicatesAndConditions() {
        assertParsed(
            "resideOutsideOfPackage(\"..internal..\")" to PredicateExpr.ResideOutsideOfPackages(listOf("..internal..")),
            "resideOutsideOfPackages(\"..a..\", \"com.(*)\")" to PredicateExpr.ResideOutsideOfPackages(listOf("..a..", "com.(*)")),
            "resideOutsideOfPackages(PACKAGES)" to PredicateExpr.ResideOutsideOfPackages(listOf("..a..", "..b..")),
        )
        assertParsedConditions(
            "resideOutsideOfPackage(\"..internal..\")" to ConditionExpr.ResideOutsideOfPackages(listOf("..internal..")),
            "resideOutsideOfPackages(\"..a..\", \"..b..\")" to ConditionExpr.ResideOutsideOfPackages(listOf("..a..", "..b..")),
            "resideOutsideOfPackages(PACKAGES)" to ConditionExpr.ResideOutsideOfPackages(listOf("..a..", "..b..")),
        )
    }

    /** Package identifiers follow `resideInAPackage`: ArchUnit rejects an invalid one, and only literals or a private package list resolve. */
    fun testResideOutsideOfPackageLeavesRejectInvalidIdentifiersAndDynamicArguments() {
        assertRejected(
            "invalidIdentifier" to Rejected(
                "that().resideOutsideOfPackage(\"com...service\").should().beInterfaces()",
                UnsupportedReason.UnsupportedArgument(
                    "resideOutsideOfPackage",
                    0,
                    "invalid package identifier 'com...service': ${PackagePattern.invalidReason("com...service")}",
                ),
            ),
            "invalidSecondIdentifier" to Rejected(
                "should().resideOutsideOfPackages(\"..a..\", \"com.**.service\")",
                UnsupportedReason.UnsupportedArgument(
                    "resideOutsideOfPackages",
                    1,
                    "invalid package identifier 'com.**.service': ${PackagePattern.invalidReason("com.**.service")}",
                ),
            ),
            "nonFinalField" to Rejected(
                "should().resideOutsideOfPackage(name)",
                UnsupportedReason.UnsupportedArgument("resideOutsideOfPackage", 0, "dynamic reference"),
            ),
            "nonPrivateList" to Rejected(
                "should().resideOutsideOfPackages(OPEN_PACKAGES)",
                UnsupportedReason.UnsupportedArgument("resideOutsideOfPackages", 0, "package list 'OPEN_PACKAGES' is not private"),
            ),
            "noArgument" to Rejected(
                "that().resideOutsideOfPackages().should().beInterfaces()",
                UnsupportedReason.InvalidArity("resideOutsideOfPackages", "at least 1", 0),
            ),
        )
    }

    /**
     * A member rule whose row takes the call reads its argument and names the invalid pattern; a member rule of a
     * polarity that the row does not take names the call instead, because the pattern is never read there.
     */
    fun testMemberRuleWithAnInvalidNamePatternKeepsItsReason() {
        val invalidPattern = UnsupportedReason.UnsupportedArgument("haveNameMatching", 0, "invalid regular expression: Unclosed character class")
        mapOf(
            "methods" to UnsupportedReason.UnsupportedCall("haveNameMatching", 2, UnsupportedCallKind.UNSUPPORTED_POLARITY),
            "noMethods" to invalidPattern,
        ).forEach { (entryPoint, reason) ->
            val discovered = discover("should().haveNameMatching(\"[\")", entryPoint)
            assertNull(entryPoint, discovered.liveRule)
            assertEquals(
                entryPoint,
                reason,
                (discovered.descriptor.supportStatus as SupportStatus.Unsupported).reason,
            )
            val call = RawCallExtractor.callsWithSource((discovered.descriptor.sourcePointer.element as PsiField).initializer!!)
                .map { it.first }
                .single { it.name == "haveNameMatching" }
            assertEquals(
                setOf(invalidPattern),
                ArchRuleParser.callOwnReasons(call),
            )
        }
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

    private fun discover(chain: String, entryPoint: String = "classes"): DiscoveredArchRule {
        val file = myFixture.configureByText(
            "ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import com.tngtech.archunit.core.domain.JavaModifier;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.$entryPoint;
                class ArchitectureRules {
                    static String name = "A";
                    private static final String[] PACKAGES = {"..a..", "..b.."};
                    static final String[] OPEN_PACKAGES = {"..a.."};
                    static Object prefix() { return null; }
                    @ArchTest static final ArchRule rule = $entryPoint().$chain;
                }
            """.trimIndent(),
        )
        val source = ArchRuleSourceFinder.findInFile(file).single()
        return ArchRuleParser.discover(source) ?: error("Expected a discovered rule for $chain")
    }
}
