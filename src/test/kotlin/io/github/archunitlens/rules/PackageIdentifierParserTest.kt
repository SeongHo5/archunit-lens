package io.github.archunitlens.rules

/** Package identifiers in rules: which forms of ArchUnit keep a rule live and which make it metadata-only. */
class PackageIdentifierParserTest : ArchRuleParserTestCase() {
    fun testClassPackagePatternsFollowArchUnitPackageIdentifierValidation() {
        listOf(
            "com.example.service",
            "..service..",
            "..service",
            "com.example..",
            "..service.*",
            "com.example.(*)..",
            "..[api|web]..",
            "com..service",
            "com.*.service",
        ).forEach { pattern ->
            val discovered = discoverSingleRule(
                classConventionRule("resideInAPackage(\"$pattern\")", "beEnums()"),
            )
            assertTrue("$pattern should be supported", discovered.liveRule is ClassConventionRule)
        }

        val invalidRules = listOf(
            classConventionRule("resideInAPackage(\"com...service\")", "beEnums()") to
                invalidPackageIdentifier("resideInAPackage", 0, "com...service"),
            classConventionRule("resideInAnyPackage(\"..service..\", \"com.**.service\")", "beEnums()") to
                invalidPackageIdentifier("resideInAnyPackage", 1, "com.**.service"),
            classConventionRule("areNotEnums()", "resideInAPackage(\"com.(..)\")") to
                invalidPackageIdentifier("resideInAPackage", 0, "com.(..)"),
            classConventionRule("areNotEnums()", "resideInAnyPackage(\"..service..\", \"com.[service]\")") to
                invalidPackageIdentifier("resideInAnyPackage", 1, "com.[service]"),
        )
        invalidRules.forEach { (code, reason) ->
            val discovered = discoverSingleRule(code)
            assertNull(discovered.liveRule)
            assertEquals(SupportStatus.Unsupported(reason), discovered.descriptor.supportStatus)
        }
    }

    fun testExactHandlersKeepInvalidPackageIdentifiersMetadataOnly() {
        val cases = listOf(
            Triple(
                "dependency source mixed list",
                exactRule(
                    "noClasses().that().resideInAnyPackage(\"..domain..\", \"com...service\").should()" +
                        ".dependOnClassesThat().resideInAPackage(\"..infrastructure..\")",
                    "noClasses",
                ),
                invalidPackageIdentifier("resideInAnyPackage", 1, "com...service"),
            ),
            Triple(
                "dependency target mixed list",
                exactRule(
                    "noClasses().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat()" +
                        ".resideInAnyPackage(\"..infrastructure..\", \"com.**.adapter\")",
                    "noClasses",
                ),
                invalidPackageIdentifier("resideInAnyPackage", 1, "com.**.adapter"),
            ),
            Triple(
                "suffix double-dot capture",
                exactRule(
                    "classes().that().resideInAPackage(\"com.(..).service\").should().haveSimpleNameEndingWith(\"Service\")",
                    "classes",
                ),
                invalidPackageIdentifier("resideInAPackage", 0, "com.(..).service"),
            ),
            Triple(
                "suffix brackets without alternative",
                exactRule(
                    "classes().that().resideInAPackage(\"com.[service]\").should().haveSimpleNameEndingWith(\"Service\")",
                    "classes",
                ),
                invalidPackageIdentifier("resideInAPackage", 0, "com.[service]"),
            ),
            Triple(
                "forbidden annotation triple dot",
                exactRule(
                    "noClasses().that().resideInAPackage(\"com...domain\").should()" +
                        ".beAnnotatedWith(com.example.Service.class)",
                    "noClasses",
                ),
                invalidPackageIdentifier("resideInAPackage", 0, "com...domain"),
            ),
            Triple(
                "forbidden annotation top-level alternation",
                exactRule(
                    "noClasses().that().resideInAPackage(\"com.domain|service\").should()" +
                        ".beAnnotatedWith(com.example.Service.class)",
                    "noClasses",
                ),
                invalidPackageIdentifier("resideInAPackage", 0, "com.domain|service"),
            ),
        )

        cases.forEach { (name, code, reason) ->
            val discovered = discoverSingleRule(code)
            assertNull("$name must stay metadata-only", discovered.liveRule)
            assertEquals(name, SupportStatus.Unsupported(reason), discovered.descriptor.supportStatus)
        }
    }

