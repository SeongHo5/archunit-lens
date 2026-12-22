package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.asCodeAccessRule
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.addSignatureCodeAccessStubs
import io.github.archunitlens.testing.addTestDataSources
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.testData

/** Code access rules that name a method or constructor with its parameter types. */
class SignatureCodeAccessInspectionTest : ArchRuleInspectionTestCase() {
    fun testSignatureAwareLoggerRulesMatchOnlyExactOrderedOverloads() {
        myFixture.addSignatureCodeAccessStubs()
        myFixture.addJdkStubs("java.lang.Override")
        addArchitectureRulesFixture("signatureCodeAccess")
        configureJavaFixture("LoggerCalls.java", "codeAccess/signatures/overloads/LoggerCalls.java")

        val warnings = warningHighlights(ExpectedErrors("a call on an unresolved receiver gets no warning", "missing"))
        assertEquals(warnings.mapNotNull { it.description }.toString(), 3, warnings.size)
        assertEquals(listOf("error", "warn", "info"), warnings.map(::highlightedText))
        assertEquals(
            listOf("error", "warn", "info").map { methodName ->
                problemMessageOf("SignatureCodeAccessRules", "no_logger_failures") + "\n" +
                    ArchUnitLensBundle.message(
                        "inspection.problem.methodCall",
                        "org.slf4j.Logger.$methodName(java.lang.String, java.lang.Throwable)",
                    )
            },
            warnings.map { withoutRequirements(it.description) },
        )
    }

    fun testSignatureAwareMethodRulesUseErasedVarargDeclarationArrays() {
        myFixture.addSignatureCodeAccessStubs()
        addArchitectureRules(testData("codeAccess/signatures/varargs/ArchitectureRules.java"))
        configureJavaFixture("VarargLoggerCalls.java", "codeAccess/signatures/varargs/VarargLoggerCalls.java")

        val warnings = warningHighlights()
        assertEquals(warnings.mapNotNull { it.description }.toString(), 1, warnings.size)
        assertEquals("error", highlightedText(warnings.single()))
        assertTrue(violationLine(warnings.single().description).orEmpty().contains("java.lang.String, java.lang.Object[]"))
    }

    fun testSignatureAwareConstructorRulesMatchOnlyExactSymbolicTargets() {
        myFixture.addSignatureCodeAccessStubs()
        addArchitectureRulesFixture("signatureCodeAccess")
        myFixture.addFileToProject(
            "src/test/java/com/other/PageImpl.java",
            "package com.other; public class PageImpl<T> { public PageImpl(java.util.List<T> values) {} }",
        )
        myFixture.addFileToProject(
            "com/example/CustomPageImpl.java",
            "package com.example; public class CustomPageImpl<T> extends org.springframework.data.domain.PageImpl<T> { " +
                "public CustomPageImpl(java.util.List<T> items) { super(items); } }",
        )
        configureJavaFixture("PageCalls.java", "codeAccess/signatures/constructors/PageCalls.java")

        val liveRule = project.service<ArchRuleProjectService>()
            .rulesForPackage("com.example")
            .mapNotNull { it.asCodeAccessRule }
            .single { it.ruleName == "no_page_impl_constructors" }
        assertEquals(2, liveRule.condition.codeAccessLeaves().size)
        val allHighlights = myFixture.checkedHighlighting(ExpectedErrors("a constructor call of an unresolved class gets no warning", "missing"))
        val warnings = allHighlights.archUnitLensWarnings()
        assertEquals(allHighlights.map { "${it.startOffset}-${it.endOffset}:${it.description}" }.toString(), 3, warnings.size)
        // The anonymous class calls PageImpl(List) from its constructor, reported on its base type reference (#139).
        assertEquals(
            listOf("PageImpl", "PageImpl", "org.springframework.data.domain.PageImpl<java.lang.String>"),
            warnings.map(::highlightedText),
        )
        assertEquals(
            listOf(
                "java.util.List",
                "java.util.List, org.springframework.data.domain.Pageable, long",
                "java.util.List",
            ).map { parameters ->
                problemMessageOf("SignatureCodeAccessRules", "no_page_impl_constructors") + "\n" +
                    ArchUnitLensBundle.message("inspection.problem.constructorCall", "org.springframework.data.domain.PageImpl($parameters)")
            },
            warnings.map { withoutRequirements(it.description) },
        )
    }

