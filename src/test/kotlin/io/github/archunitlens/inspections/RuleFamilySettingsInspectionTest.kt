package io.github.archunitlens.inspections

import com.intellij.ide.highlighter.JavaFileType
import com.intellij.openapi.components.service
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.settings.ArchUnitLensSettingsState
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import java.io.File
import java.nio.file.Path

/**
 * Pins which rule family setting of Settings | Tools | ArchUnit Lens turns each rule off: the eight shapes that the
 * exact handlers make live, and three convention rules with the meaning of an exact shape. Each rule has one file
 * that violates it and no other rule, and each setting is turned off on its own.
 */
class RuleFamilySettingsInspectionTest : BasePlatformTestCase() {
    private lateinit var violatingFiles: Map<String, VirtualFile>

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        val files = javaSources.associate { source -> source.nameWithoutExtension to addToFixture(source) }
        violatingFiles = VIOLATING_CLASSES.mapValues { (_, className) -> files.getValue(className) }
        myFixture.addFileToProject("src/test/java/com/example/ArchitectureRules.java", testData("archrules/ruleFamilySettings.java"))
    }

    fun testEachRuleIsTurnedOffOnlyByItsRuleFamilySettings() {
        val liveRules = project.service<ArchRuleProjectService>().discoveries().filter { it.liveRule != null }.map { it.ruleName }
        assertEquals(EXPECTED_DISABLING_SETTINGS.keys, liveRules.toSet())

        assertEquals(
            "With every setting enabled, each file must warn for its own rule only",
            violatingFiles.mapValues { (rule, _) -> setOf(rule) },
            violatingFiles.mapValues { (_, file) -> warnedRules(file) },
        )

        val settings = service<ArchUnitLensSettings>()
        val disablingSettings = violatingFiles.keys.associateWith { mutableSetOf<RuleFamilySetting>() }
        RuleFamilySetting.entries.forEach { setting ->
            settings.loadState(ArchUnitLensSettingsState().also(setting.disable))
            violatingFiles.forEach { (rule, file) ->
                val warned = warnedRules(file)
                assertTrue("$setting off: ${file.name} warns for other rules: $warned", (warned - rule).isEmpty())
                if (rule !in warned) disablingSettings.getValue(rule) += setting
            }
        }
        settings.loadState(ArchUnitLensSettingsState())

        assertEquals(EXPECTED_DISABLING_SETTINGS, disablingSettings)
    }

    private fun warnedRules(file: VirtualFile): Set<String> {
        myFixture.configureFromExistingVirtualFile(file)
        val prefix = ArchUnitLensBundle.message("inspection.problem.message", "")
        return myFixture.doHighlighting()
            .mapNotNull { it.description }
            .filter { it.startsWith(prefix) }
            .mapTo(mutableSetOf()) { it.lineSequence().first().removePrefix(prefix) }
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
        )

        /** Today's mapping: an exact shape follows its rule type, a convention class rule needs the family of every leaf. */
        val EXPECTED_DISABLING_SETTINGS = mapOf(
            "exact_suffix" to setOf(RuleFamilySetting.CLASS_NAMING),
            "exact_forbidden_annotation" to setOf(RuleFamilySetting.ANNOTATION),
            "exact_annotation_exclusivity" to setOf(RuleFamilySetting.ANNOTATION),
            "exact_interface_naming" to setOf(RuleFamilySetting.INTERFACE),
            "exact_class_meta_annotation" to setOf(RuleFamilySetting.ANNOTATION),
            "exact_method_meta_annotation" to setOf(RuleFamilySetting.ANNOTATION),
            "exact_dependency_ban" to setOf(RuleFamilySetting.DEPENDENCY),
            "exact_code_access" to setOf(RuleFamilySetting.DEPENDENCY),
            "twin_forbidden_annotation" to setOf(RuleFamilySetting.CLASS_NAMING, RuleFamilySetting.ANNOTATION),
            "twin_interface_naming" to setOf(RuleFamilySetting.CLASS_NAMING, RuleFamilySetting.INTERFACE),
            "twin_method_meta_annotation" to setOf(RuleFamilySetting.MEMBER_DECLARATION),
        )
    }
}
