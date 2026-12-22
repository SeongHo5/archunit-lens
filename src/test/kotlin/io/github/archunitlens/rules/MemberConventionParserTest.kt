package io.github.archunitlens.rules

import io.github.archunitlens.testing.testData

/** Conditions of the member subjects in both polarities. */
class MemberConventionParserTest : ArchRuleParserTestCase() {
    fun testParsesPositiveMethodAndConstructorDeclarationConventions() {
        addMemberConventionStubs()
        val file = configureJava(testData("archrules/methodConstructorConventions.java"))
        val discoveries = ArchRuleSourceFinder.findInFile(file)
            .mapNotNull(ArchRuleParser::discover)
            .associateBy { it.ruleName }

        val constructorRule = discoveries.getValue("utility_constructors_are_private").liveRule as? MemberConventionRule
        assertEquals(MemberSubjectKind.Constructors, constructorRule?.subject)
        assertEquals(MemberConditionExpr.BePrivate, constructorRule?.condition)
        assertEquals(
            MemberPredicateExpr.DeclaredInClasses(PredicateExpr.ResideInPackages(listOf("..util.."))),
            constructorRule?.predicate,
        )

        val staticMethodRule = discoveries.getValue("utility_methods_are_static").liveRule as? MemberConventionRule
        assertEquals(MemberSubjectKind.Methods, staticMethodRule?.subject)
        assertEquals(MemberConditionExpr.BeStatic, staticMethodRule?.condition)
        assertEquals(RulePolarity.POSITIVE, staticMethodRule?.polarity)
        assertEquals(RulePolarity.POSITIVE, discoveries.getValue("utility_methods_are_static").descriptor.polarity)

        val returnTypeRule = discoveries.getValue("controller_mappings_return_response_entity").liveRule as? MemberConventionRule
        assertEquals(
            MemberConditionExpr.HaveRawReturnType("com.example.ResponseEntity"),
            returnTypeRule?.condition,
        )
        assertEquals(
            MemberPredicateExpr.And(
                MemberPredicateExpr.IsAnnotatedWith("com.example.RequestMapping", metaAnnotated = true),
                MemberPredicateExpr.DeclaredInClasses(PredicateExpr.AreAnnotatedWith("com.example.RestController")),
            ),
            returnTypeRule?.predicate,
        )
    }

