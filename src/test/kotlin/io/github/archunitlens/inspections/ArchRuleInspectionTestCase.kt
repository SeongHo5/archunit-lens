package io.github.archunitlens.inspections

import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.testData
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed

/**
 * The fixture of a test that adds rule classes to a light project and reads the warnings of the open file. The project
 * has the ArchUnit entry points and no JDK; a test adds the JDK and library stubs that its sources name.
 */
abstract class ArchRuleInspectionTestCase : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    protected fun addArchitectureRules(
        code: String,
        fileName: String = "ArchitectureRules.java",
    ) {
        myFixture.addFileToProject("src/test/java/com/example/$fileName", code)
    }

    protected fun addArchitectureRulesFixture(name: String) {
        addArchitectureRules(testData("archrules/$name.java"))
    }

    protected fun configureJavaFixture(fileName: String, path: String): PsiFile = myFixture.configureByText(fileName, testData(path))

    protected fun warningHighlights(expected: ExpectedErrors? = null): List<HighlightInfo> = myFixture.checkedHighlighting(expected).archUnitLensWarnings()

    /** The rules of every warning, once for each warning that names them. */
    protected fun warnedRuleNames(): List<String> {
        val warnings = warningHighlights()
        assertOneWarningPerElementAndRequirement(warnings)
        return warnings.flatMap { violatedRuleNames(it.description).orEmpty() }
    }

    /** The descriptions of the warnings, [withoutRequirements]. */
    protected fun warningDescriptions(expected: ExpectedErrors? = null): List<String> = warningHighlights(expected).mapNotNull { withoutRequirements(it.description) }

    /** The trimmed source line of each warning in [file], in file order. */
    protected fun warnedLines(file: PsiFile, expected: ExpectedErrors? = null): List<String> {
        myFixture.configureFromExistingVirtualFile(file.virtualFile)
        val document = myFixture.editor.document
        return warningHighlights(expected).sortedBy { it.startOffset }.map { warning ->
            val line = document.getLineNumber(warning.startOffset)
            document.getText(TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line))).trim()
        }
    }

    protected fun highlightedText(highlight: HighlightInfo): String = myFixture.file.text.substring(highlight.startOffset, highlight.endOffset)

    /** The first line of a warning of [ruleName], declared in [RULE_CLASS], [withoutRequirements]. */
    protected fun problemMessage(ruleName: String): String = problemMessageOf(RULE_CLASS, ruleName)

    protected fun problemMessage(ruleName: String, vararg lines: String): String = listOf(problemMessage(ruleName), *lines)
        .joinToString(separator = "\n")

    protected fun problemMessageOf(ruleClass: String, ruleName: String): String = ruleLinePrefix("$ruleClass.$ruleName")

    protected fun goToRuleFixText(ruleName: String): String = ArchUnitLensBundle.message("quickfix.goto.name", "$RULE_CLASS.$ruleName")

    protected fun removeAnnotationFixText(annotationName: String): String = ArchUnitLensBundle.message(
        "quickfix.removeAnnotation.name",
        annotationName,
    )

    protected fun appendControllerSuffixFixText(): String = ArchUnitLensBundle.message("quickfix.appendSuffix.name", "Controller")

    protected fun assertCorrectiveFixAndNavigationAvailable(correctiveText: String, navigationText: String) {
        val fixes = myFixture.getAllQuickFixes()
        assertTrue(fixes.any { it.text.contains(correctiveText) })
        assertTrue(fixes.any { it.text.contains(navigationText) })
    }

    /** The code access conditions of a condition tree, from left to right. */
    protected fun ConditionExpr.codeAccessLeaves(): List<ConditionExpr> = when (this) {
        is ConditionExpr.And -> left.codeAccessLeaves() + right.codeAccessLeaves()
        is ConditionExpr.Or -> left.codeAccessLeaves() + right.codeAccessLeaves()
        else -> listOf(this)
    }
}

/** The rule class that declares the rules of most fixtures. */
private const val RULE_CLASS = "ArchitectureRules"
