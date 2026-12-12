package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import com.intellij.psi.PsiClass
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import java.nio.file.Path

/**
 * Pins the interface naming rule on a class that is not an interface and whose assignability cannot be decided
 * because its superclass does not resolve, written as the exact shape and, with its conditions swapped, as a
 * convention rule.
 */
class InterfaceNamingUnknownAssignabilityInspectionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        myFixture.addFileToProject(
            "com/example/shared/BasePort.java",
            testData("javaSources/interfaceNamingUnknownAssignability/BasePort.java"),
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/ArchitectureRules.java",
            testData("archrules/interfaceNamingUnknownAssignability.java"),
        )
        val discoveries = project.service<ArchRuleProjectService>().discoveries()
        assertEquals(discoveries.toString(), 2, discoveries.count { it.liveRule != null })
    }

    /**
     * Both forms report the definite "must be an interface" whatever the assignability is, because a conjunct that is
     * definitely violated fails the rule; `PlainPort` shows that both conjuncts are reported when both are decided.
     */
    fun testDefiniteMissingInterfaceNextToUnknownAssignability() {
        myFixture.configureByText("Ports.java", testData("javaSources/interfaceNamingUnknownAssignability/Ports.java"))

        assertEquals(
            listOf(
                "ports_are_base_ports: GeneratedPort: $MUST_BE_INTERFACE",
                "ports_are_base_ports: PlainPort: $MUST_BE_INTERFACE",
                "ports_are_base_ports_twin: GeneratedPort: $MUST_BE_INTERFACE",
                "ports_are_base_ports_twin: PlainPort: $MUST_BE_INTERFACE",
                "ports_are_base_ports_twin: PlainPort: $MUST_BE_ASSIGNABLE",
            ).sorted(),
            warnings(),
        )
    }

    /** Each warning as `rule: enclosing class: detail`, sorted, keeping duplicates. */
    private fun warnings(): List<String> {
        val prefix = ArchUnitLensBundle.message("inspection.problem.message", "")
        return myFixture.doHighlighting()
            .filter { it.description?.startsWith(prefix) == true }
            .map { info ->
                val lines = info.description!!.lines()
                val owner = PsiTreeUtil.getParentOfType(myFixture.file.findElementAt(info.startOffset), PsiClass::class.java)
                "${lines.first().removePrefix(prefix)}: ${owner?.name}: ${lines.drop(1).joinToString(" / ")}"
            }
            .sorted()
    }

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()

    private companion object {
        val MUST_BE_INTERFACE: String = ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface")
        val MUST_BE_ASSIGNABLE: String = ArchUnitLensBundle.message("inspection.problem.class.assignableTo", "com.example.shared.BasePort")
    }
}
