package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.DumbModeTestUtils
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.checkedHighlighting
import java.nio.file.Path

/**
 * Issue #156: rules whose arguments are compile-time constants warn like the same rules written with literals, follow an
 * edit of a constant in another file, and report nothing while the project is indexed.
 */
class ConstantArgumentInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    private lateinit var layers: PsiFile

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        layers = myFixture.addFileToProject("com/example/shared/Layers.java", testData("Layers.java"))
        myFixture.addFileToProject("com/example/architecture/InspectionRules.java", testData("InspectionRules.java"))
        listOf(
            "com/example/web/OrderHandler.java" to "package com.example.web; public class OrderHandler {}",
            "com/example/web/OrderController.java" to "package com.example.web; public class OrderController {}",
            "com/example/domain/Order.java" to "package com.example.domain; public class Order { com.example.web.OrderController controller; }",
        ).forEach { (path, code) -> myFixture.addFileToProject(path, code) }
    }

    /** `dynamic_web_suffix` names its package with a non-final field, so only `web_suffix` warns on the same class. */
    fun testConstantArgumentsWarnAndANonConstantArgumentDoesNot() {
        assertEquals(listOf("OrderHandler" to "web_suffix"), warningsIn("com/example/web/OrderHandler.java"))
        assertEquals(emptyList<Pair<String, String>>(), warningsIn("com/example/web/OrderController.java"))
        assertEquals(
            listOf("com.example.web.OrderController" to "domain_independent_of_web"),
            warningsIn("com/example/domain/Order.java"),
        )
    }

    fun testEditingAConstantInAnotherFileReinspectsWithTheNewValue() {
        assertEquals(listOf("OrderHandler" to "web_suffix"), warningsIn("com/example/web/OrderHandler.java"))

        val documentManager = PsiDocumentManager.getInstance(project)
        val document = documentManager.getDocument(layers) ?: error("Expected Layers document")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(document.text.replace("CONTROLLER_SUFFIX = \"Controller\"", "CONTROLLER_SUFFIX = \"Handler\""))
            documentManager.commitDocument(document)
        }

        assertEquals(emptyList<Pair<String, String>>(), warningsIn("com/example/web/OrderHandler.java"))
        assertEquals(listOf("OrderController" to "web_suffix"), warningsIn("com/example/web/OrderController.java"))
    }

    /** References, constants included, cannot be resolved while indexing; the run in smart mode is the positive control. */
    fun testRulesWithConstantArgumentsReportNothingWhileIndexing() {
        myFixture.configureFromTempProjectFile("com/example/web/OrderHandler.java")
        assertEquals(1, inspectionResults().size)

        DumbModeTestUtils.runInDumbModeSynchronously(project) {
            assertTrue(inspectionResults().isEmpty())
        }
    }

    private fun inspectionResults() = ProblemsHolder(InspectionManager.getInstance(project), myFixture.file, true).also { holder ->
        val visitor = ArchUnitLensInspection().buildVisitor(holder, true)
        PsiTreeUtil.processElements(myFixture.file) { element ->
            element.accept(visitor)
            true
        }
    }.results

    private fun warningsIn(path: String): List<Pair<String, String>> {
        myFixture.configureFromTempProjectFile(path)
        return myFixture.checkedHighlighting()
            .archUnitLensWarningsByRule()
            .sortedWith(compareBy({ (_, warning) -> warning.startOffset }, { (rule, _) -> rule }))
            .map { (rule, warning) -> myFixture.file.text.substring(warning.startOffset, warning.endOffset) to rule }
    }

    private fun testData(name: String): String = Path.of("src/test/testData/constantArguments", name).toFile().readText()
}
