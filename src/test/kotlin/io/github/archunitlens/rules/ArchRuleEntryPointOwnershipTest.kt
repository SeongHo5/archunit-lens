package io.github.archunitlens.rules

import com.intellij.psi.PsiMethod
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Path

class ArchRuleEntryPointOwnershipTest : BasePlatformTestCase() {
    fun testSameClassAndExternalHelpersRemainMetadataOnlyWithoutReadingTheirBodies() {
        myFixture.addArchUnitEntryPointDeclarations()
        val sources = sources("Helpers")
        assertEquals(4, sources.size)
        sources.forEach { source ->
            val calls = RawCallExtractor.callsWithSource(source.initializer)
            assertNotNull(calls.first().second.resolveMethod())
            assertFalse(RawCallExtractor.isArchUnitEntryPoint(calls.first().second))
            assertEquals("classes", calls.first().first.name)
            assertTrue(calls.none { it.first.name == "noClasses" })
            assertMetadataOnly(source)
        }
    }

    fun testQualifiedAndStaticImportFormsResolveToTheRealOwner() {
        myFixture.addArchUnitEntryPointDeclarations()
        qualifiedAndImportedForms.forEach { form ->
            val source = sources(form).single()
            val rootCall = RawCallExtractor.callsWithSource(source.initializer).first().second
            assertTrue(RawCallExtractor.isArchUnitEntryPoint(rootCall))
            assertTrue(ArchRuleParser.discover(source)?.liveRule is ClassConventionRule)
        }
    }

    /**
     * Impossible with real ArchUnit: `ArchRuleDefinition` is final with a private constructor, so no project class
     * can inherit its static roots and javac rejects the fixture. The case only guards that the owner of a resolved
     * static entry point is the declaring class, not the class the static import names.
     */
    fun testStubOnlyInheritanceOfFinalArchRuleDefinitionPreservesItsDeclarationOwner() {
        myFixture.addArchUnitEntryPointDeclarations()
        addProjectOwner("RealRoots", "RealRoots")
        val source = sources("InheritedArchUnit").single()
        assertTrue(ArchRuleParser.discover(source)?.liveRule is ClassConventionRule)
    }

    fun testSameNameClassInheritedHelperAndImportedHelperCannotEstablishArchUnitOwnership() {
        myFixture.addArchUnitEntryPointDeclarations()
        addProjectOwner("ArchRuleDefinition", "FakeDefinition")
        addProjectOwner("InheritedRoots", "InheritedRoots")
        addProjectOwner("OtherRoots", "OtherRoots")
        val sources = sources("ProjectOwners")
        assertEquals(3, sources.size)
        sources.forEach(::assertMetadataOnly)
    }

    fun testUnresolvedQualifiedExplicitAndWildcardRootsRemainMetadataOnly() {
        qualifiedAndImportedForms.forEach { form -> assertMetadataOnly(sources(form).single()) }
    }

    fun testAmbiguousExplicitAndWildcardStaticImportsRemainMetadataOnly() {
        myFixture.addArchUnitEntryPointDeclarations()
        addProjectOwner("OtherRoots", "OtherRoots")
        listOf("AmbiguousExplicit", "AmbiguousWildcard").forEach { form ->
            val source = sources(form).single()
            val candidates = RawCallExtractor.callsWithSource(source.initializer).first().second.methodExpression.multiResolve(false)
            assertTrue(candidates.mapNotNull { (it.element as? PsiMethod)?.containingClass?.qualifiedName }.distinct().size > 1)
            assertMetadataOnly(source)
        }
    }

    fun testAllSupportedSubjectFamiliesRequireGenuineEntryPointOwnership() {
        myFixture.addArchUnitEntryPointDeclarations()
        val sources = sources("SubjectHelpers")
        assertEquals(6, sources.size)
        sources.forEach(::assertMetadataOnly)
    }

    /** After ArchUnit's own `priority(...)`, the entry point resolves to the method of the `Creator` that it returns. */
    fun testPriorityPrefixResolvesToArchUnitAndItsCreator() {
        myFixture.addArchUnitEntryPointDeclarations()
        val sources = sources("Priority")
        assertEquals(listOf("qualified", "imported", "fully_qualified"), sources.map { it.ruleName })
        sources.forEach { source ->
            val calls = RawCallExtractor.callsWithSource(source.initializer).map { it.second }
            assertTrue(RawCallExtractor.isArchUnitEntryPoint(calls[0]))
            assertFalse(RawCallExtractor.isArchUnitCreatorEntryPoint(calls[0]))
            assertTrue(RawCallExtractor.isArchUnitCreatorEntryPoint(calls[1]))
            assertFalse(RawCallExtractor.isArchUnitEntryPoint(calls[1]))
            assertTrue(source.ruleName, ArchRuleParser.discover(source)?.liveRule is ClassConventionRule)
        }
        assertEquals(
            listOf(RulePriority.HIGH, RulePriority.LOW, RulePriority.MEDIUM),
            sources.map { ArchRuleParser.discover(it)?.descriptor?.priority },
        )
    }

    /**
     * A project helper named like an entry point stays metadata-only (#84), including the prefix `priority(...)`, and a
     * `Creator` held in a field begins no chain that ArchUnit Lens reads: its entry point has no ArchUnit root before it.
     */
    fun testPriorityHelperCreatorFieldAndNewEntryPointHelpersRemainMetadataOnly() {
        myFixture.addArchUnitEntryPointDeclarations()
        val sources = sources("PriorityHelpers")
        assertEquals(8, sources.size)
        sources.forEach(::assertMetadataOnly)
        val creatorField = sources.single { it.ruleName == "creator_field" }
        assertEquals("classes", RawCallExtractor.callsWithSource(creatorField.initializer).first().first.name)
    }

    fun testUnresolvedPriorityPrefixRemainsMetadataOnly() {
        assertMetadataOnly(sources("Priority").first())
    }

    private fun sources(fixture: String): List<ArchRuleSource> {
        val file = myFixture.configureByText(
            "ArchitectureRules.java",
            testData("archrules/entryPointOwnership$fixture.java"),
        )
        return ArchRuleSourceFinder.findInFile(file).map { it as ArchRuleSource }
    }

    private fun addProjectOwner(className: String, fixture: String) {
        myFixture.addFileToProject(
            "src/test/java/com/example/$className.java",
            testData("javaSources/entryPointOwnership$fixture.java"),
        )
    }

    private fun assertMetadataOnly(source: ArchRuleSource) {
        val discovery = ArchRuleParser.discover(source) ?: error("Expected retained metadata")
        assertNull(discovery.liveRule)
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.UnsupportedEntryPoint(RawCallExtractor.callsWithSource(source.initializer).first().first.name)),
            discovery.descriptor.supportStatus,
        )
    }

    private fun testData(path: String): String = Path.of("src/test/testData/$path").toFile().readText()

    private val qualifiedAndImportedForms = listOf("Qualified", "FullyQualified", "ExplicitImport", "WildcardImport")
}
