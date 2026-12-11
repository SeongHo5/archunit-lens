package io.github.archunitlens.inspections

import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import java.nio.file.Path

class TrailingRuleModifierInspectionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        // Expression references resolve package members by directory, so constant fields need String at the root.
        myFixture.addFileToProject("java/lang/String.java", "package java.lang; public final class String {}")
        listOf(
            "java/io/PrintStream.java" to "package java.io; public class PrintStream { public void println() {} }",
            "java/lang/System.java" to "package java.lang; public final class System { public static java.io.PrintStream out; }",
            "com/example/infrastructure/OrderRepository.java" to "package com.example.infrastructure; public class OrderRepository {}",
        ).forEach { (path, code) -> myFixture.addFileToProject("src/test/java/$path", code) }
    }

    fun testTrailingModifiersKeepTheWarningLocationsOfTheSameRulesWithoutModifiers() {
        val ruleFile = myFixture.addFileToProject(
            "src/test/java/com/example/architecture/ArchitectureRules.java",
            testData("archrules/trailingModifiersBaseline.java"),
        )
        myFixture.configureByText("OrderHandler.java", testData("javaSources/trailingModifiers/OrderHandler.java"))
        val baseline = warningsByRule()

        val documentManager = PsiDocumentManager.getInstance(project)
        val document = documentManager.getDocument(ruleFile) ?: error("Expected rule document")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(testData("archrules/trailingModifiers.java"))
            documentManager.commitDocument(document)
        }
        val modified = warningsByRule()

        assertEquals(
            mapOf(
                "service_suffix" to listOf("OrderHandler", "OrderPort"),
                "service_types" to listOf("OrderPort"),
                "service_methods" to listOf("handle"),
                "no_system_out" to listOf("out"),
                "service_dependencies" to listOf("import com.example.infrastructure.OrderRepository;"),
            ),
            baseline.mapValues { (_, warnings) -> warnings.map { it.text } },
        )
        assertEquals(baseline.mapValues { (_, warnings) -> warnings.map { it.range } }, modified.mapValues { (_, warnings) -> warnings.map { it.range } })
        assertTrue(baseline.values.flatten().none { it.reasonLine != null })
        assertEquals(
            mapOf(
                "service_suffix" to reasonLine("Service layer naming convention, see ADR-7"),
                "service_types" to reasonLine("see ADR-7"),
                "service_methods" to null,
                "no_system_out" to reasonLine("Use the logger."),
                "service_dependencies" to reasonLine("Adapters live outside services."),
            ),
            modified.mapValues { (_, warnings) -> warnings.map { it.reasonLine }.distinct().single() },
        )

        val metadataOnly = project.service<ArchRuleProjectService>().discoveries()
            .single { it.ruleName == "modifier_followed_by_condition" }
        assertNull(metadataOnly.liveRule)
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.UnsupportedOrAmbiguousRuleChain),
            metadataOnly.descriptor.supportStatus,
        )
    }

    private data class RuleWarning(
        val range: IntRange,
        val text: String,
        val reasonLine: String?,
    )

    private fun warningsByRule(): Map<String, List<RuleWarning>> {
        val messagePrefix = ArchUnitLensBundle.message("inspection.problem.message", "")
        val reasonPrefix = ArchUnitLensBundle.message("inspection.problem.reason", "")
        return myFixture.doHighlighting()
            .filter { it.description?.startsWith(messagePrefix) == true }
            .sortedBy(HighlightInfo::getStartOffset)
            .groupBy(
                { it.description.orEmpty().lineSequence().first().removePrefix(messagePrefix) },
                { highlight ->
                    RuleWarning(
                        range = highlight.startOffset until highlight.endOffset,
                        text = myFixture.file.text.substring(highlight.startOffset, highlight.endOffset),
                        reasonLine = highlight.description.orEmpty().lineSequence().firstOrNull { it.startsWith(reasonPrefix) },
                    )
                },
            )
    }

    private fun reasonLine(reason: String): String = ArchUnitLensBundle.message("inspection.problem.reason", reason)

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()
}
