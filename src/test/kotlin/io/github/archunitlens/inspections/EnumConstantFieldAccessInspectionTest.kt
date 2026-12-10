package io.github.archunitlens.inspections

import com.intellij.openapi.projectRoots.JavaSdk
import com.intellij.openapi.projectRoots.Sdk
import com.intellij.psi.PsiEnumConstant
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.evaluator.ExactCodeAccessEvaluator
import java.nio.file.Path

/** Issue #137: enum constants are never inlined, so exact `accessField` rules must still see their reads. */
class EnumConstantFieldAccessInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = enumJdkDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        myFixture.addFileToProject("src/main/java/com/example/enums/Level.java", testData("Level.java"))
        myFixture.addFileToProject("src/test/java/com/example/ArchitectureRules.java", testData("ArchitectureRules.java"))
        myFixture.configureByText("EnumReads.java", testData("EnumReads.java"))
    }

    fun testEnumConstantReadsResolveAsFieldAccessesExceptCaseLabelsAndAnnotationValues() {
        val enumReads = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiReferenceExpression::class.java)
            .filter { it.resolve() is PsiEnumConstant }
        val resolved = enumReads.filter { ExactCodeAccessEvaluator.resolveFieldAccess(it) != null }
        // reads(): 4, arrowSwitch body: 1. Annotation value and both case labels (DEBUG, INFO) are skipped.
        assertEquals(5, resolved.size)
        assertEquals(9, enumReads.size)
    }

    fun testSourceAndLibraryEnumReadsAreReportedIncludingStaticImports() {
        val readsLine = lineOf("new Object[] { Level.DEBUG")
        assertEquals(
            listOf(readsLine to "DEBUG", readsLine to "DEBUG", readsLine to "SECONDS", readsLine to "SECONDS"),
            warnings().filter { it.first == readsLine },
        )
        assertEquals(
            listOf(lineOf("Level.DEBUG.ordinal()") to "DEBUG"),
            warnings().filter { it.first == lineOf("Level.DEBUG.ordinal()") },
        )
    }

    fun testCaseLabelsAndAnnotationValuesStaySilent() {
        val silentLines = setOf(lineOf("@Marker(level"), lineOf("case DEBUG:"), lineOf("case DEBUG ->"))
        assertTrue(warnings().none { it.first in silentLines })
    }

    fun testTrueConstantReadsStayExcludedAndWritesStayDetected() {
        val names = warnings().map { it.second }
        assertFalse("MAX_VALUE" in names)
        assertFalse("LIMIT" in names)
        assertFalse("LABEL" in names)
        assertEquals(listOf("counter", "counter"), names.filter { it == "counter" })
    }

    private fun warnings(): List<Pair<Int, String>> {
        val prefix = ArchUnitLensBundle.message("inspection.problem.message", "")
        return myFixture.doHighlighting()
            .filter { it.description?.startsWith(prefix) == true }
            .sortedBy { it.startOffset }
            .map {
                myFixture.editor.document.getLineNumber(it.startOffset) to
                    myFixture.file.text.substring(it.startOffset, it.endOffset)
            }
    }

    private fun lineOf(snippet: String): Int = myFixture.editor.document.getLineNumber(myFixture.file.text.indexOf(snippet))

    private fun testData(name: String): String = Path
        .of("src/test/testData/codeAccess/enumConstants", name)
        .toFile()
        .readText()
}

private val enumJdkDescriptor = object : LightProjectDescriptor() {
    override fun getSdk(): Sdk = JavaSdk.getInstance().createJdk("Enum constant JDK", System.getProperty("java.home"), false)
}
