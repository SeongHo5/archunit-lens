package io.github.archunitlens

import com.intellij.codeInspection.LocalInspectionEP
import com.intellij.codeInspection.ex.LocalInspectionToolWrapper
import com.intellij.openapi.options.Configurable
import com.intellij.testFramework.fixtures.BasePlatformTestCase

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

    fun testSettingsPageIsRegisteredUnderToolsWithResolvedName() {
        val ep =
            Configurable.APPLICATION_CONFIGURABLE.extensionList
                .single { it.id == "io.github.archunitlens.settings" }

        assertEquals("tools", ep.parentId)
        assertEquals(ArchUnitLensBundle.message("settings.display.name"), ep.getDisplayName())
        assertResolved(ep.getDisplayName())
    }

    private fun assertResolved(vararg names: String?) {
        names.forEach { name ->
            assertFalse("Unresolved key: $name", name.isNullOrBlank() || name.startsWith("%"))
        }
    }
}
