package io.github.archunitlens.inspections

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.RangeMarker
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.ui.EditorNotifications
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.github.archunitlens.rules.DiscoveredArchRule
import io.github.archunitlens.rules.LiveArchRule
import io.github.archunitlens.rules.RuleId
import java.util.concurrent.ConcurrentHashMap

/**
 * Collects, during one on-the-fly pass of the `ArchUnitLens` inspection, the rules whose verdict the pass withheld
 * because a selector or a condition could not be decided, each with the element whose visit decided it. The pass that
 * finds nothing undecided allocates nothing here besides the collector itself; the list is created on the first
 * withheld verdict. Holds raw PSI ranges only, never PSI, and lives as long as the pass.
 */
internal class WithheldVerdictCollector {
    private var sites: ArrayList<WithheldSite>? = null

    /** The rules that the pass evaluated and the discoveries that apply to the file, compared between passes. */
    var appliedRules: AppliedRules? = null

    /** The verdict of [rule] on [owner], the element the visitor was visiting, could not be decided. */
    fun withhold(
        rule: LiveArchRule,
        owner: PsiElement,
    ) {
        val found = sites ?: ArrayList<WithheldSite>().also { sites = it }
        found += WithheldSite(rule.id, owner.textRange)
    }

    /** The withheld verdicts found so far; empty without allocating when there are none. */
    val found: List<WithheldSite>
        get() = sites ?: emptyList()
}

/** A withheld verdict of the rule [ruleId] found while visiting the element of [range]. */
internal class WithheldSite(
    val ruleId: RuleId,
    val range: TextRange,
)

/**
 * The rules that apply to a file as one inspection pass saw them: [discoveries] with whether each is live, and
 * [evaluated], the live rules whose family is on. A change between passes changes what the evaluation status says.
 */
internal data class AppliedRules(
    val discoveries: List<Pair<RuleId, Boolean>>,
    val evaluated: List<RuleId>,
) {
    companion object {
        fun of(
            discoveries: List<DiscoveredArchRule>,
            evaluated: List<LiveArchRule>,
        ): AppliedRules = AppliedRules(discoveries.map { it.id to (it.liveRule != null) }, evaluated.map { it.id })
    }
}

/**
 * What the evaluation status of a file needs from the editor's inspection runs, kept per open file: the withheld
 * verdicts of the inspection, and whether rules applied to the file when its status was last computed in smart mode.
 *
 * A pass of the inspection can cover only part of a file: after an edit inside a code block, the platform re-inspects
 * that range and the elements around it, and keeps the results of the rest. A withheld verdict is therefore kept with a
 * [RangeMarker] of the element whose visit found it, which follows the edits of the document. A pass over the whole
 * file replaces every withheld verdict; a pass over a range replaces those whose element lies in the range or around
 * it, which the pass visits again, and keeps the others. When the withheld rules or the rules that apply change, the
 * editor notifications of the file are updated; nothing else triggers an update from here, and the platform merges
 * the updates of one file.
 *
 * Only files open in an editor are recorded, and a file is forgotten when its last editor closes
 * ([EvaluationStatusFileListener]). Everything is dropped when the project closes or the plugin unloads.
 */
@Service(Service.Level.PROJECT)
internal class EvaluationStatusStore(private val project: Project) : Disposable {
    private val files = ConcurrentHashMap<VirtualFile, FileRecord>()

    /**
     * Records the result of an on-the-fly pass over [restrictRange] of [file] that [collector] collected. The pass
     * holds the read action, so the document of [file] cannot change meanwhile; a document that is not committed is
     * not recorded, because the ranges of the pass do not belong to it.
     */
    @RequiresReadLock
    fun recordPass(
        file: PsiFile,
        restrictRange: TextRange,
        collector: WithheldVerdictCollector,
    ) {
        val virtualFile = file.virtualFile ?: return
        if (!FileEditorManager.getInstance(project).isFileOpen(virtualFile)) return
        val documents = PsiDocumentManager.getInstance(project)
        val document = documents.getDocument(file) ?: return
        if (!documents.isCommitted(document)) return
        var changed = false
        files.compute(virtualFile) { _, old ->
            // Read before the pass replaces, and disposes, the markers of the old record.
            val withheldBefore = old?.withheldRules()
            val updated = (old ?: FileRecord()).afterPass(document, restrictRange, collector)
            changed = withheldBefore != updated.withheldRules() || old?.appliedRules != updated.appliedRules
            updated
        }
        if (changed) EditorNotifications.getInstance(project).updateNotifications(virtualFile)
    }

    /** The rules whose verdict the inspection withheld in [file] at some element that is still in the document. */
    fun withheldRules(file: VirtualFile): Set<RuleId> = files[file]?.withheldRules().orEmpty()

    /** Whether rules applied to [file] when its status was last computed in smart mode; `null` when it never was. */
    fun rulesApplied(file: VirtualFile): Boolean? = files[file]?.rulesApplied

    /** Remembers whether rules apply to [file], for the status shown while the IDE indexes. */
    fun rememberRulesApplied(
        file: VirtualFile,
        applied: Boolean,
    ) {
        if (!FileEditorManager.getInstance(project).isFileOpen(file)) return
        files.compute(file) { _, old -> (old ?: FileRecord()).copy(rulesApplied = applied) }
    }

    /** Drops what is known about [file], whose last editor closed. */
    fun forget(file: VirtualFile) {
        files.remove(file)?.dispose()
    }

    override fun dispose() {
        files.values.forEach(FileRecord::dispose)
        files.clear()
    }

    private data class FileRecord(
        val withheld: List<WithheldMarker> = emptyList(),
        val appliedRules: AppliedRules? = null,
        val rulesApplied: Boolean? = null,
    ) {
        fun withheldRules(): Set<RuleId> = withheld.asSequence().filter { it.marker.isValid }.mapTo(HashSet()) { it.ruleId }

        fun afterPass(
            document: Document,
            restrictRange: TextRange,
            collector: WithheldVerdictCollector,
        ): FileRecord {
            val wholeFile = restrictRange.startOffset <= 0 && restrictRange.endOffset >= document.textLength
            val (kept, replaced) = withheld.partition { site ->
                !wholeFile && site.marker.isValid && !site.marker.textRange.intersects(restrictRange)
            }
            replaced.forEach { it.marker.dispose() }
            val found = collector.found.mapNotNull { site ->
                site.range.takeIf { it.endOffset <= document.textLength }
                    ?.let { WithheldMarker(site.ruleId, document.createRangeMarker(it)) }
            }
            return copy(withheld = kept + found, appliedRules = collector.appliedRules)
        }

        fun dispose() {
            withheld.forEach { it.marker.dispose() }
        }
    }

    private class WithheldMarker(
        val ruleId: RuleId,
        val marker: RangeMarker,
    )
}
