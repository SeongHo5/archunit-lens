package io.github.archunitlens.inspections

import com.intellij.codeHighlighting.Pass
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerImpl
import com.intellij.codeInsight.daemon.impl.FileStatusMap
import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.LocalInspectionToolSession
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.PsiField
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.testing.waitForDaemonFileStatusUpdate

/**
 * An edit that leaves a method body without references and named declarations makes the daemon re-inspect only
 * that method (`JavaChangeLocalityDetector`). Warnings of an `andShould` code access rule depend on accesses in
 * other members of the class, so such a partial pass must still leave the whole-class verdict (#204, #287).
 */
class AggregateCodeAccessPartialRehighlightTest : BasePlatformTestCase() {
    private val passes = mutableListOf<PassObservation>()

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ObservingInspection(passes))
        myFixture.addFileToProject(
            "src/test/java/com/example/gateway/Gateway.java",
            """
                package com.example.gateway;
                public class Gateway {
                    public int open() { return 0; }
                    public void close() {}
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/ArchitectureRules.java",
            """
                package com.example;
                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                @AnalyzeClasses(packages = "")
                class ArchitectureRules {
                    @ArchTest static final ArchRule no_open_and_close = noClasses().should()
                            .callMethod(com.example.gateway.Gateway.class, "open")
                            .andShould().callMethod(com.example.gateway.Gateway.class, "close");
                }
            """.trimIndent(),
        )
    }

    fun testCommentingOutTheOnlyAccessOfAMethodReinspectsOnlyThatMethod() {
        val result = editAndHighlight(TWO_METHODS, "        gateway.open();")

        assertEquals(listOf("Client.first:open", "Client.second:close"), result.before)
        assertEquals("method first", result.dirty)
        assertEquals(listOf("method first"), result.restrictRanges)
        assertEquals(emptyList<String>(), result.visitedCalls)
        assertTrue(result.visitedDeclarations.toString(), "class Client" in result.visitedDeclarations)
        assertFalse(result.visitedDeclarations.toString(), "method second" in result.visitedDeclarations)
        assertEquals(emptyList<String>(), result.afterFullPass)
    }

    /** The partial pass does not visit the access in `second`, whose warning must still go with the one in `first`. */
    fun testCommentingOutFirstVisitedAccessRemovesPairedWarning() {
        val result = editAndHighlight(TWO_METHODS, "        gateway.open();")

        assertEquals(listOf("Client.first:open", "Client.second:close"), result.before)
        assertEquals("method first", result.dirty)
        assertEquals(emptyList<String>(), result.afterPartialPass)
    }

    fun testCommentingOutMethodAccessRemovesWarningInLaterFieldInitializer() {
        val result = editAndHighlight(
            """
                package com.example.app;

                import com.example.gateway.Gateway;

                public class Client {
                    private static final Gateway GATEWAY = new Gateway();

                    void first() {
                        GATEWAY.close();
                    }

                    private final int opened = GATEWAY.open();
                }
            """.trimIndent(),
            "        GATEWAY.close();",
        )

        assertEquals(listOf("Client.first:close", "Client.opened:open"), result.before)
        assertEquals("method first", result.dirty)
        assertEquals(emptyList<String>(), result.afterPartialPass)
    }

    /** The partial pass over `second` must keep the warning in `first`, which `third` still pairs with. */
    fun testCommentingOutOneOfThreeAccessesKeepsWarningsThatStillHold() {
        val result = editAndHighlight(
            """
                package com.example.app;

                import com.example.gateway.Gateway;

                public class Client {
                    private final Gateway gateway = new Gateway();

                    void first() {
                        gateway.close();
                    }

                    void second() {
                        gateway.open();
                    }

                    void third() {
                        this.gateway.open();
                    }
                }
            """.trimIndent(),
            "        gateway.open();",
        )

        assertEquals(listOf("Client.first:close", "Client.second:open", "Client.third:open"), result.before)
        assertEquals("method second", result.dirty)
        assertEquals(listOf("Client.first:close", "Client.third:open"), result.afterPartialPass)
    }

    /**
     * The anonymous class in `second` is a class of its own: its `open()` does not keep the pair of `Client`, whose
     * warning in `second` must go, and its own warnings stay although the partial pass does not visit it.
     */
    fun testCommentingOutAccessKeepsPairOfAnonymousClassInAnotherMethod() {
        myFixture.addJdkStubs("java.lang.Runnable")
        val result = editAndHighlight(
            """
                package com.example.app;

                import com.example.gateway.Gateway;

                public class Client {
                    private final Gateway gateway = new Gateway();

                    void first() {
                        gateway.open();
                    }

                    void second() {
                        gateway.close();
                        Runnable task = new Runnable() {
                            public void run() { gateway.open(); }
                            void stop() { gateway.close(); }
                        };
                    }
                }
            """.trimIndent(),
            "        gateway.open();",
        )

        assertEquals(
            listOf("Client.first:open", "Client.second:close", "anonymous.run:open", "anonymous.stop:close"),
            result.before,
        )
        assertEquals("method first", result.dirty)
        assertEquals(listOf("anonymous.run:open", "anonymous.stop:close"), result.afterPartialPass)
        assertEquals(result.afterFullPass, result.afterPartialPass)
    }

    /**
     * Highlights [source], comments out the line that starts with [line] in one committed write command, as the
     * editor's line comment action does, highlights again with the daemon's dirty range, and then once more after
     * a restart that inspects the whole file.
     */
    private fun editAndHighlight(source: String, line: String): EditResult {
        myFixture.configureByText("Client.java", source)
        val before = warnings()
        passes.clear()

        val document = myFixture.editor.document
        val offset = document.text.indexOf(line)
        check(offset >= 0 && document.text.indexOf(line, offset + 1) < 0) { "Line must occur once: $line" }
        WriteCommandAction.runWriteCommandAction(project) { document.insertString(offset, "// ") }
        PsiDocumentManager.getInstance(project).commitAllDocuments()
        waitForDaemonFileStatusUpdate(project)
        val dirty = describe(FileStatusMap.getDirtyTextRange(myFixture.editor, Pass.LOCAL_INSPECTIONS))

        val afterPartialPass = warnings()
        val partialPasses = passes.toList()
        (DaemonCodeAnalyzer.getInstance(project) as DaemonCodeAnalyzerImpl).restart("whole-file pass for comparison")
        val afterFullPass = warnings()

        return EditResult(
            before = before,
            dirty = dirty,
            restrictRanges = partialPasses.map { describe(it.restrictRange) },
            visitedCalls = partialPasses.flatMap { it.visitedCalls },
            visitedDeclarations = partialPasses.flatMap { it.visitedDeclarations },
            afterPartialPass = afterPartialPass,
            afterFullPass = afterFullPass,
        )
    }

    private fun warnings(): List<String> {
        val file = myFixture.file
        return myFixture.checkedHighlighting()
            .archUnitLensWarnings()
            .map { info ->
                val range = info.highlighter?.textRange ?: TextRange(info.startOffset, info.endOffset)
                "${owner(file.findElementAt(range.startOffset))}:${range.substring(file.text)}"
            }
            .sorted()
    }

    private fun describe(range: TextRange?): String {
        if (range == null) return "none"
        val file = myFixture.file
        if (range.startOffset <= 0 && range.endOffset >= file.textLength) return "whole file"
        val method = PsiTreeUtil.findElementOfClassAtRange(file, range.startOffset, range.endOffset, PsiMethod::class.java)
        if (method != null && method.textRange == range) return "method ${method.name}"
        return "range $range"
    }

    /** Runs [ArchUnitLensInspection] unchanged and records the range and elements each pass gives it. */
    private class ObservingInspection(private val passes: MutableList<PassObservation>) : LocalInspectionTool() {
        private val delegate = ArchUnitLensInspection()

        override fun getShortName() = "ArchUnitLensObserved"

        override fun getDisplayName(): String = delegate.displayName

        override fun getGroupDisplayName(): String = delegate.groupDisplayName

        override fun buildVisitor(
            holder: ProblemsHolder,
            isOnTheFly: Boolean,
            session: LocalInspectionToolSession,
        ): PsiElementVisitor {
            val observation = PassObservation(session.restrictRange)
            synchronized(passes) { passes += observation }
            val visitor = delegate.buildVisitor(holder, isOnTheFly, session)
            return object : PsiElementVisitor() {
                override fun visitElement(element: PsiElement) {
                    when (element) {
                        is PsiMethodCallExpression ->
                            observation.visitedCalls += "${owner(element)}:${element.methodExpression.referenceName}"
                        is PsiClass -> observation.visitedDeclarations += "class ${element.name}"
                        is PsiMethod -> observation.visitedDeclarations += "method ${element.name}"
                    }
                    element.accept(visitor)
                }
            }
        }
    }

    private class PassObservation(val restrictRange: TextRange) {
        val visitedCalls = mutableListOf<String>()
        val visitedDeclarations = mutableListOf<String>()
    }

    private data class EditResult(
        val before: List<String>,
        val dirty: String,
        val restrictRanges: List<String>,
        val visitedCalls: List<String>,
        val visitedDeclarations: List<String>,
        val afterPartialPass: List<String>,
        val afterFullPass: List<String>,
    )

    private companion object {
        val TWO_METHODS = """
            package com.example.app;

            import com.example.gateway.Gateway;

            public class Client {
                private final Gateway gateway = new Gateway();

                void first() {
                    gateway.open();
                }

                void second() {
                    gateway.close();
                }
            }
        """.trimIndent()

        fun owner(element: PsiElement?): String {
            val member = PsiTreeUtil.getParentOfType(element, PsiMethod::class.java, PsiField::class.java)
            val aClass = PsiTreeUtil.getParentOfType(element, PsiClass::class.java)
            val className = if (aClass is PsiAnonymousClass) "anonymous" else aClass?.name
            return "$className.${member?.name}"
        }
    }
}
