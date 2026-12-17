package io.github.archunitlens.ui

import com.intellij.openapi.application.impl.NonBlockingReadActionImpl
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.impl.CoreProgressManager
import com.intellij.openapi.util.Disposer
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.DumbModeTestUtils
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.TestActionEvent
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.components.ActionLink
import com.intellij.ui.components.JBLabel
import com.intellij.util.ui.UIUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.inspections.ArchUnitLensInspection
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import java.nio.file.Path
import javax.swing.JComponent
import javax.swing.JTree
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.TreePath

/**
 * "Find violations of this rule" in the Rule Overview: it is offered for a live rule only, runs in a background task
 * that can be canceled and that ends with the overview, lists the warnings of the rule by file in the rule's details,
 * opens them, and marks its result as possibly outdated after a change.
 */
class ArchUnitLensRuleOverviewViolationsTest : BasePlatformTestCase() {
    private var previousHeadlessProperty: String? = null

    override fun setUp() {
        super.setUp()
        // Runs the background task on a pooled thread, as in the IDE, instead of synchronously in a headless test.
        previousHeadlessProperty = System.setProperty(ASYNC_TASKS_IN_HEADLESS_PROPERTY, "true")
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", testData("realLibrary/junit/ArchTest.java"))
        myFixture.addFileToProject("com/tngtech/archunit/junit/AnalyzeClasses.java", testData("executionScope/stubs/AnalyzeClasses.java"))
        myFixture.enableInspections(ArchUnitLensInspection())
        myFixture.addFileToProject(
            "com/example/rules/ServiceRules.java",
            """
            package com.example.rules;

            import com.tngtech.archunit.junit.AnalyzeClasses;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            @AnalyzeClasses(packages = "com.example.app")
            public class ServiceRules {
                @ArchTest
                static final ArchRule services_end_with_service =
                        classes().that().resideInAPackage("..service..").should().haveSimpleNameEndingWith("Service");

                @ArchTest
                static final ArchRule helper_one = classes().should().notBeMetaAnnotatedWith(proxyAnnotations());
            }
            """.trimIndent(),
        )
        myFixture.addFileToProject("com/example/app/service/OrderManager.java", "package com.example.app.service;\n\npublic class OrderManager {}\n")
        myFixture.addFileToProject("com/example/app/service/Helpers.java", "package com.example.app.service;\n\npublic class Helpers {}\n\nclass Util {}\n")
        myFixture.addFileToProject("com/example/app/service/PaymentService.java", "package com.example.app.service;\n\npublic class PaymentService {}\n")
    }

    override fun tearDown() {
        try {
            if (previousHeadlessProperty == null) {
                System.clearProperty(ASYNC_TASKS_IN_HEADLESS_PROPERTY)
            } else {
                System.setProperty(ASYNC_TASKS_IN_HEADLESS_PROPERTY, previousHeadlessProperty!!)
            }
            FileEditorManager.getInstance(project).openFiles.forEach { FileEditorManager.getInstance(project).closeFile(it) }
        } catch (error: Throwable) {
            addSuppressedException(error)
        } finally {
            super.tearDown()
        }
    }

    /** A warning's tooltip shows each line of its message, escaped; a line number has no grouping separator. */
    fun testTooltipAndLineNumberOfAViolation() {
        assertEquals("<html>Rule &lt;a&gt; &amp; b<br>should be X</html>", violationTooltip("Rule <a> & b\nshould be X"))
        assertEquals("line 1234", ArchUnitLensBundle.message("toolwindow.violations.line", 1234))
        assertEquals("line 12345: detail", ArchUnitLensBundle.message("toolwindow.violations.row", 12345, "detail"))
    }

    fun testActionIsEnabledOnlyForALiveRule() {
        // No test class runs a rule of a class without @AnalyzeClasses that nothing includes.
        myFixture.addFileToProject(
            "com/example/rules/Orphans.java",
            """
            package com.example.rules;

            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            public class Orphans {
                @ArchTest
                static final ArchRule orphan = classes().that().resideInAPackage("..service..").should().haveSimpleNameEndingWith("Service");
            }
            """.trimIndent(),
        )
        withPanel { panel ->
            overviewTree(panel).selectionPath = TreePath(overviewFileNodes(panel).first().path)
            assertFalse("a rule file", isFindEnabled(panel))

            selectRule(panel, "ServiceRules.helper_one")
            assertFalse("a metadata-only rule", isFindEnabled(panel))

            selectRule(panel, "Orphans.orphan")
            val selected = (overviewTree(panel).selectionPath?.lastPathComponent as? DefaultMutableTreeNode)?.userObject as? RuleOverviewRow
            assertEquals(RuleOverviewStatus.UNCONFIRMED, selected?.item?.status())
            assertFalse("a rule whose execution path is unconfirmed", isFindEnabled(panel))

            selectRule(panel, "ServiceRules.services_end_with_service")
            assertTrue("a live rule", isFindEnabled(panel))
        }
    }

