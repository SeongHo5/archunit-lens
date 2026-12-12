package io.github.archunitlens.rules

import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiField
import com.intellij.psi.PsiMember
import com.intellij.psi.SmartPsiElementPointer

/**
 * One `@ArchTest` field or method found by [ArchRuleSourceFinder]. The PSI it holds is valid only in the read action
 * that found it; discovery results keep only [memberPointer].
 */
sealed interface ArchTestSource {
    /** Name of the field or method. */
    val ruleName: String

    val memberPointer: SmartPsiElementPointer<out PsiMember>

    /**
     * Scope the rule is evaluated in: the scope of the `@AnalyzeClasses` on the declaring class as [ArchRuleSourceFinder]
     * reads it, replaced by the effective scope of the rule's execution paths during project discovery.
     */
    val analyzeScope: AnalyzeScope

    /** JVM binary name of the declaring class, or `null` for a local or anonymous class. */
    val declaringClassName: String?

    val memberKind: RuleMemberKind

    /**
     * Whether the declaring class carries `@ArchIgnore`. Such a member is still found, because ArchUnit runs it when
     * a test class inherits or includes it; project discovery keeps it only for such an execution path.
     */
    val declaringClassIgnored: Boolean

    /** This source with [scope] as its [analyzeScope]. */
    fun withAnalyzeScope(scope: AnalyzeScope): ArchTestSource
}

/**
 * Source PSI for one `@ArchTest static final ArchRule` field whose initializer is a method call chain, the only
 * declaration shape that the conservative parser evaluates.
 */
data class ArchRuleSource(
    override val ruleName: String,
    val fieldPointer: SmartPsiElementPointer<PsiField>,
    val initializer: PsiExpression,
    override val analyzeScope: AnalyzeScope = AnalyzeScope.All,
    override val declaringClassName: String? = null,
    override val declaringClassIgnored: Boolean = false,
) : ArchTestSource {
    override val memberPointer: SmartPsiElementPointer<out PsiMember>
        get() = fieldPointer

    override val memberKind: RuleMemberKind
        get() = RuleMemberKind.FIELD

    override fun withAnalyzeScope(scope: AnalyzeScope): ArchRuleSource = copy(analyzeScope = scope)
}

/**
 * An `@ArchTest` field or method that ArchUnit runs but ArchUnit Lens never evaluates, because of [shape]. It is listed
 * as metadata only and never becomes a live rule. [initializer] is the field initializer, or `null` for a method or a
 * field without one; its call chain, if any, is read for display metadata only.
 */
data class UnsupportedArchTestSource(
    override val ruleName: String,
    override val memberPointer: SmartPsiElementPointer<out PsiMember>,
    val shape: UnsupportedDeclarationShape,
    val initializer: PsiExpression?,
    override val analyzeScope: AnalyzeScope = AnalyzeScope.All,
    override val declaringClassName: String? = null,
    override val memberKind: RuleMemberKind = RuleMemberKind.FIELD,
    override val declaringClassIgnored: Boolean = false,
) : ArchTestSource {
    override fun withAnalyzeScope(scope: AnalyzeScope): UnsupportedArchTestSource = copy(analyzeScope = scope)
}

/**
 * Packages whose classes ArchUnit imports when it runs a rule, read from `@AnalyzeClasses`.
 *
 * A rule that several test classes run has the [union] of their scopes, so that it applies to a class exactly when
 * one execution path the plugin can prove imports that class.
 */
sealed interface AnalyzeScope {
    fun includes(packageName: String): Boolean

    companion object {
        /**
         * Combines the scopes of a rule's execution paths: [All] absorbs every other scope, [Packages] scopes join
         * their package lists, and [Unknown] proves nothing, so it adds no package (`Unknown ∪ P = P`). Only when every
         * path is [Unknown] is the result [Unknown], which keeps the rule metadata-only. [scopes] must not be empty.
         */
        fun union(scopes: Collection<AnalyzeScope>): AnalyzeScope {
            require(scopes.isNotEmpty()) { "union of no scopes" }
            if (All in scopes) return All
            val packages = scopes.filterIsInstance<Packages>()
            if (packages.isEmpty()) return Unknown
            return Packages(packages.flatMap(Packages::packageNames).distinct())
        }
    }

    data object All : AnalyzeScope {
        override fun includes(packageName: String): Boolean = true
    }

    /** Import configuration that cannot safely determine live inspection scope. */
    data object Unknown : AnalyzeScope {
        override fun includes(packageName: String): Boolean = false
    }

    data class Packages(val packageNames: List<String>) : AnalyzeScope {
        override fun includes(packageName: String): Boolean = packageNames.any { configured ->
            configured.isEmpty() || packageName == configured || packageName.startsWith("$configured.")
        }
    }
}
