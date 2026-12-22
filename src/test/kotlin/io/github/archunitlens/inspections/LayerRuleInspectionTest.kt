package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.components.service
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElementFinder
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiPackage
import com.intellij.psi.impl.compiled.ClsFileImpl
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
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.registerTestJdk
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.testing.withSdk
import io.github.archunitlens.ui.EvaluationExplanationFormatter

/**
 * Issue #168: a `layeredArchitecture()` or `onionArchitecture()` rule warns on each dependency that violates a constraint of
 * one of its layers, in the file of the class that has the dependency, also when the constraint is on who may access the layer
 * of the other class. The verdicts per class are compared with real ArchUnit in the `layerRule` and `onionRule` oracle
 * scenarios; these tests pin where a warning is, what it says, and which verdicts are withheld.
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

    /** The example rule of issue #168: a service may access the persistence layer and not the controllers. */
    fun testTheServiceOfTheUsualArchitectureMayNotAccessAController() {
        addSource("controller", "ShopController", "public class ShopController { public static void show() {} }")
        addSource("persistence", "Orders", "public class Orders { public static void save() {} }")
        addRules(
            "layeredArchitecture().consideringAllDependencies()" +
                ".layer(\"Controller\").definedBy(\"..controller..\")" +
                ".layer(\"Service\").definedBy(\"..service..\")" +
                ".layer(\"Persistence\").definedBy(\"..persistence..\")" +
                ".whereLayer(\"Controller\").mayNotBeAccessedByAnyLayer()" +
                ".whereLayer(\"Persistence\").mayOnlyBeAccessedByLayers(\"Service\")",
        )

        configure("service", "class Checkout { void run() { com.example.persistence.Orders.save(); com.example.controller.ShopController.show(); } }")
        assertEquals(listOf("rule0" to "show"), warningsByRule())
        configure("controller", "class OrderController { void run() { ShopController.show(); com.example.persistence.Orders.save(); } }")
        assertEquals(listOf("rule0" to "save"), warningsByRule())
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
        fun rulesWarningForTheGeneratedClass(selector: String) = myFixture.checkedHighlighting().archUnitLensWarningsByRule()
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
     * The file of a Groovy or Scala class is not a Java file to the IDE, and nothing tells whether ArchUnit imports the class,
     * so whether a rule checks who accesses it is withheld. Its package decides a constraint on what this class accesses.
     */
    fun testAConstraintOnWhoAccessesALayerIsWithheldForATargetWhoseFileIsNoJavaFile() {
        val source = myFixture.addFileToProject("com/example/service/other/Foreign.groovy", "package com.example.service.other")
        registerForeignClass("com.example.service.other", source)
        addRules(
            layered(".whereLayer(\"Service\").mayNotBeAccessedByAnyLayer()"),
            layered(".whereLayer(\"Web\").mayNotAccessAnyLayer()"),
        )
        configure("web", "interface Controller { com.example.service.other.Foreign foreign(); com.example.service.Shop shop(); }")

        assertEquals(listOf("rule1" to "Foreign", "rule0" to "Shop", "rule1" to "Shop"), warningsByRule())
        assertEquals(setOf("rule0" to "Foreign"), withheld(myFixture.file))
    }

    /**
     * A Kotlin light class is in a Java file whose virtual file is the Kotlin source and whose package is the one of the class,
     * so its import is decided as for a Java class. This class stands in for one: the test setup has no Kotlin plugin.
     */
    fun testATargetInTheFileOfALightClassIsImportedLikeAJavaClass() {
        val source = myFixture.addFileToProject("com/example/service/kt/Foreign.kt", "package com.example.service.kt")
        val lightClassFile = object : ClsFileImpl(source.viewProvider) {
            override fun getVirtualFile(): VirtualFile = source.virtualFile

            override fun getPackageName(): String = "com.example.service.kt"
        }
        registerForeignClass("com.example.service.kt", lightClassFile)
        addRules(layered(".whereLayer(\"Service\").mayNotBeAccessedByAnyLayer()"))
        addRules(layered(".whereLayer(\"Service\").mayNotBeAccessedByAnyLayer()"), className = "WebRules", packages = "com.example.web", prefix = "web")
        configure("web", "interface Controller { com.example.service.kt.Foreign foreign(); }")

        assertEquals(listOf("rule0" to "Foreign"), warningsByRule())
        assertEquals(emptySet<Pair<String, String>>(), withheld(myFixture.file))
    }

    /** Lets Java code refer to a public class `Foreign` of [packageName], declared in [file] and not in Java. */
    private fun registerForeignClass(
        packageName: String,
        file: PsiFile,
    ) {
        val foreign = object : LightPsiClassBuilder(file, "Foreign") {
            override fun getQualifiedName(): String = "$packageName.Foreign"

            override fun getContainingFile(): PsiFile = file
        }
        foreign.modifierList.addModifier(PsiModifier.PUBLIC)
        PsiElementFinder.EP.getPoint(project).registerExtension(
            object : PsiElementFinder() {
                override fun findClass(qualifiedName: String, scope: GlobalSearchScope): PsiClass? = foreign.takeIf { qualifiedName == it.qualifiedName }

                override fun findClasses(qualifiedName: String, scope: GlobalSearchScope): Array<PsiClass> = listOfNotNull(findClass(qualifiedName, scope)).toTypedArray()

                override fun getClasses(
                    psiPackage: PsiPackage,
                    scope: GlobalSearchScope,
                ): Array<PsiClass> = if (psiPackage.qualifiedName == packageName) arrayOf(foreign) else PsiClass.EMPTY_ARRAY
            },
            testRootDisposable,
        )
    }

    /**
     * The name of a local class has a number of javac, so an ignored `Dispatcher$1Local` may be the class that holds the
     * `switch`, but it is not the class that javac writes for it: one verdict is withheld and the other one warns.
     */
    fun testUndecidedClassWithAnEnumSwitchIsWithheldNextToItsGeneratedClass() {
        addSource("data", "State", "public enum State { OPEN, DONE }")
        addRules(layered(".whereLayer(\"Web\").mayNotAccessAnyLayer().ignoreDependency(\"com.example.web.Dispatcher\$1Local\", \"com.example.data.State\")"))
        configure(
            "web",
            """
            interface Dispatcher {
                static void run() {
                    class Local { int read(com.example.data.State state) { switch (state) { case OPEN: return 1; default: return 0; } } }
                }
            }
            """.trimIndent(),
        )

        assertEquals(listOf("rule0" to "state"), warningsByRule())
        assertEquals(ArchUnitLensBundle.message("inspection.problem.layerDependency.switchMapClass", "Dispatcher"), warningLines("rule0").last())
        assertEquals(setOf("rule0" to "State", "rule0" to "state"), withheld(myFixture.file))
    }

    /**
     * A dependency rule has no part for the class that javac writes for an enum `switch`: the one of an enum on itself does not
     * warn, although the generated class `Mode$1` depends on `Mode`. The one of another class does.
     */
    fun testDependencyRuleDoesNotCountTheGeneratedClassOfAnEnumSwitch() {
        addSource("data", "Mode", "public enum Mode { ON, OFF; int code() { switch (this) { case ON: return 1; default: return 0; } } }")
        myFixture.addFileToProject(
            "src/test/java/com/example/rules/DependencyRules.java",
            """
            package com.example.rules;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class DependencyRules {
                @com.tngtech.archunit.junit.ArchTest static final com.tngtech.archunit.lang.ArchRule no_mode =
                    noClasses().should().dependOnClassesThat().haveSimpleName("Mode");
            }
            """.trimIndent(),
        )
        configure("web", "interface Reader { static int read(com.example.data.Mode mode) { switch (mode) { case ON: return 1; default: return 0; } } }")
        assertEquals(listOf("no_mode" to "Mode", "no_mode" to "mode"), warningsByRule())

        myFixture.configureFromTempProjectFile("com/example/data/Mode.java")
        assertEquals(emptyList<Pair<String, String>>(), warningsByRule())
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

    /** Each part of an onion is accessed from the parts around it only, an adapter by no other class, and no part from outside. */
    fun testOnionArchitectureWarnsOnEachAccessFromFurtherInside() {
        addSource("jobs", "Job", "public class Job {}")
        addRules(onion(".applicationServices(\"..util..\").adapter(\"rest\", \"..web..\").adapter(\"batch\", \"..jobs..\")"))
        val everything = "com.example.data.Table model(); com.example.service.Shop service(); com.example.util.Texts application(); com.example.web.Page rest(); com.example.jobs.Job batch();"

        fun warnedTargetsOf(packageName: String): List<String> {
            configure(packageName, "interface Uses${packageName.replaceFirstChar(Char::uppercase)} { $everything }")
            assertEquals(emptySet<Pair<String, String>>(), withheld(myFixture.file))
            return warningsByRule().map { it.second }
        }
        assertEquals(
            mapOf(
                "data" to listOf("Shop", "Texts", "Page", "Job"),
                "service" to listOf("Texts", "Page", "Job"),
                "util" to listOf("Page", "Job"),
                "web" to listOf("Job"),
                "jobs" to listOf("Page"),
                "config" to listOf("Table", "Shop", "Texts", "Page", "Job"),
            ),
            listOf("data", "service", "util", "web", "jobs", "config").associateWith(::warnedTargetsOf),
        )
    }

    /** The layers and constraints have the names that ArchUnit gives them; the rule line is the start of its description. */
    fun testTheWarningOfAnOnionArchitectureNamesTheLayersThatArchUnitDerives() {
        addRules(onion(".adapter(\"rest\", \"..web..\").because(\"the model is stable\")"), onion(".adapter(\"rest\", \"..web..\").as(\"The onion of the shop\")"))

        configure("util", "interface Joiner { com.example.data.Table table(); }")
        assertEquals(
            listOf(
                ruleLine("LayerRules.rule0", "Onion architecture"),
                ruleLine("LayerRules.rule1", "The onion of the shop"),
                "Dependency on 'com.example.data.Table' (return type) from no layer to layer 'domain model', which violates " +
                    "'whereLayer(domain model).mayOnlyBeAccessedByLayers(domain service, application service, adapter)'",
                "Reason for 'LayerRules.rule0': the model is stable",
            ),
            warningLines("rule0"),
        )
        configure("service", "interface Seller { com.example.web.Page page(); }")
        assertEquals(
            "Dependency on 'com.example.web.Page' (return type) from layer 'domain service' to layers 'adapter', 'rest adapter', which violates " +
                "'whereLayer(rest adapter).mayNotBeAccessedByAnyLayer'",
            warningLines("rule1").last { it.startsWith("Dependency") },
        )
    }

    /** A class in two parts may access what either may, and an adapter whose packages contain another one is no other adapter. */
    fun testAClassInTwoOnionPartsMayAccessWhatEitherMay() {
        addRules(onion(".adapter(\"rest\", \"..web..\", \"..service..\").adapter(\"all\", \"..web..\", \"..util..\")"))

        configure("service", "interface Seller { com.example.web.Page page(); com.example.util.Texts texts(); com.example.data.Table table(); }")
        assertEquals(listOf("rule0" to "Page", "rule0" to "Texts"), warningsByRule())
        configure("web", "interface Controller { com.example.service.Shop shop(); com.example.util.Texts texts(); }")
        assertEquals(emptyList<Pair<String, String>>(), warningsByRule())
        configure("util", "interface Joiner { com.example.service.Shop shop(); com.example.web.Page page(); }")
        assertEquals(listOf("rule0" to "Shop", "rule0" to "Page"), warningsByRule())
    }

    /**
     * Every constraint of an onion is on who accesses a part, which ArchUnit checks on the imported classes of the part: a
     * class outside of the scope of the test class is none, and whether a library class in the scope is one is withheld.
     */
    fun testAnOnionPartNeedsItsClassToBeImported() {
        val rule = "onionArchitecture().domainModels(\"..data..\", \"java..\").adapter(\"rest\", \"..service..\")"
        addRules(rule)
        addRules(rule, className = "WebRules", packages = "com.example.web", prefix = "web")
        addRules(rule, className = "DataRules", packages = "com.example.web\", \"com.example.data", prefix = "data")
        configure("web", "interface Controller { com.example.data.Table table(); com.example.service.Shop shop(); String text(); int number(); }")

        assertEquals(listOf("data0" to "Table", "rule0" to "Table", "rule0" to "Shop"), warningsByRule())
        assertEquals(setOf("rule0" to "String"), withheld(myFixture.file))
    }

    /** The class that javac writes for an enum `switch` accesses the part of the enum as well, as in a layered architecture. */
    fun testIgnoredDependencyOfAnOnionArchitectureLeavesTheGeneratedClassOfAnEnumSwitch() {
        addSource("data", "State", "public enum State { OPEN, DONE }")
        fun ignoring(vararg origins: String) = onion(origins.joinToString("") { ".ignoreDependency(\"com.example.web.$it\", \"com.example.data.State\")" })
        addRules(ignoring(), ignoring("Dispatcher"), ignoring("Dispatcher", "Dispatcher\$1"), ignoring("Other"))
        configure("web", "interface Dispatcher { static int read(com.example.data.State state) { switch (state) { case OPEN: return 1; default: return 0; } } }")

        val warnings = warningsByRule().groupBy({ it.first }, { it.second })
        val withoutIgnored = listOf("State", "state")
        assertEquals(mapOf("rule0" to withoutIgnored, "rule1" to listOf("state"), "rule3" to withoutIgnored), warnings)
        assertEquals(setOf("rule2" to "state"), withheld(myFixture.file))
        assertEquals(ArchUnitLensBundle.message("inspection.problem.layerDependency.switchMapClass", "Dispatcher"), warningLines("rule1").last { "Dispatcher" in it })
    }

    /** The explanation lists only the constraints on parts that have packages: the application of this rule has none. */
    fun testExplanationOfAnOnionArchitectureShowsTheConstraintsOnItsParts() {
        addRules(onion(".adapter(\"rest\", \"..web..\")"))
        configure("data", "interface Repository { com.example.service.Shop shop(); com.example.web.Page page(); }")
        val origin = ArchUnitLensBundle.message("explain.perDependency.layerOrigin")
        assertEquals(
            listOf(
                "layers layer 'domain model'",
                "should whereLayer(domain service).mayOnlyBeAccessedByLayers(application service, adapter) $origin",
                "should whereLayer(rest adapter).mayNotBeAccessedByAnyLayer $origin",
                "→ warnings on dependencies in this class: 2 shown, 0 suppressed",
            ),
            explanation().lines().map { it.trim().replace(Regex(" {2,}"), " ") }.filter { line -> listOf("layers ", "should ", "→ ").any(line::startsWith) },
        )

        configure("web", "interface Controller { com.example.service.Shop shop(); }")
        val adapterLayers = ArchUnitLensBundle.message("layers.several", "'adapter', 'rest adapter'")
        val skipped = ArchUnitLensBundle.message("explain.skipped.noLayerConstraint", "com.example.web", adapterLayers)
        assertTrue(explanation(), skipped in explanation())
    }

    /**
     * Class initialization runs both fields before ArchUnit evaluates a rule, so `tolerant` relaxes the rule of `onion` as well,
     * and a warning from the initializer of `onion` alone would be a false positive. The same chain in an `ArchRule` field warns.
     */
    fun testAnOnionArchitectureThatAnotherFieldChangesDoesNotWarn() {
        myFixture.addFileToProject(
            "src/test/java/com/example/rules/SharedRules.java",
            """
            package com.example.rules;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import com.tngtech.archunit.library.Architectures.OnionArchitecture;
            import static com.tngtech.archunit.library.Architectures.onionArchitecture;
            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class SharedRules {
                @ArchTest static final OnionArchitecture onion = onionArchitecture()
                        .domainModels("..model..").adapter("web", "..web..").withOptionalLayers(true);
                @ArchTest static final ArchRule tolerant = onion.ignoreDependency("com.example.model.Order", "com.example.web.Page");
                @ArchTest static final ArchRule own_chain = onionArchitecture()
                        .domainModels("..model..").adapter("web", "..web..").withOptionalLayers(true);
                @ArchTest private static final OnionArchitecture unused = onionArchitecture()
                        .domainModels("..model..").adapter("web", "..web..").withOptionalLayers(true);
            }
            """.trimIndent(),
        )
        configure("model", "class Order { com.example.web.Page page; }")

        assertEquals(listOf("own_chain" to "Page", "unused" to "Page"), warningsByRule())
    }

    /**
     * Lombok gives `exposed` a getter, through which any class can relax the rule. Nothing in the rule file shows that, so a
     * warning would be a false positive. The same field without the annotation warns.
     */
    fun testAnOnionArchitectureWithAGeneratedGetterDoesNotWarn() {
        myFixture.addFileToProject("lombok/Getter.java", "package lombok; public @interface Getter {}")
        myFixture.addFileToProject(
            "src/test/java/com/example/rules/ExposedRules.java",
            """
            package com.example.rules;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.library.Architectures.OnionArchitecture;
            import lombok.Getter;
            import static com.tngtech.archunit.library.Architectures.onionArchitecture;
            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class ExposedRules {
                @ArchTest @Getter private static final OnionArchitecture exposed = onionArchitecture()
                        .domainModels("..model..").adapter("web", "..web..").withOptionalLayers(true);
                @ArchTest private static final OnionArchitecture hidden = onionArchitecture()
                        .domainModels("..model..").adapter("web", "..web..").withOptionalLayers(true);
            }
            """.trimIndent(),
        )
        configure("model", "class Order { com.example.web.Page page; }")

        assertEquals(listOf("hidden" to "Page"), warningsByRule())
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

    /** An onion rule with the domain model `..data..`, the domain services `..service..`, and the calls [calls]. */
    private fun onion(calls: String): String = "onionArchitecture().domainModels(\"..data..\").domainServices(\"..service..\")$calls"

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
            import static com.tngtech.archunit.library.Architectures.onionArchitecture;
            @com.tngtech.archunit.junit.AnalyzeClasses(packages = {"$packages"}) class $className {
            """.trimIndent() + initializers.withIndex().joinToString("") { (index, initializer) ->
                "\n    @ArchTest static final ArchRule $prefix$index = $initializer;"
            } + "\n}",
        )
    }

    /** The warnings of the configured file in document order, as the rule and the last name of the highlighted text. */
    private fun warningsByRule(): List<Pair<String, String>> = myFixture.checkedHighlighting().archUnitLensWarningsByRule()
        .sortedWith(compareBy({ (_, info) -> info.startOffset }, { (rule, _) -> rule }))
        .map { (rule, info) -> rule to myFixture.file.text.substring(info.startOffset, info.endOffset).substringAfterLast('.') }

    /** The lines of the first warning in document order that names [rule], which it may share with other rules. */
    private fun warningLines(rule: String): List<String> = myFixture.checkedHighlighting().archUnitLensWarnings()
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
