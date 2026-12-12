package io.github.archunitlens.ui

import com.intellij.openapi.application.impl.NonBlockingReadActionImpl
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.components.JBList
import com.intellij.util.ui.UIUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import java.awt.Component
import java.awt.Container
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import javax.swing.JButton
import javax.swing.JTextArea
import javax.swing.JTextField

/**
 * The Rule Overview shows each rule as `Class.member` and selects a rule by the file that declares it and its
 * [RuleId], so rules that share a member name stay apart.
 */
class ArchUnitLensRuleOverviewIdentityTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        // An @ArchTest method is listed only when its annotation resolves to ArchUnit's.
        myFixture.addFileToProject("src/test/java/com/tngtech/archunit/junit/ArchTest.java", testData("realLibrary/junit/ArchTest.java"))
    }

    fun testSameMemberNameInTwoRuleClassesGivesTwoRows() {
        val alpha = addRules("AlphaRules.java", ruleClass("AlphaRules", "services_are_enums"))
        val zeta = addRules("ZetaRules.java", ruleClass("ZetaRules", "services_are_enums"))

        withPanel { panel ->
            assertEquals(listOf("AlphaRules.services_are_enums", "ZetaRules.services_are_enums"), rows(panel))

            panel.selectRule(RuleOverviewSelectionKey(zeta.url, ruleId("ZetaRules", RuleMemberKind.FIELD, "services_are_enums")))
            assertEquals("ZetaRules.services_are_enums", selectedRow(panel))
            assertTrue(detailsText(panel).startsWith(ArchUnitLensBundle.message("overview.rule.index", 1, "ZetaRules.services_are_enums")))

            panel.selectRule(RuleOverviewSelectionKey(alpha.url, ruleId("AlphaRules", RuleMemberKind.FIELD, "services_are_enums")))
            assertEquals("AlphaRules.services_are_enums", selectedRow(panel))
        }
    }

    /** Rule classes of one simple name in two packages show the package; the names do not change with the search. */
    fun testRuleClassesOfOneSimpleNameInTwoPackagesShowThePackage() {
        addRules("ArchitectureTest.java", ruleClass("ArchitectureTest", "services_x", packageName = "com.a"), directory = "com/a")
        val second = addRules("ArchitectureTest.java", ruleClass("ArchitectureTest", "services_x", packageName = "com.b"), directory = "com/b")
        addRules("ZetaRules.java", ruleClass("ZetaRules", "services_x"))

        withPanel { panel ->
            assertSameElements(rows(panel), "com.a.ArchitectureTest.services_x", "com.b.ArchitectureTest.services_x", "ZetaRules.services_x")

            panel.selectRule(RuleOverviewSelectionKey(second.url, RuleId("com.b.ArchitectureTest", RuleMemberKind.FIELD, "services_x")))
            assertEquals("com.b.ArchitectureTest.services_x", selectedRow(panel))
            val index = ArchUnitLensBundle.message("overview.rule.index", 1, "com.b.ArchitectureTest.services_x")
            assertTrue(detailsText(panel).startsWith(index))

            // Positive control for the search below: it hides the rule of package com.a.
            searchField(panel).text = "com.b.ArchitectureTest"
            awaitCondition { rows(panel).size == 1 }
            assertEquals(listOf("com.b.ArchitectureTest.services_x"), rows(panel))
            assertTrue(detailsText(panel).startsWith(index))
        }
    }

    /** A field and a method of one name in one file shared the old selection key `(file, name)`, so the first row won. */
    fun testFieldAndMethodOfOneNameAreSelectedByTheirOwnKey() {
        val file = addRules(
            "Rules.java",
            """
            package com.example.rules;

            import com.tngtech.archunit.core.domain.JavaClasses;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            public class Rules {
                @ArchTest
                static final ArchRule rule = classes().should().beEnums();

                @ArchTest
                static void rule(JavaClasses classes) {
                }
            }
            """.trimIndent(),
        )

        withPanel { panel ->
            assertSameElements(rows(panel), "Rules.rule", "Rules.rule()")

            panel.selectRule(RuleOverviewSelectionKey(file.url, ruleId("Rules", RuleMemberKind.METHOD, "rule")))
            assertEquals("Rules.rule()", selectedRow(panel))

            panel.selectRule(RuleOverviewSelectionKey(file.url, ruleId("Rules", RuleMemberKind.FIELD, "rule")))
            assertEquals("Rules.rule", selectedRow(panel))
        }
    }

    /** Classes of the same binary name in two files (as in two modules) have the same id; the file tells them apart. */
    fun testRuleFilesThatDeclareTheSameClassAreSelectedByTheirFile() {
        val first = addRules("FirstDuplicate.java", ruleClass("DuplicateRules", "duplicate_rule"))
        val second = addRules("SecondDuplicate.java", ruleClass("DuplicateRules", "duplicate_rule"))
        val id = ruleId("DuplicateRules", RuleMemberKind.FIELD, "duplicate_rule")

        withPanel { panel ->
            assertEquals(listOf("DuplicateRules.duplicate_rule", "DuplicateRules.duplicate_rule"), rows(panel))

            panel.selectRule(RuleOverviewSelectionKey(second.url, id))
            assertTrue(detailsText(panel).contains(ArchUnitLensBundle.message("overview.source", "SecondDuplicate.java")))

            panel.selectRule(RuleOverviewSelectionKey(first.url, id))
            assertTrue(detailsText(panel).contains(ArchUnitLensBundle.message("overview.source", "FirstDuplicate.java")))
        }
    }

    fun testSelectionByKeyFindsTheRuleAfterItsFileIsEdited() {
        val file = addRules("ZetaRules.java", ruleClass("ZetaRules", "first_rule", "second_rule"))
        val key = RuleOverviewSelectionKey(file.url, ruleId("ZetaRules", RuleMemberKind.FIELD, "second_rule"))

        withPanel { panel ->
            assertEquals(listOf("ZetaRules.first_rule", "ZetaRules.second_rule"), rows(panel))

            val documentManager = PsiDocumentManager.getInstance(project)
            val document = documentManager.getDocument(PsiManager.getInstance(project).findFile(file)!!)!!
            WriteCommandAction.runWriteCommandAction(project) {
                val firstRule = "    @ArchTest\n    static final ArchRule first_rule"
                val inserted = "    static final String UNRELATED = \"x\";\n\n" +
                    "    @ArchTest\n    static final ArchRule another_rule = classes().should().beInterfaces();\n\n" + firstRule
                document.setText(
                    document.text
                        .replace(firstRule, inserted)
                        .replace("second_rule = classes().should().beEnums()", "second_rule = classes().should().beInterfaces()"),
                )
                documentManager.commitDocument(document)
            }
            refreshButton(panel).doClick()
            awaitRefresh()
            assertEquals(listOf("ZetaRules.another_rule", "ZetaRules.first_rule", "ZetaRules.second_rule"), rows(panel))

            panel.selectRule(key)
            assertEquals("ZetaRules.second_rule", selectedRow(panel))
            assertTrue(detailsText(panel).contains("beInterfaces"))
        }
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

    private fun ruleId(
        className: String,
        kind: RuleMemberKind,
        name: String,
    ) = RuleId("com.example.rules.$className", kind, name)

    private fun addRules(
        fileName: String,
        source: String,
        directory: String = "com/example/rules",
    ): VirtualFile = myFixture.addFileToProject("src/test/java/$directory/$fileName", source).virtualFile

    private fun ruleClass(
        className: String,
        vararg ruleNames: String,
        packageName: String = "com.example.rules",
    ): String = buildString {
        appendLine("package $packageName;")
        appendLine()
        appendLine("import com.tngtech.archunit.junit.AnalyzeClasses;")
        appendLine("import com.tngtech.archunit.junit.ArchTest;")
        appendLine("import com.tngtech.archunit.lang.ArchRule;")
        appendLine("import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;")
        appendLine()
        appendLine("@AnalyzeClasses(packages = \"\")")
        appendLine("public class $className {")
        ruleNames.forEach { name ->
            appendLine("    @ArchTest")
            appendLine("    static final ArchRule $name = classes().should().beEnums();")
            appendLine()
        }
        appendLine("}")
    }

    private fun list(panel: ArchUnitLensRuleOverviewPanel): JBList<*> = descendants(panel).filterIsInstance<JBList<*>>().single()

    private fun rows(panel: ArchUnitLensRuleOverviewPanel): List<String> {
        val model = list(panel).model
        return (0 until model.size).map { model.getElementAt(it).toString() }
    }

    private fun refreshButton(panel: ArchUnitLensRuleOverviewPanel): JButton = descendants(panel).filterIsInstance<JButton>().single {
        it.text == ArchUnitLensBundle.message("toolwindow.refresh")
    }

    private fun selectedRow(panel: ArchUnitLensRuleOverviewPanel): String? = list(panel).selectedValue?.toString()

    private fun detailsText(panel: ArchUnitLensRuleOverviewPanel): String = descendants(panel).filterIsInstance<JTextArea>().single().text

    private fun searchField(panel: ArchUnitLensRuleOverviewPanel): JTextField = descendants(panel).filterIsInstance<JTextField>().single()

    private fun awaitRefresh() {
        NonBlockingReadActionImpl.waitForAsyncTaskCompletion()
        UIUtil.dispatchAllInvocationEvents()
    }

    /** Waits for the debounced search to apply. */
    private fun awaitCondition(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (true) {
            awaitRefresh()
            if (condition()) return
            assertTrue("Condition was not met within 10 seconds", System.nanoTime() < deadline)
            Thread.sleep(20)
        }
    }

    private fun descendants(component: Component): List<Component> = listOf(component) +
        if (component is Container) component.components.flatMap(::descendants) else emptyList()

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()
}
