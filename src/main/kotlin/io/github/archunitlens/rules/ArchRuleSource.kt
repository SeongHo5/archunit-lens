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

    /** Scope of the `@AnalyzeClasses` on the declaring class. */
    val analyzeScope: AnalyzeScope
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
) : ArchTestSource {
    override val memberPointer: SmartPsiElementPointer<out PsiMember>
        get() = fieldPointer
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
) : ArchTestSource

/**
 * Package scope declared by `@AnalyzeClasses` on the containing ArchUnit rule class.
 */
sealed interface AnalyzeScope {
    fun includes(packageName: String): Boolean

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
