package io.github.archunitlens.inspections

import com.intellij.ide.highlighter.JavaFileType
import com.intellij.openapi.components.service
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.settings.ArchUnitLensProjectSettings
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.settings.ArchUnitLensSettingsState
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.useDefaultProjectSettingsUntilDisposed
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import java.io.File
import java.nio.file.Path

/**
 * The table of which rules each combination of the rule family settings of Settings | Tools | ArchUnit Lens leaves
 * warning: the eight fixed shapes that exact handlers once made live and that are class or member conventions now,
 * three convention rules with the meaning of such a shape, and three convention rules whose conditions belong to two
 * families, joined by `andShould()` and by `orShould()`, the latter in rules of both polarities. Each rule has one file
 * that violates it and no other rule. The conditions of a rule decide its family, its `that()` selector never does, and a
 * rule whose conditions belong to several families needs each of them on.
 */
class RuleFamilySettingsInspectionTest : BasePlatformTestCase() {
    private lateinit var violatingFiles: Map<String, VirtualFile>

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        useDefaultProjectSettingsUntilDisposed(project, testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        val files = javaSources.associate { source -> source.nameWithoutExtension to addToFixture(source) }
        violatingFiles = VIOLATING_CLASSES.mapValues { (_, className) -> files.getValue(className) }
        myFixture.addFileToProject("src/test/java/com/example/ArchitectureRules.java", testData("archrules/ruleFamilySettings.java"))
    }

    fun testRulesThatWarnForEachCombinationOfRuleFamilySettings() {
        val liveRules = project.service<ArchRuleProjectService>().discoveries().filter { it.liveRule != null }.map { it.ruleName }
        assertEquals(REQUIRED_FAMILIES.keys, liveRules.toSet())
        // The cases the settings page and the documents describe.
        assertEquals(setOf(RuleFamilySetting.ANNOTATION), REQUIRED_FAMILIES.getValue("twin_forbidden_annotation"))
        listOf("two_families_and", "two_families_or", "two_families_negative").forEach { rule ->
            assertEquals(rule, setOf(RuleFamilySetting.ANNOTATION, RuleFamilySetting.CLASS_NAMING), REQUIRED_FAMILIES.getValue(rule))
        }

        val settings = service<ArchUnitLensSettings>()
        val families = RuleFamilySetting.entries
        val rows = listOf(emptySet<RuleFamilySetting>()) +
            families.map { setOf(it) } +
            families.flatMapIndexed { index, first -> families.drop(index + 1).map { second -> setOf(first, second) } } +
            listOf(families.toSet())
        rows.forEach { off ->
            settings.loadState(applicationState(off))
            // The row without a family switched off is the control of every cell without a warning.
            assertEquals("Switched off: $off", expectedWarnings(off), observedWarnings())
        }
    }

    fun testProjectValuesDecideWhichRulesWarnOnlyWhileTheProjectUsesThem() {
        val projectSettings = project.service<ArchUnitLensProjectSettings>()
        val classNamingOff = setOf(RuleFamilySetting.CLASS_NAMING)

        projectSettings.update { it.classNamingRulesEnabled = false }
        assertEquals("Project values not used", expectedWarnings(emptySet()), observedWarnings())

        projectSettings.update { it.useProjectSettings = true }
        assertEquals("Project values used", expectedWarnings(classNamingOff), observedWarnings())

        service<ArchUnitLensSettings>().loadState(applicationState(setOf(RuleFamilySetting.ANNOTATION)))
        assertEquals("Application values replaced by the project values", expectedWarnings(classNamingOff), observedWarnings())

        projectSettings.update { it.useProjectSettings = false }
        assertEquals("Project values no longer used", expectedWarnings(setOf(RuleFamilySetting.ANNOTATION)), observedWarnings())
    }

    private fun applicationState(off: Set<RuleFamilySetting>): ArchUnitLensSettingsState = ArchUnitLensSettingsState().also { state -> off.forEach { it.disable(state) } }

    private fun expectedWarnings(off: Set<RuleFamilySetting>): Map<String, Set<String>> = violatingFiles.mapValues { (rule, _) ->
        if ((REQUIRED_FAMILIES.getValue(rule) intersect off).isEmpty()) setOf(rule) else emptySet()
    }

