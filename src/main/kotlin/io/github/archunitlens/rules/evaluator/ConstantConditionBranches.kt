package io.github.archunitlens.rules.evaluator

import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.JavaTokenType
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiConditionalExpression
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiIfStatement
import com.intellij.psi.PsiPolyadicExpression
import com.intellij.psi.PsiPrefixExpression
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.util.PsiUtil

/**
 * Tells whether javac removes an element because a constant condition makes the code around it unreachable, so that
 * the class file, and therefore ArchUnit, holds none of its dependencies and accesses (#284).
 *
 * javac (`Lower.visitIf`, `visitConditional`, `visitBinary`) removes the branch of an `if` statement and the operand of
 * `?:` that a constant condition does not select, the right operand of `&&` after a constant `false`, and the right
 * operand of `||` after a constant `true`. A condition is constant when it is a constant expression of the language
 * (`PsiConstantEvaluationHelper`), with constants of other classes and `final` local variables with a constant
 * initializer, or when javac reduces it to one by these rules: `DEBUG && call()` with a constant `false` `DEBUG` is
 * `false`, and so is the negation of a reduced `true`. A condition that is not known to be constant, such as a local
 * variable that is only effectively final, keeps the code, also where javac's code generator (`Gen.genCond`) skips
 * code after a constant operand of a non-constant condition, such as the branch of `if (call() && DEBUG)` (#344).
 *
 * The walk from an element goes up through lambdas and through local and anonymous classes, and ends at the first
 * class that is neither. For a lambda in a removed branch, javac 17 and 21 still write its synthetic method with the
 * code in it, and ArchUnit 1.4.1 reports no violation from it with any of javac 17, 21, and 25 (oracle). javac 17 and
 * 21 write no class file for a local or anonymous class declared there; javac 25 still writes that class file for an
 * `if` or `?:` branch, so the verdict on the code inside it depends on the javac version (`version-dependent.txt`).
 *
 * Callers ask only for elements they are about to report. One instance serves one inspection pass, evaluates each
 * condition at most once, and holds PSI, so it must not outlive the pass. [constantValue] evaluates a condition that
 * is not an `&&`, `||`, or `!` expression.
 */
internal class ConstantConditionBranches(
    private val constantValue: (PsiExpression) -> Any? = ::constantExpressionValue,
) {
    private val reducedConditions = HashMap<PsiExpression, Boolean?>()

    /** True when javac leaves [element] out of the class file because a constant condition makes it unreachable. */
    fun isRemoved(element: PsiElement): Boolean {
        var child = element
        var parent = element.parent
        while (parent != null && parent !is PsiFile) {
            if (isRemovedPart(child, parent)) return true
            if (parent is PsiClass && parent !is PsiTypeParameter && !PsiUtil.isLocalOrAnonymousClass(parent)) return false
            child = parent
            parent = parent.parent
        }
        return false
    }

    private fun isRemovedPart(child: PsiElement, parent: PsiElement): Boolean = when (parent) {
        is PsiIfStatement -> when (child) {
            parent.thenBranch -> reduced(parent.condition) == false
            parent.elseBranch -> reduced(parent.condition) == true
            else -> false
        }
        is PsiConditionalExpression -> when (child) {
            parent.thenExpression -> reduced(parent.condition) == false
            parent.elseExpression -> reduced(parent.condition) == true
            else -> false
        }
        is PsiPolyadicExpression -> {
            val shortCircuit = parent.shortCircuitValue()
            val index = if (shortCircuit == null) -1 else parent.operands.indexOf(child)
            shortCircuit != null && index > 0 && reducedPrefix(parent, index, shortCircuit) == shortCircuit
        }
        else -> false
    }

    /** The constant javac reduces [condition] to, or `null` when it is not known to be constant. */
    private fun reduced(condition: PsiExpression?): Boolean? {
        val expression = PsiUtil.skipParenthesizedExprDown(condition) ?: return null
        if (reducedConditions.containsKey(expression)) return reducedConditions[expression]
        val shortCircuit = (expression as? PsiPolyadicExpression)?.shortCircuitValue()
        val value = when {
            shortCircuit != null -> reducedPrefix(expression as PsiPolyadicExpression, expression.operands.size, shortCircuit)
            expression is PsiPrefixExpression && expression.operationTokenType == JavaTokenType.EXCL -> reduced(expression.operand)?.not()
            else -> constantValue(expression) as? Boolean
        }
        reducedConditions[expression] = value
        return value
    }

    /**
     * The constant javac reduces the first [count] operands of the `&&` or `||` chain [expression] to, folding from the
     * left as javac parses it: an operand equal to [shortCircuit] ends the chain, and an unknown one leaves it unknown.
     */
    private fun reducedPrefix(
        expression: PsiPolyadicExpression,
        count: Int,
        shortCircuit: Boolean,
    ): Boolean? {
        val operands = expression.operands
        var value = reduced(operands.first())
        for (index in 1 until count) {
            if (value != !shortCircuit) return value
            value = reduced(operands[index])
        }
        return value
    }
}

/** The value an `&&` operand must have to skip the rest of the chain (`false`), `true` for `||`, `null` otherwise. */
private fun PsiPolyadicExpression.shortCircuitValue(): Boolean? = when (operationTokenType) {
    JavaTokenType.ANDAND -> false
    JavaTokenType.OROR -> true
    else -> null
}

private fun constantExpressionValue(expression: PsiExpression): Any? = JavaPsiFacade.getInstance(expression.project)
    .constantEvaluationHelper
    .computeConstantExpression(expression)
