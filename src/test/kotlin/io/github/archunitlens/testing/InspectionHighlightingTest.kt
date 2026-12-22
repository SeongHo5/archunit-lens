package io.github.archunitlens.testing

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.inspections.ArchUnitLensInspection
import io.github.archunitlens.inspections.archUnitLensWarnings
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations

/** The check that a fixture compiles, which every inspection test makes through [checkedHighlighting]. */
class InspectionHighlightingTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        myFixture.addFileToProject(
            "com/example/rules/ArchitectureRules.java",
            """
                package com.example.rules;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule services = classes().should().haveSimpleNameEndingWith("Service");
                }
            """.trimIndent(),
        )
    }

    fun testReturnsTheWarningsOfAFileThatCompiles() {
        configure("class Order { Order next; }")

        assertEquals(listOf("Order"), myFixture.checkedHighlighting().archUnitLensWarnings().map { it.text })
    }

    fun testFailsForAnUnresolvedSymbolAndForASyntaxError() {
        configure("class Order { Mising next; }")
        assertTrue(failure(null).contains("line 2: Cannot resolve symbol 'Mising' at 'Mising'"))

        configure("class Order { Order next }")
        assertTrue(failure(null).contains("Order.java has errors"))
    }

    fun testExpectedErrorsCoverOnlyTheCodeTheyName() {
        configure("class Order { Missing next; MissingToo other; }")

        val failure = failure(ExpectedErrors("a type that does not resolve", "Missing"))
        assertTrue(failure, failure.contains("'MissingToo'"))
        assertFalse(failure, failure.contains("'Missing'"))
        assertEquals(
            listOf("Order"),
            myFixture.checkedHighlighting(ExpectedErrors("types that do not resolve", "Missing", "MissingToo")).archUnitLensWarnings().map { it.text },
        )
    }

    fun testFailsForExpectedCodeWithoutAnError() {
        configure("class Order { Order next; }")

        val failure = failure(ExpectedErrors("a type that does not resolve", "next"))
        assertTrue(failure, failure.contains("Order.java has no error at [next]"))
        assertTrue(failure, failure.contains("a type that does not resolve"))
    }

    fun testMarkupFailsForAWarningOrAnErrorThatIsNotMarked() {
        configure("class OrderService {}")
        myFixture.checkHighlightingMarkup()

        listOf("class Order {}" to "ArchUnit rule", "class OrderService { Mising next; }" to "Cannot resolve symbol").forEach { (declaration, highlight) ->
            configure(declaration)
            val failure = runCatching { myFixture.checkHighlightingMarkup() }.exceptionOrNull().toString()
            assertTrue(failure, failure.contains(highlight))
        }
    }

    private fun configure(declaration: String) {
        myFixture.configureByText("Order.java", "package com.example;\n$declaration")
    }

    private fun failure(expected: ExpectedErrors?): String {
        val failure = runCatching { myFixture.checkedHighlighting(expected) }.exceptionOrNull()
        return checkNotNull(failure as? AssertionError) { "Expected a failure, got $failure" }.message.orEmpty()
    }
}