    fun testListsTheViolationsOfTheSelectedRuleByFile() {
        withPanel { panel ->
            selectRule(panel, "ServiceRules.services_end_with_service")
            findViolations(panel)

            assertEquals(ArchUnitLensBundle.message("toolwindow.violations.running", "ServiceRules.services_end_with_service"), status(panel))
            awaitSearch(panel)

            assertEquals(ArchUnitLensBundle.message("toolwindow.violations.found", 3, "ServiceRules.services_end_with_service", 2, 3), status(panel))
            assertFalse("a fresh result is current", outdatedShown(panel))
            assertEquals(listOf("Helpers.java" to listOf(row(3), row(5)), "OrderManager.java" to listOf(row(3))), violationRows(panel))

            // The result belongs to its rule: another rule hides it, and selecting the rule again shows it.
            selectRule(panel, "ServiceRules.helper_one")
            assertNull(violationsTree(panel))
            selectRule(panel, "ServiceRules.services_end_with_service")
            assertNotNull(violationsTree(panel))
        }
    }

    fun testEnterAndJumpToSourceOpenAViolationAndEnterTogglesItsFile() {
        withPanel { panel ->
            selectRule(panel, "ServiceRules.services_end_with_service")
            findViolations(panel)
            awaitSearch(panel)
            val tree = violationsTree(panel)!!
            val helpers = (tree.model.root as DefaultMutableTreeNode).firstChild as DefaultMutableTreeNode

            tree.selectionPath = TreePath(helpers.path)
            assertTrue(pressOverviewShortcut(tree, ENTER_KEY))
            assertFalse("Enter collapses a file", tree.isExpanded(TreePath(helpers.path)))
            assertEmpty(FileEditorManager.getInstance(project).selectedFiles.toList())
            assertTrue(pressOverviewShortcut(tree, ENTER_KEY))
            assertTrue("Enter expands it again", tree.isExpanded(TreePath(helpers.path)))

            tree.selectionPath = TreePath((helpers.lastChild as DefaultMutableTreeNode).path)
            assertTrue(pressOverviewShortcut(tree, ENTER_KEY))
            awaitNavigation()
            assertEquals(fileText("Helpers.java").indexOf("Util"), caret("Helpers.java"))

            tree.selectionPath = TreePath((helpers.firstChild as DefaultMutableTreeNode).path)
            assertTrue(pressOverviewShortcut(tree, jumpToSourceKey()))
            awaitNavigation()
            assertEquals(fileText("Helpers.java").indexOf("Helpers {"), caret("Helpers.java"))
        }
    }

    fun testDoubleClickOpensAViolation() {
        withPanel { panel ->
            selectRule(panel, "ServiceRules.services_end_with_service")
            findViolations(panel)
            awaitSearch(panel)
            val tree = violationsTree(panel)!!
            val order = (tree.model.root as DefaultMutableTreeNode).lastChild as DefaultMutableTreeNode
            val violation = TreePath((order.firstChild as DefaultMutableTreeNode).path)
            tree.selectionPath = violation

            doubleClickOverviewRow(tree, violation)
            awaitNavigation()

            assertEquals(fileText("OrderManager.java").indexOf("OrderManager"), caret("OrderManager.java"))
        }
    }

