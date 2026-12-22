package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMethod
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.rules.MemberConditionExpr
import io.github.archunitlens.rules.MemberConventionRule
import io.github.archunitlens.rules.MemberPredicateExpr
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.unresolvedSourcePointer

/**
 * `@Marker` does not resolve but may be `com.example.Marker`, so whether a method is annotated with it is unknown. A
 * definite side of `andShould`/`orShould` still decides the rule when it alone decides the combination.
 */
class MemberSubjectEvaluatorTest : BasePlatformTestCase() {
    private val marker = MemberConditionExpr.BeAnnotatedWith("com.example.Marker", metaAnnotated = false, required = true)

    fun testNegativeOrIsViolatedByADefiniteSideNextToAnUnknownOne() {
        val methods = addMethods()
        val rule = rule(MemberConditionExpr.Or(marker, MemberConditionExpr.BeStatic), RulePolarity.NEGATIVE)

        assertTrue(MemberSubjectEvaluator.violations(rule, methods.getValue("unknownStatic")).single() is MemberConditionViolation.ForbiddenCondition)
        assertTrue(MemberSubjectEvaluator.violations(rule, methods.getValue("plainStatic")).single() is MemberConditionViolation.ForbiddenCondition)
        assertEquals(emptyList<MemberConditionViolation>(), MemberSubjectEvaluator.violations(rule, methods.getValue("unknownInstance")))
    }

    fun testNegativeAndStaysSilentWhenOneSideIsUnknown() {
        val methods = addMethods()
        val rule = rule(MemberConditionExpr.And(marker, MemberConditionExpr.BeStatic), RulePolarity.NEGATIVE)
        val plain = rule(MemberConditionExpr.And(MemberConditionExpr.BeStatic, MemberConditionExpr.BeStatic), RulePolarity.NEGATIVE)

        assertEquals(emptyList<MemberConditionViolation>(), MemberSubjectEvaluator.violations(rule, methods.getValue("unknownStatic")))
        assertEquals(emptyList<MemberConditionViolation>(), MemberSubjectEvaluator.violations(rule, methods.getValue("unknownInstance")))
        assertTrue(MemberSubjectEvaluator.violations(plain, methods.getValue("unknownStatic")).single() is MemberConditionViolation.ForbiddenCondition)
    }

    fun testPositiveAndReportsTheDefinitelyViolatedSideNextToAnUnknownOne() {
        val methods = addMethods()
        val rule = rule(MemberConditionExpr.And(marker, MemberConditionExpr.BeStatic), RulePolarity.POSITIVE)

        assertEquals(listOf(MemberConditionViolation.MustBeStatic), MemberSubjectEvaluator.violations(rule, methods.getValue("unknownInstance")))
        assertEquals(emptyList<MemberConditionViolation>(), MemberSubjectEvaluator.violations(rule, methods.getValue("unknownStatic")))
    }

    /** One violation for the whole `orShould()` condition: either side would satisfy it, so neither is required on its own. */
    fun testPositiveOrIsViolatedOnceOnlyWhenBothSidesAreDefinitelyViolated() {
        val methods = addMethods()
        val undecided = rule(MemberConditionExpr.Or(marker, MemberConditionExpr.BeStatic), RulePolarity.POSITIVE)
        val decided = MemberConditionExpr.Or(MemberConditionExpr.BeStatic, MemberConditionExpr.HaveModifier("public", required = true))
        val nested = MemberConditionExpr.And(decided, MemberConditionExpr.HaveName("id", required = true))

        assertEquals(emptyList<MemberConditionViolation>(), MemberSubjectEvaluator.violations(undecided, methods.getValue("unknownInstance")))
        assertEquals(emptyList<MemberConditionViolation>(), MemberSubjectEvaluator.violations(undecided, methods.getValue("unknownStatic")))
        assertEquals(
            listOf(MemberConditionViolation.UnmetAlternatives(decided)),
            MemberSubjectEvaluator.violations(rule(decided, RulePolarity.POSITIVE), methods.getValue("unknownInstance")),
        )
        assertEquals(
            listOf(MemberConditionViolation.UnmetAlternatives(decided), MemberConditionViolation.RequiredName("id")),
            MemberSubjectEvaluator.violations(rule(nested, RulePolarity.POSITIVE), methods.getValue("unknownInstance")),
        )
    }

    /** ArchUnit counts a static initializer as a code unit, but neither as a member nor as a method. */
    fun testEachSubjectIncludesTheMembersThatArchUnitCollectsForIt() {
        val aClass = (
            myFixture.addFileToProject(
                "com/example/api/Loader.java",
                "package com.example.api; class Loader { int field; Loader(int field) {} static { new Loader(1); } void method() {} }",
            ) as PsiJavaFile
            ).classes.single()
        val initializer = ImplicitMembers.of(aClass).single().member
        val members = mapOf(
            "field" to aClass.fields.single(),
            "constructor" to aClass.constructors.single(),
            "method" to aClass.methods.single { !it.isConstructor },
            "static initializer" to initializer,
        )
        assertEquals(
            mapOf(
                MemberSubjectKind.Members to setOf("field", "constructor", "method"),
                MemberSubjectKind.Fields to setOf("field"),
                MemberSubjectKind.CodeUnits to setOf("constructor", "method", "static initializer"),
                MemberSubjectKind.Methods to setOf("method"),
                MemberSubjectKind.Constructors to setOf("constructor"),
            ),
            SUBJECTS.associateWith { subject -> members.filterValues(subject::includes).keys },
        )
    }