    private fun observedWarnings(): Map<String, Set<String>> = violatingFiles.mapValues { (_, file) -> warnedRules(file) }

    private fun warnedRules(file: VirtualFile): Set<String> {
        myFixture.configureFromExistingVirtualFile(file)
        return myFixture.checkedHighlighting().archUnitLensWarningsByRule().mapTo(mutableSetOf()) { (rule, _) -> rule }
    }

    /** Adds [source] at the path its package declaration implies. */
    private fun addToFixture(source: File): VirtualFile {
        val text = source.readText()
        val packageName = (PsiFileFactory.getInstance(project).createFileFromText(source.name, JavaFileType.INSTANCE, text) as PsiJavaFile)
            .packageName
        return myFixture.addFileToProject("${packageName.replace('.', '/')}/${source.name}", text).virtualFile
    }

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()

    private enum class RuleFamilySetting(val disable: (ArchUnitLensSettingsState) -> Unit) {
        CLASS_NAMING({ it.classNamingRulesEnabled = false }),
        DEPENDENCY({ it.dependencyRulesEnabled = false }),
        ANNOTATION({ it.annotationRulesEnabled = false }),
        INTERFACE({ it.interfaceRulesEnabled = false }),
        MEMBER_DECLARATION({ it.memberDeclarationRulesEnabled = false }),
    }

    private companion object {
        val javaSources: List<File> = Path.of("src/test/testData/javaSources/ruleFamilySettings").toFile()
            .listFiles { file -> file.extension == "java" }.orEmpty()
            .sortedBy { it.name }

        /** The class whose file violates each rule of `archrules/ruleFamilySettings.java`. */
        val VIOLATING_CLASSES = mapOf(
            "exact_suffix" to "Payment",
            "exact_forbidden_annotation" to "Order",
            "exact_annotation_exclusivity" to "Snapshot",
            "exact_interface_naming" to "OrderRepository",
            "exact_class_meta_annotation" to "InternalApi",
            "exact_method_meta_annotation" to "Api",
            "exact_dependency_ban" to "Consumer",
            "exact_code_access" to "Caller",
            "twin_forbidden_annotation" to "Account",
            "twin_interface_naming" to "PaymentPort",
            "twin_method_meta_annotation" to "LegacyApi",
            "two_families_and" to "Ledger",
            "two_families_or" to "Journal",
            "two_families_negative" to "ClosedRecord",
        )

        /** An exact shape follows its rule type, a convention class rule needs the family of every condition leaf. */
        val REQUIRED_FAMILIES = mapOf(
            "exact_suffix" to setOf(RuleFamilySetting.CLASS_NAMING),
            "exact_forbidden_annotation" to setOf(RuleFamilySetting.ANNOTATION),
            "exact_annotation_exclusivity" to setOf(RuleFamilySetting.ANNOTATION),
            "exact_interface_naming" to setOf(RuleFamilySetting.INTERFACE),
            "exact_class_meta_annotation" to setOf(RuleFamilySetting.ANNOTATION),
            "exact_method_meta_annotation" to setOf(RuleFamilySetting.MEMBER_DECLARATION),
            "exact_dependency_ban" to setOf(RuleFamilySetting.DEPENDENCY),
            "exact_code_access" to setOf(RuleFamilySetting.DEPENDENCY),
            "twin_forbidden_annotation" to setOf(RuleFamilySetting.ANNOTATION),
            "twin_interface_naming" to setOf(RuleFamilySetting.INTERFACE),
            "twin_method_meta_annotation" to setOf(RuleFamilySetting.MEMBER_DECLARATION),
            "two_families_and" to setOf(RuleFamilySetting.ANNOTATION, RuleFamilySetting.CLASS_NAMING),
            "two_families_or" to setOf(RuleFamilySetting.ANNOTATION, RuleFamilySetting.CLASS_NAMING),
            "two_families_negative" to setOf(RuleFamilySetting.ANNOTATION, RuleFamilySetting.CLASS_NAMING),
        )
    }
}
