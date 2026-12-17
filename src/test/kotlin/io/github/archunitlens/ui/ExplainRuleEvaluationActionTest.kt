package io.github.archunitlens.ui

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.DumbModeTestUtils
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.inspections.ArchUnitLensInspection
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.evaluator.EvaluationTrace

/**
 * The "Explain ArchUnit Rule Evaluation" action (#181): it is registered in the Code menu and the editor popup menu,
 * explains the class at the caret off the EDT, and during indexing reports that instead of evaluating.
 */
class ExplainRuleEvaluationActionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.enableInspections(ArchUnitLensInspection())
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject(
            "src/test/java/com/example/ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;

                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class ArchitectureRules {
                    @ArchTest static final ArchRule services_are_interfaces = classes().that().haveSimpleNameEndingWith("Service")
                            .should().beInterfaces();
                }
            """.trimIndent(),
        )
        myFixture.configureByText(
            "OrderService.java",
            """
                package com.example.order;

                public class OrderService {
                    class Inner<T> {
                        void <caret>run() {}
                    }
                }
            """.trimIndent(),
        )
    }

    fun testActionIsRegisteredInTheCodeMenuAndTheEditorPopupMenu() {
        val manager = ActionManager.getInstance()
        val action = manager.getAction(ACTION_ID)
        assertInstanceOf(action, ExplainRuleEvaluationAction::class.java)
        assertEquals(ArchUnitLensBundle.message("action.ArchUnitLens.ExplainRuleEvaluation.text"), action.templatePresentation.text)
        listOf("CodeMenu", IdeActions.GROUP_EDITOR_POPUP).forEach { groupId ->
            val group = manager.getAction(groupId) as DefaultActionGroup
            assertTrue("$ACTION_ID is not in $groupId", group.childActionsOrStubs.any { manager.getId(it) == ACTION_ID })
        }
    }

    /** The innermost class at the caret is explained, here the nested class around the caret, off the EDT. */
    fun testExplainsTheClassAtTheCaret() {
        var delivered: ExplanationRequestResult? = null
        val promise = checkNotNull(requestEvaluationExplanation(project, myFixture.file.virtualFile, myFixture.caretOffset) { delivered = it })
        val result = PlatformTestUtil.waitForPromise(promise)

        val explained = result as ExplanationRequestResult.Explained
        assertEquals("com.example.order.OrderService\$Inner", explained.explanation.className)
        assertTrue(explained.text, explained.text.contains("ArchitectureRules.services_are_interfaces"))
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        assertSame(result, delivered)
    }

    /** Text typed just before the request is explained as typed: the request waits for the document to be committed. */
    fun testExplainsTheTextTypedBeforeTheDocumentIsCommitted() {
        val document = myFixture.editor.document
        val insertAt = document.text.indexOf("public class OrderService")
        WriteCommandAction.runWriteCommandAction(project) { document.insertString(insertAt, "class Typed { }\n") }
        assertTrue(PsiDocumentManager.getInstance(project).isUncommited(document))

        val promise = checkNotNull(requestEvaluationExplanation(project, myFixture.file.virtualFile, insertAt + "class Typed {".length) {})
        val explained = PlatformTestUtil.waitForPromise(promise) as ExplanationRequestResult.Explained

        assertEquals("com.example.order.Typed", explained.explanation.className)
    }

    /** A request whose editor is gone ends without a result. */
    fun testExpiredRequestDeliversNothing() {
        var delivered: ExplanationRequestResult? = null
        val promise = checkNotNull(requestEvaluationExplanation(project, myFixture.file.virtualFile, myFixture.caretOffset, expired = { true }) { delivered = it })

        PlatformTestUtil.waitWithEventsDispatching("The request did not end", { promise.isDone }, 10)

        assertTrue(promise.isCancelled)
        assertNull(delivered)
    }

    fun testOutsideOfAClassItAsksForAClass() {
        assertEquals(ExplanationRequestResult.NoClass, explainAt(project, myFixture.file.virtualFile, 0))
    }

    /** During indexing the action reports it at once and evaluates nothing, not even after indexing ends. */
    fun testDumbModeReportsIndexingWithoutEvaluating() {
        val before = EvaluationTrace.createdCount()
        val results = mutableListOf<ExplanationRequestResult>()
        DumbModeTestUtils.runInDumbModeSynchronously(project) {
            assertNull(requestEvaluationExplanation(project, myFixture.file.virtualFile, myFixture.caretOffset) { results += it })
        }
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertEquals(listOf<ExplanationRequestResult>(ExplanationRequestResult.IndexingInProgress), results)
        assertEquals(before, EvaluationTrace.createdCount())
    }

    private companion object {
        const val ACTION_ID = "ArchUnitLens.ExplainRuleEvaluation"
    }
}
