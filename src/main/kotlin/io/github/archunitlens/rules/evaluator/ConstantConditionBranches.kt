package io.github.archunitlens.rules.evaluator

import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.JavaTokenType
import com.intellij.psi.PsiAssertStatement
import com.intellij.psi.PsiBlockStatement
import com.intellij.psi.PsiCatchSection
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiConditionalExpression
import com.intellij.psi.PsiDeclarationStatement
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiEmptyStatement
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiForStatement
import com.intellij.psi.PsiIfStatement
import com.intellij.psi.PsiLabeledStatement
import com.intellij.psi.PsiLocalVariable
import com.intellij.psi.PsiPolyadicExpression
import com.intellij.psi.PsiPrefixExpression
import com.intellij.psi.PsiStatement
import com.intellij.psi.PsiTryStatement
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.PsiWhileStatement
import com.intellij.psi.util.PsiUtil

/**
 * Tells whether javac removes an element because a constant condition makes it unreachable, so that the class file,
 * and therefore ArchUnit, holds none of its dependencies and accesses (#284, #344).
 *
 * Two javac phases drop code, and they differ in what they keep:
 * - `Lower` (`visitIf`, `visitConditional`, `visitBinary`) removes the tree: the branch of an `if` statement and the
 *   operand of `?:` that a constant condition does not select, the right operand of `&&` after a constant `false`, and
 *   the right operand of `||` after a constant `true`. A condition is constant there when it is a constant expression
 *   of the language (`PsiConstantEvaluationHelper`), with constants of other classes and `final` local variables with
 *   a constant initializer, or when javac reduces it to one by these rules: `DEBUG && call()` with a constant `false`
 *   `DEBUG` is `false`, and so is the negation of a reduced `true`. Classes declared in the removed tree vanish with it.
 *   The detail message of an `assert` whose condition is constant `true` goes with the whole statement (`visitAssert`).
 * - The code generator (`Gen.genCond`, `visitBinary`, `visitIf`, `visitConditional`, `genLoop`) skips the code that a
 *   condition item decides, with no constant condition in the language sense: an `&&` chain with a constant `false`
 *   operand is always false, an `||` chain with a constant `true` operand is always true, whatever the operands before
 *   it, and `!` swaps the two. The operands after such an operand are not generated, nor the `then` branch of an `if`
 *   or `?:` whose condition is always false, the `else` branch of one whose condition is always true, and the body and
 *   the update of a `while` or `for` loop whose condition is always false (a `do` loop generates its body first). The
 *   operands before the constant are still generated. Only the code is skipped: a local or anonymous class declared in
 *   it is still written to the class file, with its code (oracle `dependencyBan/generatorFoldedCondition`). `Lower`
 *   compiles `assert condition : detail` into an `if` that throws, so its detail is skipped when the condition is always
 *   true.
 *
 * Both also drop the `catch` clauses of a `try` statement without resources whose block does nothing, since nothing in it
 * can throw: `Lower` (`visitTry`) replaces the statement by its `finally` block when the `try` block holds no statement at
 * all, and the code generator (`genTry`) writes no handler for a block that it generates no code for, such as one of only
 * `;`, labels, nested blocks, local class declarations, and variables without an initializer ([isCodeless]). A `finally`
 * block stays (oracle `dependencyBan/tryWithoutCode`).
 *
 * A condition that neither phase decides, such as a local variable that is only effectively final, keeps the code. The
 * Gen rule is applied only to what is certain: an operand that is not a constant, `&&`, `||`, or `!` expression, such
 * as a `?:` or a `switch` expression, has an open state, so the code after it is kept.
 *
 * The walk from an element goes up through lambdas and classes to the file, because a class nested in a local or
 * anonymous class shares its fate. For a lambda in a removed branch, javac 17 and 21 still write its synthetic method
 * with the code in it, and ArchUnit 1.4.1 reports no violation from it with any of javac 17, 21, and 25 (oracle):
 * ArchUnit attributes the access of a lambda body to the method that creates the lambda, whose code is gone. javac 17 and 21
 * write no class file for a local or anonymous class declared in a branch that `Lower` removes; javac 25 still writes
 * that class file for an `if` or `?:` branch, so the verdict on the code inside it depends on the javac version
 * (`version-dependent.txt`). The code generator skips only the code, so the walk applies its rule only until it leaves
 * the innermost class: the code of a local or anonymous class in skipped code counts.
 *
 * Callers ask only for elements they are about to report. One instance serves one inspection pass, evaluates each
 * condition at most once, and holds PSI, so it must not outlive the pass. [constantValue] evaluates a condition that
 * is not an `&&`, `||`, or `!` expression.
 */
