package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import com.intellij.psi.PsiMember
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import java.nio.file.Path

class DeclarationAnnotationInspectionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        listOf("Retention", "RetentionPolicy").forEach {
            myFixture.addFileToProject("src/test/java/java/lang/annotation/$it.java", testData("javaSources/annotationRetention/$it.java"))
        }
        listOf("Target", "ElementType", "Repeatable").forEach {
            myFixture.addFileToProject("src/test/java/java/lang/annotation/$it.java", testData("javaSources/declarationAnnotations/$it.java"))
        }
        myFixture.addFileToProject("src/test/java/com/example/decl/Annotations.java", testData("javaSources/declarationAnnotations/Annotations.java"))
    }

    fun testSourceRetainedAndRepeatedClassAnnotationsProduceNoWarningOrRemovalFix() {
        addRules("declarationAnnotationClassRules", liveRules = 5)
        myFixture.configureByText("DomainClasses.java", testData("javaSources/declarationAnnotations/DomainClasses.java"))

        assertEquals(
            setOf(
                "no_runtime_kept: @com.example.decl.RuntimeKept on RuntimeKeptCandidate",
                "runtime_kept_selected: RuntimeKeptCandidate on RuntimeKeptCandidate",
                "no_foo: @com.example.decl.Foo on SingleTarget",
            ),
            warnings(),
        )
        val fixes = myFixture.getAllQuickFixes().map { it.text }
        assertTrue(fixes.toString(), fixes.any { it.contains(removeAnnotationFixText("RuntimeKept")) })
        assertTrue(fixes.toString(), fixes.any { it.contains(removeAnnotationFixText("Foo")) })
        assertFalse(fixes.toString(), fixes.any { it.contains(removeAnnotationFixText("SourceOnly")) })
    }

    fun testRepeatedAnnotationMatchesOnlyItsContainer() {
        addRules("declarationAnnotationContainerRules", liveRules = 1)
        myFixture.configureByText("DomainClasses.java", testData("javaSources/declarationAnnotations/DomainClasses.java"))

        assertEquals(
            listOf(
                "no_foos: @com.example.decl.Foo on RepeatTarget",
                "no_foos: @com.example.decl.Foo on RepeatTarget",
            ),
            warningList(),
        )
        assertTrue(myFixture.getAllQuickFixes().any { it.text.contains(removeAnnotationFixText("Foo")) })
    }

    fun testRepeatedAnnotationWarningNamesTheForbiddenContainer() {
        addRules("declarationAnnotationContainerRules", liveRules = 1)
        myFixture.configureByText("DomainClasses.java", testData("javaSources/declarationAnnotations/DomainClasses.java"))

        val expected = listOf(
            ArchUnitLensBundle.message("inspection.problem.message", "no_foos"),
            ArchUnitLensBundle.message("inspection.problem.class.forbiddenAnnotation", "com.example.decl.Foos"),
        ).joinToString(separator = "\n")
        val descriptions = myFixture.doHighlighting()
            .mapNotNull { it.description }
            .filter { it.startsWith(ArchUnitLensBundle.message("inspection.problem.message", "")) }
        assertEquals(listOf(expected, expected), descriptions)
    }

    fun testSourceRetainedAnnotationDoesNotSatisfyOrViolateClassConditions() {
        addRules("declarationAnnotationRequiredRules", liveRules = 4)
        myFixture.configureByText("RequiredClasses.java", testData("javaSources/declarationAnnotations/RequiredClasses.java"))

        assertEquals(
            setOf(
                "require_source_only: RequiredCandidate on RequiredCandidate",
                "forbid_runtime_kept: @com.example.decl.RuntimeKept on RequiredCandidate",
            ),
            warnings(),
        )
    }

    fun testMemberRulesSkipSourceRetainedAndTypeUseOnlyAnnotations() {
        addRules("declarationAnnotationMemberRules", liveRules = 8)
        myFixture.configureByText("MemberCandidates.java", testData("javaSources/declarationAnnotations/MemberCandidates.java"))

        assertEquals(
            setOf(
                "no_runtime_kept_fields: @com.example.decl.RuntimeKept on runtimeField",
                "no_field_and_type_use_fields: @com.example.decl.FieldAndTypeUse on fieldAndTypeUseField",
                "no_runtime_kept_methods: @com.example.decl.RuntimeKept on runtimeMethod",
                "no_declaration_and_type_use_methods: @com.example.decl.DeclarationAndTypeUse on declarationAndTypeUseMethod",
            ),
            warnings(),
        )
    }

    private fun addRules(name: String, liveRules: Int) {
        myFixture.addFileToProject("src/test/java/com/example/ArchitectureRules.java", testData("archrules/$name.java"))
        val discoveries = project.service<ArchRuleProjectService>().discoveries()
        assertEquals(discoveries.toString(), liveRules, discoveries.count { it.liveRule != null })
    }

    private fun warnings(): Set<String> = warningList().toSet()

    /** Each warning as `rule: highlighted text on enclosing member or class`, sorted, keeping duplicates. */
    private fun warningList(): List<String> = myFixture.doHighlighting()
        .filter { it.description?.startsWith(ArchUnitLensBundle.message("inspection.problem.message", "")) == true }
        .map { info ->
            val rule = info.description!!.lineSequence().first().removePrefix(ArchUnitLensBundle.message("inspection.problem.message", ""))
            val element = myFixture.file.findElementAt(info.startOffset)
            val owner = PsiTreeUtil.getParentOfType(element, PsiMember::class.java)
            "$rule: ${myFixture.file.text.substring(info.startOffset, info.endOffset)} on ${owner?.name}"
        }
        .sorted()

    private fun removeAnnotationFixText(annotationName: String): String = ArchUnitLensBundle.message("quickfix.removeAnnotation.name", annotationName)

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()
}