    fun testInvalidPackageIdentifiersExplainMemberAndPackageArrayRules() {
        val memberRule = discoverSingleRule(
            exactRule(
                "methods().that().areDeclaredInClassesThat().resideInAPackage(\"com...util\").should().beStatic()",
                "methods",
            ),
        )
        val packageArrayRule = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                class ArchitectureRules {
                    private static final String[] PACKAGES = {"..util..", "com.**.util"};
                    @ArchTest static final ArchRule rule = classes().that().resideInAnyPackage(PACKAGES).should().beRecords();
                }
            """.trimIndent(),
        )

        assertNull(memberRule.liveRule)
        assertEquals(
            SupportStatus.Unsupported(invalidPackageIdentifier("resideInAPackage", 0, "com...util")),
            memberRule.descriptor.supportStatus,
        )
        assertNull(packageArrayRule.liveRule)
        assertEquals(
            SupportStatus.Unsupported(invalidPackageIdentifier("resideInAnyPackage", 0, "com.**.util")),
            packageArrayRule.descriptor.supportStatus,
        )
    }

    fun testResolvedPackageArrayAcceptsArchUnitPackagePatterns() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                class ArchitectureRules {
                    private static final String[] PACKAGES = {"..util..", "..service.*"};
                    @ArchTest static final ArchRule rule = classes().that().resideInAnyPackage(PACKAGES).should().beInterfaces();
                }
            """.trimIndent(),
        )

        assertTrue(discovered.liveRule is ClassConventionRule)
        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
        assertEquals(PredicateExpr.ResideInPackages(listOf("..util..", "..service.*")), discovered.descriptor.predicate)
    }

    fun testExactHandlersKeepSupportedPackagePatternFormsLive() {
        val packageDependency = discoverSingleRule(
            exactRule(
                "noClasses().that().resideInAPackage(\"com.example.domain\").should()" +
                    ".dependOnClassesThat().resideInAPackage(\"org.example.infrastructure..\")",
                "noClasses",
            ),
        )
        val suffix = discoverSingleRule(
            exactRule(
                "classes().that().resideInAPackage(\"..controller\").should().haveSimpleNameEndingWith(\"Controller\")",
                "classes",
            ),
        )
        val forbiddenAnnotation = discoverSingleRule(
            exactRule(
                "noClasses().that().resideInAPackage(\"com.example.domain..\").should()" +
                    ".beAnnotatedWith(com.example.Service.class)",
                "noClasses",
            ),
        )

        assertNotNull(packageDependency.liveRule.asDependencyRule)
        assertTrue(suffix.liveRule is ClassConventionRule)
        assertTrue(forbiddenAnnotation.liveRule is ClassConventionRule)
    }

    fun testArchUnitPackagePatternsMakeDependencySuffixAndConventionRulesLive() {
        listOf("..service.*", "com.example.(*)..", "..[api|web]..").forEach { pattern ->
            val cases = listOf(
                LivePackagePatternCase(
                    "dependency source",
                    exactRule(
                        "noClasses().that().resideInAPackage(\"$pattern\").should()" +
                            ".dependOnClassesThat().resideInAPackage(\"..infrastructure..\")",
                        "noClasses",
                    ),
                ) { it.asDependencyRule.selectorPackagePatterns },
                LivePackagePatternCase(
                    "dependency target",
                    exactRule(
                        "noClasses().that().resideInAPackage(\"..domain..\").should()" +
                            ".dependOnClassesThat().resideInAnyPackage(\"..infrastructure..\", \"$pattern\")",
                        "noClasses",
                    ),
                ) { it.dependencyTargetPackagePatterns },
                LivePackagePatternCase(
                    "class suffix",
                    exactRule(
                        "classes().that().resideInAPackage(\"$pattern\").should().haveSimpleNameEndingWith(\"Service\")",
                        "classes",
                    ),
                ) { it.selectorPackagePatterns },
                LivePackagePatternCase(
                    "forbidden annotation",
                    exactRule(
                        "noClasses().that().resideInAPackage(\"$pattern\").should()" +
                            ".beAnnotatedWith(com.example.Service.class)",
                        "noClasses",
                    ),
                ) { it.selectorPackagePatterns },
                LivePackagePatternCase(
                    "class convention predicate",
                    classConventionRule("resideInAnyPackage(\"..util..\", \"$pattern\")", "beInterfaces()"),
                ) { ((it as? ClassConventionRule)?.predicate as? PredicateExpr.ResideInPackages)?.patterns },
                LivePackagePatternCase(
                    "class convention condition",
                    classConventionRule("areInterfaces()", "resideInAPackage(\"$pattern\")"),
                ) { ((it as? ClassConventionRule)?.condition as? ConditionExpr.ResideInPackages)?.patterns },
                LivePackagePatternCase(
                    "member declaring class",
                    exactRule(
                        "methods().that().areDeclaredInClassesThat().resideInAPackage(\"$pattern\").should().beStatic()",
                        "methods",
                    ),
                ) { rule ->
                    val declaredIn = (rule as? MemberConventionRule)?.predicate as? MemberPredicateExpr.DeclaredInClasses
                    (declaredIn?.predicate as? PredicateExpr.ResideInPackages)?.patterns
                },
            )

            cases.forEach { case ->
                val discovered = discoverSingleRule(case.code)
                assertEquals("$pattern in ${case.shape}", SupportStatus.Supported, discovered.descriptor.supportStatus)
                assertTrue("$pattern in ${case.shape}", case.retainedPatterns(discovered.liveRule)?.contains(pattern) == true)
            }
        }
    }

    private class LivePackagePatternCase(
        val shape: String,
        val code: String,
        val retainedPatterns: (LiveArchRule?) -> List<String>?,
    )
}
