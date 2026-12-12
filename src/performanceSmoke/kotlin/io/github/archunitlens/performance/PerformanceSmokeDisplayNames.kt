package io.github.archunitlens.performance

import com.intellij.codeInspection.LocalInspectionEP
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.project.Project

private const val SETTINGS_ID = "io.github.archunitlens.settings"
private val INSPECTION_SHORT_NAMES = listOf("ArchUnitLens", "ArchUnitLensRuleLint", "ArchUnitLensSuppression")
private val performanceSmokeDisplayNamesLog = Logger.getInstance(PerformanceSmokeDisplayNames::class.java)

/**
 * Reads the names that `plugin.xml` registers for the settings page and the inspections in the running IDE of the
 * performance smoke, which the smoke script invokes through `%runClassInPlugin`.
 */
class PerformanceSmokeDisplayNames {
    /**
     * Writes the names in one `ArchUnit Lens display names:` line to `idea.log` and fails when one of them is missing
     * or still a `%key`. The settings page is looked up among the application and the project configurables.
     */
    @Suppress("unused")
    fun check(project: Project) {
        val settings = (Configurable.APPLICATION_CONFIGURABLE.extensionList + Configurable.PROJECT_CONFIGURABLE.getExtensions(project))
            .singleOrNull { it.id == SETTINGS_ID }
            ?: error("No configurable with the id $SETTINGS_ID is registered")
        val names = mutableListOf<Pair<String, String?>>("settings $SETTINGS_ID" to settings.getDisplayName(), "settings parent" to settings.parentId)
        INSPECTION_SHORT_NAMES.forEach { shortName ->
            val inspection = LocalInspectionEP.LOCAL_INSPECTION.extensionList.singleOrNull { it.shortName == shortName }
                ?: error("No local inspection with the short name $shortName is registered")
            names += "inspection $shortName" to inspection.getDisplayName()
            names += "inspection $shortName group" to inspection.getGroupDisplayName()
        }

        performanceSmokeDisplayNamesLog.info(
            "ArchUnit Lens display names: " + names.joinToString("; ") { (name, value) -> "$name='$value'" },
        )
        val unresolved = names.filter { (_, value) -> value.isNullOrBlank() || value.startsWith("%") }
        check(unresolved.isEmpty()) { "Missing or unresolved display names: $unresolved" }
    }
}
