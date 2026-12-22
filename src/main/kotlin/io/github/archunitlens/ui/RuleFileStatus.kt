package io.github.archunitlens.ui

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.roots.ProjectRootModificationTracker
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.psi.PsiField
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.util.concurrency.annotations.RequiresEdt
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.github.archunitlens.rules.ArchRuleParser
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ArchRuleSourceFinder
import io.github.archunitlens.rules.DeclaredRules
import io.github.archunitlens.rules.DiscoveredArchRule
import io.github.archunitlens.rules.RawArgument
import io.github.archunitlens.rules.RawCall
import io.github.archunitlens.rules.RawCallExtractor
import io.github.archunitlens.rules.ScanExclusions
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.rules.isInJavaSourceRoot
import io.github.archunitlens.settings.archUnitLensSettingsFor

/**
 * Evaluation status of the `@ArchTest` fields and methods in one Java rule file, for the rule-file gutter icons and
 * call highlights. Files that discovery skips (outside Java source roots, in a library, or matched by a scan
 * exclusion) show no status, and nothing is computed while the setting is off.
 */
internal object RuleFileStatus {
    /**
     * Returns the discovered rule declared by [member], or null when the member shows no rule-file status. It runs the
     * source finder and parser on the member's file only, so it gives the support status of the rule call chain without
     * the scope or status that the test classes running the rule give. A caller that asks for several members of a file
     * uses [Lookups] instead, which checks the file once.
     */
    @RequiresReadLock
    fun discoveryFor(member: PsiMember): DiscoveredArchRule? = Lookups().discoveryFor(member)

    /**
     * Rule-file status lookups for the members of one highlighting pass. What holds for a whole file (the setting, the
     * Java source root, the library, and the scan exclusions) is checked once per file, and only for a file with a member
     * that may declare a rule. It reads the setting and the project scan when it first needs them, so it is meant for one
     * read action.
     */
    class Lookups {
        @Volatile
        private var lastFile: FileStatus? = null

        /**
         * Returns the rule declared by [member] as the project scan that the inspection and the Rule Overview use lists
         * it, with the status and scope that the test classes running it give, or null when the member shows no
         * rule-file status. It shares that scan, collecting when the cached one is not current; with the setting off it
         * collects nothing.
         */
        @RequiresReadLock
        fun projectDiscoveryFor(member: PsiMember): DiscoveredArchRule? = statusOf(member)?.projectDiscoveryFor(member)

        /** Returns what [RuleFileStatus.discoveryFor] returns for [member]. */
        @RequiresReadLock
        fun discoveryFor(member: PsiMember): DiscoveredArchRule? = statusOf(member)?.discoveryFor(member)

        private fun statusOf(member: PsiMember): FileStatus.Shown? {
            if (!member.mayDeclareRule()) return null
            val file = member.containingFile ?: return null
            val last = lastFile
            val status = if (last != null && last.file === file) last else FileStatus.of(file).also { lastFile = it }
            return status as? FileStatus.Shown
        }
    }

    /** Whether the members of [file] show a rule-file status, and the lookups that serve them when they do. */
    private sealed class FileStatus(val file: PsiFile) {
        class Hidden(file: PsiFile) : FileStatus(file)

        class Shown(
            private val javaFile: PsiJavaFile,
            private val virtualFile: VirtualFile,
        ) : FileStatus(javaFile) {
            @Volatile
            private var declaredRules: DeclaredRules? = null

            fun projectDiscoveryFor(member: PsiMember): DiscoveredArchRule? {
                val rules = declaredRules
                    ?: javaFile.project.service<ArchRuleProjectService>().declaredRules(virtualFile).also { declaredRules = it }
                return rules.discoveryOf(member)
            }

            fun discoveryFor(member: PsiMember): DiscoveredArchRule? = discoveriesByMember(javaFile)[member]
        }

        companion object {
            fun of(file: PsiFile): FileStatus {
                val javaFile = file as? PsiJavaFile ?: return Hidden(file)
                val virtualFile = javaFile.virtualFile ?: return Hidden(file)
                val state = archUnitLensSettingsFor(javaFile.project)
                if (!state.showRuleStatusInRuleFiles) return Hidden(file)
                val fileIndex = ProjectFileIndex.getInstance(javaFile.project)
                if (!fileIndex.isInJavaSourceRoot(virtualFile) || fileIndex.isInLibrary(virtualFile)) return Hidden(file)
                val excluded = ScanExclusions.parse(state.excludedPathFragments).exclusionReason(virtualFile, fileIndex) != null
                return if (excluded) Hidden(file) else Shown(javaFile, virtualFile)
            }
        }
    }

