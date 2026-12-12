package io.github.archunitlens.rules

import com.intellij.psi.PsiField
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiLocalVariable
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class RawCallExtractorTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addFileToProject(
            "src/test/java/java/lang/String.java",
            "package java.lang; public final class String {}",
        )
        myFixture.addFileToProject(
            "src/test/java/java/lang/Object.java",
            "package java.lang; public class Object {}",
        )
    }

    fun testExtractsCallsInSourceOrderWithLiteralArguments() {
        val calls = extractCalls(
            """
                import com.example.QueryMapper;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    Object rule = classes()
                            .that()
                            .haveSimpleNameEndingWith("QueryMapper")
                            .should()
                            .beAssignableTo(QueryMapper.class)
                            .because("Query mappers expose query mapping only.");
                }
            """.trimIndent(),
        )

        assertEquals(
            listOf("classes", "that", "haveSimpleNameEndingWith", "should", "beAssignableTo", "because"),
            calls.map { it.name },
        )
        assertEquals(listOf("QueryMapper"), calls[2].stringArgs)
        assertEquals(listOf("QueryMapper"), calls[4].classLiteralArgs)
        assertEquals(listOf("Query mappers expose query mapping only."), calls[5].stringArgs)
    }

    fun testExtractsNestedMemberPredicateCallsInOrder() {
        val calls = extractCalls(
            """
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

                class ArchitectureRules {
                    Object rule = methods()
                            .that()
                            .areDeclaredInClassesThat()
                            .areInterfaces()
                            .should()
                            .notBeMetaAnnotatedWith("com.example.Proxy");
                }
            """.trimIndent(),
        )

        assertEquals(
            listOf("methods", "that", "areDeclaredInClassesThat", "areInterfaces", "should", "notBeMetaAnnotatedWith"),
            calls.map { it.name },
        )
        assertEquals(listOf("com.example.Proxy"), calls.last().stringArgs)
    }

    fun testPreservesOrderedDynamicArgumentsWithoutFlatteningNestedCalls() {
        val calls = extractCalls(
            """
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    String packagePattern = "..service..";
                    Object rule = classes()
                            .that()
                            .resideInAnyPackage("..api..", packagePattern, helperPackage())
                            .should()
                            .beAnnotatedWith(annotationType());
                }
            """.trimIndent(),
        )

        assertEquals(
            listOf("classes", "that", "resideInAnyPackage", "should", "beAnnotatedWith"),
            calls.map { it.name },
        )
        assertEquals(3, calls[2].arguments.size)
        assertEquals(RawArgument.StringLiteral(0, "..api.."), calls[2].arguments[0])
        assertEquals(RawArgument.Reference(1, "packagePattern"), calls[2].arguments[1])
        assertEquals(RawArgument.NestedCall(2, "helperPackage"), calls[2].arguments[2])
        assertEquals(listOf(RawArgument.NestedCall(0, "annotationType")), calls[4].arguments)
    }

    fun testClassifiesLambdaAndCustomConditionWithoutWalkingTheirBodies() {
        val calls = extractCalls(
            """
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    Object rule = classes().should(item -> item.getName().endsWith("Service"));
                }
            """.trimIndent(),
        )

        assertEquals(listOf("classes", "should"), calls.map { it.name })
        assertEquals(listOf(RawArgument.Lambda(0)), calls.last().arguments)
    }

    fun testResolvesOrderedPrimitiveAndArrayClassLiterals() {
        val calls = extractCalls(
            """
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    Object rule = noClasses().should().callMethod(
                            java.lang.String.class,
                            "valueOf",
                            long.class,
                            java.lang.Object[].class);
                }
            """.trimIndent(),
        )

        assertEquals(
            listOf("java.lang.String", "long", "java.lang.Object[]"),
            calls.last().arguments.filterIsInstance<RawArgument.ClassLiteral>().map { it.resolvedQualifiedName },
        )
    }

    fun testResolvesNestedClassLiteralsToBinaryNamesAndLocalClassesToNull() {
        myFixture.addFileToProject(
            "com/example/shared/Outer.java",
            "package com.example.shared; public class Outer { public static class Nested {} }",
        )
        val calls = extractCalls(
            """
                import com.example.shared.Outer;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    Object rule = noClasses().should().callMethod(Outer.class, "m", Outer.Nested.class, Outer.Nested[].class);
                }
            """.trimIndent(),
        )
        assertEquals(
            listOf("com.example.shared.Outer", "com.example.shared.Outer\$Nested", "com.example.shared.Outer\$Nested[]"),
            calls.last().arguments.filterIsInstance<RawArgument.ClassLiteral>().map { it.resolvedQualifiedName },
        )

        val file = myFixture.configureByText(
            "LocalRules.java",
            """
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class LocalRules {
                    void define() {
                        class Local {}
                        Object rule = noClasses().should().callMethod(Local.class, "m");
                    }
                }
            """.trimIndent(),
        )
        val initializer = PsiTreeUtil.findChildrenOfType(file, PsiLocalVariable::class.java).single { it.name == "rule" }.initializer
        val localLiteral = RawCallExtractor.callsWithSource(checkNotNull(initializer)).map { it.first }.last().arguments.first() as RawArgument.ClassLiteral
        assertEquals("Local", localLiteral.canonicalName)
        assertNull(localLiteral.resolvedQualifiedName)
    }

    private fun extractCalls(code: String): List<RawCall> {
        val file = myFixture.configureByText("ArchitectureRules.java", code)
        return RawCallExtractor.callsWithSource(file.assignmentInitializer()).map { it.first }
    }

    private fun PsiFile.assignmentInitializer() = PsiTreeUtil.findChildrenOfType(this, PsiField::class.java)
        .firstOrNull { it.name == "rule" }
        ?.initializer
        ?: error("Expected field initializer")
}
