package io.github.archunitlens.inspections

import com.intellij.ide.highlighter.JavaFileType
import com.intellij.openapi.components.service
import com.intellij.openapi.fileTypes.FileTypeRegistry
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiCompiledElement
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiManager
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.github.archunitlens.rules.ArchRuleProjectService

/** What the absence of ArchUnit Lens warnings in a Java file means (#182). */
internal enum class EvaluationStatusKind {
    /** Every rule that applies to the file was evaluated, so a missing warning means that the file complies with it. */
    COMPLIANT,

    /** No rule applies to the package of the file, so there is nothing to warn about. */
    NO_APPLICABLE_RULE,

    /** Rules apply to the file, but all of them are metadata-only, so none is evaluated. */
    ONLY_METADATA_ONLY,

    /** Some of the rules that apply to the file are evaluated, and the others are metadata-only. */
    PARTLY_METADATA_ONLY,

    /** The IDE is indexing, so no rule is evaluated until it finishes. */
    SKIPPED_DURING_INDEXING,

    /** The inspection withheld the verdict of a rule on some element because a fact could not be decided. */
    WITHHELD_UNKNOWN,

    /** The file is not under a Java source root, so ArchUnit does not import it and ArchUnit Lens does not evaluate it. */
    EXCLUDED_FROM_SCANNING,

    /** The inspection profile or the highlighting level turns the inspection off for the file. */
    INSPECTION_OFF,
    ;

    /** Whether the inspection evaluates at least one rule in a file of this status, which indexing pauses. */
    val evaluatesRules: Boolean
        get() = this == COMPLIANT || this == PARTLY_METADATA_ONLY || this == WITHHELD_UNKNOWN

    /** Whether the editor shows the status: only when something that applies to the file was not evaluated. */
    val isShown: Boolean
        get() = this != COMPLIANT && this != NO_APPLICABLE_RULE
}

/**
 * The evaluation status of one Java file, holding no PSI. [applicableRules] counts the rules that apply to the file, or
 * that would apply to it for [EvaluationStatusKind.EXCLUDED_FROM_SCANNING] and [EvaluationStatusKind.INSPECTION_OFF];
 * [notEvaluatedRules] the metadata-only ones among them, and [withheldRules] the evaluated rules whose verdict the
 * inspection withheld on some element of the file.
 */
internal data class EvaluationStatus(
    val kind: EvaluationStatusKind,
    val applicableRules: Int = 0,
    val notEvaluatedRules: Int = 0,
    val withheldRules: Int = 0,
)

/**
 * Computes the [EvaluationStatus] of a file from what the editor already has: the cached rule lookup of
 * [ArchRuleProjectService] through [EvaluationExplainer.fileApplicability], and the withheld verdicts that the last
 * inspection passes recorded in [EvaluationStatusStore]. It evaluates no rule and walks no PSI of the file.
 */
internal object EvaluationStatusResolver {
    /**
     * The status of [file], or `null` for a file that is not a Java source file of the project. While the IDE indexes
     * it reads no index and no PSI: it reports [EvaluationStatusKind.SKIPPED_DURING_INDEXING] when the inspection
     * evaluated rules in the file at its last status in smart mode, which indexing pauses, and `null` otherwise, also
     * for a file whose rules are not evaluated after indexing either, such as one the inspection is turned off for.
     */
    @RequiresReadLock
    fun statusOf(
        project: Project,
        file: VirtualFile,
    ): EvaluationStatus? {
        if (!file.isValid || !FileTypeRegistry.getInstance().isFileOfType(file, JavaFileType.INSTANCE)) return null
        val store = project.service<EvaluationStatusStore>()
        if (DumbService.isDumb(project)) {
            return EvaluationStatus(EvaluationStatusKind.SKIPPED_DURING_INDEXING).takeIf { store.rulesEvaluated(file) == true }
        }
        // Library sources and decompiled classes are not the project's code, whatever the scope of a rule says.
        if (!ProjectFileIndex.getInstance(project).isInContent(file)) return null
        val javaFile = PsiManager.getInstance(project).findFile(file) as? PsiJavaFile ?: return null
        if (javaFile is PsiCompiledElement) return null
        return statusOf(project, file, javaFile, store).also { store.rememberRulesEvaluated(file, it.kind.evaluatesRules) }
    }

    private fun statusOf(
        project: Project,
        file: VirtualFile,
        javaFile: PsiJavaFile,
        store: EvaluationStatusStore,
    ): EvaluationStatus {
        val applicability = EvaluationExplainer.fileApplicability(project, javaFile)
        val packageName = applicability.packageName
        val service = project.service<ArchRuleProjectService>()
        return when (applicability.status) {
            FileEvaluationStatus.NOT_IN_JAVA_SOURCE_ROOT -> {
                val inScope = service.discoveries().count { discovery ->
                    !discovery.executionPathUnconfirmed && (discovery.liveRule?.analyzeScope ?: discovery.descriptor.scope).includes(packageName)
                }
                unevaluated(EvaluationStatusKind.EXCLUDED_FROM_SCANNING, inScope)
            }
            FileEvaluationStatus.INSPECTION_OFF ->
                unevaluated(EvaluationStatusKind.INSPECTION_OFF, service.fileRules(file, packageName).discoveries.size)
            FileEvaluationStatus.EVALUATED -> {
                val evaluated = applicability.rules.mapNotNullTo(HashSet()) { (it.applicability as? RuleApplicability.Evaluated)?.rule?.id }
                val notEvaluated = applicability.rules.count { it.importedWithFile && it.applicability is RuleApplicability.NotEvaluated }
                val withheld = store.withheldRules(file).count { it in evaluated }
                val kind = when {
                    evaluated.isEmpty() && notEvaluated == 0 -> EvaluationStatusKind.NO_APPLICABLE_RULE
                    evaluated.isEmpty() -> EvaluationStatusKind.ONLY_METADATA_ONLY
                    withheld > 0 -> EvaluationStatusKind.WITHHELD_UNKNOWN
                    notEvaluated > 0 -> EvaluationStatusKind.PARTLY_METADATA_ONLY
                    else -> EvaluationStatusKind.COMPLIANT
                }
                EvaluationStatus(kind, evaluated.size + notEvaluated, notEvaluated, withheld)
            }
        }
    }

    private fun unevaluated(
        kind: EvaluationStatusKind,
        applicableRules: Int,
    ): EvaluationStatus = if (applicableRules == 0) {
        EvaluationStatus(EvaluationStatusKind.NO_APPLICABLE_RULE)
    } else {
        EvaluationStatus(kind, applicableRules, notEvaluatedRules = applicableRules)
    }
}
