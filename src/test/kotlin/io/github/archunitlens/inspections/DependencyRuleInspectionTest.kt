package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.psi.PsiField
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.rules.ClassModifier
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.addArchUnitJavaModifierDeclaration
import io.github.archunitlens.rules.dslText
import io.github.archunitlens.rules.evaluator.ClassHierarchySession
import io.github.archunitlens.testing.checkedHighlighting

/**
 * Issue #167: a `dependOnClassesThat()` rule evaluates its selector on the class whose class file holds each
 * dependency and its target leaf on the class that the dependency points to. The verdicts per class are compared with
 * real ArchUnit in the `dependencyRule` oracle scenarios; these tests pin which elements warn and what they say.
 */
class DependencyRuleInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        mapOf(
            "Infra" to "public class Infra {}",
            "Legacy" to "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Legacy {}",
            "LegacyApi" to "@Legacy public class LegacyApi {}",
            "FooAdapter" to "public class FooAdapter { public static void run() {} }",
            "Port" to "public interface Port {}",
            "PortImpl" to "public class PortImpl implements Port {}",
            "Exact" to "public class Exact {}",
            "Plain" to "public class Plain {}",
        ).forEach { (name, body) -> myFixture.addFileToProject("com/example/infra/$name.java", "package com.example.infra; $body") }
    }

    /** A nested class is a class of its own: the selector of its outer class does not select it. */
    fun testSelectorIsEvaluatedOnTheClassThatHoldsTheDependency() {
        addRules("""noClasses().that().haveSimpleNameEndingWith("Service").should().dependOnClassesThat().resideInAPackage("..infra..")""")
        myFixture.configureByText(
            "OrderService.java",
            """
            package com.example.app;
            import com.example.infra.Infra;
            class OrderService {
                Infra direct;
                static class Helper { Infra nested; }
            }
            class OrderRepository { Infra other; }
            """.trimIndent(),
        )

        assertEquals(
            listOf("Infra direct" to packageDependency("com.example.infra.Infra", "..infra..")),
            warnings(),
        )
    }

    /** Without a selector every class is selected, in any package. */
    fun testRuleWithoutSelectorSelectsEveryClass() {
        addRules("""noClasses().should().dependOnClassesThat().resideInAPackage("..infra..")""")
        myFixture.configureByText(
            "Anywhere.java",
            "package org.other; import com.example.infra.Infra; class Anywhere { Infra field; static class Nested { Infra nested; } }",
        )

        assertEquals(
            listOf(
                "Infra field" to packageDependency("com.example.infra.Infra", "..infra.."),
                "Infra nested" to packageDependency("com.example.infra.Infra", "..infra.."),
            ),
            warnings(),
        )
    }

    /** The `package-info` class of an annotated package is selected by the facts it has, such as its simple name. */
    fun testPackageInfoIsSelectedByItsOwnFacts() {
        addRules(
            """noClasses().that().haveSimpleNameEndingWith("Service").should().dependOnClassesThat().resideInAPackage("..infra..")""",
            """noClasses().that().haveSimpleName("package-info").should().dependOnClassesThat().resideInAPackage("..infra..")""",
        )
        myFixture.configureByText("package-info.java", "@com.example.infra.Legacy\npackage com.example.app;")

        val warnings = myFixture.checkedHighlighting().archUnitLensWarnings()
        assertEquals(listOf(listOf("rule1")), warnings.map { violatedRuleNames(it.description) })
    }

    /** A target leaf that is not a package leaf is evaluated on the class the dependency points to. */
    fun testClassTargetLeavesAreEvaluatedOnTheTargetClass() {
        val targets = listOf(
            PredicateExpr.HaveSimpleNameEndingWith("Adapter") to """haveSimpleNameEndingWith("Adapter")""",
            PredicateExpr.AreAnnotatedWith("com.example.infra.Legacy") to "areAnnotatedWith(com.example.infra.Legacy.class)",
            PredicateExpr.AreAssignableTo("com.example.infra.Port", expected = true) to "areAssignableTo(com.example.infra.Port.class)",
            PredicateExpr.AreInterfaces(expected = true) to "areInterfaces()",
            PredicateExpr.HaveFullyQualifiedName("com.example.infra.Exact", expected = true) to """haveFullyQualifiedName("com.example.infra.Exact")""",
        )
        addRules(*targets.map { (_, call) -> "noClasses().should().dependOnClassesThat().$call" }.toTypedArray())
        myFixture.configureByText(
            "Uses.java",
            """
            package com.example.app;
            import com.example.infra.*;
            class Uses {
                FooAdapter adapter;
                LegacyApi legacy;
                PortImpl implementation;
                Port port;
                Exact exact;
                Plain plain;
            }
            """.trimIndent(),
        )

        fun dependency(target: String, rule: Int) = ArchUnitLensBundle.message(
            "inspection.problem.dependencyOnClasses",
            FIELD_TYPE,
            "com.example.infra.$target",
            targets[rule].first.dslText(),
        )
        assertEquals(
            setOf(
                "FooAdapter adapter" to setOf(dependency("FooAdapter", 0)),
                "LegacyApi legacy" to setOf(dependency("LegacyApi", 1)),
                "PortImpl implementation" to setOf(dependency("PortImpl", 2)),
                "Port port" to setOf(dependency("Port", 2), dependency("Port", 3)),
                "Exact exact" to setOf(dependency("Exact", 4)),
            ),
            myFixture.checkedHighlighting().archUnitLensWarnings()
                .groupBy { highlightedField(myFixture.file, it.startOffset) }
                .mapValues { (_, infos) -> infos.mapTo(HashSet()) { violationLine(it.description).orEmpty() } }
                .toList()
                .toSet(),
        )
    }

    /**
     * ArchUnit does not import an array type from a class file but stubs it, with the simple name of its element followed
     * by `[]`. The element class of the array is decided on its own.
     */
    fun testArrayTargetIsDecidedOnTheFactsThatArchUnitStubsForIt() {
        addRules("""noClasses().should().dependOnClassesThat().haveSimpleNameEndingWith("Adapter[]")""")
        val file = myFixture.configureByText(
            "Arrays.java",
            "package com.example.app; import com.example.infra.*; class Arrays { Plain[] plains; FooAdapter[] adapters; }",
        )

        assertEquals(
            listOf(
                "FooAdapter[] adapters" to ArchUnitLensBundle.message(
                    "inspection.problem.dependencyOnClasses",
                    FIELD_TYPE,
                    "com.example.infra.FooAdapter[]",
                    PredicateExpr.HaveSimpleNameEndingWith("Adapter[]").dslText(),
                ),
            ),
            warnings(),
        )
        assertEquals(emptySet<String>(), withheldTexts(file))
    }

    /** An array type that ArchUnit stubs has no supertype, so it is not even assignable to `Object`, and is `final`. */
    fun testArrayTargetIsAssignableToNoClass() {
        myFixture.addArchUnitJavaModifierDeclaration()
        addRules(
            "noClasses().should().dependOnClassesThat().areNotAssignableTo(java.lang.Object.class)",
            "noClasses().should().dependOnClassesThat().haveModifier(com.tngtech.archunit.core.domain.JavaModifier.FINAL)",
        )
        val file = myFixture.configureByText(
            "Arrays.java",
            "package com.example.app; import com.example.infra.*; class Arrays { Plain[] plains; int[] numbers; }",
        )

        val notAssignable = PredicateExpr.AreAssignableTo("java.lang.Object", expected = false)
        val final = PredicateExpr.HaveModifier(ClassModifier.FINAL, expected = true)
        assertEquals(
            setOf(
                "Plain[] plains" to classDependency("com.example.infra.Plain[]", notAssignable),
                "Plain[] plains" to classDependency("com.example.infra.Plain[]", final),
                "int[] numbers" to classDependency("int[]", notAssignable),
                "int[] numbers" to classDependency("int[]", final),
            ),
            warnings().toSet(),
        )
        assertEquals(emptySet<String>(), withheldTexts(file))
    }

    /**
     * `areAssignableFrom(X)` counts X and its supertypes. ArchUnit finds X among the subclasses that it imports with the
     * target, so a proper supertype counts when the rule imports X with this file.
     */
    fun testAssignableFromTargetCountsASupertypeOfAClassTheRuleImports() {
        addRules("""noClasses().should().dependOnClassesThat().areAssignableFrom(com.example.infra.PortImpl.class)""")
        val file = myFixture.configureByText("Ports.java", PORTS)

        assertEquals(
            listOf(
                "Port port" to classDependency("com.example.infra.Port", ASSIGNABLE_FROM_PORT_IMPL),
                "PortImpl implementation" to classDependency("com.example.infra.PortImpl", ASSIGNABLE_FROM_PORT_IMPL),
            ),
            warnings(),
        )
        assertEquals(emptySet<String>(), withheldTexts(file))
    }

    /** When the rule does not import X with this file, a proper supertype of X is undecided; X itself still counts. */
    fun testAssignableFromTargetWithholdsASupertypeOfAClassTheRuleDoesNotImport() {
        addRules(
            """noClasses().should().dependOnClassesThat().areAssignableFrom(com.example.infra.PortImpl.class)""",
            packages = "com.example.app",
        )
        val file = myFixture.configureByText("Ports.java", PORTS)

        assertEquals(listOf("PortImpl implementation" to classDependency("com.example.infra.PortImpl", ASSIGNABLE_FROM_PORT_IMPL)), warnings())
        assertEquals(setOf("Port"), withheldTexts(file))
    }

    /**
     * A target in the JDK is a compiled class, whose modifiers are the flags of its class file: javac marks an enum
     * abstract when its constant bodies implement its abstract method, and the compiled enum shows no constant body.
     */
    fun testCompiledTargetIsDecidedByTheFlagsOfItsClassFile() {
        myFixture.addArchUnitJavaModifierDeclaration()
        addRules("noClasses().should().dependOnClassesThat().haveModifier(com.tngtech.archunit.core.domain.JavaModifier.ABSTRACT)")
        val file = myFixture.configureByText(
            "Codes.java",
            "package com.example.app; class Codes { java.util.Locale.IsoCountryCode code; javax.lang.model.element.Modifier modifier; String text; }",
        )

        assertEquals(
            listOf("java.util.Locale.IsoCountryCode code" to classDependency("java.util.Locale\$IsoCountryCode", PredicateExpr.HaveModifier(ClassModifier.ABSTRACT, expected = true))),
            warnings(),
        )
        assertEquals(emptySet<String>(), withheldTexts(file))
    }

    /**
     * A class of the JDK does not see the classes of the project, so it is assignable to none of them. The class that the
     * rule names is looked up where the dependency is, and the verdict is decided in both polarities.
     */
    fun testJdkTargetIsNotAssignableToAClassOfTheProject() {
        addRules(
            "noClasses().should().dependOnClassesThat().areAssignableTo(com.example.infra.Port.class)",
            "noClasses().should().dependOnClassesThat().areNotAssignableTo(com.example.infra.Port.class)",
            "noClasses().should().dependOnClassesThat().doNotImplement(com.example.infra.Port.class)",
        )
        val file = myFixture.configureByText("Texts.java", "package com.example.app; class Texts { String text; }")

        assertEquals(
            setOf(
                "String text" to setOf(
                    classDependency("java.lang.String", PredicateExpr.AreAssignableTo("com.example.infra.Port", expected = false)),
                    classDependency("java.lang.String", PredicateExpr.Implement("com.example.infra.Port", expected = false)),
                ),
            ),
            myFixture.checkedHighlighting().archUnitLensWarnings()
                .groupBy { highlightedField(myFixture.file, it.startOffset) }
                .mapValues { (_, infos) -> infos.mapTo(HashSet()) { violationLine(it.description).orEmpty() } }
                .toList()
                .toSet(),
        )
        assertEquals(emptySet<String>(), withheldTexts(file))
    }

    /**
     * A selector that the facts of the class holding a dependency do not decide withholds the verdict on it. The control
     * rule selects the same anonymous class by its package and warns on the same dependency.
     */
    fun testUndecidedSelectorWithholdsTheVerdict() {
        addRules(
            """noClasses().that().haveFullyQualifiedName("com.example.app.Holder${'$'}1").should().dependOnClassesThat().resideInAPackage("..infra..")""",
            """noClasses().that().resideInAPackage("..app..").should().dependOnClassesThat().resideInAPackage("..infra..")""",
        )
        val file = myFixture.configureByText(
            "Holder.java",
            "package com.example.app; import com.example.infra.Infra; class Holder { Object make() { return new Object() { Infra field; }; } }",
        )

        val warnings = myFixture.checkedHighlighting().archUnitLensWarnings()
        assertEquals(listOf(listOf("rule1")), warnings.map { violatedRuleNames(it.description) })
        assertEquals(listOf("Infra field" to packageDependency("com.example.infra.Infra", "..infra..")), warnings())
        assertEquals(setOf("Infra"), withheldTexts(file))
    }

    /**
     * javac numbers a local or anonymous class, so a dependency on one, such as its creation or a call on it, is withheld
     * unless the target leaf excludes it: a warning names the class that the dependency points to.
     */
    fun testUnnamedTargetIsWithheldUnlessTheLeafExcludesIt() {
        addRules("""noClasses().should().dependOnClassesThat().haveSimpleNameEndingWith("Impl")""")
        val file = myFixture.configureByText(
            "Factory.java",
            """
            package com.example.app;
            enum Mode { PLAIN { } }
            class Factory {
                Runnable make() {
                    class LocalImpl implements Runnable { public void run() { } }
                    class Helper { }
                    new Helper();
                    LocalImpl task = new LocalImpl();
                    task.run();
                    return new Runnable() { public void run() { } };
                }
            }
            """.trimIndent(),
        )

        assertEquals(emptyList<Pair<String, String>>(), warnings())
        assertEquals(setOf("LocalImpl", "run"), withheldTexts(file))
    }

    /**
     * The creation of an anonymous class, and the creation of an enum constant through the constructor of its body, is a
     * dependency on the anonymous class, which a package leaf decides but which is withheld for want of a name.
     */
    fun testCreationOfAnAnonymousClassIsADependencyOnIt() {
        addRules("""noClasses().should().dependOnClassesThat().resideInAPackage("..app..")""")
        val file = myFixture.configureByText(
            "Tasks.java",
            "package com.example.app; enum Mode { PLAIN { } } class Tasks { Object make() { return new Object() { }; } }",
        )

        val warned = myFixture.checkedHighlighting().archUnitLensWarnings().mapTo(HashSet()) { file.text.substring(it.startOffset, it.endOffset) }
        assertFalse(warned.toString(), "PLAIN" in warned || "new" in warned)
        assertEquals(setOf("PLAIN", "new"), withheldTexts(file))
    }

    /** Writes the rules file, replacing an earlier one; its test class imports [packages]. */
    private fun addRules(vararg initializers: String, packages: String = "") {
        myFixture.addFileToProject(
            "src/test/java/com/example/rules/ArchitectureRules.java",
            """
            package com.example.rules;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "$packages") class ArchitectureRules {
            """.trimIndent() + initializers.withIndex().joinToString("") { (index, initializer) ->
                "\n    @ArchTest static final ArchRule rule$index = $initializer;"
            } + "\n}",
        )
    }

    /** The warnings of the configured file in document order, as the field declaration they lie in and the violation. */
    private fun warnings(): List<Pair<String, String>> = myFixture.checkedHighlighting().archUnitLensWarnings()
        .sortedBy { it.startOffset }
        .map { highlightedField(myFixture.file, it.startOffset) to violationLine(it.description).orEmpty() }

    /** The text of the field declaration at [offset] without its `;`, such as `Infra direct`. */
    private fun highlightedField(file: PsiFile, offset: Int): String {
        val field = PsiTreeUtil.getParentOfType(file.findElementAt(offset), PsiField::class.java)
        return checkNotNull(field) { "no field at $offset" }.text.removeSuffix(";")
    }

    /** The texts of the elements whose verdict one editor pass over every element of [file] withholds. */
    private fun withheldTexts(file: PsiFile): Set<String> {
        val withheld = WithheldVerdictCollector()
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, true)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, ClassHierarchySession(), withheld = withheld)
        PsiTreeUtil.processElements(file) { element ->
            element.accept(visitor)
            true
        }
        return withheld.found.mapTo(HashSet()) { it.range.substring(file.text) }
    }

    private fun packageDependency(target: String, pattern: String): String = ArchUnitLensBundle.message("inspection.problem.dependency", FIELD_TYPE, target, pattern)

    private fun classDependency(target: String, predicate: PredicateExpr): String = ArchUnitLensBundle.message("inspection.problem.dependencyOnClasses", FIELD_TYPE, target, predicate.dslText())

    private companion object {
        val FIELD_TYPE = ArchUnitLensBundle.message("inspection.problem.dependency.fieldType")
        val ASSIGNABLE_FROM_PORT_IMPL = PredicateExpr.AreAssignableFrom("com.example.infra.PortImpl", expected = true)
        const val PORTS = "package com.example.app; import com.example.infra.*; class Ports { Port port; PortImpl implementation; Plain plain; }"
    }
}
