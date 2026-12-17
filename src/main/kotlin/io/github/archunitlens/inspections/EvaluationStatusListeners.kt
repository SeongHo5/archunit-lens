package io.github.archunitlens.inspections

import com.intellij.codeInsight.daemon.impl.analysis.FileHighlightingSetting
import com.intellij.codeInsight.daemon.impl.analysis.FileHighlightingSettingListener
import com.intellij.codeInspection.InspectionProfile
import com.intellij.openapi.components.serviceIfCreated
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.profile.ProfileChangeAdapter
import com.intellij.psi.PsiElement
import com.intellij.ui.EditorNotifications

/** Forgets the evaluation status of a file in [EvaluationStatusStore] when its last editor closes. */
class EvaluationStatusFileListener(private val project: Project) : FileEditorManagerListener {
    override fun fileClosed(
        source: FileEditorManager,
        file: VirtualFile,
    ) {
        if (!source.isFileOpen(file)) project.serviceIfCreated<EvaluationStatusStore>()?.forget(file)
    }
}

/**
 * Updates the evaluation status banners when the inspection profile changes: a profile that turns the `ArchUnitLens`
 * inspection off or on for a file runs no inspection pass that would update them.
 */
class EvaluationStatusProfileListener(private val project: Project) : ProfileChangeAdapter {
    override fun profileChanged(profile: InspectionProfile) {
        EditorNotifications.getInstance(project).updateAllNotifications()
    }

    override fun profileActivated(
        oldProfile: InspectionProfile?,
        profile: InspectionProfile?,
    ) {
        EditorNotifications.getInstance(project).updateAllNotifications()
    }
}

/**
 * Updates the evaluation status banner of a file whose highlighting level changes: a level that skips inspections runs
 * no inspection pass that would update it.
 */
class EvaluationStatusHighlightingLevelListener(private val project: Project) : FileHighlightingSettingListener {
    override fun settingChanged(
        root: PsiElement,
        setting: FileHighlightingSetting,
    ) {
        val file = root.containingFile?.virtualFile ?: return
        EditorNotifications.getInstance(project).updateNotifications(file)
    }
}
