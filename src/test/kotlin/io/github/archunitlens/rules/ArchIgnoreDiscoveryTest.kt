package io.github.archunitlens.rules

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.PsiTestUtil
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.addArchIgnoreDeclaration
import io.github.archunitlens.testing.testData

/** `@ArchIgnore` removes rules from discovery, also when it appears after the caches are warm. */
class ArchIgnoreDiscoveryTest : ArchRuleProjectServiceTestCase() {
    fun testArchIgnoreChangesRefreshWarmDiscoveryAndPackageCaches() {
        myFixture.addArchIgnoreDeclaration()
        val initialSource = testData("archIgnore/MutableRules.java")
        val ruleFile = addArchitectureRules("MutableRules.java", initialSource)
        val service = project.service<ArchRuleProjectService>()
        val documentManager = PsiDocumentManager.getInstance(project)
        val document = documentManager.getDocument(ruleFile) ?: error("Expected rule document")
        fun assertRules(expected: List<String>) {
            assertEquals(expected, service.discoveries().map { it.ruleName })
            assertEquals(expected, service.rulesForPackage("com.example.active").map { it.ruleName })
            assertEquals(expected, service.discoveriesForPackage("com.example.active").map { it.ruleName })
        }
        fun updateSource(source: String) {
            WriteCommandAction.runWriteCommandAction(project) {
                document.setText(source)
                documentManager.commitDocument(document)
            }
        }

        val activeRules = listOf("mutable_rule", "active_sibling")
        assertRules(activeRules)
        updateSource(initialSource.replace("// FIELD_IGNORE", "@ArchIgnore"))
        assertRules(listOf("active_sibling"))
        updateSource(initialSource)
        assertRules(activeRules)
        updateSource(initialSource.replace("// CLASS_IGNORE", "@ArchIgnore"))
        assertRules(emptyList())
        updateSource(initialSource)
        assertRules(activeRules)
    }

    fun testArchIgnoreRemainsDisabledAfterDiscoverySettingsRefresh() {
        myFixture.addArchIgnoreDeclaration()
        addArchitectureRules("Rules.java", testData("archIgnore/Rules.java"))
        val service = project.service<ArchRuleProjectService>()
        val state = service<ArchUnitLensSettings>().state
        val original = state.excludedPathFragments
        try {
            state.excludedPathFragments = ""
            assertEquals(listOf("active_sibling", "active_nested"), service.discoveries().map { it.ruleName })
            assertEquals(
                listOf("active_sibling", "active_nested"),
                service.rulesForPackage("com.example.ignoredfield.active.nested").map { it.ruleName },
            )
            state.excludedPathFragments = "example"
            assertTrue(service.discoveries().isEmpty())
            state.excludedPathFragments = ""
            assertEquals(listOf("active_sibling", "active_nested"), service.discoveries().map { it.ruleName })
            assertEquals(
                listOf("active_sibling", "active_nested"),
                service.rulesForPackage("com.example.ignoredclass.active.nested").map { it.ruleName },
            )
        } finally {
            state.excludedPathFragments = original
        }
    }

    fun testArchIgnoreResolutionChangesInvalidateUnchangedRuleFileCache() {
        val realAnnotation = myFixture.addArchIgnoreDeclaration()
        val sourceRoot = myFixture.tempDirFixture.getFile("src/test/java") ?: error("Expected Java source root")
        PsiTestUtil.addSourceRoot(module, sourceRoot)
        try {
            addArchitectureRules("WildcardRules.java", testData("archIgnore/WildcardRules.java"))
            val service = project.service<ArchRuleProjectService>()
            assertTrue(service.discoveries().isEmpty())
            assertTrue(service.rulesForPackage("com.example.active").isEmpty())

            WriteCommandAction.runWriteCommandAction(project) { realAnnotation.delete() }
            val unrelatedAnnotation = myFixture.addFileToProject(
                "src/test/java/com/example/fake/ArchIgnore.java",
                testData("archIgnore/UnrelatedArchIgnore.java"),
            )
            assertEquals(listOf("wildcard_rule"), service.discoveries().map { it.ruleName })
            assertEquals(listOf("wildcard_rule"), service.rulesForPackage("com.example.active").map { it.ruleName })
            assertEquals(1, service.scanMetrics().parsedRuleCandidateFiles)

            WriteCommandAction.runWriteCommandAction(project) { unrelatedAnnotation.delete() }
            myFixture.addArchIgnoreDeclaration()
            assertTrue(service.discoveries().isEmpty())
            assertTrue(service.rulesForPackage("com.example.active").isEmpty())
        } finally {
            PsiTestUtil.removeSourceRoot(module, sourceRoot)
        }
    }
}
