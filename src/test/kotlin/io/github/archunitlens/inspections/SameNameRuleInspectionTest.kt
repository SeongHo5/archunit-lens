package io.github.archunitlens.inspections

import com.intellij.codeInsight.intention.IntentionAction
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.ui.UIUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed

/**
 * Rules of the same member name in different rule classes that report the same requirement on one element share one
 * warning, which names each of them by its class and navigates to each of them.
 */
class SameNameRuleInspectionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/example/rules/ZetaRules.java", ruleClass("ZetaRules", "..service..", "services_are_enums", "alpha"))
        myFixture.addFileToProject("com/example/rules/AlphaRules.java", ruleClass("AlphaRules", "..service..", "services_are_enums"))
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    fun testSameNameRulesOfTwoClassesShareOneWarning() {
        val target = myFixture.addFileToProject("com/example/service/OrderHandler.java", "package com.example.service;\n\npublic class OrderHandler {}\n")
        myFixture.configureFromExistingVirtualFile(target.virtualFile)

        val highlights = myFixture.doHighlighting()
        val warning = highlights.archUnitLensWarnings().single()
        val labels = listOf("AlphaRules.services_are_enums", "ZetaRules.alpha", "ZetaRules.services_are_enums")
        // One line per rule states its requirement, then the violation follows once.
        val requirement = ArchUnitLensBundle.message(
            "inspection.problem.requirement.selected",
            ArchUnitLensBundle.message("inspection.problem.requirement.subject.classes"),
            "resideInPackages(..service..)",
            "beEnums",
        )
        assertEquals(
            labels.map { ruleLine(it, requirement) } + ArchUnitLensBundle.message("inspection.problem.class.mustBeEnum"),
            warning.description.orEmpty().lines(),
        )
        assertEquals(labels, violatedRuleLabels(warning.description))
        assertEquals(listOf("services_are_enums", "alpha", "services_are_enums"), violatedRuleNames(warning.description))
        assertOneWarningPerElementAndRequirement(highlights)
        assertEquals(labels.map { ArchUnitLensBundle.message("quickfix.goto.name", it) }, goToRuleFixes().map { it.text })

        assertEquals(
            listOf("AlphaRules.java" to "services_are_enums", "ZetaRules.java" to "alpha", "ZetaRules.java" to "services_are_enums"),
            labels.map { label -> navigate(goToRuleFixes().single { it.text == ArchUnitLensBundle.message("quickfix.goto.name", label) }) },
        )
    }

    /** Classes of the same binary name in two files have the same label; each rule keeps its entry and its navigation. */
    fun testRulesWithTheSameLabelInTwoFilesKeepAnEntryEach() {
        myFixture.addFileToProject("com/example/rules/FirstDuplicate.java", ruleClass("DuplicateRules", "..billing..", "invoices_are_enums"))
        myFixture.addFileToProject("com/example/rules/SecondDuplicate.java", ruleClass("DuplicateRules", "..billing..", "invoices_are_enums"))
        val target = myFixture.addFileToProject("com/example/billing/Invoice.java", "package com.example.billing;\n\npublic class Invoice {}\n")
        myFixture.configureFromExistingVirtualFile(target.virtualFile)

        val highlights = myFixture.doHighlighting()
        val warning = highlights.archUnitLensWarnings().single()
        assertEquals(listOf("DuplicateRules.invoices_are_enums", "DuplicateRules.invoices_are_enums"), violatedRuleLabels(warning.description))
        assertOneWarningPerElementAndRequirement(highlights)

        assertEquals(2, goToRuleFixes().size)
        assertEquals(
            listOf("FirstDuplicate.java" to "invoices_are_enums", "SecondDuplicate.java" to "invoices_are_enums"),
            (0 until 2).map { index -> navigate(goToRuleFixes()[index]) },
        )
    }

    /** Rule classes of one simple name in two packages are named with their package, in the text and in the fixes. */
    fun testRuleClassesOfOneSimpleNameInTwoPackagesAreNamedWithThePackage() {
        myFixture.addFileToProject("com/b/ArchitectureTest.java", ruleClass("ArchitectureTest", "..invoicing..", "invoices_are_enums", packageName = "com.b"))
        myFixture.addFileToProject("com/a/ArchitectureTest.java", ruleClass("ArchitectureTest", "..invoicing..", "invoices_are_enums", packageName = "com.a"))
        val target = myFixture.addFileToProject("com/example/invoicing/Ledger.java", "package com.example.invoicing;\n\npublic class Ledger {}\n")
        myFixture.configureFromExistingVirtualFile(target.virtualFile)

        val highlights = myFixture.doHighlighting()
        val warning = highlights.archUnitLensWarnings().single()
        val names = listOf("com.a.ArchitectureTest.invoices_are_enums", "com.b.ArchitectureTest.invoices_are_enums")
        assertEquals(names, violatedRuleLabels(warning.description))
        assertOneWarningPerElementAndRequirement(highlights)
        assertEquals(names.map { ArchUnitLensBundle.message("quickfix.goto.name", it) }, goToRuleFixes().map { it.text })

        assertEquals(
            listOf("a" to "invoices_are_enums", "b" to "invoices_are_enums"),
            names.map { name ->
                val (file, identifier) = navigateTo(goToRuleFixes().single { it.text == ArchUnitLensBundle.message("quickfix.goto.name", name) })
                file?.parent?.name to identifier
            },
        )
    }

    fun testClassOutsideTheSelectedPackageGetsNoWarning() {
        val control = myFixture.addFileToProject("com/example/web/OrderHandler.java", "package com.example.web;\n\npublic class OrderHandler {}\n")
        myFixture.configureFromExistingVirtualFile(control.virtualFile)
        assertEmpty(myFixture.doHighlighting().archUnitLensWarnings())

        val target = myFixture.addFileToProject("com/example/service/OrderHandler.java", "package com.example.service;\n\npublic class OrderHandler {}\n")
        myFixture.configureFromExistingVirtualFile(target.virtualFile)
        assertSize(1, myFixture.doHighlighting().archUnitLensWarnings())
    }

    private fun goToRuleFixes() = myFixture.getAllQuickFixes().filter { it.familyName == ArchUnitLensBundle.message("quickfix.goto.family") }

    private fun navigate(fix: IntentionAction): Pair<String?, String> = navigateTo(fix).let { (file, identifier) -> file?.name to identifier }

    /** Applies [fix] from the target file and returns the file and the identifier at the caret that it navigated to. */
    private fun navigateTo(fix: IntentionAction): Pair<VirtualFile?, String> {
        val targetFile = myFixture.file.virtualFile
        myFixture.launchAction(fix)
        UIUtil.dispatchAllInvocationEvents()
        val editorManager = FileEditorManager.getInstance(project)
        val editor = editorManager.selectedTextEditor ?: error("No editor after navigation")
        val opened = editorManager.selectedEditor?.file
        val identifier = editor.document.text.substring(editor.caretModel.offset).takeWhile { it.isJavaIdentifierPart() }
        myFixture.openFileInEditor(targetFile)
        return opened to identifier
    }

    private fun ruleClass(
        className: String,
        selectedPackage: String,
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
            appendLine("    static final ArchRule $name = classes().that().resideInAPackage(\"$selectedPackage\").should().beEnums();")
        }
        appendLine("}")
    }
}
