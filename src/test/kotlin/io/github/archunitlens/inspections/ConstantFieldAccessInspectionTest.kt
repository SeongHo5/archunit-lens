package io.github.archunitlens.inspections

import com.intellij.psi.PsiField
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.util.PsiTreeUtil
import io.github.archunitlens.rules.evaluator.ExactCodeAccessEvaluator
import io.github.archunitlens.testing.BOX_TYPES
import io.github.archunitlens.testing.addCodeAccessJdkStubs
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.testData

/** A field access rule skips the constants that the compiler inlines and keeps every other access. */
class ConstantFieldAccessInspectionTest : ArchRuleInspectionTestCase() {
    fun testExactFieldAccessSkipsInlinedPrimitiveAndStringReads() {
        addConstantFieldAccessFixture()
        configureJavaFixture("ConstantReads.java", "$CONSTANT_FIELD_ACCESS_SCENARIO/ConstantReads.java")

        val constantNames = setOf("BOOLEAN", "BYTE", "SHORT", "CHAR", "INT", "LONG", "FLOAT", "DOUBLE", "TEXT", "EXPRESSION", "INSTANCE")
        val references = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiReferenceExpression::class.java)
            .filter { it.referenceName in constantNames }
        assertEquals(16, references.size)
        assertTrue(references.all { it.resolve() is PsiField })
        assertEquals(
            List(16) { null },
            references.map(ExactCodeAccessEvaluator::resolveFieldAccess),
        )
        assertTrue(warningHighlights().isEmpty())
    }

    fun testExactFieldAccessPreservesNonconstantReads() {
        addConstantFieldAccessFixture()
        configureJavaFixture("RealReads.java", "$CONSTANT_FIELD_ACCESS_SCENARIO/RealReads.java")

        val warnings = warningHighlights()
        assertEquals(
            listOf("RUNTIME", "RUNTIME_TEXT", "OBJECT", "MUTABLE", "INITIALIZED", "instanceInitialized", "RUNTIME", "MUTABLE"),
            warnings.map(::highlightedText),
        )
    }

    fun testExactFieldAccessPreservesSimpleCompoundAndIncrementWrites() {
        addConstantFieldAccessFixture()
        configureJavaFixture("FieldWrites.java", "$CONSTANT_FIELD_ACCESS_SCENARIO/FieldWrites.java")

        assertEquals(
            listOf("MUTABLE", "MUTABLE", "MUTABLE"),
            warningHighlights().map(::highlightedText),
        )
    }

    fun testExactFieldAccessPreservesBlankFinalInitializationWrites() {
        val constants = addConstantFieldAccessFixture()
        myFixture.configureFromExistingVirtualFile(constants.virtualFile)

        assertEquals(
            listOf("INITIALIZED", "instanceInitialized"),
            warningHighlights().map(::highlightedText),
        )
    }

    private fun addConstantFieldAccessFixture(): PsiFile {
        myFixture.addCodeAccessJdkStubs()
        myFixture.addJdkStubs("java.lang.Object", *BOX_TYPES)
        val constants = myFixture.addFileToProject(
            "src/main/java/com/example/constants/Constants.java",
            testData("$CONSTANT_FIELD_ACCESS_SCENARIO/Constants.java"),
        )
        addArchitectureRules(testData("$CONSTANT_FIELD_ACCESS_SCENARIO/ArchitectureRules.java"))
        return constants
    }
}

/** Shared with the ArchUnit oracle corpus, so real ArchUnit evaluates the same inputs as these tests. */
private const val CONSTANT_FIELD_ACCESS_SCENARIO = "archunitOracle/scenarios/constantFieldAccess/primitiveAndStringConstants"
