package io.github.archunitlens.ui

import com.intellij.openapi.application.impl.NonBlockingReadActionImpl
import com.intellij.openapi.components.service
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.SimpleColoredComponent
import com.intellij.ui.components.JBList
import com.intellij.util.ui.UIUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import java.awt.Component
import java.awt.Container
import java.nio.file.Path
import javax.swing.JCheckBox
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.ListCellRenderer

/**
 * The Rule Overview shows the state of each rule in its row (icon and reason), counts the rules by state and reason in
 * a header, and lists the rows in the alphabetical order of the names they show.
 */
class ArchUnitLensRuleOverviewStatusRowsTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        // An @ArchTest method is listed only when its annotation resolves to ArchUnit's.
        myFixture.addFileToProject("src/test/java/com/tngtech/archunit/junit/ArchTest.java", testData("realLibrary/junit/ArchTest.java"))
        addRules(
            "AlphaRules",
            analyzed = true,
            """
            @ArchTest
            static final ArchRule live_alpha = classes().should().beEnums();

            @ArchTest
            static final ArchRule helper_one = classes().should().notBeMetaAnnotatedWith(proxyAnnotations());

            @ArchTest
            static final ArchRule helper_two = classes().should().notBeMetaAnnotatedWith(otherAnnotations());
            """,
        )
        addRules(
            "ZetaRules",
            analyzed = true,
            """
            @ArchTest
            static final ArchRule live_zeta = classes().should().beInterfaces();

            @ArchTest
            static void check(JavaClasses classes) {
            }
            """,
        )
        addRules(
            "Orphans",
            analyzed = false,
            """
            @ArchTest
            static final ArchRule orphan = classes().should().beEnums();
            """,
        )
    }

    fun testRowsAreInTheAlphabeticalOrderOfTheNamesTheyShow() {
        withPanel { panel ->
            assertEquals(
                listOf(
                    "AlphaRules.helper_one",
                    "AlphaRules.helper_two",
                    "AlphaRules.live_alpha",
                    "Orphans.orphan",
                    "ZetaRules.check()",
                    "ZetaRules.live_zeta",
                ),
                rows(panel),
            )
        }
    }

    fun testRowShowsTheStateIconAndTheReasonOfItsRule() {
        withPanel { panel ->
            val helper = ArchUnitLensBundle.message("overview.unsupported.argument", "notBeMetaAnnotatedWith", 1, "helper call")
            val method = ArchUnitLensBundle.message("overview.unsupported.declaration.archTestMethod")
            val unconfirmed = ArchUnitLensBundle.message("overview.status.unconfirmed")

            assertEquals(METADATA_ONLY_RULE_ICON, renderedRow(panel, "AlphaRules.helper_one").icon)
            assertEquals("AlphaRules.helper_one  $helper", renderedRow(panel, "AlphaRules.helper_one").text())
            assertEquals("ZetaRules.check()  $method", renderedRow(panel, "ZetaRules.check()").text())
            assertEquals(METADATA_ONLY_RULE_ICON, renderedRow(panel, "Orphans.orphan").icon)
            assertEquals("Orphans.orphan  $unconfirmed", renderedRow(panel, "Orphans.orphan").text())
            // The live rows are the positive control: they get the other icon and no reason.
            assertEquals(LIVE_RULE_ICON, renderedRow(panel, "AlphaRules.live_alpha").icon)
            assertEquals("AlphaRules.live_alpha", renderedRow(panel, "AlphaRules.live_alpha").text())
            assertEquals(LIVE_RULE_ICON, renderedRow(panel, "ZetaRules.live_zeta").icon)
            assertEquals(
                ArchUnitLensBundle.message("overview.status", ArchUnitLensBundle.message("overview.status.supported")),
                renderedRow(panel, "ZetaRules.live_zeta").toolTipText,
            )
            assertEquals(
                ArchUnitLensBundle.message("overview.status", ArchUnitLensBundle.message("overview.status.unsupported", helper)),
                renderedRow(panel, "AlphaRules.helper_two").toolTipText,
            )
        }
    }

    fun testHeaderCountsTheRulesByStatusAndReason() {
        withPanel { panel ->
            assertTrue(summaryPanel(panel).isVisible)
            assertEquals(
                ArchUnitLensBundle.message("toolwindow.summary.counts", 6, 2, 3, 1),
                summaryLabels(panel, RULE_OVERVIEW_SUMMARY_COUNTS_NAME).single(),
            )
            assertEquals(
                listOf(
                    ArchUnitLensBundle.message(
                        "toolwindow.summary.reason",
                        ArchUnitLensBundle.message("overview.unsupported.argument", "notBeMetaAnnotatedWith", 1, "helper call"),
                        2,
                    ),
                    ArchUnitLensBundle.message(
                        "toolwindow.summary.reason",
                        ArchUnitLensBundle.message("overview.unsupported.declaration.archTestMethod"),
                        1,
                    ),
                    ArchUnitLensBundle.message("toolwindow.summary.reason", ArchUnitLensBundle.message("overview.status.unconfirmed"), 1),
                ).sortedWith(compareByDescending<String> { it.substringAfterLast('(').removeSuffix(")").toInt() }.thenBy { it }),
                summaryLabels(panel, RULE_OVERVIEW_SUMMARY_REASON_NAME),
            )
        }
    }

    /** The header counts what the scan found, so a filter changes only how many rules are shown. */
    fun testHeaderKeepsTheCountsWhenAFilterHidesRows() {
        withPanel { panel ->
            checkbox(panel, ArchUnitLensBundle.message("toolwindow.filter.supported")).doClick()

            assertEquals(listOf("AlphaRules.helper_one", "AlphaRules.helper_two", "Orphans.orphan", "ZetaRules.check()"), rows(panel))
            assertEquals(
                ArchUnitLensBundle.message("toolwindow.summary.counts.filtered", 6, 2, 3, 1, 4),
                summaryLabels(panel, RULE_OVERVIEW_SUMMARY_COUNTS_NAME).single(),
            )
        }
    }

    fun testHeaderListsTheMostFrequentReasonsAndNamesTheRest() {
        addRules(
            "OtherShapes",
            analyzed = true,
            """
            @ArchTest
            final ArchRule not_static = classes().should().beEnums();

            @ArchTest
            static ArchRule not_final = classes().should().beEnums();

            @ArchTest
            static final ArchRule no_initializer;

            @ArchTest
            static final ArchRule reference = AlphaRules.live_alpha;

            @ArchTest
            static final ArchRule other = null;
            """,
        )
        withPanel { panel ->
            assertEquals(
                ArchUnitLensBundle.message("toolwindow.summary.counts", 11, 2, 8, 1),
                summaryLabels(panel, RULE_OVERVIEW_SUMMARY_COUNTS_NAME).single(),
            )
            // Eight reasons: the helper argument of two rules first, then the others by their text.
            val reasons = summaryLabels(panel, RULE_OVERVIEW_SUMMARY_REASON_NAME)
            val helper = ArchUnitLensBundle.message("overview.unsupported.argument", "notBeMetaAnnotatedWith", 1, "helper call")
            assertEquals(ArchUnitLensBundle.message("toolwindow.summary.reason", helper, 2), reasons.first())
            assertEquals(6, reasons.size)
            assertEquals(ArchUnitLensBundle.message("toolwindow.summary.reasons.more", 3), reasons.last())
            val tooltip = labels(panel).single { it.name == RULE_OVERVIEW_SUMMARY_COUNTS_NAME }.toolTipText
            assertEquals(8, tooltip.split("<br>").size)
        }
    }

    /** The text of "Copy diagnostics" lists the live rules before the unsupported ones, each group by the names the rows show. */
    fun testDiagnosticsTextGroupsByStatusAndOrdersEachGroupByShownName() {
        val service = project.service<ArchRuleProjectService>()
        val items = service.discoveries().map { RuleOverviewItem(it, sourceFileName = null) }.withShownNames()

        val text = ArchUnitLensRuleOverviewFormatter.render(items, service.scanMetrics())

        fun position(name: String) = text.indexOf(name).also { assertTrue("$name is in $text", it >= 0) }
        assertTrue(position("AlphaRules.live_alpha") < position("ZetaRules.live_zeta"))
        val unsupported = listOf("AlphaRules.helper_one", "AlphaRules.helper_two", "ZetaRules.check()").map(::position)
        assertTrue(position("ZetaRules.live_zeta") < unsupported.min())
        assertTrue(unsupported.max() < position("Orphans.orphan"))
        assertTrue(position("AlphaRules.helper_one") < position("AlphaRules.helper_two"))
    }

    private fun withPanel(block: (ArchUnitLensRuleOverviewPanel) -> Unit) {
        val panel = ArchUnitLensRuleOverviewPanel(project)
        try {
            awaitRefresh()
            block(panel)
        } finally {
            Disposer.dispose(panel)
        }
    }

    private fun addRules(
        className: String,
        analyzed: Boolean,
        body: String,
    ) {
        val source = buildString {
            appendLine("package com.example.rules;")
            appendLine()
            appendLine("import com.tngtech.archunit.core.domain.JavaClasses;")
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
        myFixture.addFileToProject("src/test/java/com/example/rules/$className.java", source)
    }

    private fun list(panel: ArchUnitLensRuleOverviewPanel): JBList<*> = descendants(panel).filterIsInstance<JBList<*>>().single()

    private fun rows(panel: ArchUnitLensRuleOverviewPanel): List<String> {
        val model = list(panel).model
        return (0 until model.size).map { model.getElementAt(it).toString() }
    }

    @Suppress("UNCHECKED_CAST")
    private fun renderedRow(
        panel: ArchUnitLensRuleOverviewPanel,
        name: String,
    ): SimpleColoredComponent {
        val list = list(panel) as JBList<Any?>
        val index = rows(panel).indexOf(name)
        assertTrue("row $name is listed in ${rows(panel)}", index >= 0)
        val renderer = list.cellRenderer as ListCellRenderer<Any?>
        return renderer.getListCellRendererComponent(list, list.model.getElementAt(index), index, false, false) as SimpleColoredComponent
    }

    private fun SimpleColoredComponent.text(): String = getCharSequence(false).toString()

    private fun summaryPanel(panel: ArchUnitLensRuleOverviewPanel): JPanel = descendants(panel).filterIsInstance<JPanel>().single { it.name == RULE_OVERVIEW_SUMMARY_NAME }

    private fun labels(panel: ArchUnitLensRuleOverviewPanel): List<JLabel> = descendants(summaryPanel(panel)).filterIsInstance<JLabel>()

    private fun summaryLabels(
        panel: ArchUnitLensRuleOverviewPanel,
        name: String,
    ): List<String> = labels(panel).filter { it.name == name }.map { it.text }

    private fun checkbox(
        panel: ArchUnitLensRuleOverviewPanel,
        text: String,
    ): JCheckBox = descendants(panel).filterIsInstance<JCheckBox>().single { it.text == text }

    private fun awaitRefresh() {
        NonBlockingReadActionImpl.waitForAsyncTaskCompletion()
        UIUtil.dispatchAllInvocationEvents()
    }

    private fun descendants(component: Component): List<Component> = listOf(component) +
        if (component is Container) component.components.flatMap(::descendants) else emptyList()

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()
}
