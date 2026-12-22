package io.github.archunitlens.rules.evaluator

import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.testing.testData

/**
 * Issue #284: which calls javac removes for a constant condition, by their method name. Every case that is removed
 * sits next to a `kept` call under the same condition or a condition that is not known to be constant.
 */
class ConstantConditionBranchesTest : BasePlatformTestCase() {
    fun testRemovedBranchesAndOperandsFollowTheConditionThatJavacReduces() {
        myFixture.addFileToProject(
            "com/example/Other.java",
            "package com.example; public class Other { public static final boolean ON = true; public static final int LEVEL = 2; }",
        )
        myFixture.configureByText("Sample.java", testData("javaSources/constantConditionBranches/operands/Sample.java"))
        val evaluated = mutableListOf<PsiExpression>()
        val branches = ConstantConditionBranches { expression ->
            evaluated += expression
            JavaPsiFacade.getInstance(project).constantEvaluationHelper.computeConstantExpression(expression)
        }
        val calls = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiMethodCallExpression::class.java)

        val removed = calls.filter(branches::isRemoved).map { it.methodExpression.referenceName }

        assertEquals(calls.map { it.methodExpression.referenceName }.filter { it.orEmpty().startsWith("removed") }, removed)
        assertEquals(13, calls.count { it.methodExpression.referenceName.orEmpty().startsWith("kept") })
        assertEquals("each condition is evaluated once", evaluated.size, evaluated.toSet().size)
        val evaluations = evaluated.size
        calls.forEach(branches::isRemoved)
        assertEquals("a second walk evaluates nothing again", evaluations, evaluated.size)
    }

    /**
     * javac writes no class file for a local or anonymous class in a tree that `Lower` removes, nor for a class nested in
     * one. It writes the one in code that only the code generator skips, and a class in the selected branch.
     */
    fun testClassesInARemovedTreeAreRemovedWithTheClassesInThem() {
        myFixture.configureByText("Sample.java", testData("javaSources/constantConditionBranches/removedClasses/Sample.java"))
        val branches = ConstantConditionBranches()
        val classes = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiClass::class.java)

        assertEquals(
            listOf("Removed", "RemovedStep", "RemovedInStep", "RemovedInSkipped"),
            classes.filter(branches::isClassRemoved).map { it.name },
        )
        assertEquals(
            listOf("Sample", "Member", "Kept", "KeptStep", "Skipped", "SkippedStep"),
            classes.filterNot(branches::isClassRemoved).map { it.name },
        )
    }

    /**
     * javac compiles no `catch` clause of a `try` block without code. A class in the clause goes only when the block holds no
     * statement at all, which `Lower` removes; the code generator leaves the class file.
     */
    fun testCatchClausesOfATryBlockWithoutCodeAreRemoved() {
        myFixture.configureByText("Sample.java", testData("javaSources/constantConditionBranches/catchClauses/Sample.java"))

        val branches = ConstantConditionBranches()
        val calls = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiMethodCallExpression::class.java)
        assertTrue(calls.size > 10)
        calls.forEach { call ->
            val name = call.methodExpression.referenceName.orEmpty()
            assertEquals(name, name.startsWith("removed"), branches.isRemoved(call))
        }
        val classes = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiClass::class.java).associateBy { it.name }
        assertTrue(branches.isClassRemoved(classes.getValue("Removed")))
        assertFalse(branches.isClassRemoved(classes.getValue("Kept")))
    }

    /**
     * Issue #344: javac's code generator skips the code after a constant operand of a condition that is no constant
     * expression, whatever the operands before it. Only the code is skipped: a local or anonymous class declared there
     * is still written, so its code stays, unlike a class in a branch that `Lower` removes.
     */
    fun testCodeAfterAConstantOperandOfAChainIsRemovedLikeTheCodeGeneratorSkipsIt() {
        myFixture.configureByText("Sample.java", testData("javaSources/constantConditionBranches/operandChains/Sample.java"))
        val branches = ConstantConditionBranches()
        val calls = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiMethodCallExpression::class.java)

        val removed = calls.filter(branches::isRemoved).map { it.methodExpression.referenceName }

        assertEquals(calls.map { it.methodExpression.referenceName }.filter { it.orEmpty().startsWith("removed") }, removed)
        assertEquals(41, calls.count { it.methodExpression.referenceName.orEmpty().startsWith("kept") })
    }
}
