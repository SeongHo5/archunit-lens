package io.github.archunitlens.rules

/** Selectors of the member subjects. */
class MemberSelectorParserTest : ArchRuleParserTestCase() {
    fun testParsesTheMemberSelectorOfTheIssueExample() {
        val rule = parseSingleRule(
            exactRule("noMethods().that().areStatic().and().haveNameMatching(\"set.*\").should().bePublic()", "noMethods"),
        ) as MemberConventionRule

        assertEquals(
            MemberPredicateExpr.And(
                MemberPredicateExpr.HaveModifier("static", required = true),
                MemberPredicateExpr.HaveNameMatching("set.*", required = true),
            ),
            rule.predicate,
        )
        assertEquals(MemberConditionExpr.HaveModifier("public", required = true), rule.condition)
    }

    fun testParsesRepeatedDeclaringClassPredicatesMixedWithMemberPredicatesLeftToRight() {
        addMemberConventionStubs()
        val rule = parseSingleRule(
            exactRule(
                "noMethods().that().areDeclaredInClassesThat().resideInAPackage(\"..util..\")" +
                    ".or().areDeclaredInClassesThat().areInterfaces()" +
                    ".and().areAnnotatedWith(com.example.RequestMapping.class)" +
                    ".or().haveNameNotMatching(\"get.*\").should().bePublic()",
                "noMethods",
            ),
        ) as MemberConventionRule

        assertEquals(
            MemberPredicateExpr.Or(
                MemberPredicateExpr.And(
                    MemberPredicateExpr.Or(
                        MemberPredicateExpr.DeclaredInClasses(PredicateExpr.ResideInPackages(listOf("..util.."), packageList = false)),
                        MemberPredicateExpr.DeclaredInClasses(PredicateExpr.AreInterfaces(expected = true)),
                    ),
                    MemberPredicateExpr.IsAnnotatedWith("com.example.RequestMapping", metaAnnotated = false),
                ),
                MemberPredicateExpr.HaveNameMatching("get.*", required = false),
            ),
            rule.predicate,
        )
    }

    fun testParsesMemberSelectorsOnConstructorSubjects() {
        addMemberConventionStubs()
        addSignatureCodeAccessTypeStubs()
        val rule = parseSingleRule(
            exactRule(
                "constructors().that().arePublic().and().haveRawParameterTypes(java.lang.String.class, int[].class)" +
                    ".and().areNotDeclaredIn(com.example.ResponseEntity.class).should().bePrivate()",
                "constructors",
            ),
        ) as MemberConventionRule

        assertEquals(MemberSubjectKind.Constructors, rule.subject)
        assertEquals(
            MemberPredicateExpr.And(
                MemberPredicateExpr.And(
                    MemberPredicateExpr.HaveModifier("public", required = true),
                    MemberPredicateExpr.HaveRawParameterTypes(listOf("java.lang.String", "int[]"), required = true),
                ),
                MemberPredicateExpr.DeclaredIn("com.example.ResponseEntity", required = false),
            ),
            rule.predicate,
        )
    }

