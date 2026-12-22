package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.components.service
import com.intellij.psi.JavaElementVisitor
import com.intellij.psi.JavaResolveResult
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiJavaCodeReferenceElement
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.util.PsiTreeUtil
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.asCodeAccessRule
import io.github.archunitlens.testing.addSignatureCodeAccessStubs
import io.github.archunitlens.testing.testData

/** How often the code access rules resolve the references of a file. */
class CodeAccessResolveCountTest : ArchRuleInspectionTestCase() {
    fun testCodeAccessNamePrefilterResolvesEachCandidateAtMostOnce() {
        myFixture.addSignatureCodeAccessStubs()
        addArchitectureRulesFixture("signatureCodeAccessPerformance")
        val file = configureJavaFixture("ResolveCounts.java", "codeAccess/resolveCounts/ResolveCounts.java") as PsiJavaFile
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, false) as JavaElementVisitor
        val activeRules = project.service<ArchRuleProjectService>().rulesForPackage(file.packageName)
        assertTrue(activeRules.toString(), activeRules.any { it.asCodeAccessRule != null })
        var fieldResolves = 0
        var methodResolves = 0
        var constructorResolves = 0
        var fallbackClassResolves = 0

        PsiTreeUtil.findChildrenOfType(file, PsiReferenceExpression::class.java).forEach { reference ->
            val counting = object : PsiReferenceExpression by reference {
                override fun resolve(): PsiElement? {
                    fieldResolves++
                    return reference.resolve()
                }
            }
            visitor.visitReferenceExpression(counting)
        }
        PsiTreeUtil.findChildrenOfType(file, PsiMethodCallExpression::class.java).forEach { call ->
            val counting = object : PsiMethodCallExpression by call {
                override fun resolveMethod(): PsiMethod? {
                    methodResolves++
                    return call.resolveMethod()
                }
            }
            visitor.visitMethodCallExpression(counting)
        }
        PsiTreeUtil.findChildrenOfType(file, PsiNewExpression::class.java).forEach { expression ->
            val classReference = expression.classReference
            val countingClassReference = classReference?.let { reference ->
                object : PsiJavaCodeReferenceElement by reference {
                    override fun advancedResolve(incompleteCode: Boolean): JavaResolveResult {
                        fallbackClassResolves++
                        return reference.advancedResolve(incompleteCode)
                    }
                }
            }
            val counting = object : PsiNewExpression by expression {
                override fun resolveConstructor(): PsiMethod? {
                    constructorResolves++
                    return expression.resolveConstructor()
                }

                override fun getClassReference(): PsiJavaCodeReferenceElement? = countingClassReference
            }
            visitor.visitNewExpression(counting)
        }

        val referenceNames = PsiTreeUtil.findChildrenOfType(file, PsiReferenceExpression::class.java).map { it.referenceName }
        val methodNames = PsiTreeUtil.findChildrenOfType(file, PsiMethodCallExpression::class.java).map { it.methodExpression.referenceName }
        assertEquals(referenceNames.toString(), 1, fieldResolves)
        assertEquals(methodNames.toString(), 1, methodResolves)
        assertEquals(1, constructorResolves)
        assertEquals(0, fallbackClassResolves)
    }

    fun testImplicitDefaultConstructorFallbackAddsOneClassResolveOnlyAfterMissingMember() {
        myFixture.addSignatureCodeAccessStubs()
        myFixture.addFileToProject(
            "src/test/java/org/example/ImplicitTarget.java",
            "package org.example; public class ImplicitTarget {}",
        )
        addArchitectureRules(testData("codeAccess/resolveCounts/ImplicitConstructorRules.java"))
        val file = configureJavaFixture("ImplicitResolveCounts.java", "codeAccess/resolveCounts/ImplicitResolveCounts.java") as PsiJavaFile
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, false) as JavaElementVisitor
        assertTrue(
            project.service<ArchRuleProjectService>()
                .rulesForPackage(file.packageName)
                .any { it.ruleName == "implicit_default_constructor" },
        )
        var constructorResolves = 0
        var fallbackClassResolves = 0

        PsiTreeUtil.findChildrenOfType(file, PsiNewExpression::class.java).forEach { expression ->
            val classReference = expression.classReference
            val countingClassReference = classReference?.let { reference ->
                object : PsiJavaCodeReferenceElement by reference {
                    override fun advancedResolve(incompleteCode: Boolean): JavaResolveResult {
                        fallbackClassResolves++
                        return reference.advancedResolve(incompleteCode)
                    }
                }
            }
            val counting = object : PsiNewExpression by expression {
                override fun resolveConstructor(): PsiMethod? {
                    constructorResolves++
                    return expression.resolveConstructor()
                }

                override fun getClassReference(): PsiJavaCodeReferenceElement? = countingClassReference
            }
            visitor.visitNewExpression(counting)
        }

        assertEquals(1, constructorResolves)
        assertEquals(1, fallbackClassResolves)
    }

    fun testCodeAccessPrefilterRepresentativeJavaBodyTiming() {
        myFixture.addSignatureCodeAccessStubs()
        addArchitectureRulesFixture("signatureCodeAccessPerformance")
        val unrelatedCalls = (1..1_000).joinToString("\n") { "helper();" }
        val unrelatedConstructions = (1..1_000).joinToString("\n") { "new java.lang.Object();" }
        val file = myFixture.configureByText(
            "RepresentativeBody.java",
            """
                package com.example;
                class RepresentativeBody {
                    void run(java.lang.Throwable failure, java.util.List<java.lang.String> items) {
                        java.lang.System.out.println();
                        failure.printStackTrace();
                        new org.springframework.data.domain.PageImpl<java.lang.String>(items);
                        $unrelatedCalls
                        $unrelatedConstructions
                    }
                    void helper() {}
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, false) as JavaElementVisitor
        val references = PsiTreeUtil.findChildrenOfType(file, PsiReferenceExpression::class.java)
        val calls = PsiTreeUtil.findChildrenOfType(file, PsiMethodCallExpression::class.java)
        val constructions = PsiTreeUtil.findChildrenOfType(file, PsiNewExpression::class.java)
        var fieldResolves = 0
        var methodResolves = 0
        var constructorResolves = 0
        val countingReferences = references.map { reference ->
            object : PsiReferenceExpression by reference {
                override fun resolve(): PsiElement? {
                    fieldResolves++
                    return reference.resolve()
                }
            }
        }
        val countingCalls = calls.map { call ->
            object : PsiMethodCallExpression by call {
                override fun resolveMethod(): PsiMethod? {
                    methodResolves++
                    return call.resolveMethod()
                }
            }
        }
        val countingConstructions = constructions.map { expression ->
            object : PsiNewExpression by expression {
                override fun resolveConstructor(): PsiMethod? {
                    constructorResolves++
                    return expression.resolveConstructor()
                }
            }
        }
        val pass = {
            countingReferences.forEach(visitor::visitReferenceExpression)
            countingCalls.forEach(visitor::visitMethodCallExpression)
            countingConstructions.forEach(visitor::visitNewExpression)
        }

        repeat(3) { pass() }
        val durations = List(10) { kotlin.system.measureNanoTime(pass) }
        val medianNanos = durations.sorted()[durations.size / 2]

        assertEquals(13, fieldResolves)
        assertEquals(13, methodResolves)
        assertEquals(13, constructorResolves)
        println(
            "CODE_ACCESS_TIMING references=${references.size} calls=${calls.size} constructions=${constructions.size} " +
                "fieldResolves=$fieldResolves methodResolves=$methodResolves constructorResolves=$constructorResolves " +
                "medianNanos=$medianNanos",
        )
    }
}
