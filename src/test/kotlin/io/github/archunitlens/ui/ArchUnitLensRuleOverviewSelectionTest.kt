package io.github.archunitlens.ui

import com.intellij.openapi.application.impl.NonBlockingReadActionImpl
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.ui.UIUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import java.nio.file.Path

class ArchUnitLensRuleOverviewSelectionTest : BasePlatformTestCase() {
    private lateinit var ruleFile: VirtualFile

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/lang/syntax/ArchRuleDefinition.java",
            testData("stubs/settingsRefresh/ArchRuleDefinition.java"),
        )
        ruleFile = myFixture.addFileToProject(
            "src/test/java/ArchitectureRules.java",
            testData("archrules/editorSelectionOverview.java"),
        ).virtualFile
    }

    fun testSelectRuleBeforeTheFirstRefreshSelectsItOnceTheOverviewListsIt() {
        val untouched = ArchUnitLensRuleOverviewPanel(project)
        val panel = ArchUnitLensRuleOverviewPanel(project)
        try {
            panel.selectRule(key("package_b_rule"))
            awaitRefresh()

            assertEquals("package_a_rule", selectedRule(untouched))
            assertEquals("package_b_rule", selectedRule(panel))
        } finally {
            Disposer.dispose(untouched)
            Disposer.dispose(panel)
        }
    }

    fun testSelectRuleSelectsAListedRuleImmediatelyAndReportsAnUnlistedRule() {
        val panel = ArchUnitLensRuleOverviewPanel(project)
        try {
            awaitRefresh()
            panel.selectRule(key("package_b_rule"))
            assertEquals("package_b_rule", selectedRule(panel))
            assertNull(pendingRuleSelection(panel))

            panel.selectRule(RuleOverviewSelectionKey("temp:///src/Other.java", ruleId("package_a_rule")))
            assertNotNull(pendingRuleSelection(panel))
            awaitRefresh()

            assertNull(pendingRuleSelection(panel))
            assertNull(selectedRule(panel))
            assertTrue(detailsText(panel).startsWith(ArchUnitLensBundle.message("toolwindow.selectRule.notListed", label("package_a_rule"))))
            assertEquals(listOf("package_a_rule", "package_b_rule"), ruleNames(panel))

            panel.selectRule(key("package_a_rule"))
            assertEquals("package_a_rule", selectedRule(panel))
        } finally {
            Disposer.dispose(panel)
        }
    }

    fun testRuleHiddenByFiltersIsReportedAndNotSelectedWhenTheFilterChangesLater() {
        val panel = ArchUnitLensRuleOverviewPanel(project)
        try {
            awaitRefresh()
            clickOverviewFilter(panel, "supported")
            awaitRefresh()
            assertEquals(emptyList<String>(), ruleNames(panel))

            panel.selectRule(key("package_b_rule"))
            awaitRefresh()
            assertTrue(detailsText(panel).startsWith(ArchUnitLensBundle.message("toolwindow.selectRule.notListed", label("package_b_rule"))))
            assertNull(pendingRuleSelection(panel))

            clickOverviewFilter(panel, "supported")
            awaitRefresh()

            assertEquals(listOf("package_a_rule", "package_b_rule"), ruleNames(panel))
            assertEquals("package_a_rule", selectedRule(panel))
        } finally {
            Disposer.dispose(panel)
        }
    }

    private fun detailsText(panel: ArchUnitLensRuleOverviewPanel): String = overviewDetailsText(panel)

    private fun selectedRule(panel: ArchUnitLensRuleOverviewPanel): String? = selectedOverviewRule(panel)?.let(::memberOfRow)

    private fun ruleNames(panel: ArchUnitLensRuleOverviewPanel): List<String> = overviewRuleRows(panel).map(::memberOfRow)

    /** The member name of a row of the fixture's rule class, whose rows are shown as `ArchitectureRules.member`. */
    private fun memberOfRow(row: String): String {
        assertTrue("Row '$row' does not name the rule class", row.startsWith("$RULE_CLASS."))
        return row.removePrefix("$RULE_CLASS.")
    }

    private fun label(name: String) = "$RULE_CLASS.$name"

    private fun ruleId(name: String) = RuleId(RULE_CLASS, RuleMemberKind.FIELD, name)

    private fun key(name: String) = RuleOverviewSelectionKey(ruleFile.url, ruleId(name))

    private fun pendingRuleSelection(panel: ArchUnitLensRuleOverviewPanel): Any? = panel.javaClass
        .getDeclaredField("pendingRuleSelection")
        .let {
            it.isAccessible = true
            it.get(panel)
        }

    private fun awaitRefresh() {
        NonBlockingReadActionImpl.waitForAsyncTaskCompletion()
        UIUtil.dispatchAllInvocationEvents()
    }

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()
}

private const val RULE_CLASS = "ArchitectureRules"
