package io.github.archunitlens.performance.scenarios

import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.util.Disposer

private const val VIOLATING_FILE = "src/main/java/com/example/service/Billing.java"
private const val RENAMED_FILE = "src/main/java/com/example/service/BillingService.java"
private const val USAGE_FILE = "src/main/java/com/example/app/App.java"
private const val MISSING_SUFFIX_WARNING = "Class name must end with Service"

/** Startup includes the module setup of the opened directory and the first indexing. */
private const val FIRST_WARNING_TIMEOUT_SECONDS = 180L
private const val RENAME_TIMEOUT_SECONDS = 60L

/**
 * The suffix rename scenario of the IDE scenarios. The script opens nothing itself: [prepare] opens the violating
 * class and puts the caret on the warning, the script's `%altEnter` command invokes the quick fix the way the Alt+Enter
 * popup does, and [verify] checks the result. The script runs this class with the class loader of the performance
 * testing plugin, which does not see the Java plugin, so the result is read from the files and their documents.
 */
class SuffixRenameScenario {
    /** Opens the violating class, waits for the missing suffix warning, and moves the caret onto it. */
    @Suppress("unused")
    fun prepare(project: Project) {
        val file = projectFile(project, VIOLATING_FILE)
        val editor = openEditor(project, file)
        val warning = awaitState(
            "the warning '$MISSING_SUFFIX_WARNING' in ${file.name}",
            FIRST_WARNING_TIMEOUT_SECONDS,
            read = { lensWarnings(project, editor.document) },
            done = { warnings -> warnings.any { MISSING_SUFFIX_WARNING in it.description } },
        ).first { MISSING_SUFFIX_WARNING in it.description }
        onEdt("move the caret to the warning") { editor.caretModel.moveToOffset(warning.startOffset) }
    }

    /**
     * Fails unless the class carries the suffix, the usage in another file names the new class, and a daemon pass
     * that started after the rename leaves no warning of the inspection in the renamed class.
     */
    @Suppress("unused")
    fun verify(project: Project) {
        val parent = Disposer.newDisposable("ArchUnit Lens suffix rename scenario")
        try {
            val passes = DaemonPasses(project, parent)
            awaitState(
                "Billing.java renamed to BillingService.java with the class BillingService",
                RENAME_TIMEOUT_SECONDS,
                read = { renameState(project) },
                done = { (oldFileExists, renamedText) -> !oldFileExists && renamedText?.contains("class BillingService") == true },
            )
            val usageFile = projectFile(project, USAGE_FILE)
            awaitState(
                "the usage in ${usageFile.name} updated to the new class name",
                RENAME_TIMEOUT_SECONDS,
                read = { documentOf(usageFile).text },
                done = { text -> "BillingService" in text && !Regex("\\bBilling\\b").containsMatchIn(text) },
            )
            val renamedFile = projectFile(project, RENAMED_FILE)
            check(onEdt("read the selected file") { FileEditorManager.getInstance(project).selectedFiles.toList() }.contains(renamedFile)) {
                "The renamed file ${renamedFile.path} is not the selected file of the editor"
            }
            val passesBefore = passes.count
            restartDaemon(project)
            val document = documentOf(renamedFile)
            awaitState(
                "a daemon pass after the rename without a warning of $ARCH_UNIT_LENS_INSPECTION in ${renamedFile.name}",
                RENAME_TIMEOUT_SECONDS,
                read = { (passes.count - passesBefore) to lensWarnings(project, document) },
                done = { (finishedPasses, warnings) -> finishedPasses > 0 && warnings.isEmpty() },
            )
        } finally {
            Disposer.dispose(parent)
        }
    }

    /** Whether the old file still exists, and the text of the renamed file, or `null` while it does not exist. */
    private fun renameState(project: Project): Pair<Boolean, String?> {
        val (oldFile, renamedFile) = onEdt("look up the class files") {
            val projectDir = project.guessProjectDir()
            projectDir?.findFileByRelativePath(VIOLATING_FILE) to projectDir?.findFileByRelativePath(RENAMED_FILE)
        }
        return (oldFile != null) to renamedFile?.let { documentOf(it).text }
    }
}
