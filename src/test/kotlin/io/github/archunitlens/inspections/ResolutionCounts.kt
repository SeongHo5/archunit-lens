package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.psi.JavaElementVisitor
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.util.PsiTreeUtil

/**
 * Resolution calls that one inspection pass over a file made, and the problems it registered on method calls:
 * [methodCallProblems] counts each rule of a shared warning, [methodCallWarnings] the warnings themselves.
 *
 * The inspection only needs to resolve the references whose name can match a code-access rule, so these counts
 * depend on the rules and not on how many unrelated references the file holds.
 */
internal data class ResolutionCounts(
    val fieldResolves: Int,
    val methodResolves: Int,
    val constructorResolves: Int,
    val methodCallProblems: Int,
    val methodCallWarnings: Int,
) {
    val total: Int get() = fieldResolves + methodResolves + constructorResolves
}

/**
 * Runs the inspection visitor once over every reference, call, and construction in [file], counting the resolution
 * calls the visitor makes on them. This is the counting mechanism of the code-access prefilter timing test, without its
 * timing.
 */
internal fun countInspectionResolutions(file: PsiJavaFile): ResolutionCounts {
    val holder = ProblemsHolder(InspectionManager.getInstance(file.project), file, false)
    val visitor = ArchUnitLensInspection().buildVisitor(holder, false) as JavaElementVisitor
    var fieldResolves = 0
    var methodResolves = 0
    var constructorResolves = 0
    val references = PsiTreeUtil.findChildrenOfType(file, PsiReferenceExpression::class.java).map { reference ->
        object : PsiReferenceExpression by reference {
            override fun resolve(): PsiElement? {
                fieldResolves++
                return reference.resolve()
            }
        }
    }
    val calls = PsiTreeUtil.findChildrenOfType(file, PsiMethodCallExpression::class.java).map { call ->
        object : PsiMethodCallExpression by call {
            override fun resolveMethod(): PsiMethod? {
                methodResolves++
                return call.resolveMethod()
            }
        }
    }
    val constructions = PsiTreeUtil.findChildrenOfType(file, PsiNewExpression::class.java).map { expression ->
        object : PsiNewExpression by expression {
            override fun resolveConstructor(): PsiMethod? {
                constructorResolves++
                return expression.resolveConstructor()
            }
        }
    }

    references.forEach(visitor::visitReferenceExpression)
    calls.forEach(visitor::visitMethodCallExpression)
    constructions.forEach(visitor::visitNewExpression)

    // A warning that several rules share counts once per rule, as a warning per rule did before rules shared warnings.
    val methodCallResults = holder.results.filter { it.psiElement?.parent?.parent is PsiMethodCallExpression }
    val methodCallProblems = methodCallResults.sumOf { violatedRuleNames(it.descriptionTemplate).orEmpty().size }
    return ResolutionCounts(fieldResolves, methodResolves, constructorResolves, methodCallProblems, methodCallResults.size)
}