    fun testSignatureAwareCodeAccessPreservesLeftAssociativeSameClassBooleanSemantics() {
        myFixture.addSignatureCodeAccessStubs()
        addArchitectureRules(testData("codeAccess/signatures/joinedConditions/ArchitectureRules.java"))
        configureJavaFixture("BooleanCalls.java", "codeAccess/signatures/joinedConditions/BooleanCalls.java")

        val warnings = warningHighlights()
        assertEquals(warnings.mapNotNull { it.description }.toString(), 3, warnings.size)
        assertEquals(listOf("PageImpl", "error", "info"), warnings.map(::highlightedText))
    }

    fun testSignatureAwareCodeAccessUsesSymbolicOwnersForUnqualifiedInheritedStaticImportAndEnclosingCalls() {
        myFixture.addSignatureCodeAccessStubs()
        myFixture.addFileToProject(
            "com/example/TraceSupport.java",
            "package com.example; class TraceSupport { static void staticTrace() {} }",
        )
        addArchitectureRules(testData("codeAccess/signatures/symbolicOwners/ArchitectureRules.java"))
        configureJavaFixture("OwnerCalls.java", "codeAccess/signatures/symbolicOwners/OwnerCalls.java")

        val liveRule = project.service<ArchRuleProjectService>()
            .rulesForPackage("com.example")
            .mapNotNull { it.asCodeAccessRule }
            .single { it.ruleName == "exact_owners" }
        assertEquals(3, liveRule.condition.codeAccessLeaves().size)
        val allHighlights = myFixture.checkedHighlighting()
        val warnings = allHighlights.archUnitLensWarnings()
            .sortedWith(compareBy({ it.startOffset }, { it.description }))
        assertEquals(allHighlights.map { "${it.startOffset}-${it.endOffset}:${it.description}" }.toString(), 8, warnings.size)
        val document = myFixture.editor.document
        assertEquals(
            listOf(
                "super.printStackTrace();" to "exact_owners",
                "parent.printStackTrace();" to "exact_owners",
                "lineSeparator();" to "exact_owners",
                "java.lang.System.lineSeparator();" to "exact_owners",
                "staticTrace();" to "enclosing_owner",
                "StaticOwnerCalls.staticTrace();" to "enclosing_owner",
                "TraceSupport.staticTrace();" to "exact_owners",
                "void run() { staticTrace(); }" to "exact_owners",
            ),
            warnings.map { warning ->
                val line = document.getLineNumber(warning.startOffset)
                document.text.substring(document.getLineStartOffset(line), document.getLineEndOffset(line)).trim() to
                    violatedRuleNames(warning.description).orEmpty().joinToString()
            },
        )
    }

    fun testSignatureCodeAccessFailsClosedForUnresolvedSymbols() {
        myFixture.addSignatureCodeAccessStubs()
        addArchitectureRulesFixture("signatureCodeAccessPerformance")
        myFixture.configureByText(
            "UnresolvedSignatureAccess.java",
            "package com.example; class UnresolvedSignatureAccess { void run() { " +
                "Missing.out.println(); missing.printStackTrace(); new missing.PageImpl(); } }",
        )
        assertTrue(warningHighlights(ExpectedErrors("accesses of unresolved symbols get no warning", "Missing", "missing")).isEmpty())

        myFixture.configureByText(
            "ResolvedSignatureAccess.java",
            "package com.example; class ResolvedSignatureAccess { void run(java.lang.Throwable failure, java.util.List items) { " +
                "java.lang.System.out.println(); failure.printStackTrace(); " +
                "new org.springframework.data.domain.PageImpl(items); } }",
        )
        assertTrue(warningHighlights().isNotEmpty())
    }

