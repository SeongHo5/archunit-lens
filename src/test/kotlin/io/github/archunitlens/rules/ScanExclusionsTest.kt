package io.github.archunitlens.rules

import com.intellij.openapi.components.service
import com.intellij.testFramework.PsiTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.settings.DEFAULT_EXCLUDED_PATH_FRAGMENTS

class ScanExclusionsTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
    }

    fun testSingleSegmentMatchesWholeDirectoryNamesOnly() {
        val exclusions = ScanExclusions.parse(DEFAULT_EXCLUDED_PATH_FRAGMENTS)

        assertTrue(exclusions.excludes(listOf("build", "generated", "com")))
        assertTrue(exclusions.excludes(listOf("src", "generated")))
        assertFalse(exclusions.excludes(listOf("com", "example", "regenerated")))
        assertFalse(exclusions.excludes(listOf("generated-sources-demo", "src")))
        assertFalse(exclusions.excludes(listOf("mygenerated")))
        assertFalse(exclusions.excludes(emptyList()))
    }

    fun testMultiSegmentEntryMatchesConsecutiveDirectories() {
        val exclusions = ScanExclusions.parse(" build/generated , ")

        assertTrue(exclusions.excludes(listOf("module", "build", "generated", "x")))
        assertFalse(exclusions.excludes(listOf("build", "x", "generated")))
        assertFalse(exclusions.excludes(listOf("generated")))
    }

    fun testDiscoveryKeepsRulesWhenOnlyPartialSegmentMatchesDefaultSetting() {
        myFixture.addFileToProject("src/test/java/com/example/regenerated/Rules.java", classSuffixRule())

        assertEquals(1, project.service<ArchRuleProjectService>().discoveries().size)
    }

    fun testDiscoveryExcludesRealGeneratedDirectoryInsideProject() {
        myFixture.addFileToProject("src/test/java/build/generated/Rules.java", classSuffixRule())
        myFixture.addFileToProject("src/test/java/com/example/generated/OtherRules.java", classSuffixRule())

        assertTrue(project.service<ArchRuleProjectService>().discoveries().isEmpty())
    }

    fun testDiscoveryIgnoresGeneratedDirectoryAboveContentRoot() {
        val root = myFixture.tempDirFixture.findOrCreateDir("generated-sources-demo/generated/app")
        PsiTestUtil.addContentRoot(module, root)
        PsiTestUtil.addSourceRoot(module, root)
        myFixture.addFileToProject("generated-sources-demo/generated/app/com/example/Rules.java", classSuffixRule())

        assertEquals(1, project.service<ArchRuleProjectService>().discoveries().size)
    }

    fun testChangingSettingInvalidatesCachedDiscovery() {
        myFixture.addFileToProject("src/test/java/com/example/regenerated/Rules.java", classSuffixRule())
        val service = project.service<ArchRuleProjectService>()
        val state = service<ArchUnitLensSettings>().state
        val original = state.excludedPathFragments
        try {
            assertEquals(1, service.discoveries().size)
            state.excludedPathFragments = "regenerated"
            assertTrue(service.discoveries().isEmpty())
            state.excludedPathFragments = "generated"
            assertEquals(1, service.discoveries().size)
        } finally {
            state.excludedPathFragments = original
        }
    }

    private fun classSuffixRule(): String =
        """
        import com.tngtech.archunit.junit.ArchTest;
        import com.tngtech.archunit.lang.ArchRule;
        import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

        class Rules {
            @ArchTest
            static final ArchRule rule = classes().that().resideInAPackage("..controller..")
                .should().haveSimpleNameEndingWith("Controller");
        }
        """.trimIndent()
}
