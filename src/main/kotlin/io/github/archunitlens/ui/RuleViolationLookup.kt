package io.github.archunitlens.ui

import com.intellij.codeInsight.daemon.HighlightDisplayKey
import com.intellij.codeInsight.daemon.impl.analysis.HighlightingLevelManager
import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemDescriptor
import com.intellij.codeInspection.ProblemDescriptorUtil
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.ide.highlighter.JavaFileType
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.service
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.profile.codeInspection.InspectionProjectProfileManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiRecursiveElementWalkingVisitor
import com.intellij.psi.search.FileTypeIndex
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.util.concurrency.ThreadingAssertions
import com.intellij.util.concurrency.annotations.RequiresBackgroundThread
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.inspections.ArchUnitLensInspection
import io.github.archunitlens.inspections.label
import io.github.archunitlens.inspections.ruleLines
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.LiveArchRule
import io.github.archunitlens.rules.evaluator.ClassHierarchySession
import io.github.archunitlens.rules.isInJavaSourceRoot
import java.util.concurrent.Callable

/**
 * One warning of a rule found by "Find violations of this rule": where it is, as the URL of its file and an offset, and
 * its [message] as the editor shows it. It holds no PSI, so the overview can keep it after the search.
 */
internal class RuleViolation(
    val fileUrl: String,
    val offset: Int,
    /** The 0-based line of [offset]. */
    val line: Int,
    val message: String,
    /**
     * How many lines of [message] name the rule and state what it requires, see
     * [io.github.archunitlens.inspections.ruleLines]: one, or two when the requirement is repeated in the language of the IDE.
     */
    private val ruleLineCount: Int = 1,
) {
    /**
     * The violation that the code commits: the line of [message] after the lines that name the rule and state what it
     * requires. The search reports the warnings of one rule, so [message] names no other rule before it.
     */
    val detail: String
        get() = message.lines().let { it.getOrNull(ruleLineCount) ?: it.first() }
}

/** The warnings of a rule in one file of package [packageName], in the order of their offsets. */
internal class RuleViolationFile(
    val fileUrl: String,
    val fileName: String,
    val packageName: String,
    val violations: List<RuleViolation>,
)

/**
 * What a search found: the [files] with warnings of the rule, by path, and the number of files the rule was evaluated on,
 * [checkedFiles], which counts the files without a warning too.
 */
internal class RuleViolationSearchResult(
    val files: List<RuleViolationFile>,
    val checkedFiles: Int,
) {
    val violationCount: Int
        get() = files.sumOf { it.violations.size }
}

/** Whether [this] rule is the one of [key]: it is declared in the file of the key, with the key's [io.github.archunitlens.rules.RuleId]. */
@RequiresReadLock
internal fun LiveArchRule.isIdentifiedBy(key: RuleOverviewSelectionKey): Boolean = id == key.id && sourcePointer.virtualFile?.url == key.sourceFileUrl

/**
 * The files that the `ArchUnitLens` inspection can report a warning in: the Java files of the project content under a
 * Java source root. Which of them a rule applies to is left to the inspection, see [ruleViolationsIn].
 */
@RequiresReadLock
internal fun ruleViolationCandidateFiles(project: Project): List<VirtualFile> {
    val fileIndex = ProjectFileIndex.getInstance(project)
    return FileTypeIndex.getFiles(JavaFileType.INSTANCE, GlobalSearchScope.projectScope(project))
        .filter { fileIndex.isInJavaSourceRoot(it) }
        .sortedBy { it.path }
}

/**
 * The packages whose files the rule of [key] can apply to, or `null` when that is not known to narrow the files: the rule
 * applies to a file only when the scope of one of its execution paths includes the file's package (see
 * `ExecutionPath.importsFile`), so a file of another package needs no PSI tree and no rule lookup. A rule that a test
 * class without a package scope runs, or one that is gone, gives `null`, and the inspection decides for every file.
 */
@RequiresReadLock
internal fun rulePackageFilter(
    project: Project,
    key: RuleOverviewSelectionKey,
): ((String) -> Boolean)? {
    val discovery = project.service<ArchRuleProjectService>().discoveries().firstOrNull { it.liveRule?.isIdentifiedBy(key) == true } ?: return null
    val scopes = discovery.executionPaths.map { it.scope }
    if (scopes.isEmpty() || scopes.any { it !is AnalyzeScope.Packages }) return null
    return { packageName -> scopes.any { it.includes(packageName) } }
}

/**
 * The warnings that the editor shows in [file] for the rule of [key], or `null` when the editor does not evaluate the
 * rule on [file]: the file is not a Java file, the inspection profile turns the `ArchUnitLens` inspection off for it or
 * the highlighting level of the file skips inspections, its package is outside the rule's scope (which
 * [packageFilter] answers from the declared package before the inspection runs), no test class that runs the rule has
 * it on its module classpath, or the settings turn the rule's family off.
 *
 * It runs the `ArchUnitLens` inspection itself, restricted to the rule, so the files and the warnings are those of the
 * editor, suppressions included; it does not reimplement the rule's evaluation.
 */
