package io.github.archunitlens.inspections

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiDocumentManager
import io.github.archunitlens.testing.addArchIgnoreDeclaration
import io.github.archunitlens.testing.testData

/** A rule or a rule class with ArchUnit's `@ArchIgnore` gives no warning. */
class ArchIgnoreInspectionTest : ArchRuleInspectionTestCase() {
    fun testArchIgnoreSuppressesFieldAndClassWarningsButKeepsActiveSiblings() {
        myFixture.addArchIgnoreDeclaration()
        addArchitectureRules(testData("archIgnore/Rules.java"))
        val target = testData("archIgnore/Target.java")
        listOf("ignoredfield", "ignoredclass").forEach { packageName ->
            myFixture.configureByText("Target.java", target.replace("com.example.active", "com.example.$packageName"))
            assertTrue(warningDescriptions().isEmpty())
        }
        myFixture.configureByText("Target.java", target)
        assertEquals(1, warningDescriptions().size)
        assertTrue(warningDescriptions().single().startsWith(problemMessageOf("FieldRules", "active_sibling")))
    }

    fun testArchIgnoreRemovalRestoresWarningsAfterWarmCache() {
        myFixture.addArchIgnoreDeclaration()
        val initialSource = testData("archIgnore/MutableRules.java")
        val ruleFile = myFixture.addFileToProject("src/test/java/com/example/MutableRules.java", initialSource)
        val documentManager = PsiDocumentManager.getInstance(project)
        val document = documentManager.getDocument(ruleFile) ?: error("Expected rule document")
        configureJavaFixture("Target.java", "archIgnore/Target.java")
        assertEquals(2, warnedRuleNames().size)

        listOf("// FIELD_IGNORE", "// CLASS_IGNORE").forEach { marker ->
            WriteCommandAction.runWriteCommandAction(project) {
                document.setText(initialSource.replace(marker, "@ArchIgnore"))
                documentManager.commitDocument(document)
            }
            val expectedCount = if (marker == "// FIELD_IGNORE") 1 else 0
            assertEquals(expectedCount, warnedRuleNames().size)
            WriteCommandAction.runWriteCommandAction(project) {
                document.setText(initialSource)
                documentManager.commitDocument(document)
            }
            assertEquals(2, warnedRuleNames().size)
        }
    }

    fun testUnrelatedArchIgnoreAnnotationsPreserveWarnings() {
        myFixture.addArchIgnoreDeclaration()
        myFixture.addFileToProject("src/test/java/com/example/fake/ArchIgnore.java", testData("archIgnore/UnrelatedArchIgnore.java"))
        addArchitectureRules(testData("archIgnore/UnrelatedRules.java"))
        configureJavaFixture("Target.java", "archIgnore/Target.java")
        assertEquals(listOf("active_shadowed", "active_unrelated"), warnedRuleNames().sorted())
    }
}