    fun testConstructorEntryPointArgumentsStayMetadataOnly() {
        val file = configureJava(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;

                class ArchitectureRules {
                    static String dynamicPackage = "..util..";
                    static String dynamicPackage() { return dynamicPackage; }

                    @ArchTest static final ArchRule ordinary = constructors().that()
                            .areDeclaredInClassesThat().resideInAPackage("..util..").should().bePrivate();
                    @ArchTest static final ArchRule dynamic = constructors(dynamicPackage).that()
                            .areDeclaredInClassesThat().resideInAPackage("..util..").should().bePrivate();
                    @ArchTest static final ArchRule helper = constructors(dynamicPackage()).that()
                            .areDeclaredInClassesThat().resideInAPackage("..util..").should().bePrivate();
                    @ArchTest static final ArchRule literal = constructors("..util..").that()
                            .areDeclaredInClassesThat().resideInAPackage("..util..").should().bePrivate();
                }
            """.trimIndent(),
        )
        val discoveries = ArchRuleSourceFinder.findInFile(file)
            .mapNotNull(ArchRuleParser::discover)
            .associateBy { it.ruleName }

        assertTrue(discoveries.getValue("ordinary").liveRule is MemberConventionRule)
        assertEquals(SupportStatus.Supported, discoveries.getValue("ordinary").descriptor.supportStatus)

        listOf("dynamic", "helper", "literal").forEach { ruleName ->
            val discovered = discoveries.getValue(ruleName)
            assertNull(discovered.liveRule)
            assertEquals(
                SupportStatus.Unsupported(UnsupportedReason.InvalidArity("constructors", "0", 1)),
                discovered.descriptor.supportStatus,
            )
        }
    }

    fun testPositiveMemberConventionRejectsUnresolvedAndUnsupportedSiblingsAsWholeRule() {
        addMemberConventionStubs()
        assertReasons(
            listOf(
                ReasonCase(
                    "member-0",
                    "methods().that().areMetaAnnotatedWith(com.example.Missing.class).should().beStatic()",
                    "methods",
                    UnsupportedReason.UnresolvedSymbol("areMetaAnnotatedWith", "com.example.Missing"),
                ),
                ReasonCase(
                    "member-1",
                    "methods().that().areDeclaredInClassesThat().resideInAPackage(utilityPackage).should().beStatic()",
                    "methods",
                    UnsupportedReason.UnsupportedArgument("resideInAPackage", 0, "dynamic reference"),
                ),
                ReasonCase(
                    "member-2",
                    "methods().that().areDeclaredInClassesThat().resideInAPackage(\"..util..\")" + ".and().haveRawType(com.example.ResponseEntity.class).should().beStatic()",
                    "methods",
                    UnsupportedReason.UnsupportedCall("haveRawType", 5, UnsupportedCallKind.UNSUPPORTED_FOR_SUBJECT),
                ),
                ReasonCase(
                    "member-3",
                    "methods().that().areDeclaredInClassesThat().resideInAPackage(\"..util..\")" + ".should().beStatic().orShould().haveRawType(com.example.ResponseEntity.class)",
                    "methods",
                    UnsupportedReason.UnsupportedCall("haveRawType", 7, UnsupportedCallKind.UNSUPPORTED_AT_POSITION),
                ),
                ReasonCase(
                    "member-4",
                    "methods().that().should().beStatic()",
                    "methods",
                    UnsupportedReason.UnsupportedCall("that", 1, UnsupportedCallKind.INCOMPLETE_CHAIN),
                ),
                ReasonCase(
                    "member-5",
                    "constructors().that().areStatic().should().bePrivate()",
                    "constructors",
                    UnsupportedReason.UnsupportedCall("areStatic", 2, UnsupportedCallKind.UNSUPPORTED_FOR_SUBJECT),
                ),
                ReasonCase(
                    "member-6",
                    "constructors().that().areDeclaredInClassesThat().resideInAPackage(\"..util..\")" + ".should().bePrivate(helper())",
                    "constructors",
                    UnsupportedReason.InvalidArity("bePrivate", "0", 1),
                ),
            ),
        )
    }

    fun testParsesNegativeFieldRuleWithRootPolarity() {
        val rule = parseSingleRule(
            exactRule("noFields().should().beAnnotatedWith(com.example.Value.class)", "noFields"),
        ) as MemberConventionRule

        assertEquals(MemberSubjectKind.Fields, rule.subject)
        assertEquals(RulePolarity.NEGATIVE, rule.polarity)
        assertEquals(MemberConditionExpr.BeAnnotatedWith("com.example.Value", false, true), rule.condition)
    }

    fun testParsesNegativeMethodDeclaringClassAndOrConditionTree() {
        val rule = parseSingleRule(
            exactRule(
                "noMethods().that().areDeclaredInClassesThat().implement(com.example.QueryModel.class)" +
                    ".should().haveNameMatching(\"^set[A-Z].*\").orShould().beStatic()",
                "noMethods",
            ),
        ) as MemberConventionRule

        assertEquals(MemberSubjectKind.Methods, rule.subject)
        assertEquals(RulePolarity.NEGATIVE, rule.polarity)
        assertTrue(rule.predicate is MemberPredicateExpr.DeclaredInClasses)
        assertTrue(rule.condition is MemberConditionExpr.Or)
    }

    /** The acceptance examples of issue #159. */
    fun testParsesPositiveMethodAndFieldVisibilityRules() {
        val methods = parseSingleRule(
            exactRule("methods().that().areDeclaredInClassesThat().resideInAPackage(\"..api..\").should().bePublic()", "methods"),
        ) as MemberConventionRule
        assertEquals(MemberSubjectKind.Methods, methods.subject)
        assertEquals(RulePolarity.POSITIVE, methods.polarity)
        assertEquals(MemberPredicateExpr.DeclaredInClasses(PredicateExpr.ResideInPackages(listOf("..api.."), packageList = false)), methods.predicate)
        assertEquals(MemberConditionExpr.HaveModifier("public", required = true), methods.condition)

        val fields = parseSingleRule(
            exactRule("fields().that().areDeclaredInClassesThat().resideInAPackage(\"..domain..\").should().bePrivate()", "fields"),
        ) as MemberConventionRule
        assertEquals(MemberSubjectKind.Fields, fields.subject)
        assertEquals(RulePolarity.POSITIVE, fields.polarity)
        assertEquals(MemberPredicateExpr.DeclaredInClasses(PredicateExpr.ResideInPackages(listOf("..domain.."), packageList = false)), fields.predicate)
        assertEquals(MemberConditionExpr.HaveModifier("private", required = true), fields.condition)
    }

    /** Every member entry point reads the same condition chain, joined from left to right (#159). */
    fun testParsesConditionTreesOfEveryMemberSubjectInBothPolarities() {
        val expected = MemberConditionExpr.And(
            MemberConditionExpr.Or(
                MemberConditionExpr.HaveModifier("public", required = true),
                MemberConditionExpr.HaveName("id", required = true),
            ),
            MemberConditionExpr.HaveModifier("protected", required = false),
        )
        val subjects = mapOf(
            "members" to MemberSubjectKind.Members,
            "fields" to MemberSubjectKind.Fields,
            "codeUnits" to MemberSubjectKind.CodeUnits,
            "methods" to MemberSubjectKind.Methods,
            "constructors" to MemberSubjectKind.Constructors,
        )
        subjects.forEach { (name, subject) ->
            listOf(name to RulePolarity.POSITIVE, "no${name.replaceFirstChar(Char::uppercase)}" to RulePolarity.NEGATIVE).forEach { (entryPoint, polarity) ->
                val discovery = discoverSingleRule(
                    exactRule("$entryPoint().should().bePublic().orShould().haveName(\"id\").andShould().notBeProtected()", entryPoint),
                )
                val rule = discovery.liveRule as? MemberConventionRule
                assertNotNull("$entryPoint: ${discovery.descriptor.supportStatus}", rule)
                assertEquals(entryPoint, subject, rule?.subject)
                assertEquals(entryPoint, polarity, rule?.polarity)
                assertEquals(entryPoint, MemberPredicateExpr.All, rule?.predicate)
                assertEquals(entryPoint, expected, rule?.condition)
            }
        }
    }

    fun testMalformedNegativeMemberRuleIsMetadataOnly() {
        val discovery = discoverSingleRule(exactRule("noFields().should().haveNameMatching(\"[\")", "noFields"))

        assertNull(discovery.liveRule)
        assertEquals(RulePolarity.NEGATIVE, discovery.descriptor.polarity)
    }

    fun testParsesHaveNameNotMatchingAsANegatedMemberCondition() {
        val rule = parseSingleRule(exactRule("noMethods().should().haveNameNotMatching(\"^set.*\")", "noMethods")) as MemberConventionRule

        assertEquals(MemberConditionExpr.HaveNameMatching("^set.*", required = false), rule.condition)
    }

    fun testNotHaveNameMatchingIsNotAMemberCondition() {
        val matching = parseSingleRule(exactRule("noMethods().should().haveNameMatching(\"^set.*\")", "noMethods")) as MemberConventionRule
        assertEquals(MemberConditionExpr.HaveNameMatching("^set.*", required = true), matching.condition)

        val discovery = discoverSingleRule(exactRule("noMethods().should().notHaveNameMatching(\"^set.*\")", "noMethods"))
        assertNull(discovery.liveRule)
        assertEquals(
            SupportStatus.Unsupported(
                UnsupportedReason.UnsupportedCall("notHaveNameMatching", 2, UnsupportedCallKind.UNKNOWN_METHOD),
            ),
            discovery.descriptor.supportStatus,
        )
    }
}