@RequiresReadLock
internal fun ruleViolationsIn(
    project: Project,
    file: VirtualFile,
    key: RuleOverviewSelectionKey,
    packageFilter: ((String) -> Boolean)? = null,
): RuleViolationFile? {
    if (!file.isValid) return null
    val javaFile = PsiManager.getInstance(project).findFile(file) as? PsiJavaFile ?: return null
    // The declared package, as the inspection reads it; a stub answers it without building the tree.
    if (packageFilter != null && !packageFilter(javaFile.packageName)) return null
    val inspection = ArchUnitLensInspection()
    if (!isInspectedByEditor(project, javaFile, inspection.shortName)) return null
    val holder = ProblemsHolder(InspectionManager.getInstance(project), javaFile, false)
    var rule: LiveArchRule? = null
    val visitor = inspection.buildVisitor(holder, ClassHierarchySession(), ruleFilter = { candidate -> candidate.isIdentifiedBy(key).also { if (it) rule = candidate } })
    if (visitor === PsiElementVisitor.EMPTY_VISITOR) return null
    javaFile.accept(
        object : PsiRecursiveElementWalkingVisitor() {
            override fun visitElement(element: PsiElement) {
                ProgressManager.checkCanceled()
                element.accept(visitor)
                super.visitElement(element)
            }
        },
    )
    val text = javaFile.viewProvider.contents
    val ruleLineCount = rule?.let { it.ruleLines(it.label).size } ?: 1
    val violations = holder.results
        .filter { descriptor -> descriptor.psiElement?.let { !inspection.isSuppressedFor(it) } ?: false }
        .map { descriptor ->
            val offset = descriptor.startOffset()
            val message = ProblemDescriptorUtil.renderDescriptionMessage(descriptor, descriptor.psiElement)
            RuleViolation(file.url, offset, StringUtil.offsetToLineNumber(text, offset), message, ruleLineCount)
        }
        .sortedBy { it.offset }
    return RuleViolationFile(file.url, file.name, javaFile.packageName, violations)
}

/**
 * Whether the editor runs the inspection of [shortName] on [file]: the current inspection profile turns it on for the
 * file, whose scope it may restrict, and the highlighting level of the file includes inspections.
 */
private fun isInspectedByEditor(
    project: Project,
    file: PsiJavaFile,
    shortName: String,
): Boolean {
    val key = HighlightDisplayKey.find(shortName) ?: return false
    if (!InspectionProjectProfileManager.getInstance(project).currentProfile.isToolEnabled(key, file)) return false
    return HighlightingLevelManager.getInstance(project).shouldInspect(file)
}

private fun ProblemDescriptor.startOffset(): Int = psiElement.textRange.startOffset + (textRangeInElement?.startOffset ?: 0)

/**
 * Runs [ruleViolationsIn] for the rule of [key], with its [rulePackageFilter], on every file of
 * [ruleViolationCandidateFiles], each file in a read action of its own that a write action interrupts and restarts, in
 * smart mode, and ends with a `ProcessCanceledException` when [indicator] is canceled or [expiry] is disposed.
 * [indicator] shows the progress. It must not run on the EDT, and asserts so.
 */
@RequiresBackgroundThread
internal fun searchRuleViolations(
    project: Project,
    key: RuleOverviewSelectionKey,
    indicator: ProgressIndicator,
    expiry: Disposable,
): RuleViolationSearchResult {
    ThreadingAssertions.assertBackgroundThread()
    indicator.isIndeterminate = true
    val (candidates, packageFilter) = readInSmartMode(project, expiry) { ruleViolationCandidateFiles(project) to rulePackageFilter(project, key) }
    indicator.isIndeterminate = false
    var checkedFiles = 0
    val files = ArrayList<RuleViolationFile>()
    candidates.forEachIndexed { index, file ->
        indicator.checkCanceled()
        indicator.fraction = index.toDouble() / candidates.size
        indicator.text2 = ArchUnitLensBundle.message("toolwindow.violations.progress.file", file.name)
        val found = readInSmartMode(project, expiry) { ruleViolationsIn(project, file, key, packageFilter) } ?: return@forEachIndexed
        checkedFiles++
        if (found.violations.isNotEmpty()) files += found
    }
    return RuleViolationSearchResult(files, checkedFiles)
}

private fun <T> readInSmartMode(
    project: Project,
    expiry: Disposable,
    compute: () -> T,
): T = ReadAction.nonBlocking(Callable { compute() })
    .inSmartMode(project)
    .expireWith(expiry)
    .executeSynchronously()
