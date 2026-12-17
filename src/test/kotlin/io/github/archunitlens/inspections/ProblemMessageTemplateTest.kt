package io.github.archunitlens.inspections

import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.LocalQuickFix
import com.intellij.codeInspection.ProblemDescriptor
import com.intellij.codeInspection.ProblemDescriptorUtil
import com.intellij.codeInspection.ProblemHighlightType
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiRecursiveElementVisitor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.xml.util.XmlStringUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.evaluator.ClassConditionViolation
import io.github.archunitlens.rules.evaluator.MemberConditionViolation
import io.github.archunitlens.rules.suffixConventionRule
import io.github.archunitlens.unresolvedSourcePointer
import java.nio.file.Path

/**
 * Pins that user-written text in a warning (rule name, reason, patterns, type names) is displayed verbatim even when
 * it contains the platform's description template markers, such as `#ref` and `#loc`.
 */
class ProblemMessageTemplateTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    fun testTextWithoutRendererMarkersStaysByteIdentical() {
        val markerFree = listOf(
            "don't",
            "\"q\"",
            "a & b",
            "List<T>",
            "C#",
            "ADR #12",
            "see adr.md#section",
            "Controllers mustn't call repositories, see ADR #12",
            "a <b> c &nbsp; #tree #treee <html",
        )
        markerFree.forEach { text -> assertEquals(text, literalProblemDescriptionTemplate(text)) }

