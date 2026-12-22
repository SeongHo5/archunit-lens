package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.components.service
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElementFinder
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiPackage
import com.intellij.psi.impl.light.LightPsiClassBuilder
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.rules.addArchUnitArchitecturesDeclaration
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.evaluator.ClassHierarchySession
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.registerTestJdk
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.testing.withSdk
import io.github.archunitlens.ui.EvaluationExplanationFormatter

/**
 * Issue #168: a `layeredArchitecture()` rule warns on each dependency that violates a constraint of one of its layers, in the
 * file of the class that has the dependency, also when the constraint is on who may access the layer of the other class. The
 * verdicts per class are compared with real ArchUnit in the `layerRule` oracle scenarios; these tests pin where a warning is,
 * what it says, and which verdicts are withheld.
 */
class LayerRuleInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addArchUnitArchitecturesDeclaration()
        myFixture.enableInspections(ArchUnitLensInspection())
        addSource("web", "Page", "public class Page { public static void open() {} }")
        addSource("service", "Shop", "public class Shop { public static void sell() {} }")
        addSource("data", "Table", "public class Table { public static void read() {} }")
        addSource("util", "Texts", "public class Texts { public static void join() {} }")
    }

    /** The usual rule: each layer is accessed from above only. The other direction and the own layer do not warn. */
    fun testDependencyOnALayerThatMayNotBeAccessedWarnsWhereItIs() {
        addRules(
            layered(
                ".whereLayer(\"Web\").mayNotBeAccessedByAnyLayer().whereLayer(\"Service\").mayOnlyBeAccessedByLayers(\"Web\")" +
                    ".whereLayer(\"Data\").mayOnlyBeAccessedByLayers(\"Service\")",
            ),
        )

        configure("web", "class Controller { Page page; com.example.service.Shop shop; com.example.data.Table table; }")
        assertEquals(listOf("rule0" to "Table"), warningsByRule())
        assertEquals(
            listOf(
                ruleLine("LayerRules.rule0", "Layered architecture considering only dependencies in layers"),
                "Dependency on 'com.example.data.Table' (field type) from layer 'Web' to layer 'Data', which violates " +
                    "'whereLayer(Data).mayOnlyBeAccessedByLayers(Service)'",
            ),
            warningLines("rule0"),
        )

        configure("data", "class Repository { void run() { Table.read(); com.example.service.Shop.sell(); com.example.web.Page.open(); } }")
        assertEquals(listOf("rule0" to "sell", "rule0" to "open"), warningsByRule())
    }

    /** A constraint on what a layer accesses, with the same positions. */
    fun testDependencyOfALayerThatMayNotAccessTheTargetWarns() {
        addRules(layered(".whereLayer(\"Data\").mayNotAccessAnyLayer().whereLayer(\"Web\").mayOnlyAccessLayers(\"Service\")"))

        configure("data", "class Repository { Table table; com.example.service.Shop shop; com.example.util.Texts texts; String name; }")
        assertEquals(listOf("rule0" to "Shop"), warningsByRule())
        assertEquals(
            "Dependency on 'com.example.service.Shop' (field type) from layer 'Data' to layer 'Service', which violates " +
                "'whereLayer(Data).mayNotAccessAnyLayer'",
            warningLines("rule0").last(),
        )

        configure("web", "class Controller { com.example.service.Shop shop; com.example.data.Table table; }")
        assertEquals(listOf("rule0" to "Table"), warningsByRule())
        configure("service", "class Seller { com.example.web.Page page; com.example.data.Table table; }")
        assertEquals(emptyList<Pair<String, String>>(), warningsByRule())
    }

    /**
     * The three considered sets of dependencies differ in the classes of no layer, as origin and as target, and in those of
     * the JDK. A class of a layer that depends on its own layer never warns.
     */
    fun testConsideredDependenciesDecideAboutClassesInNoLayer() {
        val constraints = ".whereLayer(\"Service\").mayNotBeAccessedByAnyLayer().whereLayer(\"Service\").mayNotAccessAnyLayer()"
        addRules(
            layered(constraints),
            layered(constraints, "consideringAllDependencies()"),
            layered(constraints, "consideringOnlyDependenciesInAnyPackage(\"com.example..\")"),
        )

        configure("util", "interface Joiner { com.example.service.Shop shop(); String text(); }")
        assertEquals(listOf("rule1" to "Shop", "rule2" to "Shop"), warningsByRule())
        assertTrue(warningLines("rule1").toString(), " from no layer to layer 'Service', " in warningLines("rule1").last())

        configure("service", "interface Seller { Shop shop(); com.example.util.Texts texts(); String text(); }")
        assertEquals(listOf("rule1" to "Texts", "rule2" to "Texts", "rule1" to "String"), warningsByRule())
    }

    /** One warning names every constraint that a dependency violates, and the array around the class adds no second one. */
    fun testOneWarningPerDependencyNamesEveryViolatedConstraint() {
        addRules(layered(".whereLayer(\"Data\").mayNotAccessAnyLayer().whereLayer(\"Web\").mayNotBeAccessedByAnyLayer()"))
        configure("data", "interface Repository { com.example.web.Page page(); com.example.web.Page[] pages(); com.example.service.Shop shop(); }")

        assertEquals(listOf("rule0" to "Page", "rule0" to "Page", "rule0" to "Shop"), warningsByRule())
        assertEquals(
            "Dependency on 'com.example.web.Page' (return type) from layer 'Data' to layer 'Web', which violates " +
                "'whereLayer(Data).mayNotAccessAnyLayer', 'whereLayer(Web).mayNotBeAccessedByAnyLayer'",
            warningLines("rule0").last(),
        )
    }

    /** A package that two layers match is in both: a dependency is allowed when one of the two is. */
    fun testAClassInTwoLayersMayBeAccessedThroughEitherLayer() {
        addRules(
            layered(
                ".layer(\"Shared\").definedBy(\"..util..\", \"..service..\").whereLayer(\"Web\").mayOnlyAccessLayers(\"Shared\")" +
                    ".whereLayer(\"Service\").mayNotAccessAnyLayer()",
            ),
        )
        configure("web", "interface Controller { com.example.service.Shop shop(); com.example.util.Texts texts(); com.example.data.Table table(); }")
        assertEquals(listOf("rule0" to "Table"), warningsByRule())

        configure("service", "interface Seller { com.example.util.Texts texts(); }")
        assertEquals(listOf("rule0" to "Texts"), warningsByRule())
        assertTrue(warningLines("rule0").toString(), " from layers 'Service', 'Shared' to layer 'Shared', " in warningLines("rule0").last())
    }

    /** An ignored dependency names the binary names of both classes; for an array type that is not the name of its element. */
    fun testIgnoredDependencyDoesNotWarn() {
        addRules(
            layered(".whereLayer(\"Web\").mayNotAccessAnyLayer().ignoreDependency(\"com.example.web.Controller\", \"com.example.service.Shop\")"),
            layered(".whereLayer(\"Web\").mayNotAccessAnyLayer().ignoreDependency(com.example.web.Page.class, com.example.service.Shop.class)"),
        )
        configure("web", "interface Controller { com.example.service.Shop shop(); com.example.data.Table table(); interface Inner { com.example.service.Shop shop(); } }")

        assertEquals(
            listOf("rule1" to "Shop", "rule0" to "Table", "rule1" to "Table", "rule0" to "Shop", "rule1" to "Shop"),
            warningsByRule(),
        )
        assertEquals(emptySet<Pair<String, String>>(), withheld(myFixture.file))
    }

    /**
     * javac numbers a local or anonymous class, so an ignored dependency of `Pages$1` may be that of either class: both
     * verdicts are withheld. The class around them has a name that decides, and a name that no number completes does too.
     */
    fun testIgnoredDependencyOfANumberedClassIsWithheld() {
        addRules(
            layered(".whereLayer(\"Web\").mayNotAccessAnyLayer().ignoreDependency(\"com.example.web.Pages$1\", \"com.example.service.Shop\")"),
            layered(".whereLayer(\"Web\").mayNotAccessAnyLayer().ignoreDependency(\"com.example.web.Other$1\", \"com.example.service.Shop\")"),
        )
        configure(
            "web",
            """
            interface Pages {
                Runnable FIRST = new Runnable() { public void run() { com.example.service.Shop.sell(); } };
                Runnable SECOND = new Runnable() { public void run() { com.example.service.Shop.sell(); } };
                com.example.service.Shop shop();
            }
            """.trimIndent(),
        )

        assertEquals(listOf("rule1" to "sell", "rule1" to "sell", "rule0" to "Shop", "rule1" to "Shop"), warningsByRule())
        assertEquals(setOf("rule0" to "sell"), withheld(myFixture.file))
    }

    /**
     * The class that javac writes for an enum `switch`, `Dispatcher$1`, depends on the enum as well, and an ignored dependency
     * of the class that holds the `switch` does not name it: the warning says so. An ignored `Dispatcher$1` may be that class,
     * which withholds the verdict. The class belongs to the top-level class, also for a `switch` in a nested one.
     */
    fun testIgnoredDependencyOfAClassWithAnEnumSwitchLeavesItsGeneratedClass() {
        addSource("data", "State", "public enum State { OPEN, DONE }")
        fun ignoring(vararg origins: String) = layered(
            ".whereLayer(\"Web\").mayNotAccessAnyLayer()" +
                origins.joinToString("") { ".ignoreDependency(\"com.example.web.$it\", \"com.example.data.State\")" },
        )
        addRules(
            ignoring(),
            ignoring("Dispatcher"),
            ignoring("Dispatcher", "Dispatcher\$1"),
            ignoring("Dispatcher\$Nested"),
            ignoring("Dispatcher", "Dispatcher\$Nested", "Dispatcher\$Nested\$1"),
        )
        val switch = "(com.example.data.State %1\$s) { switch (%1\$s) { case OPEN: return 1; default: return 0; } }"
        configure("web", "interface Dispatcher { static int read${switch.format("outer")} interface Nested { static int read${switch.format("inner")} } }")

        val warnings = warningsByRule()
        assertEquals(listOf("State", "State", "inner", "outer"), warnings.filter { it.first == "rule0" }.map { it.second }.sorted())
        assertEquals(listOf("State", "inner", "outer"), warnings.filter { it.first == "rule1" }.map { it.second }.sorted())
        assertEquals(listOf("State", "inner"), warnings.filter { it.first == "rule2" }.map { it.second }.sorted())
        assertEquals(listOf("State", "inner", "outer"), warnings.filter { it.first == "rule3" }.map { it.second }.sorted())
        assertEquals(listOf("inner", "outer"), warnings.filter { it.first == "rule4" }.map { it.second }.sorted())
        assertEquals(setOf("rule2" to "outer"), withheld(myFixture.file))

        val generatedClassLine = ArchUnitLensBundle.message("inspection.problem.layerDependency.switchMapClass", "Dispatcher")
        fun rulesWarningForTheGeneratedClass(selector: String) = myFixture.doHighlighting().archUnitLensWarningsByRule()
            .filter { (_, info) -> info.text == selector && generatedClassLine in info.description.lines() }
            .mapTo(sortedSetOf()) { (rule, _) -> rule }
        assertEquals(setOf("rule1", "rule4"), rulesWarningForTheGeneratedClass("outer"))
        assertEquals(setOf("rule3", "rule4"), rulesWarningForTheGeneratedClass("inner"))
    }

    /**
     * ArchUnit checks who accesses a layer on the imported classes of the layer only. A target outside the scope of the test
     * class is not imported, and a library class in the scope may be, which withholds the verdict. A constraint on what the
     * layer of this class accesses does not need the target to be imported.
     */
    fun testAConstraintOnWhoAccessesALayerNeedsItsClassToBeImported() {
        val onTarget = ".layer(\"Jdk\").definedBy(\"java..\").whereLayer(\"Jdk\").mayNotBeAccessedByAnyLayer().whereLayer(\"Service\").mayNotBeAccessedByAnyLayer()"
        addRules(layered(onTarget))
        addRules(layered(onTarget), className = "WebRules", packages = "com.example.web", prefix = "web")
        addRules(
            layered(".whereLayer(\"Web\").mayNotAccessAnyLayer()"),
            className = "WebAccessRules",
            packages = "com.example.web",
            prefix = "access",
        )
        configure("web", "interface Controller { com.example.service.Shop shop(); String[] texts(); int[] numbers(); }")

        assertEquals(listOf("access0" to "Shop", "rule0" to "Shop"), warningsByRule().sortedBy { it.first })
        assertEquals(setOf("rule0" to "String"), withheld(myFixture.file).mapTo(HashSet()) { (rule, text) -> rule to text.removeSuffix("[]") })
    }

    /**
     * A class of another JVM language has a file that tells nothing about the class file that ArchUnit imports, so whether a
     * rule checks who accesses it is withheld. Its package decides a constraint on what this class accesses.
     */
    fun testAConstraintOnWhoAccessesALayerIsWithheldForATargetOfAnotherJvmLanguage() {
        val declaringFile = myFixture.addFileToProject("com/example/service/kt/Foreign.kt", "package com.example.service.kt")
        val foreign = object : LightPsiClassBuilder(declaringFile, "Foreign") {
            override fun getQualifiedName(): String = "com.example.service.kt.Foreign"

            override fun getContainingFile(): PsiFile = declaringFile
        }
        foreign.modifierList.addModifier(PsiModifier.PUBLIC)
        PsiElementFinder.EP.getPoint(project).registerExtension(
            object : PsiElementFinder() {
                override fun findClass(qualifiedName: String, scope: GlobalSearchScope): PsiClass? = foreign.takeIf { qualifiedName == it.qualifiedName }

                override fun findClasses(qualifiedName: String, scope: GlobalSearchScope): Array<PsiClass> = listOfNotNull(findClass(qualifiedName, scope)).toTypedArray()

                override fun getClasses(
                    psiPackage: PsiPackage,
                    scope: GlobalSearchScope,
                ): Array<PsiClass> = if (psiPackage.qualifiedName == "com.example.service.kt") arrayOf(foreign) else PsiClass.EMPTY_ARRAY
            },
            testRootDisposable,
        )
        addRules(
            layered(".whereLayer(\"Service\").mayNotBeAccessedByAnyLayer()"),
            layered(".whereLayer(\"Web\").mayNotAccessAnyLayer()"),
        )
        configure("web", "interface Controller { com.example.service.kt.Foreign foreign(); com.example.service.Shop shop(); }")

        assertEquals(listOf("rule1" to "Foreign", "rule0" to "Shop", "rule1" to "Shop"), warningsByRule())
        assertEquals(setOf("rule0" to "Foreign"), withheld(myFixture.file))
    }

    /** A dependency whose class is not found, or whose owner is not proven, is withheld, also next to a certain one. */
    fun testUndecidedTargetIsWithheld() {
        addRules(layered(".whereLayer(\"Web\").mayNotAccessAnyLayer()", "consideringAllDependencies()"))
        configure(
            "web",
            "interface Controller { static int hash(Controller other) { com.example.service.Shop.sell(); return other.hashCode(); } }",
        )

        module.withSdk(registerTestJdk(testRootDisposable, "JDK unknown (test)", "unknown")) {
            assertEquals(listOf("rule0" to "sell"), warningsByRule())
            assertEquals(setOf("rule0" to "hashCode"), withheld(myFixture.file))
        }
    }

    /** javac removes the code of a branch that a constant condition rules out, with its dependencies. */
    fun testRemovedCodeDoesNotWarn() {
        addRules(layered(".whereLayer(\"Web\").mayNotAccessAnyLayer()"))
        configure(
            "web",
            """
            interface Controller {
                static void run(boolean flag) {
                    if (false) { com.example.service.Shop.sell(); }
                    if (flag) { com.example.data.Table.read(); }
                }
            }
            """.trimIndent(),
        )

        assertEquals(listOf("rule0" to "read"), warningsByRule())
        assertEquals(emptySet<Pair<String, String>>(), withheld(myFixture.file))
    }

    /** The rule line is the start of ArchUnit's description, or the text of `as(...)`, and the reason has its own line. */
    fun testTheWarningNamesTheDescriptionAndTheReason() {
        addRules(
            layered(".whereLayer(\"Web\").mayNotAccessAnyLayer().as(\"The layers of the shop\").because(\"pages are shown only\")"),
            layered(".whereLayer(\"Web\").mayNotAccessAnyLayer()", "consideringOnlyDependenciesInAnyPackage(\"com.example..\", \"org.example..\")"),
        )
        configure("web", "interface Controller { com.example.service.Shop shop(); }")

        assertEquals(
            listOf(
                ruleLine("LayerRules.rule0", "The layers of the shop"),
                ruleLine(
                    "LayerRules.rule1",
                    "Layered architecture considering only dependencies in any package ['com.example..', 'org.example..']",
                ),
                "Dependency on 'com.example.service.Shop' (return type) from layer 'Web' to layer 'Service', which violates " +
                    "'whereLayer(Web).mayNotAccessAnyLayer'",
                "Reason for 'LayerRules.rule0': pages are shown only",
            ),
            warningLines("rule0"),
        )
    }

    /** A layer rule is a rule about dependencies, so the setting of that family turns it off. */
    fun testTheDependencyFamilyTurnsLayerRulesOff() {
        useDefaultSettingsUntilDisposed(testRootDisposable)
        addRules(layered(".whereLayer(\"Web\").mayNotAccessAnyLayer()"))
        configure("web", "interface Controller { com.example.service.Shop shop(); }")
        assertEquals(listOf("rule0" to "Shop"), warningsByRule())

        service<ArchUnitLensSettings>().state.dependencyRulesEnabled = false
        configure("web", "interface Dispatcher { com.example.service.Shop shop(); }")
        assertEquals(emptyList<Pair<String, String>>(), warningsByRule())
        assertTrue(explanation(), ArchUnitLensBundle.message("explain.skipped.familyDisabled") in explanation())
    }

    /** The explanation (#181) names the layer of the class and the constraints that apply to it, or why none does. */
    fun testExplanationShowsTheLayerAndItsConstraints() {
        addRules(
            layered(
                ".whereLayer(\"Service\").mayOnlyBeAccessedByLayers(\"Web\").whereLayer(\"Data\").mayNotAccessAnyLayer()" +
                    ".whereLayer(\"Web\").mayNotBeAccessedByAnyLayer()",
            ),
        )
        configure("data", "interface Repository { com.example.service.Shop shop(); com.example.web.Page page(); Table table(); }")
        assertEquals(
            listOf(
                "LayerRules.rule0",
                "layers layer 'Data'",
                "should whereLayer(Service).mayOnlyBeAccessedByLayers(Web) " + ArchUnitLensBundle.message("explain.perDependency.layerOrigin"),
                "should whereLayer(Data).mayNotAccessAnyLayer " + ArchUnitLensBundle.message("explain.perDependency.layerTarget"),
                "should whereLayer(Web).mayNotBeAccessedByAnyLayer " + ArchUnitLensBundle.message("explain.perDependency.layerOrigin"),
                "→ warnings on dependencies in this class: 2 shown, 0 suppressed",
            ),
            explanation().lines().map { it.trim().replace(Regex(" {2,}"), " ") }.dropWhile { it != "LayerRules.rule0" }.takeWhile(String::isNotEmpty)
                .filterNot { it.startsWith(ArchUnitLensBundle.message("explain.step.scope")) },
        )
        assertEquals(2, warningsByRule().size)

        configure("util", "interface Joiner { com.example.service.Shop shop(); }")
        val skipped = ArchUnitLensBundle.message("explain.skipped.noLayerConstraint", "com.example.util", ArchUnitLensBundle.message("layers.none"))
        assertTrue(explanation(), skipped in explanation())
    }

    private fun explanation(): String = EvaluationExplanationFormatter.render(EvaluationExplainer.explainClass(project, (myFixture.file as PsiJavaFile).classes.first()))

    private fun addSource(packageName: String, name: String, declaration: String) {
        myFixture.addFileToProject("com/example/$packageName/$name.java", "package com.example.$packageName; $declaration")
    }

    /** Opens the source of a class in the package `com.example.`[packageName]. */
    private fun configure(packageName: String, declaration: String) {
        val name = checkNotNull(Regex("(?:class|interface) (\\w+)").find(declaration)).groupValues[1]
        val file = myFixture.addFileToProject("com/example/$packageName/$name.java", "package com.example.$packageName;\n$declaration")
        myFixture.configureFromExistingVirtualFile(file.virtualFile)
    }

    /** A rule with the calls [constraints] on the layers Web, Service, and Data that considers the dependencies [considered]. */
    private fun layered(
        constraints: String,
        considered: String = "consideringOnlyDependenciesInLayers()",
    ): String = "layeredArchitecture().$considered" +
        ".layer(\"Web\").definedBy(\"..web..\").layer(\"Service\").definedBy(\"..service..\").layer(\"Data\").definedBy(\"..data..\")$constraints"

    /** Adds the test class [className] for [packages] with the rules [initializers], named `rule0`, `rule1`, and so on after [prefix]. */
    private fun addRules(
        vararg initializers: String,
        className: String = "LayerRules",
        packages: String = "",
        prefix: String = "rule",
    ) {
        myFixture.addFileToProject(
            "src/test/java/com/example/rules/$className.java",
            """
            package com.example.rules;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "$packages") class $className {
            """.trimIndent() + initializers.withIndex().joinToString("") { (index, initializer) ->
                "\n    @ArchTest static final ArchRule $prefix$index = $initializer;"
            } + "\n}",
        )
    }

    /** The warnings of the configured file in document order, as the rule and the last name of the highlighted text. */
    private fun warningsByRule(): List<Pair<String, String>> = myFixture.doHighlighting().archUnitLensWarningsByRule()
        .sortedWith(compareBy({ (_, info) -> info.startOffset }, { (rule, _) -> rule }))
        .map { (rule, info) -> rule to myFixture.file.text.substring(info.startOffset, info.endOffset).substringAfterLast('.') }

    /** The lines of the first warning in document order that names [rule], which it may share with other rules. */
    private fun warningLines(rule: String): List<String> = myFixture.doHighlighting().archUnitLensWarnings()
        .filter { rule in violatedRuleNames(it.description).orEmpty() }
        .minBy { it.startOffset }
        .description.lines()
}

/** The withheld verdicts of [file], as the rule and the last name of the text of the element. */
internal fun withheld(file: PsiFile): Set<Pair<String, String>> {
    val withheld = WithheldVerdictCollector()
    val holder = ProblemsHolder(InspectionManager.getInstance(file.project), file, true)
    val visitor = ArchUnitLensInspection().buildVisitor(holder, ClassHierarchySession(), withheld = withheld)
    PsiTreeUtil.processElements(file) { element ->
        element.accept(visitor)
        true
    }
    return withheld.found.mapTo(HashSet()) { it.ruleId.name to it.range.substring(file.text).substringAfterLast('.') }
}
