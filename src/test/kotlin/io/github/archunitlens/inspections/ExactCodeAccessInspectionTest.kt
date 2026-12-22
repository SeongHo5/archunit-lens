package io.github.archunitlens.inspections

import com.intellij.psi.PsiField
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.util.PsiTreeUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.evaluator.ExactCodeAccessEvaluator
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.addCodeAccessJdkStubs
import io.github.archunitlens.testing.addJdkStubs

/** Code access rules that name a member of one class without a signature. */
class ExactCodeAccessInspectionTest : ArchRuleInspectionTestCase() {
    fun testExactCodeAccessRulesHighlightMemberNamesWithExactMessages() {
        myFixture.addCodeAccessJdkStubs()
        addArchitectureRulesFixture("exactCodeAccess")
        configureJavaFixture("LegacyPrinter.java", "codeAccess/exact/LegacyPrinter.java")

        val warnings = warningHighlights()
        assertEquals(warnings.mapNotNull { it.description }.toString(), 3, warnings.size)
        assertEquals(listOf("out", "err", "printStackTrace"), warnings.map(::highlightedText))
        assertEquals(
            listOf(
                problemMessage("no_system_streams") + "\n" +
                    ArchUnitLensBundle.message("inspection.problem.fieldAccess", "java.lang.System.out"),
                problemMessage("no_system_streams") + "\n" +
                    ArchUnitLensBundle.message("inspection.problem.fieldAccess", "java.lang.System.err"),
                problemMessage("no_print_stack_trace") + "\n" +
                    ArchUnitLensBundle.message("inspection.problem.methodCall", "java.lang.Throwable.printStackTrace()"),
            ),
            warnings.map { withoutRequirements(it.description) },
        )
    }

    fun testExactCodeAccessUsesResolvedOwnerSignatureAndStaticImportUse() {
        myFixture.addCodeAccessJdkStubs()
        myFixture.addJdkStubs("java.lang.Override")
        addArchitectureRulesFixture("exactCodeAccess")
        myFixture.addFileToProject(
            "com/example/Other.java",
            "package com.example; class Other { static java.io.PrintStream out; }",
        )
        configureJavaFixture("ResolvedAccesses.java", "codeAccess/exact/ResolvedAccesses.java")

        val otherOut = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiReferenceExpression::class.java)
            .single { it.text == "Other.out" }
            .resolve() as? PsiField
        assertEquals("com.example.Other", otherOut?.containingClass?.qualifiedName)

        val resolvedTargets = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiMethodCallExpression::class.java)
            .filter { it.methodExpression.referenceName == "printStackTrace" }
            .map(ExactCodeAccessEvaluator::resolveMethodCall)
        assertEquals(
            listOf(
                "java.lang.Throwable.printStackTrace/[]",
                "java.lang.Exception.printStackTrace/[]",
                "com.example.CustomFailure.printStackTrace/[]",
                "com.example.CustomFailure.printStackTrace/[java.lang.String]",
            ),
            resolvedTargets.map { target ->
                "${target?.ownerQualifiedName}.${target?.methodName}/${target?.parameterTypeQualifiedNames}"
            },
        )
        val warnings = warningHighlights()
        assertEquals(warnings.mapNotNull { it.description }.toString(), 2, warnings.size)
        assertEquals(listOf("out", "printStackTrace"), warnings.map(::highlightedText))
    }

    fun testExactCodeAccessErasesGenericReceiverTypeParameters() {
        myFixture.addCodeAccessJdkStubs()
        myFixture.addJdkStubs("java.lang.Override")
        myFixture.addFileToProject(
            "java/lang/Object.java",
            "package java.lang; public class Object { public String toString() { return \"\"; } }",
        )
        addArchitectureRulesFixture("exactCodeAccess")
        configureJavaFixture("GenericAccesses.java", "codeAccess/exact/GenericAccesses.java")

        val resolvedTargets = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiMethodCallExpression::class.java)
            .map(ExactCodeAccessEvaluator::resolveMethodCall)
        assertEquals(
            listOf(
                "java.lang.Throwable.printStackTrace/[]",
                "java.lang.Exception.printStackTrace/[]",
                "com.example.CustomFailure.printStackTrace/[]",
                "com.example.CustomFailure.printStackTrace/[java.lang.String]",
                "java.lang.Object.toString/[]",
            ),
            resolvedTargets.map { target ->
                "${target?.ownerQualifiedName}.${target?.methodName}/${target?.parameterTypeQualifiedNames}"
            },
        )
        val warnings = warningHighlights()
        assertEquals(warnings.mapNotNull { it.description }.toString(), 1, warnings.size)
        assertEquals("printStackTrace", highlightedText(warnings.single()))
    }

    fun testExactCodeAccessIncludesAccessesInsideTargetClassLambdas() {
        myFixture.addCodeAccessJdkStubs()
        myFixture.addJdkStubs("java.lang.Runnable")
        addArchitectureRulesFixture("exactCodeAccess")
        configureJavaFixture("LambdaAccess.java", "codeAccess/exact/LambdaAccess.java")

        val warnings = warningHighlights()
        assertEquals(warnings.mapNotNull { it.description }.toString(), 1, warnings.size)
        assertEquals("printStackTrace", highlightedText(warnings.single()))
    }

    fun testExactCodeAccessFailsClosedForUnresolvedSymbols() {
        myFixture.addCodeAccessJdkStubs()
        addArchitectureRulesFixture("exactCodeAccess")
        myFixture.configureByText(
            "UnresolvedAccess.java",
            "package com.example; class UnresolvedAccess { void run() { Missing.out.println(); missing.printStackTrace(); } }",
        )
        assertTrue(warningHighlights(ExpectedErrors("accesses of unresolved symbols get no warning", "Missing", "missing")).isEmpty())

        myFixture.configureByText(
            "ResolvedAccess.java",
            "package com.example; class ResolvedAccess { void run(java.lang.Throwable failure) { java.lang.System.out.println(); failure.printStackTrace(); } }",
        )
        assertEquals(listOf("out", "printStackTrace"), warningHighlights().map(::highlightedText))
    }
}
