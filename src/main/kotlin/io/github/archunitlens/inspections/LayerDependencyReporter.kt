package io.github.archunitlens.inspections

import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiUtil
import io.github.archunitlens.rules.DependencyEnd
import io.github.archunitlens.rules.ImportedClasses
import io.github.archunitlens.rules.LayerConstraint
import io.github.archunitlens.rules.LayerConventionRule
import io.github.archunitlens.rules.LiveArchRule
import io.github.archunitlens.rules.evaluator.ArrayTypeFacts
import io.github.archunitlens.rules.evaluator.BinaryNameShape
import io.github.archunitlens.rules.evaluator.ClassDeclarationFacts
import io.github.archunitlens.rules.evaluator.ClassHierarchySession
import io.github.archunitlens.rules.evaluator.ConstantConditionBranches
import io.github.archunitlens.rules.evaluator.DependencyCategory
import io.github.archunitlens.rules.evaluator.DependencyEvidence
import io.github.archunitlens.rules.evaluator.DependencyTarget
import io.github.archunitlens.rules.evaluator.LayerPlace
import io.github.archunitlens.rules.evaluator.LayerRuleEvaluator

/**
 * Reports each dependency of the classes in [packageName] that violates a constraint of one of the layer [rules], through
 * [reporter]: one warning per element and rule that names every constraint the dependency violates. A second dependency of
 * the element, such as the one on the element class of an array type, adds only the constraints that are not named yet. The
 * selector of an enum `switch` has two, of the class that holds the `switch` and of the one that javac writes for it, and the
 * second one warns only when the rule ignores the first.
 *
 * ArchUnit finds a violation of a constraint on who may access a layer ([DependencyEnd.ORIGIN]) while it checks the classes
 * of the layer. Lens reports it on the dependency, in the file of the class that has it, and only when the rule imports the
 * target class together with this file ([imports]): an array type is never an imported class, and a class in the scope of
 * the rule that is neither proven to be imported nor proven not to be withholds the verdict. A class with a dependency on the
 * layer that is itself not imported has no warning, although ArchUnit reports its declarations when an imported class refers
 * to it: a known blind spot of the rule.
 *
 * The packages of the two classes decide everything else, so a dependency that every rule allows looks up no class, and the
 * names of the two are read only for a rule with ignored dependencies. A verdict that a name or a class leaves open, and an
 * access whose owner is not proven, are collected in [withheld]. A violation is dropped when javac removes its element for a
 * constant condition ([removedCode]). A `catch` clause type counts only for the [catchCountingRules], whose ArchUnit reads it.
 */
