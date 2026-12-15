package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiCatchSection
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiDeclarationStatement
import com.intellij.psi.PsiDisjunctionType
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiExpressionStatement
import com.intellij.psi.PsiLocalVariable
import com.intellij.psi.PsiResourceVariable
import com.intellij.psi.PsiReturnStatement
import com.intellij.psi.PsiThrowStatement
import com.intellij.psi.PsiTryStatement
import com.intellij.psi.PsiTypeElement
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.PsiUtil

/**
 * The classes that ArchUnit 1.5.0 and later read from a `catch` clause as dependencies of the class whose code holds it
 * (`Dependency.tryCreateFromTryCatchBlock`): the type of the clause, or each alternative of a multi-catch.
 *
 * ArchUnit imports a try-catch block only when the first instruction of the `try` range carries a line number, and javac
 * writes a line number only for an instruction on another line than the previous line number. A block is therefore
 * certain to be imported only when the first instruction comes from code that nothing else shares a line with: the first
 * resource of a try-with-resources, or else the first statement of the `try` block, which must be a statement whose
 * code javac keeps in the `try` range, preceded by nothing but the `try` header, on a line that does not end the `try`
 * statement, with nothing but indentation before `try` on its line. Any other clause yields nothing. This assumes the
 * line numbers that javac writes by default; a build with `-g:none` leaves ArchUnit no try-catch block.
 */
internal object CatchClauseDependencies {
    /** The class of each type of [section] with the type element that names it, or nothing when the block may be skipped. */
    fun caughtClasses(section: PsiCatchSection): List<Pair<PsiClass, PsiElement>> {
        val tryStatement = section.tryStatement
        if (!tryStatement.firstInstructionCarriesLineNumber()) return emptyList()
        val typeElement = section.parameter?.typeElement ?: return emptyList()
        val alternatives = if (typeElement.type is PsiDisjunctionType) {
            PsiTreeUtil.getChildrenOfTypeAsList(typeElement, PsiTypeElement::class.java)
        } else {
            listOf(typeElement)
        }
        return alternatives.mapNotNull { alternative ->
            val caughtClass = PsiUtil.resolveClassInClassTypeOnly(alternative.type) ?: return@mapNotNull null
            caughtClass to (alternative.innermostComponentReferenceElement ?: alternative)
        }
    }

    private fun PsiTryStatement.firstInstructionCarriesLineNumber(): Boolean {
        val start = firstCode() ?: return false
        val text = containingFile?.viewProvider?.contents ?: return false
        val tryStart = textRange.startOffset
        val startOffset = start.textRange.startOffset
        val startEnd = start.textRange.endOffset
        return text.isIndentationBefore(tryStart) &&
            text.isTryHeader(tryStart + TRY_KEYWORD.length, startOffset) &&
            text.startsWith(TRY_KEYWORD, tryStart) &&
            text.hasLineBreak(startEnd, textRange.endOffset)
    }

    /**
     * The element whose code javac compiles first into the `try` range, or `null` when that range may hold no code. javac
     * leaves the jump of a `return` without a value, a `break`, and a `continue` out of the range, so a block of only
     * such a statement has no exception table entry; of a `return` with a value, the range keeps the code of the value.
     */
    private fun PsiTryStatement.firstCode(): PsiElement? {
        resourceList?.let { resources -> return resources.firstOrNull() as? PsiResourceVariable }
        return when (val first = tryBlock?.statements?.firstOrNull()) {
            is PsiExpressionStatement, is PsiThrowStatement -> first
            is PsiReturnStatement -> first.takeIf { it.returnValue != null }
            // javac may compile a constant initializer to nothing.
            is PsiDeclarationStatement -> first.takeIf { statement ->
                val variable = statement.declaredElements.firstOrNull() as? PsiLocalVariable
                val initializer = variable?.initializer
                initializer != null && !PsiUtil.isConstantExpression(initializer)
            }
            else -> null
        }
    }

    private fun CharSequence.isIndentationBefore(offset: Int): Boolean {
        var index = offset - 1
        while (index >= 0 && this[index] != '\n') {
            if (!this[index].isWhitespace()) return false
            index--
        }
        return true
    }

    private fun CharSequence.isTryHeader(
        from: Int,
        to: Int,
    ): Boolean = (from until to).all { this[it].isWhitespace() || this[it] == '(' || this[it] == '{' }

    private fun CharSequence.hasLineBreak(
        from: Int,
        to: Int,
    ): Boolean = (from until to).any { this[it] == '\n' }

    private fun CharSequence.startsWith(
        prefix: String,
        offset: Int,
    ): Boolean = offset + prefix.length <= length && prefix.indices.all { this[offset + it] == prefix[it] }

    private const val TRY_KEYWORD = "try"
}
