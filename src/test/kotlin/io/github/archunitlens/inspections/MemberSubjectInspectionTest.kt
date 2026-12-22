package io.github.archunitlens.inspections

import com.intellij.codeInsight.intention.IntentionAction
import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.components.service
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiField
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.evaluator.ClassHierarchySession
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.checkedHighlighting
import java.nio.file.Path

/**
 * Warnings of the rules of every member subject, of either polarity (#159). Each test asserts the warnings of whole
 * files, so every member that a rule leaves out is a no-warning assertion next to a member of the same rule that warns.
 */
class MemberSubjectInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        myFixture.addFileToProject("com/example/member/Audited.java", testData("javaSources/memberSubjects/Audited.java"))
        myFixture.addFileToProject("com/example/ArchitectureRules.java", testData("archrules/memberSubjects/subjectRules.java"))
        TARGETS.forEach { (path, name) -> myFixture.addFileToProject(path, testData("javaSources/memberSubjects/$name")) }
        val discoveries = project.service<ArchRuleProjectService>().discoveries()
        assertEquals(discoveries.toString(), 16, discoveries.count { it.liveRule != null })
    }

    /** `methods()...should().bePublic()` and `fields()...should().bePrivate()`, the acceptance examples of #159. */
    fun testAcceptanceExamplesWarnOnTheMembersThatMissTheRequiredModifier() {
        assertEquals(
            listOf("close" to "api_methods_are_public", "reset" to "api_methods_are_public"),
            warnings("com/example/member/api/OrderApi.java"),
        )
        assertEquals(
            listOf("LIMIT" to "domain_fields_are_private", "amount" to "domain_fields_are_private"),
            warnings("com/example/member/domain/Order.java"),
        )
        // An enum constant is a public field.
        assertEquals(listOf("FAST" to "domain_fields_are_private"), warnings("com/example/member/domain/Mode.java"))
    }

    fun testEverySubjectOfEitherPolaritySelectsItsMembersAndJudgesThem() {
        assertEquals(
            listOf(
                "Members()" to "constructors_are_public_or_private",
                "Members(String name)" to "constructors_are_public_or_private",
                "Members(String name)" to "members_are_not_protected",
                "Members(int count)" to "no_constructor_is_public",
                "Members(long count)" to "code_units_are_not_private",
                "count" to "fields_are_final_or_static",
                "open" to "no_field_is_public",
                "open" to "no_member_is_named_open",
                "open()" to "methods_are_static_or_named_run",
                "open()" to "no_member_is_named_open",
                "reset()" to "members_are_not_protected",
                "run()" to "no_method_is_final_and_public",
                "runText()" to "code_units_are_not_private",
                "runText()" to "no_code_unit_returns_String",
                "total" to "members_are_not_protected",
            ),
            warnings("com/example/member/subject/Members.java", withParameters = true),
        )
    }

    /**
     * `codeUnits()` selects the one static initializer of the `static` blocks of a class, and `members()` does not. Both
     * select the constructors that have no declaration. The initializer of a `static` field has no block, so the
     * `<clinit>` that javac writes for it is not evaluated.
     */
    fun testImplicitConstructorsAndStaticInitializersAreCodeUnits() {
        assertEquals(
            listOf(
                "Runnable" to "implicit_code_units_are_public",
                "Runnable" to "implicit_members_are_public",
                "static" to "implicit_code_units_are_public",
            ),
            warnings("com/example/member/implicit/Implicit.java"),
        )
        val initializer = myFixture.checkedHighlighting().archUnitLensWarnings().single { it.text == "static" }
        assertEquals("the first static block", myFixture.file.text.indexOf("static {"), initializer.startOffset)
        assertTrue(
            initializer.description,
            ArchUnitLensBundle.message("inspection.problem.target.staticInitializer") in violationLines(initializer.description),
        )
        assertEquals(
            listOf(
                "Kind" to "implicit_code_units_are_public",
                "Kind" to "implicit_members_are_public",
                "static" to "implicit_code_units_are_public",
            ),
            warnings("com/example/member/implicit/Kind.java"),
        )
        assertEquals(
            listOf(
                "LOCK" to "implicit_members_are_public",
                "Plain" to "implicit_code_units_are_public",
                "Plain" to "implicit_members_are_public",
            ),
            warnings("com/example/member/implicit/Plain.java"),
        )
    }

    /**
     * javac writes no class for a local or anonymous class in a branch that a constant condition removes, nor for a class
     * in one, so their members are neither reported nor withheld, unlike those of the branch that it selects.
     */
    fun testMembersOfAClassInRemovedCodeAreNotEvaluated() {
        assertEquals(
            listOf("Kept", "KeptStep", "Thread", "keptCount", "useKept")
                .flatMap { listOf(it to "implicit_code_units_are_public", it to "implicit_members_are_public") }
                .minus("keptCount" to "implicit_code_units_are_public"),
            warnings("com/example/member/implicit/RemovedCode.java"),
        )

        myFixture.configureFromTempProjectFile("com/example/member/annotated/RemovedUndecided.java")
        val file = myFixture.file as PsiJavaFile
        val kept = PsiTreeUtil.findChildrenOfType(file, PsiField::class.java).single { it.name == "kept" }
        assertEquals(listOf("members_are_audited", "no_member_is_audited").map { it to kept.textRange }.toSet(), withheldVerdicts(file))
    }

    /** A negative rule warns on the annotation it forbids and removes it; a positive one, on the member that misses it. */
    fun testAnnotationRulesWarnOnTheForbiddenAnnotationAndOnTheMemberThatMissesIt() {
        assertEquals(
            listOf(
                "@Audited" to "no_member_is_audited",
                "@Audited" to "no_member_is_audited",
                "@Audited" to "no_member_is_audited",
                "Annotated" to "members_are_audited",
                "plain" to "members_are_audited",
                "stop" to "members_are_audited",
            ),
            warnings("com/example/member/annotated/Annotated.java"),
        )
        val offsets = myFixture.checkedHighlighting().archUnitLensWarnings().filter { it.text == "@Audited" }.map { it.startOffset }
        myFixture.editor.caretModel.moveToOffset(offsets.min() + 1)
        myFixture.launchAction(removalFixes().single())
        assertTrue(myFixture.file.text, "\n    int audited;" in myFixture.file.text)
        assertFalse(myFixture.file.text, "@Audited\n    int audited;" in myFixture.file.text)
    }

    /**
     * An annotation that does not resolve may be the one the rule names, so neither polarity warns on the members that
     * have it, and the editor pass withholds both verdicts of each. The member without an annotation is decided.
     */
    fun testAnUndecidedAnnotationWithholdsTheVerdictOfBothPolarities() {
        val unresolved = ExpectedErrors("an annotation that does not resolve", "@Audited")
        assertEquals(listOf("stop" to "members_are_audited"), warnings("com/example/member/annotated/Undecided.java", expected = unresolved))
        val file = myFixture.file as PsiJavaFile
        val undecided = file.classes.single().let { it.fields.toList() + it.methods.filter { method -> method.name != "stop" } }
        assertEquals(
            undecided.flatMap { member -> listOf("members_are_audited", "no_member_is_audited").map { it to member.textRange } }.toSet(),
            withheldVerdicts(file),
        )
    }

    /** A positive rule that also requires an annotation offers no removal, which might violate the rule in another way. */
    fun testTheRemovalFixIsNotOfferedWhenTheRuleRequiresAnAnnotation() {
        assertRemovalFixes("notBeAnnotatedWith(Audited.class)", expected = 1)
        assertRemovalFixes("notBeAnnotatedWith(Audited.class).andShould().beMetaAnnotatedWith(\"com.example.member.Audited\")", expected = 0)
    }

    private fun assertRemovalFixes(
        condition: String,
        expected: Int,
    ) {
        val name = "Removal${expected}Rules"
        myFixture.addFileToProject(
            "com/example/$name.java",
            """
                package com.example;

                import com.example.member.Audited;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;

                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example.removal$expected") class $name {
                    @ArchTest static final ArchRule fields_are_not_audited = fields().should().$condition;
                }
            """.trimIndent(),
        )
        val target = "com/example/removal$expected/Removal.java"
        myFixture.addFileToProject(
            target,
            "package com.example.removal$expected;\n\nimport com.example.member.Audited;\n\nclass Removal {\n    @Audited int audited;\n}\n",
        )
        assertEquals(condition, listOf("@Audited" to "fields_are_not_audited"), warnings(target))
        val warning = myFixture.checkedHighlighting().archUnitLensWarnings().single()
        myFixture.editor.caretModel.moveToOffset(warning.startOffset + 1)
        assertEquals(condition, expected, removalFixes().size)
    }

    /** The rules whose verdict one editor pass over every element of [file] withholds, each with the range of the member. */
    private fun withheldVerdicts(file: PsiJavaFile): Set<Pair<String, TextRange>> {
        val withheld = WithheldVerdictCollector()
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, true)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, ClassHierarchySession(), withheld = withheld)
        PsiTreeUtil.processElements(file) { element ->
            element.accept(visitor)
            true
        }
        return withheld.found.mapTo(HashSet()) { it.ruleId.name to it.range }
    }

    private fun removalFixes(): List<IntentionAction> = myFixture.availableIntentions.filter {
        it.text == ArchUnitLensBundle.message("quickfix.removeAnnotation.name", "Audited")
    }

    /** Each warning as highlighted text, with the parameter list of a constructor or a method if asked, and rule, sorted. */
    private fun warnings(
        path: String,
        withParameters: Boolean = false,
        expected: ExpectedErrors? = null,
    ): List<Pair<String, String>> {
        myFixture.configureFromTempProjectFile(path)
        val highlights = myFixture.checkedHighlighting(expected)
        assertOneWarningPerElementAndRequirement(highlights)
        val text = myFixture.file.text
        return highlights
            .archUnitLensWarningsByRule()
            .map { (rule, warning) ->
                val end = if (withParameters && text[warning.endOffset] == '(') text.indexOf(')', warning.endOffset) + 1 else warning.endOffset
                text.substring(warning.startOffset, end) to rule
            }
            .sortedWith(compareBy({ it.first }, { it.second }))
    }

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()

    private companion object {
        val TARGETS = listOf(
            "com/example/member/api/OrderApi.java" to "OrderApi.java",
            "com/example/member/domain/Order.java" to "Order.java",
            "com/example/member/domain/Mode.java" to "Mode.java",
            "com/example/member/subject/Members.java" to "Members.java",
            "com/example/member/implicit/Implicit.java" to "Implicit.java",
            "com/example/member/implicit/Kind.java" to "Kind.java",
            "com/example/member/implicit/Plain.java" to "Plain.java",
            "com/example/member/implicit/RemovedCode.java" to "RemovedCode.java",
            "com/example/member/annotated/RemovedUndecided.java" to "RemovedUndecided.java",
            "com/example/member/annotated/Annotated.java" to "Annotated.java",
            "com/example/member/annotated/Undecided.java" to "Undecided.java",
        )
    }
}