    /** A constructor and a static initializer return `void`, so they never return the class that a rule names. */
    fun testConstructorsAndStaticInitializersReturnNoClass() {
        myFixture.addFileToProject("com/example/api/Result.java", "package com.example.api; public class Result {}")
        val aClass = (
            myFixture.addFileToProject(
                "com/example/api/Loader.java",
                "package com.example.api; class Loader { Loader(int field) {} static { new Loader(1); } Result method() { return null; } }",
            ) as PsiJavaFile
            ).classes.single()
        val codeUnits = aClass.methods.toList() + ImplicitMembers.of(aClass).single().member
        val violated = { polarity: RulePolarity ->
            val rule = rule(MemberConditionExpr.HaveRawReturnType("com.example.api.Result"), polarity, MemberSubjectKind.CodeUnits)
            codeUnits.filter { MemberSubjectEvaluator.violations(rule, it).isNotEmpty() }.map { it.name }
        }
        assertEquals(listOf("Loader", STATIC_INITIALIZER_NAME), violated(RulePolarity.POSITIVE))
        assertEquals(listOf("method"), violated(RulePolarity.NEGATIVE))
    }

    /**
     * javac below bytecode target 11 drops `private` from a constructor of a local class, or of a class in one, that a nest
     * mate calls (#325), so `private` and package-private of it are undecided, whether it is explicit or the default one of
     * a `private` class. Its other modifiers are decided, and so is every modifier of a constructor of another class: one
     * that is not local, or a local enum, whose target is newer.
     */
    fun testPrivateConstructorOfALocalClassMayNotStayPrivate() {
        val file = myFixture.addFileToProject(
            "com/example/api/Locals.java",
            """
                package com.example.api;

                class Locals {
                    private Locals() {}
                    private static class Member {}
                    void run() {
                        class Local {
                            private Local() {}
                            private class DefaultStep {}
                            class ExplicitStep { private ExplicitStep() {} }
                            class OpenStep {}
                        }
                        Object anonymous = new Object() { class AnonymousStep { private AnonymousStep() {} } };
                        enum Level { LOW; private Level() {} }
                    }
                }
            """.trimIndent(),
        )
        val constructors = PsiTreeUtil.findChildrenOfType(file, PsiClass::class.java)
            .filterNot { it is PsiAnonymousClass }
            .associate { aClass -> aClass.name to (aClass.constructors.singleOrNull() ?: ImplicitMembers.of(aClass).single().member) }
        fun violated(modifier: String): Map<String?, Boolean?> {
            val rule = rule(MemberConditionExpr.HaveModifier(modifier, required = true), RulePolarity.POSITIVE, MemberSubjectKind.Constructors)
            return constructors.mapValues { (_, constructor) ->
                MemberSubjectEvaluator.conditionViolations(rule, constructor, DeclarationAnnotationCache())?.isNotEmpty()
            }
        }
        val undecided = setOf("Local", "DefaultStep", "ExplicitStep", "AnonymousStep")
        assertEquals(constructors.keys.associateWith { if (it in undecided) null else it == "OpenStep" }, violated("private"))
        assertEquals(constructors.keys.associateWith { if (it in undecided) null else it != "OpenStep" }, violated("package-private"))
        assertEquals(constructors.keys.associateWith { true }, violated("public"))
        assertEquals(setOf("Locals", "Member", "OpenStep", "Level") + undecided, constructors.keys)
    }

    private fun addMethods(): Map<String, PsiMethod> {
        val file = myFixture.addFileToProject(
            "com/example/api/Api.java",
            """
                package com.example.api;

                class Api {
                    @Marker static void unknownStatic() {}
                    @Marker void unknownInstance() {}
                    static void plainStatic() {}
                }
            """.trimIndent(),
        ) as PsiJavaFile
        return file.classes.single().methods.associateBy { it.name }
    }

    private fun rule(
        condition: MemberConditionExpr,
        polarity: RulePolarity,
        subject: MemberSubjectKind = MemberSubjectKind.Methods,
    ) = MemberConventionRule(
        id = RuleId(null, RuleMemberKind.FIELD, "methods"),
        subject = subject,
        predicate = MemberPredicateExpr.All,
        condition = condition,
        polarity = polarity,
        sourcePointer = unresolvedSourcePointer(),
    )

    private companion object {
        val SUBJECTS = listOf(
            MemberSubjectKind.Members,
            MemberSubjectKind.Fields,
            MemberSubjectKind.CodeUnits,
            MemberSubjectKind.Methods,
            MemberSubjectKind.Constructors,
        )
    }
}
