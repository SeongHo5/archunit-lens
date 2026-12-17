package io.github.archunitlens.performance.scenarios

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.vfs.VirtualFile
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** The short name of the inspection whose warnings the scenarios read; `plugin.xml` registers it. */
internal const val ARCH_UNIT_LENS_INSPECTION = "ArchUnitLens"

internal val ideScenarioLog = Logger.getInstance("#io.github.archunitlens.performance.scenarios")

private const val POLL_MILLIS = 250L

/** A warning of [ARCH_UNIT_LENS_INSPECTION] in a document, as the editor shows it. */
internal data class LensWarning(
    val description: String,
    val startOffset: Int,
)

/**
 * Runs [action] on the event dispatch thread in the non-modal state, as a user action would, and fails after
 * [timeoutSeconds] instead of blocking the scenario.
 */
internal fun <T> onEdt(
    what: String,
    timeoutSeconds: Long = 60,
    action: () -> T,
): T {
    val result = CompletableFuture<T>()
    ApplicationManager.getApplication().invokeLater(
        {
            try {
                result.complete(action())
            } catch (e: Throwable) {
                result.completeExceptionally(e)
            }
        },
        ModalityState.nonModal(),
    )
    return try {
        result.get(timeoutSeconds, TimeUnit.SECONDS)
    } catch (e: java.util.concurrent.TimeoutException) {
        throw IllegalStateException("Timed out after $timeoutSeconds s waiting for the event dispatch thread to $what", e)
    } catch (e: java.util.concurrent.ExecutionException) {
        throw e.cause ?: e
    }
}

/**
 * Reads the state with [read] until [done] accepts it, and fails after [timeoutSeconds] with [what] and the last
 * state read.
 */
internal fun <T> awaitState(
    what: String,
    timeoutSeconds: Long,
    read: () -> T,
    done: (T) -> Boolean,
): T {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
    var state = read()
    while (!done(state)) {
        check(System.nanoTime() < deadline) { "Timed out after $timeoutSeconds s waiting for $what. Last state: $state" }
        Thread.sleep(POLL_MILLIS)
        state = read()
    }
    ideScenarioLog.info("Reached: $what. State: $state")
    return state
}

/** Finds [relativePath] below the directory of [project]. */
internal fun projectFile(
    project: Project,
    relativePath: String,
): VirtualFile = onEdt("find $relativePath") {
    val directory = project.guessProjectDir() ?: error("Project ${project.name} has no directory")
    directory.findFileByRelativePath(relativePath) ?: error("No file $relativePath below $directory")
}

/** Opens [file] in an editor with focus, as a user opening it from the project view. */
internal fun openEditor(
    project: Project,
    file: VirtualFile,
): Editor = onEdt("open ${file.name}") {
    FileEditorManager.getInstance(project).openTextEditor(OpenFileDescriptor(project, file), true)
        ?: error("No text editor opened for $file")
}

/** The document of [file]; the file must be a text file. */
internal fun documentOf(file: VirtualFile): Document = onEdt("read the document of ${file.name}") {
    FileDocumentManager.getInstance().getDocument(file) ?: error("No document for $file")
}

/**
 * The warnings of [ARCH_UNIT_LENS_INSPECTION] in [document], read from the markup model of the document where the
 * daemon publishes its highlights.
 */
internal fun lensWarnings(
    project: Project,
    document: Document,
): List<LensWarning> = onEdt("read the highlights") {
    val markupModel = DocumentMarkupModel.forDocument(document, project, false) ?: return@onEdt emptyList()
    markupModel.allHighlighters
        .mapNotNull { HighlightInfo.fromRangeHighlighter(it) }
        .filter { it.inspectionToolId == ARCH_UNIT_LENS_INSPECTION }
        .map { LensWarning(it.description, it.startOffset) }
        .sortedBy { it.startOffset }
}

/**
 * Records the starts and ends of the daemon passes of [project] from its creation until [parent] is disposed, so that
 * a scenario can wait for a pass that started after a change.
 *
 * A pass that the restart cancels still reports `daemonFinished` when it stops, possibly after the restart, so only an
 * end after a start that came after the [mark] counts.
 */
internal class DaemonPasses(
    project: Project,
    parent: Disposable,
) {
    private val events = AtomicLong()
    private val starts = ConcurrentLinkedQueue<Long>()
    private val ends = ConcurrentLinkedQueue<Long>()

    init {
        project.messageBus.connect(parent).subscribe(
            DaemonCodeAnalyzer.DAEMON_EVENT_TOPIC,
            object : DaemonCodeAnalyzer.DaemonListener {
                override fun daemonStarting(fileEditors: Collection<FileEditor>) {
                    starts.add(events.incrementAndGet())
                }

                override fun daemonFinished(fileEditors: Collection<FileEditor>) {
                    ends.add(events.incrementAndGet())
                }
            },
        )
    }

    /** The point after the events recorded so far. */
    fun mark(): Long = events.get()

    /** How many passes finished after the first pass that started after [mark] started. */
    fun finishedSince(mark: Long): Int {
        val firstStart = starts.firstOrNull { it > mark } ?: return 0
        return ends.count { it > firstStart }
    }
}

/** Restarts the daemon and returns the [DaemonPasses.mark] of [passes] read on the EDT right after the restart. */
internal fun restartDaemon(
    project: Project,
    passes: DaemonPasses,
): Long = onEdt("restart the daemon") {
    DaemonCodeAnalyzer.getInstance(project).restart("ArchUnit Lens IDE scenario")
    passes.mark()
}
