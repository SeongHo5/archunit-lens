package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiCompiledElement
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.util.PsiTreeUtil
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.asCodeAccessRule
import io.github.archunitlens.rules.evaluator.ExactCodeAccessEvaluator
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.addSignatureCodeAccessStubs
import io.github.archunitlens.testing.addTestDataSources
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.testData

/** Constructor call rules on delegation, inner classes and implicit default constructors. */
class ConstructorCallInspectionTest : ArchRuleInspectionTestCase() {
    fun testSignatureAwareConstructorRulesIncludeExplicitThisAndSuperCalls() {
        myFixture.addSignatureCodeAccessStubs()
        val constructorTargets = myFixture.addFileToProject(
            "src/test/java/org/example/ChildRecord.java",
            testData("codeAccess/constructors/delegation/ChildRecord.java"),
        )
        addArchitectureRules(testData("codeAccess/constructors/delegation/ArchitectureRules.java"))
        myFixture.configureFromExistingVirtualFile(constructorTargets.virtualFile)
        val liveRule = project.service<ArchRuleProjectService>()
            .rulesForPackage("org.example")
            .mapNotNull { it.asCodeAccessRule }
            .single { it.ruleName == "exact_constructor_delegation" }
        assertEquals(2, liveRule.condition.codeAccessLeaves().size)
        val allHighlights = myFixture.checkedHighlighting()
        val warnings = allHighlights.archUnitLensWarnings()
        assertEquals(allHighlights.map { "${it.startOffset}-${it.endOffset}:${it.description}" }.toString(), 2, warnings.size)
        assertEquals(listOf("this", "super"), warnings.map(::highlightedText))
    }

    fun testSignatureAwareConstructorRulesIncludeImplicitDefaultConstructors() {
        myFixture.addSignatureCodeAccessStubs()
        val constructorTargets = myFixture.addFileToProject(
            "src/test/java/org/example/ImplicitParent.java",
            testData("codeAccess/constructors/implicitDefault/ImplicitParent.java"),
        )
        addArchitectureRules(testData("codeAccess/constructors/implicitDefault/ArchitectureRules.java"))
        myFixture.configureFromExistingVirtualFile(constructorTargets.virtualFile)

        val warnings = warningHighlights()
        assertEquals(warnings.mapNotNull { it.description }.toString(), 2, warnings.size)
        assertEquals(listOf("super", "ImplicitParent"), warnings.map(::highlightedText))
    }

    fun testInnerConstructorRulesUseJvmEnclosingInstanceParameters() {
        myFixture.addSignatureCodeAccessStubs()
        val constructorTargets = myFixture.addFileToProject(
            "src/test/java/org/example/Outer.java",
            testData("codeAccess/innerConstructors/Outer.java"),
        )
        addArchitectureRulesFixture("innerConstructorSignatures")
        myFixture.configureFromExistingVirtualFile(constructorTargets.virtualFile)

        val liveRules = project.service<ArchRuleProjectService>().rulesForPackage("org.example")
            .mapNotNull { it.asCodeAccessRule }
        assertEquals(setOf("source_signatures", "jvm_signatures"), liveRules.map { it.ruleName }.toSet())
        val warnings = warningHighlights()
        assertEquals(warnings.mapNotNull { it.description }.toString(), 16, warnings.size)
        assertTrue(warnings.all { violatedRuleNames(it.description) == listOf("jvm_signatures") })
        assertEquals(3, warnings.count { highlightedText(it) == "this" })
        assertEquals(2, warnings.count { highlightedText(it) == "super" })
        // The requirement line names every constructor of the rule, so the called one is read from the violation.
        val calls = warnings.map { violationLine(it.description).orEmpty() }
        val innerCalls = calls.filter { it.contains("Outer\$ExplicitInner") }
        assertEquals(8, innerCalls.size)
        assertEquals(3, innerCalls.count { it.endsWith("(org.example.Outer)'") })
        assertEquals(5, innerCalls.count { it.endsWith("(org.example.Outer, java.lang.String)'") })
        assertFalse(innerCalls.any { it.contains("org.example.OuterChild") })
    }

    fun testInnerConstructorRulesFailClosedWithoutValidEnclosingInstances() {
        myFixture.addSignatureCodeAccessStubs()
        myFixture.addFileToProject("org/example/Outer.java", testData("codeAccess/innerConstructors/Outer.java"))
        addArchitectureRulesFixture("invalidInnerConstructorEnclosingInstances")
        val calls = myFixture.addFileToProject("org/example/InvalidCalls.java", testData("codeAccess/innerConstructors/InvalidCalls.java"))
        myFixture.configureFromExistingVirtualFile(calls.virtualFile)

        val invalidCalls = ExpectedErrors(
            "constructor calls of an inner class without a valid enclosing instance",
            "InvalidCalls extends Outer.ExplicitInner",
            "wrong.super(\"\")",
            "new Outer.ImplicitInner()",
            "new Outer.ExplicitInner()",
            "wrong.new ImplicitInner()",
            "wrong.new ExplicitInner()",
            "new Outer.ImplicitInner(;",
        )
        assertEmpty(warningDescriptions(invalidCalls))
    }

