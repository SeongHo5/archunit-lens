package io.github.archunitlens.inspections

import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiMethod
import com.intellij.psi.augment.PsiAugmentProvider
import com.intellij.psi.impl.light.LightMethodBuilder
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.checkedHighlighting

/**
 * Issue #167: a compiler plugin such as Lombok adds constructors that have no source, which the IDE shows as light
 * methods of the class. The class file holds their call of the superclass constructor, so a class whose own constructors
 * do not call it warns on its name, as a class without a constructor does.
 */
class LightConstructorInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        PsiAugmentProvider.EP_NAME.point.registerExtension(ConstructorProvider(), testRootDisposable)
        psiManager.dropPsiCaches()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        mapOf(
            "Constructed" to "public @interface Constructed {}",
            "Base" to "public class Base {}",
            "Overloaded" to "public class Overloaded { public Overloaded() {} public Overloaded(Object builder) {} }",
        ).forEach { (name, body) -> myFixture.addFileToProject("com/example/lib/$name.java", "package com.example.lib; $body") }
        myFixture.addFileToProject(
            "src/test/java/com/example/rules/ArchitectureRules.java",
            """
            package com.example.rules;
            import com.example.lib.*;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                @ArchTest static final ArchRule access = noClasses().should().accessClassesThat().resideInAPackage("..lib..");
                @ArchTest static final ArchRule base = noClasses().should().callConstructor(Base.class);
                @ArchTest static final ArchRule overloaded = noClasses().should().callConstructor(Overloaded.class);
                @ArchTest static final ArchRule accessEnum = noClasses().should().accessClassesThat().haveSimpleName("Enum");
            }
            """.trimIndent(),
        )
    }

    /**
     * A written constructor that delegates with `this(...)` leaves the call to the light one. One that calls the
     * superclass has the warning, and a second one on the class name is not proven, since the light constructor might
     * delegate to it. Which constructor of a superclass with several of them a light one calls is not known, so only the
     * access rule, which does not ask for it, warns.
     */
    fun testLightConstructorCallsTheSuperclassConstructorOnTheClassName() {
        assertEquals(
            listOf(
                "access" to "Generated",
                "base" to "Generated",
                "access" to "Delegating",
                "base" to "Delegating",
                "access" to "Written",
                "base" to "Written",
                "access" to "GeneratedOverloaded",
                "accessEnum" to "Mode",
            ),
            warningsIn(
                """
                @Constructed class Generated extends Base { }
                @Constructed class Delegating extends Base { Delegating(int value) { this(); } }
                @Constructed class Written extends Base { Written(int value) { } }
                @Constructed class GeneratedOverloaded extends Overloaded { }
                @Constructed enum Mode { FAST }
                """.trimIndent(),
            ),
        )
        val written = myFixture.file.text.indexOf("Written(int value)")
        assertEquals(setOf(written), myFixture.checkedHighlighting().archUnitLensWarnings().filter { it.text == "Written" }.mapTo(HashSet()) { it.startOffset })
    }

    /** A class whose only constructor delegates to a missing one does not compile, so nothing proves a call of the superclass. */
    fun testWrittenConstructorsWithoutALightOneDoNotWarnOnTheClassName() {
        assertEquals(
            listOf("access" to "Control", "base" to "Control"),
            warningsIn(
                """
                class Broken extends Base { Broken() { this(1); } }
                class Control extends Base { }
                """.trimIndent(),
                ExpectedErrors("a delegation to a constructor that does not exist", "this(1)"),
            ),
        )
    }

    private fun warningsIn(classes: String, expected: ExpectedErrors? = null): List<Pair<String, String>> {
        myFixture.configureByText("Classes.java", "package com.example.app;\nimport com.example.lib.*;\n$classes")
        return myFixture.checkedHighlighting(expected).archUnitLensWarningsByRule()
            .sortedWith(compareBy({ (_, info) -> info.startOffset }, { (rule, _) -> rule }))
            .map { (rule, info) -> rule to info.text }
    }

    /** Adds a constructor without parameters and without source to every class annotated with `Constructed`. */
    private class ConstructorProvider : PsiAugmentProvider() {
        override fun <Psi : PsiElement> getAugments(
            element: PsiElement,
            type: Class<Psi>,
            nameHint: String?,
        ): List<Psi> {
            val aClass = element as? PsiClass ?: return emptyList()
            if (type != PsiMethod::class.java || aClass.modifierList?.annotations.orEmpty().none { it.nameReferenceElement?.referenceName == "Constructed" }) return emptyList()
            val constructor = LightMethodBuilder(aClass.manager, aClass.name.orEmpty()).setConstructor(true).setContainingClass(aClass)
            return listOf(type.cast(constructor))
        }
    }
}