        // Positive control: the same function does rewrite text that contains a marker.
        assertFalse(literalProblemDescriptionTemplate("ADR #ref").contains("#ref"))
    }

    fun testPlatformRendersEscapedTextVerbatim() {
        val element = highlightedElement()
        val texts = listOf(
            "see adr.md#references and #loc",
            "#ref",
            "#loc at the start, #loc  twice, and at the end #loc",
            "#end, #treeend, #treeend#treeend, #tree#treeend, #tree#endend, #treeen, and ##ref ###loc",
            "#",
            "trailing #",
            "<code>tag</code> <xml-code>&lt;a&gt;</xml-code> &amp; &lt; &gt; &#39; &quot; &#35; ' \"",
            "&#ref &<code> &&amp; <</code>",
            "text <html>not wrapped</html>",
            "Controllers mustn't call repositories, see ADR #12",
            "plain text",
        )

        texts.forEach { text ->
            val descriptor = descriptor(element, literalProblemDescriptionTemplate(text))
            assertEquals(text, ProblemDescriptorUtil.renderDescriptionMessage(descriptor, element))
            assertEquals(
                text,
                ProblemDescriptorUtil.renderDescriptionMessage(descriptor, element, ProblemDescriptorUtil.TRIM_AT_TREE_END),
            )
        }

        // The editor keeps a leading <html> tag; the inspection results tree strips tags from text that decodes to
        // an <html> wrapper, which problemMessage() never produces because it starts with the bundle rule line.
        val wrapped = "<HTML>wrapped</html>"
        assertEquals(
            wrapped,
            ProblemDescriptorUtil.renderDescriptionMessage(descriptor(element, literalProblemDescriptionTemplate(wrapped)), element),
        )
    }

    fun testViolationMessageKeepsMarkersInRuleNameReasonAndPattern() {
        val element = highlightedElement()
        val rule = suffixConventionRule(
            id = RuleId(null, RuleMemberKind.FIELD, "rule#ref"),
            packagePattern = "..p..",
            suffix = "Suffix#loc",
            sourcePointer = unresolvedSourcePointer(),
            reason = "see adr.md#references and #loc",
        )
        val cases = listOf(
            ArchUnitViolation.ClassConvention(rule, ClassConditionViolation.MissingSuffix("Suffix#loc")) to
                ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Suffix#loc"),
            ArchUnitViolation.MemberConvention(rule, MemberConditionViolation.ForbiddenNamePattern("value(#ref)?")) to
                ArchUnitLensBundle.message("inspection.problem.member.forbiddenNamePattern", "value(#ref)?"),
        )

        cases.forEach { (violation, detail) ->
            val descriptor = descriptor(element, violation.problemMessage())
            assertEquals(
                message(
                    "rule#ref",
                    // The suffix of the requirement is user text as well.
                    ruleRequirement("classes", "resideInPackages(..p..)", "haveSimpleNameEndingWith(Suffix#loc)"),
                    detail,
                    ArchUnitLensBundle.message("inspection.problem.reason", "see adr.md#references and #loc"),
                ),
                ProblemDescriptorUtil.renderDescriptionMessage(descriptor, element),
            )
        }
    }

    fun testEditorWarningsShowReasonAndPatternVerbatim() {
        myFixture.addFileToProject(
            "src/test/java/com/example/ArchitectureRules.java",
            testData("archrules/templateMarkersInUserText.java"),
        )
        myFixture.configureByText(
            "Unresolved.java",
            """
                package com.example.service;

                class Unresolved {
                    private String value;
                }
            """.trimIndent(),
        )
        val expectedByHighlightedText = mapOf(
            "Unresolved" to ruleFileMessage(
                "services_end_with_service",
                ruleRequirement("classes", "resideInPackages(..service..)", "haveSimpleNameEndingWith(Service)"),
                ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Service"),
                ArchUnitLensBundle.message("inspection.problem.reason", "see adr.md#references and #loc"),
            ),
            "value" to ruleFileMessage(
                "no_fields_match_marker_pattern",
                ArchUnitLensBundle.message(
                    "inspection.problem.requirement.none",
                    ArchUnitLensBundle.message("inspection.problem.requirement.subject.fields"),
                    "haveNameMatching(value(#ref)?)",
                ),
                ArchUnitLensBundle.message("inspection.problem.member.forbiddenCondition", "haveNameMatching(value(#ref)?)"),
            ),
        )

        val highlights = archUnitHighlights()
        assertEquals(
            highlights.map { "${highlightedText(it)}: ${it.description}" }.toString(),
            expectedByHighlightedText,
            highlights.associate { highlightedText(it) to it.description },
        )
        highlights.forEach { highlight ->
            val tooltip = highlight.toolTip.orEmpty()
            // The tooltip is HTML: the platform wraps the description escaped by XmlStringUtil.escapeString.
            val expected = XmlStringUtil.escapeString(expectedByHighlightedText.getValue(highlightedText(highlight)))
            assertTrue("Tooltip misses '$expected': $tooltip", tooltip.contains(expected))
        }

        val holder = ProblemsHolder(InspectionManager.getInstance(project), myFixture.file, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, false)
        myFixture.file.accept(
            object : PsiRecursiveElementVisitor() {
                override fun visitElement(element: PsiElement) {
                    element.accept(visitor)
                    super.visitElement(element)
                }
            },
        )
        assertEquals(
            expectedByHighlightedText.values.toSet(),
            holder.results.map { ProblemDescriptorUtil.renderDescriptionMessage(it, it.psiElement) }.toSet(),
        )
    }

    private fun descriptor(element: PsiElement, template: String): ProblemDescriptor = InspectionManager.getInstance(project)
        .createProblemDescriptor(element, template, null as LocalQuickFix?, ProblemHighlightType.GENERIC_ERROR_OR_WARNING, true)

    private fun highlightedElement(): PsiElement {
        val file = myFixture.configureByText("Unresolved.java", "package com.example; class Unresolved {}") as PsiJavaFile
        return file.classes.single().nameIdentifier!!
    }

    private fun archUnitHighlights(): List<HighlightInfo> = myFixture.doHighlighting().archUnitLensWarnings()

    private fun highlightedText(highlight: HighlightInfo): String = myFixture.file.text.substring(highlight.startOffset, highlight.endOffset)

    /** [message] of a rule declared in the `ArchitectureRules` fixture class. */
    private fun ruleFileMessage(ruleName: String, requirement: String, vararg lines: String): String = message("ArchitectureRules.$ruleName", requirement, *lines)

    /** A warning of the rule [ruleName] that requires [requirement]: the line of the rule, then [lines]. */
    private fun message(ruleName: String, requirement: String, vararg lines: String): String = listOf(
        ArchUnitLensBundle.message("inspection.problem.rule", ruleName, requirement),
        *lines,
    ).joinToString(separator = "\n")

    /** The requirement of a positive rule of [subject] that selects with [predicate] and requires [condition]. */
    private fun ruleRequirement(subject: String, predicate: String, condition: String): String = ArchUnitLensBundle.message(
        "inspection.problem.requirement.selected",
        ArchUnitLensBundle.message("inspection.problem.requirement.subject.$subject"),
        predicate,
        condition,
    )

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()
}
