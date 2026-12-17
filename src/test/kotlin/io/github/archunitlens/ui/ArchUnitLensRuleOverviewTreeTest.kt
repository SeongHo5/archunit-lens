package io.github.archunitlens.ui

import com.intellij.ide.highlighter.JavaFileType
import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.ToggleAction
import com.intellij.openapi.actionSystem.impl.ActionButton
import com.intellij.openapi.application.impl.NonBlockingReadActionImpl
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.SmartPointerManager
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.TestActionEvent
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.SimpleColoredComponent
import com.intellij.ui.components.ActionLink
import com.intellij.ui.components.JBLabel
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.ArchRuleDiscoverySnapshot
import io.github.archunitlens.rules.ArchRuleScanMetrics
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.DiscoveredArchRule
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RuleDescriptor
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.SubjectKind
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import java.awt.datatransfer.DataFlavor
import java.nio.file.Path
import javax.swing.JPanel
import javax.swing.tree.TreePath

/**
 * The Rule Overview lists the rules in a "rule file › rule" tree, opens the rule source, the call that keeps a rule
 * from being evaluated, and the test classes that run a rule from links in the details, and offers its controls as
 * toolbar actions.
 */
class ArchUnitLensRuleOverviewTreeTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("src/test/java/com/tngtech/archunit/junit/ArchTest.java", testData("realLibrary/junit/ArchTest.java"))
        addRules(
            "AlphaRules",
            analyzed = true,
            """
            @ArchTest
            static final ArchRule live_alpha = classes().should().beEnums();

            @ArchTest
            static final ArchRule helper_one = classes().should().notBeMetaAnnotatedWith(proxyAnnotations());
            """,
        )
        addRules(
            "ZetaRules",
            analyzed = true,
            """
            @ArchTest
            static final ArchRule live_zeta = classes().should().beInterfaces();
            """,
        )
    }

    fun testRulesAreListedUnderTheirRuleFile() {
        withPanel { panel ->
            assertEquals(listOf("AlphaRules.java", "ZetaRules.java"), overviewFileNodes(panel).map { it.userObject.toString() })
            assertEquals(
                listOf(listOf("AlphaRules.helper_one", "AlphaRules.live_alpha"), listOf("ZetaRules.live_zeta")),
                overviewFileNodes(panel).map { file -> file.children().toList().map { it.toString() } },
            )
            val fileRow = renderedNode(panel, overviewFileNodes(panel).first())
            assertEquals("AlphaRules.java  " + ArchUnitLensBundle.message("toolwindow.tree.file.rules", 2), fileRow.text())
            assertEquals(ArchUnitLensBundle.message("toolwindow.tree.file.rules", 1), "1 rule")
            assertTrue("every file is expanded", overviewFileNodes(panel).all { overviewTree(panel).isExpanded(TreePath(it.path)) })
        }
    }

    /** Two files of one name show where each is, so their rows can be told apart. */
    fun testFilesOfOneNameShowTheirDirectory() {
        myFixture.addFileToProject(
            "src/test/java/com/example/other/AlphaRules.java",
            ruleClassSource("AlphaRules", analyzed = true, packageName = "com.example.other", body = "@ArchTest\nstatic final ArchRule other = classes().should().beEnums();"),
        )
        withPanel { panel ->
            val alphaFiles = overviewFileNodes(panel).map { it.userObject as RuleOverviewFileRow }.filter { it.group.fileName == "AlphaRules.java" }
            assertEquals(2, alphaFiles.size)
            assertSameElements(alphaFiles.map { it.group.location?.substringAfter("/src/test/java/") }, "com/example/other", "com/example/rules")
            // Positive control: a file whose name no other file has shows no location.
            assertNull((overviewFileNodes(panel).single { it.userObject.toString() == "ZetaRules.java" }.userObject as RuleOverviewFileRow).group.location)
        }
    }

    fun testCollapsedRuleFileStaysCollapsedAcrossARefreshThatChangesTheRules() {
        withPanel { panel ->
            val tree = overviewTree(panel)
            tree.collapsePath(TreePath(overviewFileNodes(panel).first().path))
            selectOverviewRule(panel, 2)

            editFile("ZetaRules.java") { it.replace("live_zeta", "live_zeta_renamed") }
            refreshOverview(panel)
            awaitRefresh()

            assertEquals(listOf("AlphaRules.helper_one", "AlphaRules.live_alpha", "ZetaRules.live_zeta_renamed"), overviewRuleRows(panel))
            assertFalse(tree.isExpanded(TreePath(overviewFileNodes(panel).first().path)))
            assertTrue("the other file stays expanded", tree.isExpanded(TreePath(overviewFileNodes(panel).last().path)))
            assertEquals(
                "the selected rule is gone, so the first rule that the tree shows is selected",
                "ZetaRules.live_zeta_renamed",
                selectedOverviewRule(panel),
            )
            assertFalse("the selection expands no file", tree.isExpanded(TreePath(overviewFileNodes(panel).first().path)))
        }
    }

    fun testSelectedRuleFileShowsItsRulesAndOpensFromItsLink() {
        withPanel { panel ->
            val alpha = overviewFileNodes(panel).first()
            overviewTree(panel).selectionPath = TreePath(alpha.path)

            assertNull(selectedOverviewRule(panel))
            val details = overviewDetailsText(panel)
            assertTrue(details, details.startsWith(ArchUnitLensBundle.message("overview.file", "AlphaRules.java", 2)))
            assertTrue(details.contains(ArchUnitLensBundle.message("overview.rule.index", 1, "AlphaRules.helper_one")))
            assertTrue(details.contains(ArchUnitLensBundle.message("overview.rule.index", 2, "AlphaRules.live_alpha")))
            assertEquals(listOf(ArchUnitLensBundle.message("toolwindow.link.ruleFile", "AlphaRules.java")), links(panel).map { it.text })
            assertTrue(isOpenSourceEnabled(panel))

            links(panel).single().doClick()
            awaitRefresh()

            assertEquals("AlphaRules.java", FileEditorManager.getInstance(project).selectedFiles.single().name)
        }
    }

    fun testRuleLinksOpenTheRuleAndTheCallThatIsNotEvaluated() {
        withPanel { panel ->
            selectOverviewRule(panel, overviewRuleRows(panel).indexOf("AlphaRules.helper_one"))

            assertEquals(
                listOf(
                    ArchUnitLensBundle.message("toolwindow.link.ruleSource", "AlphaRules.java"),
                    ArchUnitLensBundle.message("toolwindow.link.unevaluatedCall", "notBeMetaAnnotatedWith"),
                ),
                links(panel).map { it.text },
            )
            val text = fileText("AlphaRules.java")

            links(panel)[1].doClick()
            awaitRefresh()
            assertEquals(text.indexOf("notBeMetaAnnotatedWith(proxyAnnotations"), caretIn("AlphaRules.java"))

            links(panel)[0].doClick()
            awaitRefresh()
            assertEquals(text.indexOf("helper_one"), caretIn("AlphaRules.java"))

            // The live rule is the positive control: it names no call, so it gets only the link to its declaration.
            selectOverviewRule(panel, overviewRuleRows(panel).indexOf("AlphaRules.live_alpha"))
            assertEquals(listOf(ArchUnitLensBundle.message("toolwindow.link.ruleSource", "AlphaRules.java")), links(panel).map { it.text })
        }
    }

    fun testRuleLinkOpensTheTestClassThatInheritsTheRule() {
        // A test class that inherits its rules is found only through an @AnalyzeClasses that resolves.
        myFixture.addFileToProject("com/tngtech/archunit/junit/AnalyzeClasses.java", testData("executionScope/stubs/AnalyzeClasses.java"))
        myFixture.addFileToProject(
            "com/example/rules/InheritedRules.java",
            ruleClassSource("InheritedRules", analyzed = false, "com.example.rules", "@ArchTest static final ArchRule inherited = classes().should().beEnums();"),
        )
        val runner = myFixture.addFileToProject(
            "com/example/rules/RunnerTest.java",
            ruleClassSource("RunnerTest extends InheritedRules", analyzed = true, "com.example.rules", ""),
        )
        withPanel { panel ->
            selectOverviewRule(panel, overviewRuleRows(panel).indexOf("InheritedRules.inherited"))
            val link = ArchUnitLensBundle.message("toolwindow.link.testClass", "com.example.rules.RunnerTest")
            assertEquals(overviewDetailsText(panel), listOf(ArchUnitLensBundle.message("toolwindow.link.ruleSource", "InheritedRules.java"), link), links(panel).map { it.text })

            links(panel).single { it.text == link }.doClick()
            awaitRefresh()

            assertEquals(runner.text.indexOf("RunnerTest extends"), caretIn("RunnerTest.java"))
        }
    }

    /** A link of a rule that an edit removed opens nothing and reads the rules again. */
    fun testLinkOfARemovedRuleRefreshesTheOverview() {
        withPanel { panel ->
            selectOverviewRule(panel, overviewRuleRows(panel).indexOf("ZetaRules.live_zeta"))
            val generation = refreshGeneration(panel)
            editFile("ZetaRules.java") { it.replace(Regex("@ArchTest\\s+static final ArchRule live_zeta[^;]+;"), "") }

            links(panel).first().doClick()
            awaitRefresh()
            // The refresh that the navigation starts runs once the navigation has finished.
            awaitRefresh()

            assertEmpty(FileEditorManager.getInstance(project).selectedFiles.toList())
            assertTrue(refreshGeneration(panel) > generation)
            assertEquals(listOf("AlphaRules.helper_one", "AlphaRules.live_alpha"), overviewRuleRows(panel))
            assertEquals(ArchUnitLensBundle.message("toolwindow.navigation.gone"), notice(panel))
        }
    }

    /** A rule whose declaration is in no file an editor can open says so in the details and does not read the rules again. */
    fun testRuleInNoOpenableFileSaysItCannotBeOpened() {
        val inMemory = PsiFileFactory.getInstance(project).createFileFromText(
            "InMemoryRules.java",
            JavaFileType.INSTANCE,
            "class InMemoryRules { static final Object rule = null; }",
        ) as PsiJavaFile
        val field = inMemory.classes.single().fields.single()
        val descriptor = RuleDescriptor(
            subject = SubjectKind.Classes,
            sourcePointer = SmartPointerManager.createPointer(field),
            scope = AnalyzeScope.All,
            predicate = PredicateExpr.All,
            condition = ConditionExpr.Leaf("condition"),
            reason = null,
            supportStatus = SupportStatus.Supported,
        )
        val discovery = DiscoveredArchRule(RuleId("InMemoryRules", RuleMemberKind.FIELD, "rule"), descriptor, liveRule = null)
        val panel = ArchUnitLensRuleOverviewPanel(project, readDiscoveries = { ArchRuleDiscoverySnapshot(listOf(discovery), ArchRuleScanMetrics()) })
        try {
            awaitRefresh()
            selectOverviewRule(panel, 0)
            val generation = refreshGeneration(panel)

            clickOverviewAction(panel, ArchUnitLensBundle.message("toolwindow.openSource"))
            awaitRefresh()

            assertEquals(ArchUnitLensBundle.message("toolwindow.navigation.cannotOpen"), notice(panel))
            assertEquals("no refresh", generation, refreshGeneration(panel))
            assertEmpty(FileEditorManager.getInstance(project).selectedFiles.toList())
            // Selecting another row clears the notice.
            overviewTree(panel).selectionPath = TreePath(overviewFileNodes(panel).single().path)
            assertNull(notice(panel))
        } finally {
            Disposer.dispose(panel)
        }
    }

    fun testEnterOpensARuleAndExpandsOrCollapsesARuleFile() {
        withPanel { panel ->
            val tree = overviewTree(panel)
            val zetaFile = TreePath(overviewFileNodes(panel).last().path)
            tree.selectionPath = zetaFile

            assertTrue(pressOverviewShortcut(tree, ENTER_KEY))
            awaitRefresh()
            assertFalse("Enter collapses the file row", tree.isExpanded(zetaFile))
            assertEmpty("Enter on a file row opens nothing", FileEditorManager.getInstance(project).selectedFiles.toList())
            assertTrue(pressOverviewShortcut(tree, ENTER_KEY))
            assertTrue("Enter expands it again", tree.isExpanded(zetaFile))

            selectOverviewRule(panel, overviewRuleRows(panel).indexOf("ZetaRules.live_zeta"))
            assertTrue(pressOverviewShortcut(tree, ENTER_KEY))
            awaitRefresh()
            assertEquals(fileText("ZetaRules.java").indexOf("live_zeta"), caretIn("ZetaRules.java"))
        }
    }

    fun testJumpToSourceOpensTheSelectedRuleFile() {
        withPanel { panel ->
            val tree = overviewTree(panel)
            tree.selectionPath = TreePath(overviewFileNodes(panel).last().path)

            assertTrue(pressOverviewShortcut(tree, jumpToSourceKey()))
            awaitRefresh()

            assertEquals("ZetaRules.java", FileEditorManager.getInstance(project).selectedFiles.single().name)
            assertTrue("Jump to Source leaves the file row expanded", tree.isExpanded(TreePath(overviewFileNodes(panel).last().path)))
        }
    }

    fun testDoubleClickOpensARuleAndExpandsOrCollapsesARuleFile() {
        withPanel { panel ->
            val tree = overviewTree(panel)
            val zetaFile = TreePath(overviewFileNodes(panel).last().path)
            tree.selectionPath = zetaFile

            doubleClickOverviewRow(tree, zetaFile)
            awaitRefresh()
            assertFalse("double-click collapses the file row", tree.isExpanded(zetaFile))
            assertEmpty(FileEditorManager.getInstance(project).selectedFiles.toList())

            tree.expandPath(zetaFile)
            val rule = TreePath(overviewRuleNodes(panel).last().path)
            tree.selectionPath = rule
            doubleClickOverviewRow(tree, rule)
            awaitRefresh()
            assertEquals(fileText("ZetaRules.java").indexOf("live_zeta"), caretIn("ZetaRules.java"))
        }
    }

    /** A navigation that is still resolving when the overview closes opens nothing and reads nothing again. */
    fun testDisposingThePanelBeforeANavigationFinishesOpensNothing() {
        val panel = ArchUnitLensRuleOverviewPanel(project)
        var disposed = false
        try {
            awaitRefresh()
            selectOverviewRule(panel, overviewRuleRows(panel).indexOf("ZetaRules.live_zeta"))
            val generation = refreshGeneration(panel)

            links(panel).first().doClick()
            Disposer.dispose(panel)
            disposed = true
            awaitRefresh()

            assertEmpty(FileEditorManager.getInstance(project).selectedFiles.toList())
            assertEquals(generation, refreshGeneration(panel) - 1)
            assertNull(notice(panel))
        } finally {
            if (!disposed) Disposer.dispose(panel)
        }
        // Positive control: the same click on an open overview opens the rule.
        withPanel { open ->
            selectOverviewRule(open, overviewRuleRows(open).indexOf("ZetaRules.live_zeta"))
            links(open).first().doClick()
            awaitRefresh()
            assertEquals(fileText("ZetaRules.java").indexOf("live_zeta"), caretIn("ZetaRules.java"))
        }
    }

    fun testTreeAndDetailsHaveAccessibleNames() {
        withPanel { panel ->
            assertEquals(ArchUnitLensBundle.message("toolwindow.tree.accessibleName"), overviewTree(panel).accessibleContext.accessibleName)
            assertEquals(ArchUnitLensBundle.message("toolwindow.details.accessibleName"), overviewDetails(panel).accessibleContext.accessibleName)
        }
    }

    fun testToolbarOffersEveryControlAsAnActionThatUpdatesOnTheEdt() {
        withPanel { panel ->
            val texts = overviewToolbarActions(panel).map { it.templatePresentation.text }
            listOf(
                "toolwindow.refresh",
                "toolwindow.filter.currentFile",
                "toolwindow.filter.group",
                "toolwindow.filter.supported",
                "toolwindow.filter.unsupported",
                "toolwindow.filter.unconfirmed",
                "toolwindow.filter.diagnostics",
                "toolwindow.openSource",
                "toolwindow.findViolations",
                "toolwindow.copyDiagnostics",
            ).forEach { key -> assertTrue("$key is in $texts", ArchUnitLensBundle.message(key) in texts) }
            overviewToolbarActions(panel).filter { it.javaClass.name.startsWith("io.github.archunitlens") }.forEach {
                assertEquals(it.templatePresentation.text, ActionUpdateThread.EDT, it.actionUpdateThread)
            }
            val filter = overviewToolbarAction(panel, ArchUnitLensBundle.message("toolwindow.filter.supported"))
            assertTrue("a filter is a toggle", filter is ToggleAction)
        }
    }

    /** Every button of the toolbar fits a tool window narrower than the default width of a side tool window. */
    fun testToolbarButtonsFitANarrowToolWindow() {
        withPanel { panel ->
            val toolbar = overviewDescendants(panel).filterIsInstance<ActionToolbar>().single()
            PlatformTestUtil.waitForFuture(toolbar.updateActionsAsync())
            val buttons = overviewDescendants(toolbar.component).filterIsInstance<ActionButton>()

            assertEquals(8, buttons.size)
            val width = toolbar.component.preferredSize.width
            assertTrue("toolbar width $width", width <= JBUI.scale(NARROW_TOOL_WINDOW_WIDTH))
        }
    }

    fun testRulesAndDetailsAreStackedWhileThePanelIsTallerThanWide() {
        withPanel { panel ->
            val splitter = overviewDescendants(panel).filterIsInstance<OnePixelSplitter>().single { it.secondComponent is RuleOverviewDetailsPanel }

            panel.setSize(300, 800)
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            assertTrue("one above the other in a side tool window", splitter.orientation)

            panel.setSize(1200, 300)
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            assertFalse("side by side in a bottom tool window", splitter.orientation)
        }
    }

    fun testCopyDiagnosticsCopiesTheOverviewText() {
        withPanel { panel ->
            clickOverviewAction(panel, ArchUnitLensBundle.message("toolwindow.copyDiagnostics"))

            val copied = CopyPasteManager.getInstance().getContents<String>(DataFlavor.stringFlavor)
            assertTrue(copied!!.startsWith(ArchUnitLensBundle.message("overview.title")))
            assertTrue(copied.contains("AlphaRules.helper_one") && copied.contains("AlphaRules.live_alpha") && copied.contains("ZetaRules.live_zeta"))
            // Without a selection the details show the same overview text.
            overviewTree(panel).clearSelection()
            assertEquals(copied, overviewDetailsText(panel))
        }
    }

    fun testOpenSourceOpensTheSelectedRule() {
        withPanel { panel ->
            selectOverviewRule(panel, overviewRuleRows(panel).indexOf("ZetaRules.live_zeta"))
            assertTrue(isOpenSourceEnabled(panel))

            clickOverviewAction(panel, ArchUnitLensBundle.message("toolwindow.openSource"))
            awaitRefresh()

            assertEquals(fileText("ZetaRules.java").indexOf("live_zeta"), caretIn("ZetaRules.java"))
        }
    }

    private fun isOpenSourceEnabled(panel: JPanel): Boolean {
        val action = overviewToolbarAction(panel, ArchUnitLensBundle.message("toolwindow.openSource"))
        val event = TestActionEvent.createTestEvent(action)
        action.update(event)
        return event.presentation.isEnabled
    }

    /** The one-line notice of the details, or `null` while it is hidden. */
    private fun notice(panel: JPanel): String? = overviewDescendants(panel)
        .filterIsInstance<JBLabel>()
        .single { it.name == RULE_OVERVIEW_DETAILS_NOTICE_NAME }
        .takeIf { it.isVisible }
        ?.text

    private fun links(panel: JPanel): List<ActionLink> = overviewDescendants(panel)
        .filterIsInstance<JPanel>()
        .single { it.name == RULE_OVERVIEW_DETAILS_LINKS_NAME }
        .let(::overviewDescendants)
        .filterIsInstance<ActionLink>()

    private fun renderedNode(
        panel: JPanel,
        node: Any,
    ): SimpleColoredComponent {
        val tree = overviewTree(panel)
        return tree.cellRenderer.getTreeCellRendererComponent(tree, node, false, true, false, 0, false) as SimpleColoredComponent
    }

    private fun SimpleColoredComponent.text(): String = getCharSequence(false).toString()

    private fun caretIn(fileName: String): Int {
        val editor = FileEditorManager.getInstance(project).selectedTextEditor
        assertNotNull("an editor is open", editor)
        assertEquals(fileName, FileDocumentManager.getInstance().getFile(editor!!.document)?.name)
        return editor.caretModel.offset
    }

    private fun ruleFile(fileName: String): VirtualFile = requireNotNull(myFixture.findFileInTempDir("src/test/java/com/example/rules/$fileName"))

    private fun fileText(fileName: String): String = requireNotNull(FileDocumentManager.getInstance().getDocument(ruleFile(fileName))).text

    private fun editFile(
        fileName: String,
        transform: (String) -> String,
    ) {
        val document = requireNotNull(FileDocumentManager.getInstance().getDocument(ruleFile(fileName)))
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(transform(document.text))
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }
    }

    private fun refreshGeneration(panel: JPanel): Int = panel.javaClass.getDeclaredField("refreshGeneration").let {
        it.isAccessible = true
        it.getInt(panel)
    }

    private fun withPanel(block: (ArchUnitLensRuleOverviewPanel) -> Unit) {
        val panel = ArchUnitLensRuleOverviewPanel(project)
        try {
            awaitRefresh()
            block(panel)
        } finally {
            Disposer.dispose(panel)
            FileEditorManager.getInstance(project).openFiles.forEach { FileEditorManager.getInstance(project).closeFile(it) }
        }
    }

    private fun addRules(
        className: String,
        analyzed: Boolean,
        body: String,
    ) {
        myFixture.addFileToProject("src/test/java/com/example/rules/$className.java", ruleClassSource(className, analyzed, "com.example.rules", body))
    }

    private fun ruleClassSource(
        className: String,
        analyzed: Boolean,
        packageName: String,
        body: String,
    ): String = buildString {
        appendLine("package $packageName;")
        appendLine()
        appendLine("import com.tngtech.archunit.junit.AnalyzeClasses;")
        appendLine("import com.tngtech.archunit.junit.ArchTest;")
        appendLine("import com.tngtech.archunit.lang.ArchRule;")
        appendLine("import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;")
        appendLine()
        if (analyzed) appendLine("@AnalyzeClasses(packages = \"\")")
        appendLine("public class $className {")
        appendLine(body.trimIndent().prependIndent("    "))
        appendLine("}")
    }

    private fun awaitRefresh() {
        NonBlockingReadActionImpl.waitForAsyncTaskCompletion()
        UIUtil.dispatchAllInvocationEvents()
    }

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()
}

/** A side tool window opens about 300 pixels wide; the toolbar must fit well inside that. */
private const val NARROW_TOOL_WINDOW_WIDTH = 260
