package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.checkedHighlighting
import java.nio.file.Path

/**
 * Warnings of member rules whose selector uses the member predicates of #166. Each test asserts the warnings of whole
 * files, so every member that a rule leaves out is a no-warning assertion next to a member of the same rule that warns.
 */
class MemberSelectorInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        myFixture.addFileToProject("com/example/ArchitectureRules.java", testData("archrules/memberSelectors/selectorRules.java"))
        SOURCES.forEach { (path, name) -> myFixture.addFileToProject(path, testData("javaSources/memberSelectors/$name")) }
    }

    /** The example of #166: only a public static method whose name starts with `set` violates the rule. */
    fun testIssueExampleWarnsOnlyThePublicStaticSetter() {
        assertEquals(listOf(Triple("setA", "no_public_static_setters", null)), warnings("com/example/sel/Setters.java"))
    }

    /**
     * Member predicates select constructors, implicit ones included. javac adds the outer instance to the constructor of
     * an inner class, so `haveRawParameterTypes(int.class)` does not decide `Inner(int)`.
     */
    fun testConstructorSelectorsWithImplicitConstructors() {
        assertEquals(
            listOf(
                Triple("Inner", "public_constructors_are_private", null),
                Triple("Nested", "int_constructors_are_private", null),
                Triple("Nested", "public_constructors_are_private", null),
                Triple("Widget", "int_constructors_are_private", null),
                Triple("Widget", "public_constructors_are_private", null),
            ),
            warnings("com/example/sel/ctor/Widget.java"),
        )
        // Hidden is package-private, and so is its default constructor.
        assertEquals(
            listOf(Triple("Gadget", "public_constructors_are_private", "Gadget()")),
            warnings("com/example/sel/ctor/Gadget.java"),
        )
    }

    fun testFieldNameTypeAndDeclaringClassSelectors() {
        assertEquals(listOf(Triple("tmpName", "temporary_string_fields_are_not_public", null)), warnings("com/example/sel/field/Temps.java"))
        assertEquals(emptyList<Triple<String, String, String?>>(), warnings("com/example/sel/field/Excluded.java"))
    }

    /** `(Repo or interface) and name contains delete`, as ArchUnit joins `or()` and `and()` from left to right. */
    fun testRepeatedDeclaringClassPredicatesWithMixedAndOr() {
        assertEquals(
            listOf(
                Triple("deleteAll", "repository_deletions_are_not_public", null),
                Triple("deleteOne", "repository_deletions_are_not_public", null),
            ),
            warnings("com/example/sel/repo/OrderRepo.java"),
        )
    }

    /** A type argument that does not resolve keeps the rule metadata-only, next to the live rules of the same file. */
    fun testUnresolvedTypeArgumentKeepsTheRuleMetadataOnly() {
        val discoveries = project.service<ArchRuleProjectService>().discoveries()
        assertEquals(discoveries.toString(), 5, discoveries.count { it.liveRule != null })
        val missing = discoveries.single { it.ruleName == "missing_return_type" }
        assertNull(missing.liveRule)
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.UnresolvedSymbol("haveRawReturnType", "com.example.Missing")),
            missing.descriptor.supportStatus,
        )
        assertEquals(listOf(Triple("setA", "no_public_static_setters", null)), warnings("com/example/sel/Setters.java"))
    }

    /** Each warning as (highlighted text, rule, signature of the implicit member it names or `null`), sorted. */
    private fun warnings(path: String): List<Triple<String, String, String?>> {
        myFixture.configureFromTempProjectFile(path)
        val targetPattern = Regex(
            Regex.escape(ArchUnitLensBundle.message("inspection.problem.target.implicitMember", "\u0000")).replace("\u0000", "\\E(.+)\\Q"),
        )
        val highlights = myFixture.checkedHighlighting()
        assertOneWarningPerElementAndRequirement(highlights)
        return highlights
            .archUnitLensWarningsByRule()
            .map { (rule, warning) ->
                Triple(
                    myFixture.file.text.substring(warning.startOffset, warning.endOffset),
                    rule,
                    warning.description.orEmpty().lines().firstNotNullOfOrNull { targetPattern.matchEntire(it)?.groupValues?.get(1) },
                )
            }
            .sortedWith(compareBy({ it.first }, { it.second }, { it.third }))
    }

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()

    private companion object {
        val SOURCES = listOf(
            "com/example/sel/Setters.java" to "Setters.java",
            "com/example/sel/ctor/Widget.java" to "Widget.java",
            "com/example/sel/ctor/Gadget.java" to "Gadget.java",
            "com/example/sel/field/Temps.java" to "Temps.java",
            "com/example/sel/field/Excluded.java" to "Excluded.java",
            "com/example/sel/repo/OrderRepo.java" to "OrderRepo.java",
        )
    }
}