    /** An edit after the search marks its result as possibly outdated, and running it again gives the current result. */
    fun testResultIsMarkedOutdatedAfterAnEditAndRunAgainUpdatesIt() {
        withPanel { panel ->
            selectRule(panel, "ServiceRules.services_end_with_service")
            findViolations(panel)
            awaitSearch(panel)
            assertFalse(outdatedShown(panel))

            editFile("OrderManager.java") { it.replace("class OrderManager", "class OrderService") }
            refreshOverview(panel)
            awaitNavigation()

            assertTrue("an edit after the search", outdatedShown(panel))
            assertEquals(ArchUnitLensBundle.message("toolwindow.violations.runAgain"), link(panel).text)

            link(panel).doClick()
            awaitSearch(panel)

            assertFalse(outdatedShown(panel))
            assertEquals(ArchUnitLensBundle.message("toolwindow.violations.found", 2, "ServiceRules.services_end_with_service", 1, 3), status(panel))
        }
    }

    /**
     * The search waits while the IDE indexes, and Cancel ends it without a result. The IDE keeps indexing until the
     * search has ended, so only the cancellation can end it.
     */
    fun testCancelEndsARunningSearch() {
        withPanel { panel ->
            selectRule(panel, "ServiceRules.services_end_with_service")
            val before = CoreProgressManager.getCurrentIndicators().toSet()
            val dumbMode = DumbModeTestUtils.startEternalDumbModeTask(project)
            try {
                findViolations(panel)
                val search = awaitIndicators { (it - before).isNotEmpty() } - before
                assertEquals(ArchUnitLensBundle.message("toolwindow.violations.cancel"), link(panel).text)

                link(panel).doClick()
                awaitSearch(panel)
                awaitIndicators { running -> running.none { it in search } }

                assertEquals(ArchUnitLensBundle.message("toolwindow.violations.cancelled", "ServiceRules.services_end_with_service"), status(panel))
                assertNull("a canceled search lists nothing", violationsTree(panel))
            } finally {
                DumbModeTestUtils.endEternalDumbModeTaskAndWaitForSmartMode(project, dumbMode)
            }
            // Positive control: after indexing, the same search finds the violations.
            link(panel).doClick()
            awaitSearch(panel)
            assertEquals(ArchUnitLensBundle.message("toolwindow.violations.found", 3, "ServiceRules.services_end_with_service", 2, 3), status(panel))
        }
    }

    /** Closing the overview cancels its search, which then ends, while the IDE still indexes, without touching the closed overview. */
    fun testDisposingTheOverviewCancelsItsSearch() {
        val panel = ArchUnitLensRuleOverviewPanel(project)
        var disposed = false
        try {
            awaitNavigation()
            selectRule(panel, "ServiceRules.services_end_with_service")
            val before = CoreProgressManager.getCurrentIndicators().toSet()
            val dumbMode = DumbModeTestUtils.startEternalDumbModeTask(project)
            try {
                findViolations(panel)
                val search = awaitIndicators { (it - before).isNotEmpty() } - before

                Disposer.dispose(panel)
                disposed = true

                awaitIndicators { running -> running.none { it in search } }
                assertEquals(
                    "the closed overview keeps what it showed",
                    ArchUnitLensBundle.message("toolwindow.violations.running", "ServiceRules.services_end_with_service"),
                    status(panel),
                )
            } finally {
                DumbModeTestUtils.endEternalDumbModeTaskAndWaitForSmartMode(project, dumbMode)
            }
        } finally {
            if (!disposed) Disposer.dispose(panel)
        }
    }

    fun testRuleWhoseFamilyIsTurnedOffIsNotSearched() {
        service<ArchUnitLensSettings>().update { it.classNamingRulesEnabled = false }
        withPanel { panel ->
            selectRule(panel, "ServiceRules.services_end_with_service")
            val before = CoreProgressManager.getCurrentIndicators().size
            findViolations(panel)

            assertEquals(ArchUnitLensBundle.message("toolwindow.violations.turnedOff", "ServiceRules.services_end_with_service"), status(panel))
            assertFalse("nothing to run again", link(panel).isVisible)
            assertEquals("no task started", before, CoreProgressManager.getCurrentIndicators().size)
        }
    }

    private fun withPanel(block: (ArchUnitLensRuleOverviewPanel) -> Unit) {
        val panel = ArchUnitLensRuleOverviewPanel(project)
        try {
            awaitNavigation()
            block(panel)
        } finally {
            Disposer.dispose(panel)
        }
    }

    private fun selectRule(
        panel: ArchUnitLensRuleOverviewPanel,
        name: String,
    ) = selectOverviewRule(panel, overviewRuleRows(panel).indexOf(name).also { assertTrue("$name is listed", it >= 0) })

