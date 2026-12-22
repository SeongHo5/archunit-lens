package io.github.archunitlens.rules.evaluator

import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase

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
        myFixture.configureByText(
            "Sample.java",
            """
            package com.example;

            class Sample {
                static final boolean DEBUG = false;
                static boolean verbose;
                static final Object PICKED = DEBUG ? removedInInitializer() : keptInInitializer();

                void run(boolean flag) {
                    if (DEBUG) removedThen(); else keptElse();
                    if (Other.ON) keptThen(); else removedElse();
                    if (((DEBUG))) removedParenthesized();
                    if (!Other.ON || Other.LEVEL > 3) removedComposed();
                    if (DEBUG && removedInCondition()) removedAfterReducedCondition();
                    if (!(DEBUG && removedInNegatedCondition())) keptAfterNegation(); else removedAfterNegation();
                    if (verbose) keptUnderField();
                    if (flag) keptUnderParameter();
                    final boolean local = false;
                    if (local) removedUnderLocal();
                    boolean effectivelyFinal = false;
                    if (effectivelyFinal) keptUnderEffectivelyFinalLocal();
                    final boolean fromParameter = flag;
                    if (fromParameter) keptUnderFinalLocalWithoutConstant();
                    boolean a = Other.ON && DEBUG && removedThird() || keptAfterOr();
                    boolean b = flag && keptAfterUnknown();
                    boolean c = keptFirst() || Other.ON;
                    Object d = Other.ON ? keptSelected() : removedUnselected();
                    if (DEBUG) {
                        Runnable task = () -> removedInLambda();
                        class Local { void go() { removedInLocalClass(); } class Step { void go() { removedInMemberOfLocalClass(); } } }
                        new Object() { void go() { removedInAnonymousClass(); } };
                    }
                    Runnable later = () -> { if (DEBUG) removedInsideLambda(); else keptInsideLambda(); };
                }
            }
            """.trimIndent(),
        )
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
        myFixture.configureByText(
            "Sample.java",
            """
            package com.example;

            class Sample {
                static final boolean DEBUG = false;
                class Member {}

                void run(boolean open) {
                    if (DEBUG) {
                        class Removed { class RemovedStep { void go() { class RemovedInStep {} } } }
                    } else {
                        class Kept { class KeptStep {} }
                    }
                    if (open && DEBUG) {
                        class Skipped { class SkippedStep {} void go() { if (DEBUG) { class RemovedInSkipped {} } } }
                    }
                }
            }
            """.trimIndent(),
        )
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
        myFixture.configureByText(
            "Sample.java",
            """
            package com.example;

            class Sample {
                static final boolean DEBUG = false;

                void run(AutoCloseable resource) throws Exception {
                    try { } catch (RuntimeException e) { removedEmpty(); class Removed {} } finally { keptFinally(); }
                    try { ; } catch (RuntimeException e) { removedStatement(); class Kept { void go() { keptInClass(); } } }
                    try { { } int unused; class Local {} } catch (RuntimeException e) { removedDeclarations(); }
                    try { label: ; } catch (RuntimeException e) { removedLabel(); }
                    try { label: { keptBody(); } } catch (RuntimeException e) { keptLabel(); }
                    try { if (DEBUG) removedThen(); } catch (RuntimeException e) { removedBranch(); }
                    try { if (DEBUG) removedThen(); else keptElse(); } catch (RuntimeException e) { keptBranch(); }
                    try { try { ; } catch (RuntimeException e) { } } catch (RuntimeException e) { removedNested(); }
                    try { try { ; } finally { keptFinally(); } } catch (RuntimeException e) { keptNested(); }
                    try (resource) { } catch (Exception e) { keptResource(); }
                    try { int used = 1; } catch (RuntimeException e) { keptInitializer(); }
                    try { return; } catch (RuntimeException e) { keptReturn(); }
                }
            }
            """.trimIndent(),
        )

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
        myFixture.configureByText(
            "Sample.java",
            """
            package com.example;

            class Sample {
                static final boolean DEBUG = false;
                static final boolean ON = true;

                void run(boolean param) {
                    if (keptLeft() && DEBUG) removedThen(); else keptElse();
                    if (param && DEBUG) removedUnderParameter();
                    if (keptLeft() || !DEBUG) keptThenOfTrue(); else removedElseOfTrue();
                    if (!(keptLeft() && DEBUG)) keptThenOfNegation(); else removedElseOfNegation();
                    if (!(keptLeft() || ON)) removedThenOfNegation(); else keptElseOfFalse();
                    if (keptLeft() && ON) keptThenOfOpen(); else keptElseOfOpen();
                    if (keptLeft() && DEBUG || ON && keptLeft()) keptThenOfMixedChain(); else keptElseOfMixedChain();
                    Object picked = keptLeft() && DEBUG ? removedTernaryThen() : keptTernaryElse();
                    boolean a = keptFirst() && DEBUG && removedAfterAnd();
                    boolean b = keptFirst() || !DEBUG || removedAfterOr();
                    boolean c = (keptFirst() && DEBUG) && removedAfterNestedFalse();
                    boolean d = (keptFirst() || ON) || removedAfterNestedTrue();
                    boolean e = keptFirst() && DEBUG || keptAfterFalseInOr();
                    boolean f = keptFirst() || ON && keptAfterTrueInAnd();
                    boolean g = keptFirst() & DEBUG & keptAfterBitwiseAnd();
                    while (keptLeft() && DEBUG) removedWhileBody();
                    while (keptLeft() && ON) keptWhileBodyOfOpen();
                    for (keptInit(); keptLeft() && DEBUG; removedForUpdate()) removedForBody();
                    for (int i = 0; keptLeft() && ON; keptForUpdateOfOpen()) keptForBodyOfOpen();
                    do keptDoBody(); while (keptLeft() && DEBUG);
                    if (keptLeft() && DEBUG) {
                        Runnable task = () -> removedInLambda();
                        class Local { void go() { keptInLocalClass(); if (DEBUG) removedInLocalClassBranch(); } }
                        new Object() { void go() { keptInAnonymousClass(); if (keptLeft() && DEBUG) removedInAnonymousClassBranch(); } };
                    }
                    if (DEBUG) {
                        class Removed { void go() { removedInClassOfRemovedBranch(); } }
                    }
                }
            }
            """.trimIndent(),
        )
        val branches = ConstantConditionBranches()
        val calls = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiMethodCallExpression::class.java)

        val removed = calls.filter(branches::isRemoved).map { it.methodExpression.referenceName }

        assertEquals(calls.map { it.methodExpression.referenceName }.filter { it.orEmpty().startsWith("removed") }, removed)
        assertEquals(41, calls.count { it.methodExpression.referenceName.orEmpty().startsWith("kept") })
    }
}