internal class LayerDependencyReporter(
    private val reporter: ViolationReporter,
    rules: List<LayerConventionRule>,
    private val packageName: String,
    private val removedCode: ConstantConditionBranches,
    private val catchCountingRules: Set<LiveArchRule>,
    private val session: ClassHierarchySession,
    private val imports: (LiveArchRule) -> ImportedClasses,
    private val withheld: WithheldVerdictCollector?,
) {
    private val layerRules = rules.map(::RuleInPackage)

    fun report(evidence: DependencyEvidence) {
        if (evidence.isSelf || evidence.isGenerated) return
        val removed = lazy(LazyThreadSafetyMode.NONE) { removedCode.isRemoved(evidence.anchor) }
        layerRules.forEach { it.report(evidence, removed) }
    }

    /** [rule] on the dependencies of the classes in [packageName], which all have the same place in its layers. */
    private inner class RuleInPackage(private val rule: LayerConventionRule) {
        private val origin = LayerRuleEvaluator.placeOf(rule.layerRule, packageName)
        private val verdictsByPackage = HashMap<String, PackageVerdict>()
        private val importedTargets = HashMap<DependencyTarget, Boolean?>()
        private val reported = HashMap<PsiElement, MutableSet<LayerConstraint>>()

        fun report(
            evidence: DependencyEvidence,
            removed: Lazy<Boolean>,
        ) {
            if (evidence.category == DependencyCategory.CATCH_CLAUSE && rule !in catchCountingRules) return
            val verdict = evidence.target?.let { verdict(evidence, it) } ?: Verdict.Undecided
            if (verdict == Verdict.Permitted || removed.value) return
            val targetName = evidence.target?.name?.takeIf { evidence.isOwnerProven }
            if (verdict !is Verdict.Violated || targetName == null) {
                // An element that already warns for the rule has its verdict.
                if (evidence.anchor !in reported) withheld?.withhold(rule, evidence.anchor)
                return
            }
            val constraints = reported.getOrPut(evidence.anchor, ::HashSet).let { named -> verdict.constraints.filter(named::add) }
            if (constraints.isEmpty()) return
            reporter.report(
                evidence.anchor,
                ArchUnitViolation.ForbiddenLayerDependency(
                    rule,
                    targetName,
                    evidence.category,
                    origin.layers,
                    verdict.target.layers,
                    constraints,
                    switchMapClassOf = evidence.origin?.takeIf { evidence.isInSwitchMapClass }?.let(PsiUtil::getTopLevelClass)?.name,
                ),
            )
        }

        /** From the cheapest question to the dearest: the packages, then the names, then the class of the target. */
        private fun verdict(
            evidence: DependencyEvidence,
            target: DependencyTarget,
        ): Verdict {
            val byPackage = verdictsByPackage.getOrPut(target.packageName) {
                LayerRuleEvaluator.placeOf(rule.layerRule, target.packageName).let { place ->
                    PackageVerdict(place, LayerRuleEvaluator.violatedConstraints(rule.layerRule, origin, place))
                }
            }
            if (byPackage.constraints.isEmpty()) return Verdict.Permitted
            if (rule.layerRule.ignoredDependencies.isNotEmpty()) {
                when (LayerRuleEvaluator.isIgnored(rule.layerRule, originName(evidence), targetName(target))) {
                    true -> return Verdict.Permitted
                    null -> return Verdict.Undecided
                    false -> Unit
                }
            }
            val (onTarget, onOrigin) = byPackage.constraints.partition { it.restrictedEnd == DependencyEnd.TARGET }
            val isTargetChecked = if (onOrigin.isEmpty()) false else isImported(target, evidence.anchor)
            val violated = if (isTargetChecked == true) byPackage.constraints else onTarget
            return when {
                violated.isNotEmpty() -> Verdict.Violated(byPackage.target, violated)
                isTargetChecked == null -> Verdict.Undecided
                else -> Verdict.Permitted
            }
        }

        /**
         * Whether ArchUnit checks the rule on the class of [target], one of those that it imports together with this file, or
         * `null` when that is not known: the class is not found, or it is one in the scope of the rule of which neither is
         * proven, such as a class of a library, one that the build may put in a JAR, and one whose file is not a
         * [com.intellij.psi.PsiJavaFile], as in Groovy and Scala. The file of a Kotlin light class is one.
         */
        private fun isImported(
            target: DependencyTarget,
            context: PsiElement,
        ): Boolean? {
            if (target.arrayDimensions > 0 || !rule.analyzeScope.includes(target.packageName)) return false
            if (target in importedTargets) return importedTargets[target]
            val aClass = target.declaration ?: target.name?.let { session.target(context, it) }
            return aClass?.let(::isClassImported).also { importedTargets[target] = it }
        }

        private fun isClassImported(aClass: PsiClass): Boolean? {
            val imports = imports(rule)
            return when {
                imports.includes(aClass) -> true
                imports.excludes(aClass) -> false
                else -> null
            }
        }
    }

    /**
     * The binary name of the class that has the dependency of [evidence]: its origin, the synthetic class of the top-level
     * class around it, or without an origin the `package-info` class of the file.
     */
    private fun originName(evidence: DependencyEvidence): BinaryNameShape? {
        val origin = evidence.origin ?: return BinaryNameShape(listOf("$packageName.package-info"))
        if (!evidence.isInSwitchMapClass) return ClassDeclarationFacts.binaryNameShape(origin)
        return PsiUtil.getTopLevelClass(origin)?.let(ClassDeclarationFacts::binaryNameShape)?.followedBy("$")?.followedByNumber()
    }

    private fun targetName(target: DependencyTarget): BinaryNameShape? = when {
        target.arrayDimensions > 0 -> ArrayTypeFacts.descriptorName(target)
        target.name != null -> BinaryNameShape(listOf(target.name))
        else -> target.declaration?.let(ClassDeclarationFacts::binaryNameShape)
    }

    /** What the packages say about a dependency on a class at [target]: the [constraints] that it violates if they apply to it. */
    private class PackageVerdict(
        val target: LayerPlace,
        val constraints: List<LayerConstraint>,
    )

    /** Whether a rule lets a class depend on a target. */
    private sealed interface Verdict {
        data object Permitted : Verdict

        data object Undecided : Verdict

        data class Violated(
            val target: LayerPlace,
            val constraints: List<LayerConstraint>,
        ) : Verdict
    }
}