    fun testParsesEveryNewMemberSelector() {
        addMemberConventionStubs()
        val cases = listOf(
            "noFields" to "areNotAnnotatedWith(com.example.RequestMapping.class)" to
                MemberPredicateExpr.IsAnnotatedWith("com.example.RequestMapping", metaAnnotated = false, required = false),
            "noFields" to "areNotMetaAnnotatedWith(com.example.RequestMapping.class)" to
                MemberPredicateExpr.IsAnnotatedWith("com.example.RequestMapping", metaAnnotated = true, required = false),
            "noFields" to "areNotPackagePrivate()" to MemberPredicateExpr.HaveModifier("package-private", required = false),
            "noFields" to "areFinal()" to MemberPredicateExpr.HaveModifier("final", required = true),
            "noMethods" to "areNotStatic()" to MemberPredicateExpr.HaveModifier("static", required = false),
            "noMethods" to "haveName(\"id\")" to MemberPredicateExpr.HaveName("id", required = true),
            "noMethods" to "doNotHaveName(\"id\")" to MemberPredicateExpr.HaveName("id", required = false),
            "noMethods" to "haveNameStartingWith(\"get\")" to MemberPredicateExpr.HaveNameStartingWith("get", required = true),
            "noMethods" to "haveNameNotStartingWith(\"get\")" to MemberPredicateExpr.HaveNameStartingWith("get", required = false),
            "noMethods" to "haveNameContaining(\"et\")" to MemberPredicateExpr.HaveNameContaining("et", required = true),
            "noMethods" to "haveNameNotContaining(\"et\")" to MemberPredicateExpr.HaveNameContaining("et", required = false),
            "noMethods" to "haveNameEndingWith(\"Id\")" to MemberPredicateExpr.HaveNameEndingWith("Id", required = true),
            "noMethods" to "haveNameNotEndingWith(\"Id\")" to MemberPredicateExpr.HaveNameEndingWith("Id", required = false),
            "noMethods" to "haveRawReturnType(com.example.ResponseEntity.class)" to
                MemberPredicateExpr.HaveRawReturnType("com.example.ResponseEntity", required = true),
            "noMethods" to "doNotHaveRawReturnType(\"com.example.ResponseEntity\")" to
                MemberPredicateExpr.HaveRawReturnType("com.example.ResponseEntity", required = false),
            "noMethods" to "haveRawParameterTypes(int.class)" to MemberPredicateExpr.HaveRawParameterTypes(listOf("int"), required = true),
            "noMethods" to "doNotHaveRawParameterTypes(long.class)" to MemberPredicateExpr.HaveRawParameterTypes(listOf("long"), required = false),
            "noFields" to "haveRawType(com.example.ResponseEntity.class)" to
                MemberPredicateExpr.HaveRawType("com.example.ResponseEntity", required = true),
            "noFields" to "doNotHaveRawType(com.example.ResponseEntity.class)" to
                MemberPredicateExpr.HaveRawType("com.example.ResponseEntity", required = false),
            "noFields" to "areDeclaredIn(com.example.ResponseEntity.class)" to
                MemberPredicateExpr.DeclaredIn("com.example.ResponseEntity", required = true),
        )
        val failures = cases.mapNotNull { (entryAndCall, expected) ->
            val (entryPoint, call) = entryAndCall
            val discovery = discoverSingleRule(exactRule("$entryPoint().that().$call.should().bePublic()", entryPoint))
            val predicate = (discovery.liveRule as? MemberConventionRule)?.predicate
            "$entryPoint $call: expected $expected but was $predicate (${discovery.descriptor.supportStatus})".takeIf { predicate != expected }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    fun testMemberSelectorWithAnUnresolvedTypeArgumentIsMetadataOnly() {
        val cases = listOf(
            "noMethods" to "haveRawReturnType(com.example.Missing.class)" to "haveRawReturnType",
            "noMethods" to "doNotHaveRawReturnType(com.example.Missing.class)" to "doNotHaveRawReturnType",
            "noFields" to "haveRawType(com.example.Missing.class)" to "haveRawType",
            "noFields" to "areDeclaredIn(com.example.Missing.class)" to "areDeclaredIn",
            "noMethods" to "areNotAnnotatedWith(com.example.Missing.class)" to "areNotAnnotatedWith",
        )
        val failures = cases.mapNotNull { (entryAndCall, methodName) ->
            val (entryPoint, call) = entryAndCall
            val discovery = discoverSingleRule(exactRule("$entryPoint().that().$call.should().bePublic()", entryPoint))
            val expected = SupportStatus.Unsupported(UnsupportedReason.UnresolvedSymbol(methodName, "com.example.Missing"))
            "$entryPoint $call: ${discovery.descriptor.supportStatus}".takeIf {
                discovery.liveRule != null || discovery.descriptor.supportStatus != expected
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    fun testMemberSelectorKeepsStringParameterTypesAndPrimitiveTypeArgumentsMetadataOnly() {
        val cases = listOf(
            "noMethods().that().haveRawParameterTypes(\"java.lang.String\").should().bePublic()",
            "noMethods().that().haveRawParameterTypes(com.example.Missing.class).should().bePublic()",
            // A type argument must name a class on the class path, as for the haveRawReturnType condition.
            "noMethods().that().haveRawReturnType(void.class).should().bePublic()",
            "noFields().that().haveRawType(int.class).should().bePublic()",
        )
        val failures = cases.mapNotNull { initializer ->
            val discovery = discoverSingleRule(exactRule(initializer, initializer.substringBefore("(")))
            "$initializer: ${discovery.descriptor.supportStatus}".takeIf { discovery.liveRule != null }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    fun testDeclaringClassImplementOfAClassIsNotAnInterface() {
        myFixture.addFileToProject("src/test/java/com/example/BaseModel.java", "package com.example; public class BaseModel {}")
        val discovery = discoverSingleRule(
            exactRule("noMethods().that().areDeclaredInClassesThat().implement(com.example.BaseModel.class).should().bePublic()", "noMethods"),
        )

        assertNull(discovery.liveRule)
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.UnsupportedArgument("implement", 0, "com.example.BaseModel is not an interface")),
            discovery.descriptor.supportStatus,
        )
    }
}
