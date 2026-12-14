package io.github.archunitlens

import com.intellij.codeInsight.daemon.LineMarkerProviderDescriptor
import com.intellij.codeInsight.daemon.LineMarkerProviders
import com.intellij.codeInspection.LocalInspectionEP
import com.intellij.codeInspection.ex.LocalInspectionToolWrapper
import com.intellij.lang.LanguageAnnotators
import com.intellij.lang.java.JavaLanguage
import com.intellij.openapi.options.Configurable
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ui.ArchRuleStatusLineMarkerProvider
import io.github.archunitlens.ui.ArchRuleUnevaluatedCallAnnotator

/** Verifies that display names registered in the real `plugin.xml` resolve to bundle values instead of raw `%key` text. */
class PluginXmlDisplayNamesTest : BasePlatformTestCase() {
    fun testInspectionDisplayAndGroupNamesResolveFromBundle() {
        val ep = LocalInspectionEP.LOCAL_INSPECTION.extensionList.single { it.shortName == "ArchUnitLens" }

        assertEquals(ArchUnitLensBundle.message("inspection.display.name"), ep.getDisplayName())
        assertEquals(ArchUnitLensBundle.message("inspection.group.name"), ep.getGroupDisplayName())
        assertResolved(ep.getDisplayName(), ep.getGroupDisplayName())

        val wrapper = LocalInspectionToolWrapper(ep)
        assertEquals(ArchUnitLensBundle.message("inspection.display.name"), wrapper.displayName)
        assertEquals(listOf(ArchUnitLensBundle.message("inspection.group.name")), wrapper.groupPath.toList())
        assertResolved(wrapper.displayName, wrapper.groupDisplayName)
    }

    fun testRuleLintInspectionDisplayAndGroupNamesResolveFromBundle() {
        val ep = LocalInspectionEP.LOCAL_INSPECTION.extensionList.single { it.shortName == "ArchUnitLensRuleLint" }

        assertEquals(ArchUnitLensBundle.message("ruleLint.display.name"), ep.getDisplayName())
        assertEquals(ArchUnitLensBundle.message("inspection.group.name"), ep.getGroupDisplayName())
        assertResolved(ep.getDisplayName(), ep.getGroupDisplayName())
    }

    fun testSuppressionNoticeDisplayAndGroupNamesResolveFromBundle() {
        val ep = LocalInspectionEP.LOCAL_INSPECTION.extensionList.single { it.shortName == "ArchUnitLensSuppression" }

        assertEquals(ArchUnitLensBundle.message("suppression.display.name"), ep.getDisplayName())
        assertEquals(ArchUnitLensBundle.message("inspection.group.name"), ep.getGroupDisplayName())
        assertResolved(ep.getDisplayName(), ep.getGroupDisplayName())
    }

    fun testSettingsPageIsRegisteredUnderToolsWithResolvedName() {
        val ep =
            Configurable.PROJECT_CONFIGURABLE.getExtensions(project)
                .single { it.id == "io.github.archunitlens.settings" }

        assertEquals("tools", ep.parentId)
        assertEquals(ArchUnitLensBundle.message("settings.display.name"), ep.getDisplayName())
        assertResolved(ep.getDisplayName())
    }

    fun testRuleFileStatusExtensionsAreRegisteredForJavaWithResolvedGutterName() {
        val lineMarkerProvider = LineMarkerProviders.getInstance().allForLanguage(JavaLanguage.INSTANCE)
            .filterIsInstance<ArchRuleStatusLineMarkerProvider>()
            .single()
        val name = (lineMarkerProvider as LineMarkerProviderDescriptor).name

        assertEquals(ArchUnitLensBundle.message("ruleFile.marker.name"), name)
        assertResolved(name)
        assertEquals(1, LanguageAnnotators.INSTANCE.allForLanguage(JavaLanguage.INSTANCE).filterIsInstance<ArchRuleUnevaluatedCallAnnotator>().size)
    }

    private fun assertResolved(vararg names: String?) {
        names.forEach { name ->
            assertFalse("Unresolved key: $name", name.isNullOrBlank() || name.startsWith("%"))
        }
    }
}
