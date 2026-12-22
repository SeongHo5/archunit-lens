package io.github.archunitlens.inspections

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.checkHighlightingMarkup
import io.github.archunitlens.testing.checkedHighlighting

class ClassRuleTypeParameterInspectionTest : BasePlatformTestCase() {
    override fun getTestDataPath(): String = "src/test/testData/javaSources/classRuleTypeParameters"

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addJdkStubs("java.lang.Comparable", "java.lang.Number")
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    fun testSuffixRuleIgnoresClassMethodAndBoundedTypeParameters() {
        addRule("haveSimpleNameEndingWith(\"Service\")")
        myFixture.addFileToProject("com/example/svc/Foo.java", "package com.example.svc; public class Foo {}")

        myFixture.configureByFile("Order.java")

        myFixture.checkHighlightingMarkup()
    }

    fun testSuffixRuleStillAcceptsCompliantGenericClass() {
        addRule("haveSimpleNameEndingWith(\"Service\")")

        myFixture.configureByText(
            "OrderService.java",
            """
                package com.example.svc;

                public class OrderService<T extends Number> {
                    <U> void m() {}
                }
            """.trimIndent(),
        )

        assertEquals(emptyList<String>(), warningTargets())
    }

    fun testAnnotationRuleIgnoresClassMethodAndBoundedTypeParameters() {
        addRule("beAnnotatedWith(com.example.Marker.class)")
        myFixture.addFileToProject(
            "src/main/java/com/example/Marker.java",
            "package com.example; public @interface Marker {}",
        )

        myFixture.configureByText(
            "Order.java",
            """
                package com.example.svc;

                public class Order<T, B extends Number> {
                    <U extends Comparable<U>> void m() {}
                }
            """.trimIndent(),
        )

        assertEquals(listOf("Order"), warningTargets())
    }

    private fun addRule(condition: String) {
        myFixture.addFileToProject(
            "src/test/java/com/example/ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest
                    static final ArchRule svc_rule =
                            classes().that().resideInAPackage("..svc..")
                                    .should().$condition;
                }
            """.trimIndent(),
        )
    }

    private fun warningTargets(): List<String> = myFixture.checkedHighlighting()
        .archUnitLensWarnings()
        .map { myFixture.file.text.substring(it.startOffset, it.endOffset) }
}
