package io.github.archunitlens

import com.intellij.codeInsight.daemon.LineMarkerProviders
import com.intellij.codeInspection.LocalInspectionEP
import com.intellij.lang.LanguageAnnotators
import com.intellij.lang.java.JavaLanguage
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.wm.ToolWindowEP
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.EditorNotificationProvider
import io.github.archunitlens.inspections.ArchUnitLensInspection
import io.github.archunitlens.inspections.ArchUnitLensRuleLintInspection
import io.github.archunitlens.inspections.ArchUnitLensSuppressionInspection
import io.github.archunitlens.ui.ARCH_UNIT_LENS_TOOL_WINDOW_ID
import io.github.archunitlens.ui.ArchRuleStatusLineMarkerProvider
import io.github.archunitlens.ui.ArchRuleUnevaluatedCallAnnotator
import io.github.archunitlens.ui.ArchUnitLensToolWindowFactory
import io.github.archunitlens.ui.EvaluationStatusNotificationProvider

/**
 * Pins that the extensions registered in `plugin.xml` that run rule discovery stay out of dumb mode, which is what
 * lets them use the indexes without a separate path for indexing.
 */
class ExtensionDumbAwarenessTest : BasePlatformTestCase() {
    fun testRegisteredRuleExtensionsAreNotDumbAware() {
        val inspection = LocalInspectionEP.LOCAL_INSPECTION.extensionList
            .single { it.shortName == "ArchUnitLens" }
            .instantiateTool()
        assertTrue(inspection is ArchUnitLensInspection)
        val ruleLint = LocalInspectionEP.LOCAL_INSPECTION.extensionList
            .single { it.shortName == "ArchUnitLensRuleLint" }
            .instantiateTool()
        assertTrue(ruleLint is ArchUnitLensRuleLintInspection)
        // The suppression notice runs no rule discovery, but it resolves annotations and constants, which needs the indexes.
        val suppressionNotice = LocalInspectionEP.LOCAL_INSPECTION.extensionList
            .single { it.shortName == "ArchUnitLensSuppression" }
            .instantiateTool()
        assertTrue(suppressionNotice is ArchUnitLensSuppressionInspection)
        val lineMarkerProvider = LineMarkerProviders.getInstance().allForLanguage(JavaLanguage.INSTANCE)
            .filterIsInstance<ArchRuleStatusLineMarkerProvider>()
            .single()
        val annotator = LanguageAnnotators.INSTANCE.allForLanguage(JavaLanguage.INSTANCE)
            .filterIsInstance<ArchRuleUnevaluatedCallAnnotator>()
            .single()
        val toolWindowEp = ToolWindowEP.EP_NAME.extensionList.single { it.id == ARCH_UNIT_LENS_TOOL_WINDOW_ID }
        val toolWindowFactory = toolWindowEp.getToolWindowFactory(toolWindowEp.pluginDescriptor)
        assertTrue(toolWindowFactory is ArchUnitLensToolWindowFactory)

        listOf(inspection, ruleLint, suppressionNotice, lineMarkerProvider, annotator, toolWindowFactory).forEach { extension ->
            assertFalse(
                "${extension.javaClass.name} must not be DumbAware: it runs index-backed rule discovery and has no " +
                    "path for indexing, so the platform must keep it out of dumb mode",
                DumbService.isDumbAware(extension),
            )
        }
    }

    /**
     * The evaluation status banner (#182) is the one dumb-aware extension: during indexing it reads no index and no PSI,
     * only the status it remembered in smart mode, to say that evaluation is paused.
     */
    fun testEvaluationStatusBannerIsDumbAware() {
        val provider = EditorNotificationProvider.EP_NAME.getExtensions(project)
            .filterIsInstance<EvaluationStatusNotificationProvider>()
            .single()

        assertTrue(DumbService.isDumbAware(provider))
    }
}
