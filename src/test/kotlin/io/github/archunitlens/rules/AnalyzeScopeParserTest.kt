package io.github.archunitlens.rules

import io.github.archunitlens.testing.addArchUnitImportOptionDeclaration
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.testData

/** The scope that `@AnalyzeClasses` gives the rules of its class. */
class AnalyzeScopeParserTest : ArchRuleParserTestCase() {
    fun testParsesAnalyzeClassesScopeAndBecauseReason() {
        val rule = parseSingleRule(
            """
                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @AnalyzeClasses(packages = {"org.example", "com.example"})
                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule mapper_annotation_must_be_exclusive =
                            classes()
                                    .that()
                                    .areAnnotatedWith("org.apache.ibatis.annotations.Mapper")
                                    .should()
                                    .notBeAnnotatedWith("org.example.SecondaryMapper")
                                    .because("Primary and secondary mapper annotations must be exclusive.");
                }
            """.trimIndent(),
        )

        assertTrue(rule is ClassConventionRule)
        assertEquals(AnalyzeScope.Packages(listOf("org.example", "com.example")), rule.analyzeScope)
        assertEquals("Primary and secondary mapper annotations must be exclusive.", rule.reason)
    }

    fun testAnalyzeClassesLiteralConstantAndMixedConstantScopes() {
        myFixture.addJdkStubs("java.lang.String")
        val cases = mapOf(
            "analyzeScopeLiteral" to listOf("com.allowed"),
            "analyzeScopeConstant" to listOf("com.allowed"),
            "analyzeScopeMixedConstants" to listOf("com.literal", "com.allowed", "com.concatenated"),
        )
        cases.forEach { (fixture, packages) ->
            val discovery = discoverSingleRule(testData("archrules/$fixture.java"))
            assertNotNull(fixture, discovery.liveRule)
            assertEquals(fixture, AnalyzeScope.Packages(packages), discovery.descriptor.scope)
            packages.forEach {
                assertTrue(discovery.descriptor.scope.includes(it))
                assertTrue(discovery.descriptor.scope.includes("$it.child"))
                assertFalse(discovery.descriptor.scope.includes("${it}Other"))
            }
        }
    }

    fun testAnalyzeClassesBareAndEmptyAttributesUseAnnotatedClassPackage() {
        listOf("analyzeScopeBare", "analyzeScopeEmpty").forEach { fixture ->
            val discovery = discoverSingleRule(testData("archrules/$fixture.java"))
            assertNotNull(fixture, discovery.liveRule)
            assertEquals(AnalyzeScope.Packages(listOf("com.rules")), discovery.descriptor.scope)
            assertTrue(discovery.descriptor.scope.includes("com.rules.child"))
            assertFalse(discovery.descriptor.scope.includes("com.rulesOther"))
            assertFalse(discovery.descriptor.scope.includes("com.outside"))
        }
    }

    fun testAnalyzeClassesPackagesOfAndPackagesAreCombinedWithoutPartialValues() {
        myFixture.addFileToProject("com/allowed/domain/ScopeAnchor.java", testData("archrules/analyzeScopeAnchor.java"))
        val packagesOf = discoverSingleRule(testData("archrules/analyzeScopePackagesOf.java"))
        assertNotNull(packagesOf.liveRule)
        assertEquals(AnalyzeScope.Packages(listOf("com.allowed.domain")), packagesOf.descriptor.scope)
        val combined = discoverSingleRule(testData("archrules/analyzeScopeCombinedPackages.java"))
        assertNotNull(combined.liveRule)
        assertEquals(AnalyzeScope.Packages(listOf("com.literal", "com.allowed.domain", "com.rules")), combined.descriptor.scope)
        assertFalse(combined.descriptor.scope.includes("com.allowed"))
    }