    fun testSignatureCodeAccessFailsClosedWhenAnyRuleSiblingUsesCustomWhere() {
        myFixture.addSignatureCodeAccessStubs()
        addArchitectureRules(testData("codeAccess/signatures/customWhere/ArchitectureRules.java"))
        myFixture.configureByText(
            "CustomWhereCall.java",
            "package com.example; class CustomWhereCall { void run(org.slf4j.Logger logger, " +
                "java.lang.String text, java.lang.Throwable failure) { logger.error(text, failure); } }",
        )

        assertTrue(
            project.service<ArchRuleProjectService>().rulesForPackage("com.example").none { it.ruleName == "custom_sibling" },
        )
        assertTrue(warningHighlights().isEmpty())
    }

    /**
     * Issue #299: a call or field access that does not compile is not recorded, whatever the platform resolves it to,
     * so a code-access rule gives no warning that ArchUnit cannot report. Each invalid form has a valid control.
     */
    fun testCodeAccessesWarnOnlyWhereTheyCompile() {
        myFixture.addSignatureCodeAccessStubs()
        myFixture.addTestDataSources("stubs/partlyInaccessibleTargets")
        addArchitectureRules(testData("codeAccess/signatures/codeThatCompiles/ArchitectureRules.java"))
        val calls = myFixture.addFileToProject("src/test/java/com/example/Calls.java", testData("codeAccess/signatures/codeThatCompiles/Calls.java"))
        val chained = myFixture.addFileToProject(
            "src/test/java/com/example/Chained.java",
            testData("codeAccess/signatures/codeThatCompiles/Chained.java"),
        )
        val samePackage = myFixture.addFileToProject(
            "src/test/java/org/example/SamePackageCalls.java",
            testData("codeAccess/signatures/codeThatCompiles/SamePackageCalls.java"),
        )

        // Valid accesses whose access check is not trivial still warn; the rules name these classes, so they exist first.
        val subclass = myFixture.addFileToProject("src/test/java/com/example/Sub.java", testData("codeAccess/signatures/codeThatCompiles/Sub.java"))
        val nest = myFixture.addFileToProject("src/test/java/com/example/Nest.java", testData("codeAccess/signatures/codeThatCompiles/Nest.java"))

        assertEquals(
            listOf(
                "static class ValidSuper extends org.example.Base { ValidSuper() { super(\"x\"); } }",
                "new org.example.Target(\"x\");",
                "org.example.Target.call(\"x\");",
                "target.instanceMethod();",
                "org.example.Visible.shared();",
                "org.example.Target.open = 1;",
                "int read = target.instanceField;",
                "org.example.Visible.sharedField = 1;",
            ),
            warnedLines(
                calls,
                ExpectedErrors(
                    "accesses that do not compile get no warning",
                    "super(1)",
                    "new org.example.Target()",
                    "new org.example.Target(1.5)",
                    "new org.example.HiddenTarget(\"x\")",
                    "new org.example.AbstractTarget()",
                    "org.example.Target.call(1)",
                    "org.example.Target.hidden()",
                    "org.example.Target.instanceMethod()",
                    "org.example.Target.secret",
                    "org.example.Target.instanceField",
                ),
            ),
        )
        assertEquals(
            listOf("Sub() { super(\"x\"); }", "other.guardedMethod();", "int value = other.guardedField;"),
            warnedLines(subclass),
        )
        assertEquals(listOf("Object make() { return new Nest(\"x\"); }"), warnedLines(nest))
        assertEquals(listOf("Chained(boolean flag) { this(\"x\"); }"), warnedLines(chained, ExpectedErrors("a delegation that does not compile gets no warning", "this(1)")))
        assertEquals(listOf("new org.example.HiddenTarget(\"x\");"), warnedLines(samePackage))
    }
}