internal class ConstantConditionBranches(
    private val constantValue: (PsiExpression) -> Any? = ::constantExpressionValue,
) {
    private val constants = HashMap<PsiExpression, Boolean?>()
    private val reducedConditions = HashMap<PsiExpression, Boolean?>()
    private val generatedConditions = HashMap<PsiExpression, GeneratedCondition>()

    /** True when javac leaves [element] out of the class file because a constant condition makes it unreachable. */
    fun isRemoved(element: PsiElement): Boolean = isRemoved(element, isClass = false)

    /**
     * True when javac writes no class file for [aClass], and so none of its members: a local or anonymous class, or a
     * class nested in one, declared in a tree that `Lower` removes. A class in code that only the code generator skips is
     * still written.
     */
    fun isClassRemoved(aClass: PsiClass): Boolean = isRemoved(aClass, isClass = true)

    private fun isRemoved(element: PsiElement, isClass: Boolean): Boolean {
        var child = element
        var parent = element.parent
        var leftInnermostClass = isClass
        while (parent != null && parent !is PsiFile) {
            if (isRemovedByLower(child, parent) || (!leftInnermostClass && isSkippedByGen(child, parent))) return true
            if (parent is PsiClass && parent !is PsiTypeParameter) leftInnermostClass = true
            child = parent
            parent = parent.parent
        }
        return false
    }

    private fun isRemovedByLower(child: PsiElement, parent: PsiElement): Boolean = when (parent) {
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
        is PsiAssertStatement -> child == parent.assertDescription && reduced(parent.assertCondition) == true
        is PsiTryStatement -> child is PsiCatchSection && parent.resourceList == null && parent.tryBlock?.statements?.isEmpty() == true
        else -> false
    }

    private fun isSkippedByGen(child: PsiElement, parent: PsiElement): Boolean = when (parent) {
        is PsiIfStatement -> when (child) {
            parent.thenBranch -> generated(parent.condition) == GeneratedCondition.ALWAYS_FALSE
            parent.elseBranch -> generated(parent.condition) == GeneratedCondition.ALWAYS_TRUE
            else -> false
        }
        is PsiConditionalExpression -> when (child) {
            parent.thenExpression -> generated(parent.condition) == GeneratedCondition.ALWAYS_FALSE
            parent.elseExpression -> generated(parent.condition) == GeneratedCondition.ALWAYS_TRUE
            else -> false
        }
        is PsiWhileStatement -> child == parent.body && generated(parent.condition) == GeneratedCondition.ALWAYS_FALSE
        is PsiForStatement ->
            (child == parent.body || child == parent.update) && generated(parent.condition) == GeneratedCondition.ALWAYS_FALSE
        is PsiPolyadicExpression -> {
            val shortCircuit = parent.shortCircuitValue()
            val index = if (shortCircuit == null) -1 else parent.operands.indexOf(child)
            shortCircuit != null && index > 0 && parent.operands.take(index).any { generated(it) == GeneratedCondition.of(shortCircuit) }
        }
        is PsiAssertStatement -> child == parent.assertDescription && generated(parent.assertCondition) == GeneratedCondition.ALWAYS_TRUE
        is PsiTryStatement ->
            child is PsiCatchSection && parent.resourceList == null && parent.tryBlock?.statements?.all { it.isCodeless() } == true
        else -> false
    }

    /**
     * True when javac certainly generates no code for this statement. An `if` statement whose condition `Lower` reduces to
     * a constant leaves only the selected branch, and a label adds nothing to its statement. A variable with an
     * initializer counts as code, although javac may write none for a constant one, which depends on its debug options.
     */
    private fun PsiStatement.isCodeless(): Boolean = when (this) {
        is PsiEmptyStatement -> true
        is PsiBlockStatement -> codeBlock.statements.all { it.isCodeless() }
        is PsiLabeledStatement -> statement?.isCodeless() == true
        is PsiDeclarationStatement -> declaredElements.all { it is PsiClass || (it is PsiLocalVariable && it.initializer == null) }
        is PsiIfStatement -> when (reduced(condition)) {
            true -> thenBranch?.isCodeless() == true
            false -> elseBranch?.isCodeless() != false
            null -> false
        }
        is PsiTryStatement ->
            resourceList == null &&
                tryBlock?.statements?.all { it.isCodeless() } == true &&
                finallyBlock?.statements.orEmpty().all { it.isCodeless() }
        else -> false
    }

    /** The constant of [expression] by the rules of the language, or `null` when it is not a boolean constant. */
    private fun constant(expression: PsiExpression): Boolean? {
        if (constants.containsKey(expression)) return constants[expression]
        return (constantValue(expression) as? Boolean).also { constants[expression] = it }
    }

    /** The constant javac's `Lower` reduces [condition] to, or `null` when it is not known to be constant. */
    private fun reduced(condition: PsiExpression?): Boolean? {
        val expression = PsiUtil.skipParenthesizedExprDown(condition) ?: return null
        if (reducedConditions.containsKey(expression)) return reducedConditions[expression]
        val shortCircuit = (expression as? PsiPolyadicExpression)?.shortCircuitValue()
        val value = when {
            shortCircuit != null -> reducedPrefix(expression, expression.operands.size, shortCircuit)
            expression is PsiPrefixExpression && expression.operationTokenType == JavaTokenType.EXCL -> reduced(expression.operand)?.not()
            else -> constant(expression)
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

    /**
     * What javac's code generator knows about the condition item of [condition] (`CondItem#isTrue`, `isFalse`). A
     * constant is always true or always false. For `&&` (`||`), `Gen.visitBinary` returns the item of the left operand
     * when it is always false (true), so one such operand decides the chain wherever it stands; otherwise the item of
     * the chain is the one of the last operand, and the chain is always true (false) only when every operand is.
     */
    private fun generated(condition: PsiExpression?): GeneratedCondition {
        val expression = PsiUtil.skipParenthesizedExprDown(condition) ?: return GeneratedCondition.OPEN
        generatedConditions[expression]?.let { return it }
        val shortCircuit = (expression as? PsiPolyadicExpression)?.shortCircuitValue()
        val state = when {
            shortCircuit != null -> generatedChain(expression.operands, shortCircuit)
            expression is PsiPrefixExpression && expression.operationTokenType == JavaTokenType.EXCL ->
                generated(expression.operand).negated()
            else -> constant(expression)?.let(GeneratedCondition::of) ?: GeneratedCondition.OPEN
        }
        generatedConditions[expression] = state
        return state
    }

    private fun generatedChain(operands: Array<PsiExpression>, shortCircuit: Boolean): GeneratedCondition {
        val deciding = GeneratedCondition.of(shortCircuit)
        var all = true
        for (operand in operands) {
            val state = generated(operand)
            if (state == deciding) return deciding
            if (state != deciding.negated()) all = false
        }
        return if (all) deciding.negated() else GeneratedCondition.OPEN
    }
}

/** The state of a condition item of javac's code generator that decides which code it generates. */
private enum class GeneratedCondition {
    ALWAYS_TRUE,
    ALWAYS_FALSE,
    OPEN,
    ;

    fun negated(): GeneratedCondition = when (this) {
        ALWAYS_TRUE -> ALWAYS_FALSE
        ALWAYS_FALSE -> ALWAYS_TRUE
        OPEN -> OPEN
    }

    companion object {
        /** The state that [value] gives: a constant `true` is always true, a constant `false` always false. */
        fun of(value: Boolean): GeneratedCondition = if (value) ALWAYS_TRUE else ALWAYS_FALSE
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
