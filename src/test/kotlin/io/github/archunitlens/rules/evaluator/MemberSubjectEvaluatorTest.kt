package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMethod
import com.intellij.psi.util.PsiTreeUtil
import io.github.archunitlens.rules.MemberConditionExpr
import io.github.archunitlens.rules.MemberConventionRule
import io.github.archunitlens.rules.MemberPredicateExpr
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.testing.addTestDataSources
import io.github.archunitlens.testing.testData
import io.github.archunitlens.unresolvedSourcePointer

/**
 * `@Marker` does not resolve but may be `com.example.Marker`, so whether a method is annotated with it is unknown. A
 * definite side of `andShould`/`orShould` still decides the rule when it alone decides the combination.
 */
class MemberSubjectEvaluatorTest : RuleEvaluatorTestCase() {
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
            testData("javaSources/subjectEvaluators/localClassConstructors/Locals.java"),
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

    fun testEvaluatesMethodMetaAnnotationConditionRecursively() {
        myFixture.addTestDataSources("stubs/proxyAnnotations")
        val rule = parseRule<MemberConventionRule>(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest
                    static final ArchRule interface_method_proxy_annotations_are_forbidden =
                            methods().that().areDeclaredInClassesThat().areInterfaces()
                                    .should().notBeMetaAnnotatedWith("com.example.Proxy");
                }
            """.trimIndent(),
        )
        val gateway = addJavaClass(
            "src/test/java/com/example/RemoteGateway.java",
            testData("javaSources/subjectEvaluators/annotatedMethod/RemoteGateway.java"),
        )

        assertEquals(MemberConditionExpr.BeAnnotatedWith("com.example.Proxy", metaAnnotated = true, required = false), rule.condition)
        assertEquals(
            listOf(MemberConditionViolation.ForbiddenMetaAnnotation("com.example.Proxy")),
            MemberSubjectEvaluator.violations(rule, gateway.methods.single()),
        )
        // The convention reporter anchors the warning on each annotation that this fact proves.
        assertMetaAnnotationResults(gateway.methods.single().modifierList.annotations) { annotation ->
            MetaAnnotationFacts.matches(annotation, "com.example.Proxy") == true
        }
    }

    fun testMemberCountDoesNotMultiplyDeclaringClassHierarchyEvaluation() {
        myFixture.addFileToProject(
            "src/test/java/com/example/QueryModel.java",
            "package com.example; public interface QueryModel {}",
        )
        val rule = parseRule<MemberConventionRule>(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule no_query_methods = noMethods().that()
                            .areDeclaredInClassesThat().implement(com.example.QueryModel.class)
                            .should().bePublic();
                }
            """.trimIndent(),
        )
        val candidate = addJavaClass("src/test/java/com/example/Query.java", testData("javaSources/subjectEvaluators/memberCount/Query.java"))
        var hierarchyEvaluationCount = 0
        val cache = ClassPredicateEvaluationCache { aClass, packageName, predicate ->
            hierarchyEvaluationCount += 1
            ClassSubjectEvaluator.matchesPredicate(aClass, packageName, predicate)
        }

        val matches = candidate.methods.map {
            it.name to MemberSubjectEvaluator.matches(rule, it, "com.example", cache::evaluate)
        }
        assertTrue("rule=$rule matches=$matches", matches.all { it.second })
        assertEquals(1, hierarchyEvaluationCount)
    }

    private fun addMethods(): Map<String, PsiMethod> {
        val file = myFixture.addFileToProject("com/example/api/Api.java", testData("javaSources/subjectEvaluators/joinedMemberConditions/Api.java")) as PsiJavaFile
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
