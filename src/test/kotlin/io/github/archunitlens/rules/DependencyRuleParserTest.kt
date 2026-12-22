package io.github.archunitlens.rules

/** Dependency, access and only rules of the class subject. */
class DependencyRuleParserTest : ArchRuleParserTestCase() {
    fun testParsesPackageDependencyBanRule() {
        val rule = parseSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule domain_should_not_depend_on_infrastructure =
                            noClasses()
                                    .that()
                                    .resideInAPackage("..domain..")
                                    .should()
                                    .dependOnClassesThat()
                                    .resideInAPackage("..infrastructure..");
                }
            """.trimIndent(),
        )

        val ban = checkNotNull(rule.asDependencyRule) { "Not a package dependency ban: $rule" }
        assertEquals("domain_should_not_depend_on_infrastructure", ban.ruleName)
        assertEquals(PredicateExpr.ResideInPackages(listOf("..domain..")), ban.predicate)
        assertEquals(
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..infrastructure.."))),
            ban.condition,
        )
        assertEquals(RulePolarity.NEGATIVE, ban.polarity)
    }

    fun testParsesPackageDependencyBanRuleWithAnyPackageOnSourceAndTarget() {
        val rule = parseSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule application_should_not_depend_on_adapters =
                            noClasses()
                                    .that()
                                    .resideInAnyPackage("..application..", "..domain..")
                                    .should()
                                    .dependOnClassesThat()
                                    .resideInAnyPackage("..adapter..", "..infrastructure..");
                }
            """.trimIndent(),
        )

        assertNotNull(rule.asDependencyRule)
        assertEquals(listOf("..application..", "..domain.."), rule.selectorPackagePatterns)
        assertEquals(listOf("..adapter..", "..infrastructure.."), rule.dependencyTargetPackagePatterns)
    }

    fun testDiscoversSupportedDescriptorForResideInAnyPackageDependencyRuleWithAnyPackageOnSourceAndTarget() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule application_should_not_depend_on_adapters =
                            noClasses()
                                    .that()
                                    .resideInAnyPackage("..application..", "..domain..")
                                    .should()
                                    .dependOnClassesThat()
                                    .resideInAnyPackage("..adapter..", "..infrastructure..");
                }
            """.trimIndent(),
        )

        assertNotNull(discovered.liveRule.asDependencyRule)
        assertEquals(listOf("..application..", "..domain.."), discovered.liveRule.selectorPackagePatterns)
        assertEquals(listOf("..adapter..", "..infrastructure.."), discovered.liveRule.dependencyTargetPackagePatterns)
        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
        assertEquals(
            PredicateExpr.ResideInPackages(listOf("..application..", "..domain..")),
            discovered.descriptor.predicate,
        )
        assertEquals(
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..adapter..", "..infrastructure.."))),
            discovered.descriptor.condition,
        )
    }

    fun testDiscoversSupportedDescriptorForResideInAnyPackageDependencyRule() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule domain_should_not_depend_on_infrastructure =
                            noClasses()
                                    .that()
                                    .resideInAPackage("..domain..")
                                    .should()
                                    .dependOnClassesThat()
                                    .resideInAnyPackage("..infrastructure..", "..adapter..");
                }
            """.trimIndent(),
        )

        assertNotNull(discovered.liveRule.asDependencyRule)
        assertEquals("domain_should_not_depend_on_infrastructure", discovered.ruleName)
        assertEquals(listOf("..domain.."), discovered.liveRule.selectorPackagePatterns)
        assertEquals(listOf("..infrastructure..", "..adapter.."), discovered.liveRule.dependencyTargetPackagePatterns)
        assertEquals(SubjectKind.Classes, discovered.descriptor.subject)
        assertEquals(AnalyzeScope.All, discovered.descriptor.scope)
        assertEquals(PredicateExpr.ResideInPackages(listOf("..domain..")), discovered.descriptor.predicate)
        assertEquals(
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..infrastructure..", "..adapter.."))),
            discovered.descriptor.condition,
        )
        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
    }

    /**
     * A dependency condition makes a chain a dependency rule; its arguments then give the reason of the first call that
     * [ArchRuleParser] cannot read, before any package identifier is checked.
     */
    fun testDependencyRuleReportsArgumentReasonsInChainOrder() {
        assertReasons(
            listOf(
                ReasonCase(
                    "ban-entry-point-arity",
                    "noClasses(\"x\").that().resideInAPackage(\"..domain..\").should().dependOnClassesThat()" +
                        ".resideInAPackage(\"..adapter..\")",
                    "noClasses",
                    UnsupportedReason.InvalidArity("noClasses", "0", 1),
                ),
                ReasonCase(
                    "ban-target-lambda",
                    "noClasses().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat()" +
                        ".resideInAPackage(s -> s)",
                    "noClasses",
                    UnsupportedReason.UnsupportedArgument("resideInAPackage", 0, "lambda"),
                ),
                ReasonCase(
                    "ban-condition-arity",
                    "noClasses().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat(\"x\")" +
                        ".resideInAPackage(\"..adapter..\")",
                    "noClasses",
                    UnsupportedReason.InvalidArity("dependOnClassesThat", "0", 1),
                ),
            ),
        )
        val dynamicTargetAfterInvalidSource = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                class ArchitectureRules {
                    static String dynamicPackage = "..adapter..";
                    @ArchTest static final ArchRule rule = noClasses().that().resideInAPackage("com...domain")
                            .should().dependOnClassesThat().resideInAnyPackage("..adapter..", dynamicPackage);
                }
            """.trimIndent(),
        )
        assertNull(dynamicTargetAfterInvalidSource.liveRule)
        // The target reads its arguments as a selector does, where a package list is literals or one constant array.
        assertEquals(
            UnsupportedReason.UnsupportedArgument("resideInAnyPackage", 0, "package list must be the only argument"),
            dynamicTargetAfterInvalidSource.unsupportedReason(),
        )
    }

    /**
     * A dependency condition makes a class rule a dependency rule whatever its selector, and its target is one class
     * predicate row, read like a selector leaf.
     */
    fun testDependencyRulesTakeAnyClassSelectorAndAnyClassPredicateTarget() {
        val codeAccess = discoverSingleRule(codeAccessRule())
        assertEquals(ConditionEvidence.CODE_ACCESS, (codeAccess.liveRule as? ClassConventionRule)?.conditionEvidence)
        val declaration = discoverSingleRule(exactRule("classes().should().beEnums()", "classes"))
        assertEquals(ConditionEvidence.DECLARATION, (declaration.liveRule as? ClassConventionRule)?.conditionEvidence)

        val domain = PredicateExpr.ResideInPackages(listOf("..domain.."))
        val adapter = PredicateExpr.ResideInPackages(listOf("..adapter.."))
        listOf(
            Triple("noClasses().should().dependOnClassesThat().resideInAPackage(\"..adapter..\")", PredicateExpr.All, adapter),
            Triple(
                "noClasses().that().haveSimpleNameEndingWith(\"Service\").should().dependOnClassesThat().resideInAPackage(\"..adapter..\")",
                PredicateExpr.HaveSimpleNameEndingWith("Service"),
                adapter,
            ),
            Triple(
                "noClasses().that().resideInAPackage(\"..domain..\").or().areInterfaces().should().dependOnClassesThat()" +
                    ".haveSimpleNameEndingWith(\"Adapter\")",
                PredicateExpr.Or(domain, PredicateExpr.AreInterfaces(true)),
                PredicateExpr.HaveSimpleNameEndingWith("Adapter"),
            ),
            Triple(
                "noClasses().that().resideInAPackage(\"..domain..\").and().areNotInterfaces().should().dependOnClassesThat()" +
                    ".areAnnotatedWith(\"com.example.Legacy\")",
                PredicateExpr.And(domain, PredicateExpr.AreInterfaces(false)),
                PredicateExpr.AreAnnotatedWith("com.example.Legacy"),
            ),
            Triple(
                "noClasses().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat().resideOutsideOfPackages(\"..domain..\", \"java..\")",
                domain,
                PredicateExpr.ResideOutsideOfPackages(listOf("..domain..", "java..")),
            ),
        ).forEach { (initializer, selector, target) ->
            val rule = discoverSingleRule(exactRule(initializer, "noClasses")).liveRule.asDependencyRule
            assertNotNull(initializer, rule)
            assertEquals(initializer, selector, rule!!.predicate)
            assertEquals(initializer, ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, target), rule.condition)
            assertEquals(initializer, RulePolarity.NEGATIVE, rule.polarity)
        }
    }

    /** Issue #167: `accessClassesThat()` is a dependency condition of the access kind, with the same selectors and targets. */
    fun testAccessRulesTakeAnyClassSelectorAndAnyClassPredicateTarget() {
        val adapter = PredicateExpr.ResideInPackages(listOf("..adapter.."))
        listOf(
            Triple("noClasses().should().accessClassesThat().resideInAPackage(\"..adapter..\")", PredicateExpr.All, adapter),
            Triple(
                "noClasses().that().haveSimpleNameEndingWith(\"Service\").should().accessClassesThat().haveSimpleNameEndingWith(\"Adapter\")",
                PredicateExpr.HaveSimpleNameEndingWith("Service"),
                PredicateExpr.HaveSimpleNameEndingWith("Adapter"),
            ),
            Triple(
                "noClasses().that().resideInAPackage(\"..domain..\").and().areNotInterfaces().should().accessClassesThat()" +
                    ".areAnnotatedWith(\"com.example.Legacy\")",
                PredicateExpr.And(PredicateExpr.ResideInPackages(listOf("..domain..")), PredicateExpr.AreInterfaces(false)),
                PredicateExpr.AreAnnotatedWith("com.example.Legacy"),
            ),
        ).forEach { (initializer, selector, target) ->
            val rule = discoverSingleRule(exactRule(initializer, "noClasses")).liveRule.asDependencyRule
            assertNotNull(initializer, rule)
            assertEquals(initializer, selector, rule!!.predicate)
            assertEquals(initializer, ConditionExpr.Dependency(DependencyKind.ACCESS, DependencyMode.ANY, target), rule.condition)
            assertEquals(initializer, RulePolarity.NEGATIVE, rule.polarity)
        }
    }

    /** Issue #167: the `only` conditions are positive rules, with the selectors and targets of the other dependency rules. */
    fun testOnlyRulesTakeAnyClassSelectorAndAnyClassPredicateTarget() {
        val domain = PredicateExpr.ResideInPackages(listOf("..domain.."))
        listOf(
            Triple(
                "classes().that().resideInAPackage(\"..domain..\").should().onlyDependOnClassesThat().resideInAnyPackage(\"..domain..\", \"java..\")",
                domain,
                ConditionExpr.Dependency(
                    DependencyKind.DEPEND_ON,
                    DependencyMode.ONLY,
                    PredicateExpr.ResideInPackages(listOf("..domain..", "java..")),
                ),
            ),
            Triple(
                "classes().should().onlyDependOnClassesThat().arePublic()",
                PredicateExpr.All,
                ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ONLY, PredicateExpr.HaveVisibility(ClassVisibility.PUBLIC, true)),
            ),
            Triple(
                "classes().that().resideInAPackage(\"..domain..\").and().areNotInterfaces().should().onlyAccessClassesThat()" +
                    ".areNotAnnotatedWith(\"com.example.Legacy\")",
                PredicateExpr.And(domain, PredicateExpr.AreInterfaces(false)),
                ConditionExpr.Dependency(
                    DependencyKind.ACCESS,
                    DependencyMode.ONLY,
                    PredicateExpr.AreNotAnnotatedWith("com.example.Legacy"),
                ),
            ),
        ).forEach { (initializer, selector, condition) ->
            val rule = discoverSingleRule(exactRule(initializer, "classes")).liveRule.asDependencyRule
            assertNotNull(initializer, rule)
            assertEquals(initializer, selector, rule!!.predicate)
            assertEquals(initializer, condition, rule.condition)
            assertEquals(initializer, RulePolarity.POSITIVE, rule.polarity)
        }
    }

    /**
     * A target joined to another leaf, a dependency condition with another condition, a dependency condition without a
     * target, a target that is no class predicate row, and a rule of a polarity that the row does not take stay
     * metadata-only, with the call that blocks them.
     */
    fun testDependencyRulesOutsideTheSupportedShapesStayMetadataOnly() {
        fun call(
            name: String,
            index: Int,
            kind: UnsupportedCallKind,
        ) = UnsupportedReason.UnsupportedCall(name, index, kind)
        mapOf(
            "noClasses().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat()" +
                ".resideInAPackage(\"..adapter..\").andShould().beInterfaces()" to
                ("noClasses" to call("andShould", 6, UnsupportedCallKind.UNSUPPORTED_COMBINATION)),
            "noClasses().should().dependOnClassesThat().areInterfaces().orShould().dependOnClassesThat().areEnums()" to
                ("noClasses" to call("orShould", 4, UnsupportedCallKind.UNSUPPORTED_COMBINATION)),
            // A dependency condition after another condition is left to the path of that condition.
            "noClasses().should().beAnnotatedWith(\"com.example.Marker\").andShould().dependOnClassesThat().areEnums()" to
                ("noClasses" to call("dependOnClassesThat", 4, UnsupportedCallKind.UNSUPPORTED_AT_POSITION)),
            "noClasses().should().dependOnClassesThat()" to
                ("noClasses" to call("dependOnClassesThat", 2, UnsupportedCallKind.INCOMPLETE_CHAIN)),
            "noClasses().should().dependOnClassesThat().beInterfaces()" to
                ("noClasses" to call("beInterfaces", 3, UnsupportedCallKind.UNSUPPORTED_AT_POSITION)),
            "classes().should().dependOnClassesThat().resideInAPackage(\"..adapter..\")" to
                ("classes" to call("dependOnClassesThat", 2, UnsupportedCallKind.UNSUPPORTED_POLARITY)),
            "classes().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat().areInterfaces()" to
                ("classes" to call("dependOnClassesThat", 4, UnsupportedCallKind.UNSUPPORTED_POLARITY)),
            "noClasses().should().accessClassesThat()" to
                ("noClasses" to call("accessClassesThat", 2, UnsupportedCallKind.INCOMPLETE_CHAIN)),
            "noClasses().should().accessClassesThat().areInterfaces().orShould().dependOnClassesThat().areEnums()" to
                ("noClasses" to call("orShould", 4, UnsupportedCallKind.UNSUPPORTED_COMBINATION)),
            "classes().should().accessClassesThat().resideInAPackage(\"..adapter..\")" to
                ("classes" to call("accessClassesThat", 2, UnsupportedCallKind.UNSUPPORTED_POLARITY)),
            "noClasses().should().onlyDependOnClassesThat().resideInAPackage(\"..adapter..\")" to
                ("noClasses" to call("onlyDependOnClassesThat", 2, UnsupportedCallKind.UNSUPPORTED_POLARITY)),
            "noClasses().that().resideInAPackage(\"..domain..\").should().onlyAccessClassesThat().areInterfaces()" to
                ("noClasses" to call("onlyAccessClassesThat", 4, UnsupportedCallKind.UNSUPPORTED_POLARITY)),
            "classes().should().onlyDependOnClassesThat()" to
                ("classes" to call("onlyDependOnClassesThat", 2, UnsupportedCallKind.INCOMPLETE_CHAIN)),
            "classes().should().onlyDependOnClassesThat().areInterfaces().andShould().bePublic()" to
                ("classes" to call("andShould", 4, UnsupportedCallKind.UNSUPPORTED_COMBINATION)),
            "classes().should().onlyDependOnClassesThat().areInterfaces().orShould().onlyAccessClassesThat().areEnums()" to
                ("classes" to call("orShould", 4, UnsupportedCallKind.UNSUPPORTED_COMBINATION)),
        ).forEach { (initializer, expected) ->
            val (entryPoint, reason) = expected
            val discovered = discoverSingleRule(exactRule(initializer, entryPoint))
            assertNull(initializer, discovered.liveRule)
            assertEquals(initializer, reason, discovered.unsupportedReason())
        }
    }

    /** The target reads a constant package array and a `JavaModifier` constant through the class rule's fact resolver. */
    fun testDependencyTargetReadsConstantPackageListsAndModifiers() {
        val discoveries = ArchRuleSourceFinder.findInFile(
            configureJava(
                """
                    import com.tngtech.archunit.core.domain.JavaModifier;
                    import com.tngtech.archunit.junit.ArchTest;
                    import com.tngtech.archunit.lang.ArchRule;
                    import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                    class ArchitectureRules {
                        private static final String[] ADAPTERS = {"..adapter..", "..web.."};
                        @ArchTest static final ArchRule packages = noClasses().should().dependOnClassesThat().resideInAnyPackage(ADAPTERS);
                        @ArchTest static final ArchRule modifier = noClasses().should().dependOnClassesThat().haveModifier(JavaModifier.FINAL);
                    }
                """.trimIndent(),
            ),
        ).associate { it.ruleName to ArchRuleParser.discover(it)?.liveRule }

        assertEquals(listOf("..adapter..", "..web.."), discoveries.getValue("packages").dependencyTargetPackagePatterns)
        assertEquals(
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.HaveModifier(ClassModifier.FINAL, expected = true)),
            (discoveries.getValue("modifier").asDependencyRule)?.condition,
        )
    }

    private fun codeAccessRule(): String = exactRule(
        "noClasses().should().callMethod(java.lang.Throwable.class, \"printStackTrace\")",
        "noClasses",
    )
}