    private fun isFindEnabled(panel: ArchUnitLensRuleOverviewPanel): Boolean {
        val action = overviewToolbarAction(panel, ArchUnitLensBundle.message("toolwindow.findViolations"))
        val event = TestActionEvent.createTestEvent(action)
        action.update(event)
        return event.presentation.isEnabled
    }

    private fun findViolations(panel: ArchUnitLensRuleOverviewPanel) {
        assertTrue(isFindEnabled(panel))
        clickOverviewAction(panel, ArchUnitLensBundle.message("toolwindow.findViolations"))
    }

    private fun violationsSection(panel: JComponent): JComponent? = overviewDescendants(panel)
        .filterIsInstance<JComponent>()
        .singleOrNull { it.name == RULE_OVERVIEW_VIOLATIONS_NAME }

    /** The violation tree while the details show it with at least one file. */
    private fun violationsTree(panel: JComponent): JTree? = violationsSection(panel)
        ?.let(::overviewDescendants)
        ?.filterIsInstance<JTree>()
        ?.single()
        ?.takeIf { tree -> generateSequence<java.awt.Component>(tree) { it.parent }.takeWhile { it !== panel }.all { it.isVisible } }

    private fun violationRows(panel: JComponent): List<Pair<String, List<String>>> {
        val root = violationsTree(panel)!!.model.root as DefaultMutableTreeNode
        return root.children().toList().map { file ->
            file.toString() to file.children().toList().map { it.toString() }
        }
    }

    /** The text of a violation row of the naming rule on the 1-based [line]. */
    private fun row(line: Int): String = ArchUnitLensBundle.message(
        "toolwindow.violations.row",
        line,
        ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Service"),
    )

    private fun label(
        panel: JComponent,
        name: String,
    ): JBLabel = overviewDescendants(violationsSection(panel)!!).filterIsInstance<JBLabel>().single { it.name == name }

    private fun status(panel: JComponent): String = label(panel, RULE_OVERVIEW_VIOLATIONS_STATUS_NAME).text

    private fun outdatedShown(panel: JComponent): Boolean = label(panel, RULE_OVERVIEW_VIOLATIONS_OUTDATED_NAME).isVisible

    private fun link(panel: JComponent): ActionLink = overviewDescendants(violationsSection(panel)!!).filterIsInstance<ActionLink>().single()

    /** Dispatches events until the search of [panel] is no longer running: its link no longer cancels it. */
    private fun awaitSearch(panel: JComponent) {
        awaitCondition { link(panel).text != ArchUnitLensBundle.message("toolwindow.violations.cancel") }
        awaitNavigation()
    }

    private fun awaitIndicators(condition: (List<ProgressIndicator>) -> Boolean): List<ProgressIndicator> {
        var indicators = CoreProgressManager.getCurrentIndicators()
        awaitCondition {
            indicators = CoreProgressManager.getCurrentIndicators()
            condition(indicators)
        }
        return indicators
    }

    private fun awaitCondition(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MILLIS
        while (!condition()) {
            assertTrue("timed out", System.currentTimeMillis() < deadline)
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
            Thread.sleep(POLL_MILLIS)
        }
    }

    private fun awaitNavigation() {
        NonBlockingReadActionImpl.waitForAsyncTaskCompletion()
        UIUtil.dispatchAllInvocationEvents()
    }

    private fun caret(fileName: String): Int {
        val editor = FileEditorManager.getInstance(project).selectedTextEditor
        assertNotNull("an editor is open", editor)
        assertEquals(fileName, FileDocumentManager.getInstance().getFile(editor!!.document)?.name)
        return editor.caretModel.offset
    }

    private fun fileText(fileName: String): String = requireNotNull(FileDocumentManager.getInstance().getDocument(serviceFile(fileName))).text

    private fun serviceFile(fileName: String) = requireNotNull(myFixture.findFileInTempDir("com/example/app/service/$fileName"))

    private fun editFile(
        fileName: String,
        transform: (String) -> String,
    ) {
        val document = requireNotNull(FileDocumentManager.getInstance().getDocument(serviceFile(fileName)))
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(transform(document.text))
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }
    }

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()

    private companion object {
        const val ASYNC_TASKS_IN_HEADLESS_PROPERTY = "intellij.progress.task.ignoreHeadless"
        const val TIMEOUT_MILLIS = 60_000L
        const val POLL_MILLIS = 10L
    }
}