    fun testAnalyzeClassesUnknownOrCustomImportScopesRetainOnlyMetadata() {
        myFixture.addJdkStubs("java.lang.String")
        myFixture.addFileToProject("com/allowed/domain/ScopeAnchor.java", testData("archrules/analyzeScopeAnchor.java"))
        listOf(
            "analyzeScopeUnknownPackages", "analyzeScopeMissingPackage", "analyzeScopeMutablePackage", "analyzeScopeDynamicPackage", "analyzeScopeUnknownPackagesOf",
            "analyzeScopePrimitivePackagesOf", "analyzeScopeLocations", "analyzeScopeImportOptions",
            "analyzeScopeWholeClasspath", "analyzeScopeUnknownWholeClasspath", "analyzeScopeClasses",
        ).forEach { fixture ->
            val discovery = discoverSingleRule(testData("archrules/$fixture.java"))
            assertNull(fixture, discovery.liveRule)
            assertEquals(fixture, AnalyzeScope.Unknown, discovery.descriptor.scope)
            // Scope fixtures differ in what makes them unsupported; this test guards scope metadata, not reason values.
            assertTrue(discovery.descriptor.supportStatus is SupportStatus.Unsupported)
            assertEquals("Import scope must be preserved.", discovery.descriptor.reason)
            assertFalse(discovery.descriptor.scope.includes("com.allowed"))
            assertFalse(discovery.descriptor.scope.includes("com.outside"))
        }
    }

    fun testAnalyzeClassesWithBuiltInImportOptionIsSupportedWithTheOptionInItsScope() {
        myFixture.addArchUnitImportOptionDeclaration()
        val discovery = discoverSingleRule(testData("archrules/analyzeScopeBuiltInImportOption.java"))

        assertNotNull(discovery.liveRule)
        assertEquals(SupportStatus.Supported, discovery.descriptor.supportStatus)
        val expected = AnalyzeScope.Packages(listOf("com.allowed"), setOf(BuiltInImportOption.DO_NOT_INCLUDE_TESTS))
        assertEquals(expected, discovery.descriptor.scope)
        assertEquals(expected, discovery.liveRule?.analyzeScope)
        assertTrue(discovery.descriptor.scope.includes("com.allowed.child"))
        assertFalse(discovery.descriptor.scope.includes("com.outside"))
    }

    /** Every built-in option, written as a nested, imported, or fully qualified class literal, combines with empty packages. */
    fun testAnalyzeClassesWithSeveralBuiltInImportOptionsKeepsEveryOption() {
        myFixture.addArchUnitImportOptionDeclaration()
        val discovery = discoverSingleRule(testData("archrules/analyzeScopeBuiltInImportOptions.java"))

        assertNotNull(discovery.liveRule)
        assertEquals(AnalyzeScope.Packages(listOf("com.rules"), BuiltInImportOption.entries.toSet()), discovery.descriptor.scope)
    }

    fun testAnalyzeClassesWithUserDefinedOrUnresolvedImportOptionRetainsOnlyMetadata() {
        myFixture.addArchUnitImportOptionDeclaration()
        listOf("analyzeScopeUserImportOption", "analyzeScopeUnresolvedImportOption").forEach { fixture ->
            val discovery = discoverSingleRule(testData("archrules/$fixture.java"))
            assertNull(fixture, discovery.liveRule)
            assertEquals(fixture, AnalyzeScope.Unknown, discovery.descriptor.scope)
            assertTrue(fixture, discovery.descriptor.supportStatus is SupportStatus.Unsupported)
        }
    }

    fun testAnalyzeClassesUnnamedPackageAndEmptyPackageImportRoot() {
        listOf("analyzeScopeDefaultPackage", "analyzeScopeEmptyPackage").forEach { fixture ->
            val discovery = discoverSingleRule(testData("archrules/$fixture.java"))
            assertNotNull(discovery.liveRule)
            assertEquals(AnalyzeScope.Packages(listOf("")), discovery.descriptor.scope)
            assertTrue(discovery.descriptor.scope.includes(""))
            assertTrue(discovery.descriptor.scope.includes("com.example"))
        }
    }
}
