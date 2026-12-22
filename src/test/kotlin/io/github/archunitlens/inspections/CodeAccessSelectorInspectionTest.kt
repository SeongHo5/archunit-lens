package io.github.archunitlens.inspections

import com.intellij.openapi.util.TextRange
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.checkedHighlighting
import java.nio.file.Path

/**
 * Issue #160: a code access rule with a `that()` selector warns only for accesses in the code of a class that the
 * selector selects. The selector is evaluated on the class whose own code holds the access, as ArchUnit does: a nested,
 * local, or anonymous class is a class of its own, so it does not share the annotations of the class around it.
 *
 * Every access line of the fixtures ends with a comment that names it; a warning is identified by its rule and that name.
 */
class CodeAccessSelectorInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        listOf("Base", "Aggregate", "Holder").forEach { name ->
            myFixture.addFileToProject("src/main/java/com/example/acc/$name.java", testData("$name.java"))
        }
        myFixture.addFileToProject("src/test/java/com/example/ArchitectureRules.java", testData("ArchitectureRules.java"))
    }

    /**
     * The rule of the issue warns in a class of `..domain..` and not for the same accesses in another package. The rule
     * whose selector mixes in an unsupported leaf stays silent next to the same rule with a supported selector.
     */
    fun testPackageSelectorWarnsInSelectedPackageOnly() {
        configure("DomainService.java")
        assertEquals(
            listOf(
                "domain_must_not_call_sm" to "domain-call",
                "domain_must_not_construct_base" to "domain-construct",
            ),
            warnings(),
        )

        configure("WebController.java")
        assertEquals(emptyList<Pair<String, String>>(), warnings())
    }

    /**
     * As in ArchUnit, the annotation selects the annotated class and its lambdas, and the arguments of an anonymous class
     * creation, which javac evaluates in the code around the anonymous class; it does not select the anonymous, local,
     * and nested classes inside the annotated class, which are not annotated themselves.
     */
    fun testAnnotationSelectorIsEvaluatedOnTheInnermostClassOfTheAccess() {
        configure("AggregateRoot.java")

        assertEquals(
            listOf(
                "aggregates_must_not_call_sm" to "own-code",
                "aggregates_must_not_call_sm" to "lambda",
                "aggregates_must_not_call_sm" to "anonymous-argument",
                "aggregates_must_not_call_sm" to "annotated-nested",
            ),
            warnings(),
        )
    }

    /**
     * An `andShould()` rule is decided over the own code of each class: the annotated class holds both accesses, while the
     * anonymous class inside it, which ArchUnit does not select either, and the class without the annotation stay silent.
     */
    fun testAggregateRuleIsEvaluatedOnTheClassWhoseOwnCodeHoldsTheAccesses() {
        configure("AggregateCounter.java")

        assertEquals(
            listOf(
                "aggregates_must_not_read_counter_and_construct_base" to "aggregate-read",
                "aggregates_must_not_read_counter_and_construct_base" to "aggregate-construct",
            ),
            warnings(),
        )
    }

    /**
     * A selector that cannot be decided for a class, such as a pattern on the number in the binary name of a local class,
     * selects nothing there. One that every number matches selects the class.
     */
    fun testUnknownSelectorResultProducesNoWarning() {
        configure("Worker.java")

        assertEquals(
            listOf("workers_must_not_call_sm" to "top-level-worker", "workers_must_not_call_sm" to "local-worker"),
            warnings(),
        )
    }

    private fun configure(name: String) {
        myFixture.configureByText(name, testData(name))
    }

    /** The warnings in source order, each as its rule and the name in the comment at the end of its line. */
    private fun warnings(): List<Pair<String, String>> {
        val document = myFixture.editor.document
        return myFixture.checkedHighlighting()
            .archUnitLensWarningsByRule()
            .sortedBy { (_, info) -> info.startOffset }
            .map { (rule, info) ->
                val line = document.getLineNumber(info.startOffset)
                val lineText = document.getText(TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line)))
                rule to lineText.substringAfter("// ", missingDelimiterValue = "?").trim()
            }
    }

    private fun testData(name: String): String = Path.of("src/test/testData/codeAccess/selectors", name).toFile().readText()
}
