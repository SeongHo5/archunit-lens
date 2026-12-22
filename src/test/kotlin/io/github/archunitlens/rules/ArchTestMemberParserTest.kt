package io.github.archunitlens.rules

import io.github.archunitlens.testing.addArchTestDeclaration

/** Which `@ArchTest` members are rules, which are only listed, and which are ignored. */
class ArchTestMemberParserTest : ArchRuleParserTestCase() {
    fun testMethodStyleArchTestIsListedAsMetadataOnlyWhenTheAnnotationResolvesToArchUnit() {
        val file = configureJava(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.core.domain.JavaClasses;

                class ArchitectureRules {
                    @ArchTest
                    void domain_rule(JavaClasses classes) {
                    }
                }
            """.trimIndent(),
        )

        assertTrue(ArchRuleSourceFinder.findInFile(file).isEmpty())

        myFixture.addArchTestDeclaration()
        val source = ArchRuleSourceFinder.findInFile(file).single() as UnsupportedArchTestSource
        assertEquals(UnsupportedDeclarationShape.ARCH_TEST_METHOD, source.shape)
        val discovered = ArchRuleParser.discover(source) ?: error("Expected metadata for the method")
        assertNull(discovered.liveRule)
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_TEST_METHOD)),
            discovered.descriptor.supportStatus,
        )
    }

    fun testAmbiguousSimpleArchTestAndArchRuleWithoutImportsAreIgnored() {
        val file = configureJava(
            """
                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule ambiguous = noClasses();
                }
            """.trimIndent(),
        )

        assertTrue(ArchRuleSourceFinder.findInFile(file).isEmpty())
    }

    fun testNonStaticOrNonFinalArchRuleFieldsAreMetadataOnlyWhenTheAnnotationResolvesToArchUnit() {
        val file = configureJava(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    final ArchRule non_static_rule =
                            noClasses().that().resideInAPackage("..domain..")
                                    .should().dependOnClassesThat().resideInAPackage("..infrastructure..");

                    @ArchTest
                    static ArchRule non_final_rule =
                            noClasses().that().resideInAPackage("..domain..")
                                    .should().dependOnClassesThat().resideInAPackage("..infrastructure..");
                }
            """.trimIndent(),
        )

        assertTrue(ArchRuleSourceFinder.findInFile(file).isEmpty())

        myFixture.addArchTestDeclaration()
        val discoveries = ArchRuleSourceFinder.findInFile(file).mapNotNull(ArchRuleParser::discover)
        assertEquals(
            mapOf(
                "non_static_rule" to UnsupportedDeclarationShape.NOT_STATIC,
                "non_final_rule" to UnsupportedDeclarationShape.NOT_FINAL,
            ),
            discoveries.associate { discovery ->
                assertNull(discovery.liveRule)
                val reason = (discovery.descriptor.supportStatus as SupportStatus.Unsupported).reason
                discovery.ruleName to (reason as UnsupportedReason.UnsupportedDeclaration).shape
            },
        )
    }
}