    fun testInnerConstructorRulesFailClosedForCompiledSignatures() {
        myFixture.addSignatureCodeAccessStubs()
        val targets = myFixture.addFileToProject("src/test/java/org/example/Outer.java", testData("codeAccess/innerConstructors/Outer.java"))
        myFixture.configureFromExistingVirtualFile(targets.virtualFile)
        val expression = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiNewExpression::class.java)
            .first { it.classReference?.referenceName == "ExplicitInner" }
        val constructor = expression.resolveConstructor() ?: error("Expected explicit source constructor")
        val sourceClass = constructor.containingClass ?: error("Expected constructor owner")
        val compiledClass = object : PsiClass by sourceClass, PsiCompiledElement {
            override fun getMirror(): PsiElement = sourceClass
        }
        val compiledConstructor = object : PsiMethod by constructor {
            override fun getContainingClass(): PsiClass = compiledClass
        }
        val compiledConstruction = object : PsiNewExpression by expression {
            override fun resolveConstructor(): PsiMethod = compiledConstructor
        }
        assertNull(ExactCodeAccessEvaluator.resolveNewExpression(compiledConstruction))

        val delegation = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiMethodCallExpression::class.java)
            .first { it.methodExpression.referenceName == "this" }
        val sourceDelegation = delegation.resolveMethod() ?: error("Expected explicit delegation constructor")
        val compiledDelegation = object : PsiMethod by sourceDelegation {
            override fun getContainingClass(): PsiClass = compiledClass
        }
        val compiledCall = object : PsiMethodCallExpression by delegation {
            override fun resolveMethod(): PsiMethod = compiledDelegation
        }
        assertNull(ExactCodeAccessEvaluator.resolveExplicitConstructorCall(compiledCall))
    }

    fun testImplicitDefaultSuperFallbackRequiresInnerSuperclassEnclosingInstance() {
        myFixture.addSignatureCodeAccessStubs()
        val constructorTargets = myFixture.addFileToProject(
            "src/test/java/org/example/Outer.java",
            testData("codeAccess/innerConstructors/ImplicitSuperOuter.java"),
        )
        addArchitectureRulesFixture("implicitInnerSuperclassConstructor")
        myFixture.configureFromExistingVirtualFile(constructorTargets.virtualFile)

        val warnings = warningHighlights(ExpectedErrors("an inner superclass without a valid enclosing instance", "ExternalChild extends Outer.InnerParent", "wrong.super()"))
        assertEquals(warnings.mapNotNull { it.description }.toString(), 3, warnings.size)
        assertEquals(listOf("super", "super", "super"), warnings.map(::highlightedText))
        assertTrue(warnings.all { it.description.orEmpty().contains("inner_default_constructor") })
        assertTrue(warnings.all { violationLine(it.description).orEmpty().contains("org.example.Outer") })
    }

    fun testImplicitDefaultConstructorFallbackFailsClosedForInvalidCalls() {
        myFixture.addSignatureCodeAccessStubs()
        myFixture.addTestDataSources("stubs/implicitConstructors")
        addArchitectureRules(testData("codeAccess/constructors/invalidImplicitCalls/ArchitectureRules.java"))
        configureJavaFixture("InvalidImplicitCalls.java", "codeAccess/constructors/invalidImplicitCalls/InvalidImplicitCalls.java")

        val liveRule = project.service<ArchRuleProjectService>()
            .rulesForPackage("com.example")
            .mapNotNull { it.asCodeAccessRule }
            .single { it.ruleName == "implicit_default_constructors" }
        assertEquals(4, liveRule.condition.codeAccessLeaves().size)
        val invalidCalls = ExpectedErrors(
            "constructor calls that do not compile get no warning",
            "super(\"argument\")",
            "new org.example.ImplicitTarget(\"argument\")",
            "new org.example.AbstractImplicit()",
            "new org.example.ExplicitTarget()",
            "new org.example.PackageTarget()",
            "missing",
        )
        assertTrue(warningHighlights(invalidCalls).isEmpty())

        myFixture.configureByText(
            "ImplicitCall.java",
            "package com.example; class ImplicitCall { void run() { new org.example.ImplicitTarget(); } }",
        )
        assertEquals(1, warningHighlights().size)
    }

    fun testImplicitDefaultConstructorCallsWarnOnlyWhereTheyCompile() {
        myFixture.addSignatureCodeAccessStubs()
        myFixture.addTestDataSources("stubs/implicitConstructors")
        addArchitectureRules(testData("codeAccess/constructors/implicitCallsThatCompile/ArchitectureRules.java"))
        val otherPackage = myFixture.addFileToProject(
            "src/test/java/com/example/OtherPackageCalls.java",
            testData("codeAccess/constructors/implicitCallsThatCompile/OtherPackageCalls.java"),
        )
        val samePackage = myFixture.addFileToProject(
            "src/test/java/org/example/SamePackageCalls.java",
            testData("codeAccess/constructors/implicitCallsThatCompile/SamePackageCalls.java"),
        )

        assertEquals(
            listOf(
                "static class ValidSuper extends ImplicitTarget { ValidSuper() { super(); } }",
                "new ImplicitTarget();",
            ),
            warnedLines(
                otherPackage,
                ExpectedErrors(
                    "constructor calls that do not compile get no warning",
                    "super(1)",
                    "new ImplicitTarget(1)",
                    "new AbstractImplicit()",
                    "new org.example.PackageTarget()",
                ),
            ),
        )
        assertEquals(
            listOf(
                "static class ValidAbstractSuper extends org.example.AbstractImplicit { ValidAbstractSuper() { super(); } }",
                "new org.example.PackageTarget();",
            ),
            warnedLines(samePackage),
        )
    }
}
