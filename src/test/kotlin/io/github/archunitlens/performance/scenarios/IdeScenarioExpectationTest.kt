package io.github.archunitlens.performance.scenarios

import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.inspections.ArchUnitLensInspection
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.readText

/**
 * The IDE scenarios (`src/test/ide-scenarios/README.md`) wait for warnings and invoke a quick fix by their English
 * texts, and they run only in the scheduled checks, so a changed text let them wait into their timeout there (#389).
 * This highlights the files of the scenario project in a light fixture and fails when a text that the scenario classes
 * or the script wait for is not the one that the plugin shows. It reads those texts from the sources of the scenarios,
 * which run with a class loader that does not see the plugin and cannot share its constants.
 */
class IdeScenarioExpectationTest : BasePlatformTestCase() {
    private var defaultLocale: Locale? = null

    override fun setUp() {
        defaultLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        Files.walk(SCENARIO_SOURCES).use { paths ->
            paths.filter { it.toString().endsWith(".java") }.forEach { path ->
                myFixture.addFileToProject(SCENARIO_SOURCES.relativize(path).invariantSeparatorsPathString, path.readText())
            }
        }
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    override fun tearDown() {
        try {
            super.tearDown()
        } finally {
            defaultLocale?.let(Locale::setDefault)
        }
    }

    /** `SuffixRenameScenario.prepare` waits for the warning on `Billing`, and the script's `%altEnter` invokes its fix. */
    fun testSuffixRenameScenarioFindsItsWarningAndQuickFix() {
        val expectedWarning = scenarioConstant(SUFFIX_RENAME_SCENARIO, "MISSING_SUFFIX_WARNING")
        val warning = warningContaining(expectedWarning, scenarioFile(SUFFIX_RENAME_SCENARIO, "VIOLATING_FILE"))

        myFixture.editor.caretModel.moveToOffset(warning.startOffset)
        val intentions = myFixture.availableIntentions.map { it.text }
        val altEnter = altEnterIntentionPrefix()
        assertTrue("No intention starts with '$altEnter' at the warning; available: $intentions", intentions.any { it.startsWith(altEnter) })
    }

    /**
     * `RuleRefreshScenario.run` waits until `OrderHandler` has no warning, edits the required suffix in the rule file,
     * and then waits for the warning of the new suffix.
     */
    fun testRuleRefreshScenarioFindsItsWarningAfterTheRuleEdit() {
        val oldRequirement = scenarioConstant(RULE_REFRESH_SCENARIO, "OLD_REQUIREMENT")
        val newRequirement = scenarioConstant(RULE_REFRESH_SCENARIO, "NEW_REQUIREMENT")
        val expectedWarning = scenarioConstant(RULE_REFRESH_SCENARIO, "NEW_SUFFIX_WARNING")
        val handlerFile = scenarioFile(RULE_REFRESH_SCENARIO, "HANDLER_FILE")
        myFixture.configureFromExistingVirtualFile(projectFile(handlerFile))
        assertEmpty(lensWarnings().map { it.description })

        val document = requireNotNull(FileDocumentManager.getInstance().getDocument(projectFile(scenarioFile(RULE_REFRESH_SCENARIO, "RULE_FILE"))))
        val start = document.text.indexOf(oldRequirement)
        assertTrue("The rule file does not contain $oldRequirement", start >= 0)
        WriteCommandAction.runWriteCommandAction(project) {
            document.replaceString(start, start + oldRequirement.length, newRequirement)
        }
        PsiDocumentManager.getInstance(project).commitAllDocuments()

        warningContaining(expectedWarning, handlerFile)
    }

    private fun warningContaining(
        expected: String,
        relativePath: String,
    ): HighlightInfo {
        myFixture.configureFromExistingVirtualFile(projectFile(relativePath))
        val warnings = lensWarnings()
        return warnings.firstOrNull { expected in it.description }
            ?: throw AssertionError("No warning containing '$expected' in $relativePath; shown: ${warnings.map { it.description }}")
    }

    /** The warnings that the scenarios read: those of the inspection with the short name that they look for. */
    private fun lensWarnings(): List<HighlightInfo> = myFixture.checkedHighlighting().filter { it.inspectionToolId == SCENARIO_INSPECTION }

    private fun projectFile(relativePath: String) = requireNotNull(myFixture.findFileInTempDir(relativePath)) { "No file $relativePath" }

    private companion object {
        const val SOURCE_ROOT = "src/main/java/"

        /** `ARCH_UNIT_LENS_INSPECTION` of the scenarios, which `plugin.xml` registers as the short name of the inspection. */
        const val SCENARIO_INSPECTION = "ArchUnitLens"

        val SCENARIO_SOURCES: Path = Path.of("src/test/ide-scenarios/scenario-java-project", SOURCE_ROOT)
        val SCENARIO_CLASSES: Path = Path.of("src/performanceSmoke/kotlin/io/github/archunitlens/performance/scenarios")
        val SUFFIX_RENAME_SCENARIO: Path = SCENARIO_CLASSES.resolve("SuffixRenameScenario.kt")
        val RULE_REFRESH_SCENARIO: Path = SCENARIO_CLASSES.resolve("RuleRefreshScenario.kt")
        val SCRIPT: Path = Path.of("src/test/ide-scenarios/ide-scenarios.ijperf")

        /** The value of the string constant [name] in [source], with its escaped quotes and backslashes resolved. */
        fun scenarioConstant(
            source: Path,
            name: String,
        ): String {
            val match = Regex("""const val $name = "((?:[^"\\]|\\.)*)"""").find(source.readText())
                ?: throw AssertionError("No string constant $name in $source")
            return match.groupValues[1].replace(Regex("""\\(.)""")) { it.groupValues[1] }
        }

        /** The file of the project-relative path constant [name] in [source], relative to the fixture's source root. */
        fun scenarioFile(
            source: Path,
            name: String,
        ): String {
            val path = scenarioConstant(source, name)
            check(path.startsWith(SOURCE_ROOT)) { "$name in $source is not below $SOURCE_ROOT: $path" }
            return path.removePrefix(SOURCE_ROOT)
        }

        /** The intention name of the script's `%altEnter <name>|<invoke>`, which the command matches as a prefix. */
        fun altEnterIntentionPrefix(): String = SCRIPT.readText().lines()
            .singleOrNull { it.startsWith("%altEnter ") }
            ?.removePrefix("%altEnter ")
            ?.substringBefore('|')
            ?: throw AssertionError("No single %altEnter command in $SCRIPT")
    }
}