    /**
     * Returns the call in [field]'s rule chain that caused [reason], or null when the reason names no call (for example
     * the catch-all [UnsupportedReason.UnsupportedOrAmbiguousRuleChain]) or no single call can be identified.
     *
     * An [UnsupportedReason.UnsupportedCall], and an argument reason with a `callIndex`, names the call by its index in the
     * chain, which must still have that name. For the other argument reasons, candidates are the chain calls whose method
     * name is the reason's method name. A candidate that reproduces the reason by itself ([ArchRuleParser.callOwnReasons])
     * is preferred, so an earlier valid call with the same name is never chosen. Reasons that the parser derives from
     * resolved constants are matched by the argument they name instead: a non-literal argument, or an argument that spells
     * the unresolved symbol.
     * When more than one candidate matches, nothing is returned.
     */
    @RequiresReadLock
    fun unevaluatedCall(
        field: PsiField,
        reason: UnsupportedReason,
    ): PsiMethodCallExpression? {
        val initializer = field.initializer ?: return null
        val (methodName, callIndex) = when (reason) {
            is UnsupportedReason.UnsupportedCall -> reason.methodName to reason.callIndex
            is UnsupportedReason.InvalidArity -> reason.methodName to reason.callIndex
            is UnsupportedReason.UnsupportedArgument -> reason.methodName to reason.callIndex
            is UnsupportedReason.UnresolvedSymbol -> reason.methodName to reason.callIndex
            else -> return null
        }
        val calls = RawCallExtractor.callsWithSource(initializer)
        if (callIndex != null) return calls.getOrNull(callIndex)?.takeIf { (call, _) -> call.name == methodName }?.second
        val candidates = calls.filter { (call, _) -> call.name == methodName }
        val reproducing = candidates.filter { (call, _) -> reason in ArchRuleParser.callOwnReasons(call) }
        val matching = reproducing.ifEmpty { candidates.filter { (call, _) -> call.namesArgumentOf(reason) } }
        return matching.singleOrNull()?.second
    }

    private fun RawCall.namesArgumentOf(reason: UnsupportedReason): Boolean = when (reason) {
        is UnsupportedReason.InvalidArity -> arguments.size == reason.actual
        // Constant-resolving parser paths report argument 0 whatever argument failed, so any non-literal argument counts.
        is UnsupportedReason.UnsupportedArgument -> arguments.any { it !is RawArgument.StringLiteral && it !is RawArgument.ClassLiteral }
        is UnsupportedReason.UnresolvedSymbol -> arguments.any { argument ->
            when (argument) {
                is RawArgument.ClassLiteral -> argument.resolvedQualifiedName == null && argument.canonicalName == reason.symbol
                is RawArgument.StringLiteral -> argument.value == reason.symbol
                is RawArgument.Reference -> argument.text == reason.symbol || argument.text.endsWith(".${reason.symbol}")
                else -> false
            }
        }
        else -> false
    }

    private fun discoveriesByMember(file: PsiJavaFile): Map<PsiMember, DiscoveredArchRule> = CachedValuesManager.getCachedValue(file, RULE_FILE_DISCOVERIES) {
        val discoveries = if (ArchRuleSourceFinder.mayContainArchRuleSources(file)) {
            ArchRuleSourceFinder.findInFile(file).filterNot { it.declaringClassIgnored }.mapNotNull { source ->
                val member = source.memberPointer.element ?: return@mapNotNull null
                ArchRuleParser.discover(source)?.let { member to it }
            }.toMap()
        } else {
            emptyMap()
        }
        // The parser resolves declarations in other files, so any PSI or project root change can change the result.
        CachedValueProvider.Result.create(
            discoveries,
            PsiModificationTracker.getInstance(file.project),
            ProjectRootModificationTracker.getInstance(file.project),
        )
    }

    private fun PsiMember.mayDeclareRule(): Boolean = modifierList?.annotations?.any { it.nameReferenceElement?.referenceName == ARCH_TEST_NAME } == true
}

/** Range of [this] call from its method name to its closing parenthesis, leaving out the qualifier chain. */
internal fun PsiMethodCallExpression.nameAndArgumentsRange(): TextRange = TextRange(
    methodExpression.referenceNameElement?.textRange?.startOffset ?: textRange.startOffset,
    argumentList.textRange.endOffset,
)

/** Activates the Rule Overview tool window and selects the rule identified by [key] once the overview lists it. */
@RequiresEdt
internal fun showRuleInOverview(
    project: Project,
    key: RuleOverviewSelectionKey,
) {
    val toolWindow = ToolWindowManager.getInstance(project).getToolWindow(ARCH_UNIT_LENS_TOOL_WINDOW_ID) ?: return
    toolWindow.activate {
        toolWindow.contentManager.contents
            .firstNotNullOfOrNull { it.component as? ArchUnitLensRuleOverviewPanel }
            ?.selectRule(key)
    }
}

/** Tool window id registered in `plugin.xml`. */
internal const val ARCH_UNIT_LENS_TOOL_WINDOW_ID = "ArchUnit Lens"

private const val ARCH_TEST_NAME = "ArchTest"

private val RULE_FILE_DISCOVERIES = Key.create<CachedValue<Map<PsiMember, DiscoveredArchRule>>>("archUnitLens.ruleFileDiscoveries")
