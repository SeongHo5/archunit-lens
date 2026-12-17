package io.github.archunitlens.inspections

import com.intellij.codeInsight.daemon.HighlightDisplayKey
import com.intellij.codeInsight.daemon.impl.analysis.HighlightingLevelManager
import com.intellij.openapi.project.Project
import com.intellij.profile.codeInspection.InspectionProjectProfileManager
import com.intellij.psi.PsiJavaFile
import com.intellij.util.concurrency.annotations.RequiresReadLock

/**
 * Whether the editor runs the inspection of [shortName] on [file]: the current inspection profile turns it on for the
 * file, whose scope it may restrict, and the highlighting level of the file includes inspections.
 */
@RequiresReadLock
internal fun isInspectedByEditor(
    project: Project,
    file: PsiJavaFile,
    shortName: String,
): Boolean {
    val key = HighlightDisplayKey.find(shortName) ?: return false
    if (!InspectionProjectProfileManager.getInstance(project).currentProfile.isToolEnabled(key, file)) return false
    return HighlightingLevelManager.getInstance(project).shouldInspect(file)
}
