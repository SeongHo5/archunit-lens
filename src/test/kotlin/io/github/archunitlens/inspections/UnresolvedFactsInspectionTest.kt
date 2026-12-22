package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import com.intellij.psi.PsiClass
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.checkedHighlighting
import java.nio.file.Path

class UnresolvedFactsInspectionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        listOf("Marker", "Base", "Intermediate", "Generic", "Api", "BasePort", "Tag", "Tags").forEach {
            myFixture.addFileToProject("src/test/java/com/example/shared/$it.java", testData("javaSources/unresolvedFacts/$it.java"))
        }
        myFixture.addFileToProject("src/test/java/java/lang/annotation/Repeatable.java", testData("javaSources/declarationAnnotations/Repeatable.java"))
        myFixture.addFileToProject("src/test/java/com/example/ArchitectureRules.java", testData("archrules/unresolvedFactsRules.java"))
        val discoveries = project.service<ArchRuleProjectService>().discoveries()
        assertEquals(discoveries.toString(), 7, discoveries.count { it.liveRule != null })
    }

    /** `@Marker` that does not resolve may be the rule's annotation; an unresolved `@Missing` cannot be. */
    fun testUnresolvedAnnotationWithTheRuleSimpleNameLeavesRequiredAnnotationConditionUnknown() {
        assertEquals(setOf("require_marker: NoMarker", "require_marker: UnrelatedUnresolved"), warnings("RequiredAnnotation.java"))
    }

    /** A repeated unresolved `@Tag` may be recorded as any container, including `Tags`; a single one cannot be `Tags`. */
    fun testRepeatedUnresolvedAnnotationLeavesContainerConditionUnknown() {
        assertEquals(setOf("require_tags: SingleUnresolved"), warnings("RepeatedAnnotation.java"))
    }

    fun testUnresolvedAnnotationLeavesForbiddenAnnotationConditionUnknown() {
        assertEquals(setOf("forbid_marker: ResolvedMarker"), warnings("ForbiddenAnnotation.java"))
    }

    /**
     * Unknown: a missing direct or indirect superclass, and cyclic inheritance. Decided: an unresolved type argument of a
     * resolved superclass, and an unresolved interface next to a resolved superclass that proves assignability.
     */
    fun testUnresolvedSupertypeLeavesAssignableConditionUnknown() {
        assertEquals(setOf("assignable_to_base: GenericArgument", "assignable_to_base: NotAssignable"), warnings("Assignable.java"))
    }

    fun testUnresolvedSuperInterfaceLeavesInterfaceNamingRuleUnknown() {
        assertEquals(setOf("ports_are_base_ports: PlainPort"), warnings("Ports.java"))
    }

    /** Not reproduced: a false selector and an unknown one both leave the member unselected. */
    fun testUnresolvedSupertypeLeavesAssignableSelectorUnselected() {
        assertEquals(setOf("base_methods_static: Assignable"), warnings("Selected.java"))
    }

    /** Not reproduced: a false selector and an unknown one both leave the member unselected. */
    fun testUnresolvedInterfaceLeavesImplementSelectorUnselected() {
        assertEquals(setOf("api_methods_static: Implementing"), warnings("Implementing.java"))
    }

    /** Each warning as `rule: enclosing class`. */
    private fun warnings(fileName: String): Set<String> {
        myFixture.configureByText(fileName, testData("javaSources/unresolvedFacts/$fileName"))
        return myFixture.checkedHighlighting(EXPECTED_ERRORS.getValue(fileName))
            .archUnitLensWarningsByRule()
            .mapTo(mutableSetOf()) { (rule, info) ->
                val owner = PsiTreeUtil.getParentOfType(myFixture.file.findElementAt(info.startOffset), PsiClass::class.java)
                "$rule: ${owner?.name}"
            }
    }

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()
}

/** Every file is about a name that does not resolve or a hierarchy that is a cycle. */
private val EXPECTED_ERRORS = mapOf(
    "RequiredAnnotation.java" to ExpectedErrors("annotations that do not resolve", "@Marker", "@Missing"),
    "RepeatedAnnotation.java" to ExpectedErrors("an annotation that does not resolve", "@Tag"),
    "ForbiddenAnnotation.java" to ExpectedErrors("an annotation that does not resolve", "@Marker"),
    "Assignable.java" to ExpectedErrors(
        "supertypes and a type argument that do not resolve, and cyclic inheritance",
        "com.example.gen.MissingBase",
        "com.example.gen.Missing",
        "com.example.gen.MissingApi",
        "CycleA extends CycleB",
        "CycleB extends CycleA",
    ),
    "Ports.java" to ExpectedErrors("a superinterface that does not resolve", "com.example.gen.MissingPort"),
    "Selected.java" to ExpectedErrors("a superclass that does not resolve", "com.example.gen.MissingBase"),
    "Implementing.java" to ExpectedErrors("an interface that does not resolve", "com.example.gen.MissingApi"),
)
