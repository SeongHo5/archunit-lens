package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiField
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.rules.MemberConditionExpr
import io.github.archunitlens.rules.MemberConventionRule
import io.github.archunitlens.rules.MemberPredicateExpr
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.unresolvedSourcePointer
import java.nio.file.Path

/**
 * Each member predicate of #166 selects a member that has its fact and leaves out one that has not, with both values of
 * `required`. A fact that the declaration does not determine (an unresolved type or annotation, or the parameters that
 * javac adds to the constructor of an inner class or an enum) is undecided: [MemberSubjectEvaluator.selection] keeps it
 * `null`, and [MemberSubjectEvaluator.matches] selects nothing.
 */
class MemberSelectorEvaluatorTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    /** The unresolved `@Missing` is not `@Marker`, but it may carry `@Marker`. */
    fun testAnnotationSelectors() {
        assertSelections(
            MemberPredicateExpr.IsAnnotatedWith(MARKER, metaAnnotated = false) to mapOf("getName" to true, "reset" to false, "unresolved" to false),
            MemberPredicateExpr.IsAnnotatedWith(MARKER, metaAnnotated = false, required = false) to
                mapOf("reset" to true, "unresolved" to true, "getName" to false),
            MemberPredicateExpr.IsAnnotatedWith(MARKER, metaAnnotated = true, required = false) to
                mapOf("reset" to true, "first" to false, "getName" to false, "unresolved" to null),
        )
    }

    fun testVisibilitySelectorsWithImplicitMembers() {
        assertSelections(
            MemberPredicateExpr.HaveModifier("public", required = true) to mapOf("getName" to true, "Members()" to true, "values()" to true, "reset" to false),
            MemberPredicateExpr.HaveModifier("public", required = false) to mapOf("reset" to true, "getName" to false),
            MemberPredicateExpr.HaveModifier("protected", required = true) to mapOf("count" to true, "NAME" to false),
            MemberPredicateExpr.HaveModifier("protected", required = false) to mapOf("NAME" to true, "count" to false),
            MemberPredicateExpr.HaveModifier("package-private", required = true) to
                mapOf("reset" to true, "Members(int, String[])" to true, "getName" to false, "Mode()" to false),
            MemberPredicateExpr.HaveModifier("package-private", required = false) to mapOf("getName" to true, "reset" to false),
            MemberPredicateExpr.HaveModifier("private", required = true) to mapOf("other" to true, "Mode()" to true, "count" to false),
            MemberPredicateExpr.HaveModifier("private", required = false) to mapOf("count" to true, "other" to false),
        )
    }

    fun testStaticAndFinalSelectors() {
        assertSelections(
            MemberPredicateExpr.HaveModifier("static", required = true) to mapOf("NAME" to true, "valueOf(String)" to true, "count" to false),
            MemberPredicateExpr.HaveModifier("static", required = false) to mapOf("count" to true, "NAME" to false),
            MemberPredicateExpr.HaveModifier("final", required = true) to mapOf("NAME" to true, "count(int, long...)" to true, "reset" to false),
            MemberPredicateExpr.HaveModifier("final", required = false) to mapOf("reset" to true, "NAME" to false),
        )
    }

    /** ArchUnit names every constructor `<init>`. */
    fun testNameSelectors() {
        assertSelections(
            MemberPredicateExpr.HaveName("count", required = true) to mapOf("count" to true, "count(int, long...)" to true, "reset" to false),
            MemberPredicateExpr.HaveName("<init>", required = true) to mapOf("Members()" to true, "Mode()" to true, "reset" to false),
            MemberPredicateExpr.HaveName("count", required = false) to mapOf("reset" to true, "count" to false),
            MemberPredicateExpr.HaveNameMatching("get.*", required = true) to mapOf("getName" to true, "reset" to false),
            MemberPredicateExpr.HaveNameMatching("get.*", required = false) to mapOf("reset" to true, "getName" to false),
            MemberPredicateExpr.HaveNameMatching("<init>", required = true) to mapOf("Members()" to true, "values()" to false),
            MemberPredicateExpr.HaveNameStartingWith("re", required = true) to mapOf("reset" to true, "getName" to false),
            MemberPredicateExpr.HaveNameStartingWith("re", required = false) to mapOf("getName" to true, "reset" to false),
            MemberPredicateExpr.HaveNameContaining("Nam", required = true) to mapOf("getName" to true, "reset" to false),
            MemberPredicateExpr.HaveNameContaining("Nam", required = false) to mapOf("reset" to true, "getName" to false),
            MemberPredicateExpr.HaveNameEndingWith("set", required = true) to mapOf("reset" to true, "getName" to false),
            MemberPredicateExpr.HaveNameEndingWith("set", required = false) to mapOf("getName" to true, "reset" to false),
        )
    }

    /** A constructor returns `void`; a type variable and an unresolved class are undecided. */
    fun testRawReturnTypeSelectors() {
        assertSelections(
            MemberPredicateExpr.HaveRawReturnType(STRING, required = true) to
                mapOf("getName" to true, "reset" to false, "Members()" to false, "unknownReturn" to null, "first" to null),
            MemberPredicateExpr.HaveRawReturnType(STRING, required = false) to
                mapOf("reset" to true, "Members()" to true, "getName" to false, "unknownReturn" to null),
        )
    }

    /**
     * The raw parameter types are the erasures, with a variable arity parameter as an array. javac adds the outer
     * instance to the constructor of an inner class and the name and ordinal to that of an enum, so those are undecided.
     */
    fun testRawParameterTypesSelectors() {
        assertSelections(
            MemberPredicateExpr.HaveRawParameterTypes(listOf("int", "java.lang.String[]"), required = true) to
                mapOf("Members(int, String[])" to true, "Members()" to false, "count(int, long...)" to false),
            MemberPredicateExpr.HaveRawParameterTypes(listOf("int", "long[]"), required = true) to mapOf("count(int, long...)" to true),
            MemberPredicateExpr.HaveRawParameterTypes(listOf("java.lang.Number", "java.util.List"), required = true) to mapOf("first" to true),
            MemberPredicateExpr.HaveRawParameterTypes(listOf("int"), required = true) to
                mapOf("Nested(int)" to true, "Inner(int)" to null, "Mode()" to null, "unknownReturn" to null, "reset" to false),
            MemberPredicateExpr.HaveRawParameterTypes(listOf("java.lang.String"), required = true) to mapOf("valueOf(String)" to true, "values()" to false),
            MemberPredicateExpr.HaveRawParameterTypes(listOf("int", "java.lang.String[]"), required = false) to
                mapOf("Members()" to true, "Members(int, String[])" to false),
            MemberPredicateExpr.HaveRawParameterTypes(listOf("int"), required = false) to mapOf("reset" to true, "Nested(int)" to false, "Inner(int)" to null),
        )
    }

    fun testRawFieldTypeSelectors() {
        assertSelections(
            MemberPredicateExpr.HaveRawType(STRING, required = true) to mapOf("NAME" to true, "count" to false, "names" to false, "broken" to null),
            MemberPredicateExpr.HaveRawType("java.util.List", required = true) to mapOf("names" to true, "NAME" to false),
            MemberPredicateExpr.HaveRawType(STRING, required = false) to mapOf("count" to true, "NAME" to false, "broken" to null),
        )
    }

    /** A member of a nested class is declared in the nested class, by its binary name. */
    fun testDeclaringClassSelectors() {
        assertSelections(
            MemberPredicateExpr.DeclaredIn(MEMBERS, required = true) to mapOf("reset" to true, "Members()" to true, "Nested(int)" to false),
            MemberPredicateExpr.DeclaredIn("$MEMBERS\$Nested", required = true) to mapOf("Nested(int)" to true, "reset" to false),
            MemberPredicateExpr.DeclaredIn(MEMBERS, required = false) to mapOf("Nested(int)" to true, "reset" to false),
        )
    }

    /** `and()` and `or()` join left to right; an undecided side keeps the combination undecided unless the other one decides it. */
    fun testCombinedSelectors() {
        val static = MemberPredicateExpr.HaveModifier("static", required = true)
        val setter = MemberPredicateExpr.HaveNameMatching("get.*", required = true)
        val metaAnnotated = MemberPredicateExpr.IsAnnotatedWith(MARKER, metaAnnotated = true)
        assertSelections(
            MemberPredicateExpr.And(static, setter) to mapOf("getName" to true, "reset" to false),
            MemberPredicateExpr.Or(MemberPredicateExpr.And(static, setter), MemberPredicateExpr.HaveName("reset", required = true)) to
                mapOf("getName" to true, "reset" to true, "first" to false),
            MemberPredicateExpr.And(metaAnnotated, MemberPredicateExpr.HaveName("unresolved", required = true)) to mapOf("unresolved" to null),
            MemberPredicateExpr.And(metaAnnotated, MemberPredicateExpr.HaveName("reset", required = true)) to mapOf("unresolved" to false),
            MemberPredicateExpr.Or(metaAnnotated, MemberPredicateExpr.HaveName("unresolved", required = true)) to mapOf("unresolved" to true),
            MemberPredicateExpr.Or(metaAnnotated, MemberPredicateExpr.HaveName("reset", required = true)) to mapOf("unresolved" to null),
        )
    }

    private fun assertSelections(vararg cases: Pair<MemberPredicateExpr, Map<String, Boolean?>>) {
        val members = members()
        val failures = cases.flatMap { (predicate, expected) ->
            expected.mapNotNull { (label, selected) ->
                val member = members[label] ?: error("No member $label in ${members.keys}")
                val rule = rule(member, predicate)
                val selection = MemberSubjectEvaluator.selection(rule, member, PACKAGE, ClassSubjectEvaluator::matchesPredicate, DeclarationAnnotationCache())
                val matches = MemberSubjectEvaluator.matches(rule, member, PACKAGE)
                "$predicate on $label: selection $selection, matches $matches, expected $selected".takeIf {
                    selection != selected || matches != (selected == true)
                }
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** The members of `Members`, its nested classes, and `Mode`, by name or, for a constructor or an overload, signature. */
    private fun members(): Map<String, PsiMember> {
        listOf("Marker.java", "Traced.java").forEach { myFixture.addFileToProject("com/example/sel/$it", testData(it)) }
        val mode = (myFixture.addFileToProject("com/example/sel/Mode.java", testData("Mode.java")) as PsiJavaFile).classes.single()
        val members = (myFixture.addFileToProject("com/example/sel/Members.java", testData("Members.java")) as PsiJavaFile).classes.single()
        val declared = (listOf(members) + members.innerClasses).flatMap { aClass ->
            aClass.fields.map { it.name to it } + aClass.methods.map { label(it) to it }
        }
        val implicit = ImplicitMembers.of(mode).map { it.signature to it.member }
        return (declared + implicit).toMap()
    }

    private fun label(method: PsiMethod): String = when {
        method.isConstructor || method.name == "count" -> "${method.name}(${method.parameterList.parameters.joinToString { it.type.presentableText }})"
        else -> method.name
    }

    private fun rule(
        member: PsiMember,
        predicate: MemberPredicateExpr,
    ) = MemberConventionRule(
        id = RuleId(null, RuleMemberKind.FIELD, "selector"),
        subject = when {
            member is PsiField -> MemberSubjectKind.Fields
            (member as PsiMethod).isConstructor -> MemberSubjectKind.Constructors
            else -> MemberSubjectKind.Methods
        },
        predicate = predicate,
        condition = MemberConditionExpr.BePrivate,
        polarity = RulePolarity.POSITIVE,
        sourcePointer = unresolvedSourcePointer(),
    )

    private fun testData(name: String): String = Path.of("src/test/testData/memberSelectors", name).toFile().readText()

    private companion object {
        const val PACKAGE = "com.example.sel"
        const val MEMBERS = "com.example.sel.Members"
        const val MARKER = "com.example.sel.Marker"
        const val STRING = "java.lang.String"
    }
}
