package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElementFinder
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiPackage
import com.intellij.psi.impl.light.LightPsiClassBuilder
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.evaluator.ClassHierarchySession
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.registerTestJdk
import io.github.archunitlens.testing.withSdk

/**
 * Issue #167: an `onlyDependOnClassesThat()` or `onlyAccessClassesThat()` rule warns on each dependency or access whose
 * target its leaf does not select. Every dependency of a selected class is evaluated, so these tests pin that the usual
 * ones of a class, on itself, its package, the JDK, and primitive types, neither warn nor withhold a verdict. The
 * verdicts per class are compared with real ArchUnit in the `onlyRule` oracle scenarios.
 */
class OnlyRuleInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        mapOf(
            "Infra" to "public class Infra { public static int value; public static void run() {} public void work() {} }",
            "Legacy" to "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Legacy {}",
            "OldRepository" to "@Legacy public class OldRepository implements Port { public static OldRepository create() { return null; } }",
            "Port" to "public interface Port {}",
        ).forEach { (name, body) -> myFixture.addFileToProject("com/example/infra/$name.java", "package com.example.infra; $body") }
    }

    /**
     * The usual form: a layer may use itself and the JDK. The own class, its package, the JDK, primitive types, and their
     * arrays do not warn. An access rule leaves out the types that the class only names.
     */
    fun testLayerRuleWarnsOnEachDependencyOutsideTheAllowedPackages() {
        addRules(
            """classes().that().resideInAPackage("..domain..").should().onlyDependOnClassesThat().resideInAnyPackage("..domain..", "java..")""",
            """classes().that().resideInAPackage("..domain..").should().onlyAccessClassesThat().resideInAnyPackage("..domain..", "java..")""",
        )
        myFixture.addFileToProject("com/example/domain/Line.java", "package com.example.domain; public record Line(int quantity) {}")
        val file = myFixture.configureByText("Order.java", ORDER)

        val warnings = warningsByRule().groupBy({ it.first }, { it.second })
        assertEquals(listOf("Infra", "work", "run"), warnings["rule0"])
        assertEquals(listOf("work", "run"), warnings["rule1"])
        assertEquals(emptySet<Pair<String, String>>(), withheld(file))
        assertEquals(
            listOf(
                ArchUnitLensBundle.message("inspection.problem.dependencyNotAllowed", category("fieldType"), "com.example.infra.Infra", ALLOWED),
                ArchUnitLensBundle.message("inspection.problem.accessNotAllowed", category("methodCall"), "com.example.infra.Infra", ALLOWED),
            ),
            listOf(violations("rule0").first(), violations("rule1").first()),
        )
    }

    /**
     * A target that packages do not decide is evaluated on each target class, most of which are JDK classes that the leaf
     * selects. No leaf withholds the verdict on one of them, or on an array.
     */
    fun testClassTargetsAreDecidedForJdkClassesAndArrays() {
        addRules(
            """classes().that().resideInAPackage("..domain..").should().onlyDependOnClassesThat().haveSimpleNameNotEndingWith("Repository")""",
            """classes().that().resideInAPackage("..domain..").should().onlyDependOnClassesThat().areNotAnnotatedWith(com.example.infra.Legacy.class)""",
            """classes().that().resideInAPackage("..domain..").should().onlyDependOnClassesThat().areNotAssignableTo(com.example.infra.Port.class)""",
            """classes().that().resideInAPackage("..domain..").should().onlyDependOnClassesThat().arePublic()""",
            """classes().that().resideInAPackage("..domain..").should().onlyAccessClassesThat().haveSimpleNameNotEndingWith("Repository")""",
        )
        myFixture.addFileToProject("com/example/domain/Line.java", "package com.example.domain; public record Line(int quantity) {}")
        val order = myFixture.configureByText("Order.java", ORDER)

        assertEquals(emptyList<Pair<String, String>>(), warningsByRule())
        assertEquals(emptySet<Pair<String, String>>(), withheld(order))

        val user = myFixture.configureByText(
            "User.java",
            """
            package com.example.domain;
            import com.example.infra.OldRepository;
            class User {
                OldRepository one;
                OldRepository[] many;
                Object create() { return OldRepository.create(); }
            }
            class Hidden { User user; }
            """.trimIndent(),
        )

        val warnings = warningsByRule().groupBy({ it.first }, { it.second })
        listOf("rule0", "rule1", "rule2").forEach { rule -> assertEquals(rule, listOf("OldRepository", "OldRepository", "create"), warnings[rule]) }
        assertEquals(listOf("User"), warnings["rule3"])
        assertEquals(listOf("create"), warnings["rule4"])
        assertEquals(emptySet<Pair<String, String>>(), withheld(user))
    }

    /** ArchUnit reads no dependency of a class on itself, but its accesses to itself, also those that javac writes. */
    fun testClassMayDependOnItselfButItsAccessesToItselfCount() {
        addRules(
            """classes().that().haveSimpleName("Node").should().onlyDependOnClassesThat().resideInAPackage("java..")""",
            """classes().that().haveSimpleName("Node").should().onlyAccessClassesThat().resideInAPackage("java..")""",
        )
        myFixture.configureByText(
            "Node.java",
            """
            package com.example.app;
            class Node {
                Node next;
                int depth = 1;
                Node last() { return next == null ? this : next.last(); }
                com.example.infra.Infra infra;
            }
            """.trimIndent(),
        )

        assertEquals(listOf("rule1" to "depth", "rule1" to "next", "rule1" to "next", "rule1" to "last", "rule0" to "Infra"), warningsByRule())
    }

    /**
     * A rule that does not allow the JDK: ArchUnit reads a dependency of every class on its implicit superclass, which Lens
     * has no element for and does not report (a known difference), and the constructor call of the implicit `super()`,
     * which an access rule reports on the name of the class.
     */
    fun testImplicitSuperclassIsReportedForItsConstructorCallOnly() {
        addRules(
            """classes().that().resideInAPackage("..app..").should().onlyDependOnClassesThat().resideInAPackage("..app..")""",
            """classes().that().resideInAPackage("..app..").should().onlyAccessClassesThat().resideInAPackage("..app..")""",
        )
        myFixture.configureByText(
            "Plain.java",
            """
            package com.example.app;
            class Plain { }
            enum Mode { ON }
            record Point(int x) { }
            interface Port { Plain plain(int value); }
            class Named { String name; }
            """.trimIndent(),
        )

        assertEquals(
            listOf("rule1" to "Plain", "rule1" to "Mode", "rule1" to "Point", "rule1" to "Named", "rule0" to "String"),
            warningsByRule(),
        )
        assertEquals(
            ArchUnitLensBundle.message(
                "inspection.problem.accessNotAllowed",
                category("constructorCall"),
                "java.lang.Object",
                "resideInPackages(..app..)",
            ),
            violations("rule1").first(),
        )
    }

    /**
     * A local or anonymous class has no name to warn with, so a rule that does not allow it withholds the verdict; one that
     * allows its package or its simple name decides it.
     */
    fun testUnnamedTargetIsWithheldUnlessTheRuleAllowsIt() {
        addRules(
            """classes().should().onlyDependOnClassesThat().resideInAPackage("java..")""",
            """classes().should().onlyDependOnClassesThat().resideInAnyPackage("..app..", "java..")""",
            """classes().should().onlyDependOnClassesThat().haveSimpleNameNotEndingWith("Row")""",
        )
        val file = myFixture.configureByText(
            "Rows.java",
            """
            package com.example.app;
            class Rows {
                static Object anonymous() { return new Object() { }; }
                static Object local() { class Row { } return new Row(); }
                com.example.infra.Infra control;
            }
            """.trimIndent(),
        )

        assertEquals(listOf("rule0" to "Infra", "rule1" to "Infra"), warningsByRule())
        assertEquals(setOf("rule0" to "new", "rule0" to "Row", "rule2" to "Row"), withheld(file))
    }

    /**
     * An access whose owner is not proven is withheld unless the rule allows every class that may be the owner, and always
     * when none is known. It never warns.
     */
    fun testAccessWithoutAProvenOwnerIsWithheldUnlessTheRuleAllowsEveryOwner() {
        addRules(
            """classes().should().onlyAccessClassesThat().resideInAPackage("java..")""",
            """classes().should().onlyAccessClassesThat().resideInAnyPackage("com.example..", "java..")""",
            """classes().should().onlyDependOnClassesThat().resideInAPackage("java..")""",
        )
        val file = myFixture.configureByText(
            "Hashes.java",
            """
            package com.example.app;
            import com.example.infra.*;
            import java.util.function.Consumer;
            interface Hashes {
                interface Api { void call(); }
                interface SubApi extends Api { }
                static int hash(Port port) { Infra.run(); return port.hashCode(); }
                static Object cast(Object value) { return (Api & SubApi) value; }
                static Consumer<SubApi> choose(int mode) {
                    return switch (mode) {
                        case 0 -> api -> api.call();
                        default -> null;
                    };
                }
            }
            """.trimIndent(),
        )

        module.withSdk(registerTestJdk(testRootDisposable, "JDK unknown (test)", "unknown")) {
            assertEquals(listOf("run"), warningsByRule().filter { it.first == "rule0" }.map { it.second })
            assertEquals(emptyList<String>(), warningsByRule().filter { it.first == "rule1" }.map { it.second })
            assertEquals(listOf("Api", "Port", "run", "SubApi"), warningsByRule().filter { it.first == "rule2" }.map { it.second })
            assertEquals(
                setOf("rule0" to "hashCode", "rule0" to "call", "rule1" to "call", "rule2" to "hashCode", "rule2" to "call"),
                withheld(file),
            )
        }
    }

    /**
     * A class that extends one that does not resolve, such as a generated class that is not indexed yet, may be of the type
     * that the rule names, so a target leaf on the type withholds the verdict on it in both polarities. The controls are a
     * class that certainly is of the type and one that certainly is not.
     */
    fun testTargetWithAnUnresolvedSupertypeIsWithheld() {
        addRules(
            """classes().that().haveSimpleNameEndingWith("Client").should().onlyDependOnClassesThat().areAssignableTo(com.example.infra.Port.class)""",
            """classes().that().haveSimpleNameEndingWith("Client").should().onlyDependOnClassesThat().implement(com.example.infra.Port.class)""",
            """classes().that().haveSimpleNameEndingWith("Client").should().onlyDependOnClassesThat().areNotAssignableTo(com.example.infra.Port.class)""",
            """classes().that().haveSimpleNameEndingWith("Client").should().onlyDependOnClassesThat().doNotImplement(com.example.infra.Port.class)""",
            """noClasses().that().haveSimpleNameEndingWith("Client").should().dependOnClassesThat().areAssignableTo(com.example.infra.Port.class)""",
            """noClasses().that().haveSimpleNameEndingWith("Client").should().dependOnClassesThat().doNotImplement(com.example.infra.Port.class)""",
        )
        addSource("Adapter", "class Adapter extends GeneratedBase {}")
        addSource("PortAdapter", "class PortAdapter extends GeneratedBase implements com.example.infra.Port {}")
        addSource("Plain", "class Plain {}")
        val file = myFixture.configureByText(
            "AdapterClient.java",
            "package com.example.app; interface AdapterClient { Adapter adapter(); PortAdapter port(); Plain plain(); }",
        )

        assertEquals(
            setOf("rule0" to "Plain", "rule1" to "Plain", "rule2" to "PortAdapter", "rule3" to "PortAdapter", "rule4" to "PortAdapter", "rule5" to "Plain"),
            warningsByRule().toSet(),
        )
        assertEquals((0..5).mapTo(HashSet()) { "rule$it" to "Adapter" }, withheld(file))
    }

    /**
     * The same leaves in a selector or a condition: an undecided hierarchy withholds the verdict of a rule that reaches it,
     * and changes nothing where the other side of `and()` or `or()` decides. No rule warns because of it.
     */
    fun testSelectorOnAnUnresolvedHierarchyIsWithheldUnlessTheOtherSideDecidesIt() {
        addRules(
            """classes().that().areAssignableTo(com.example.infra.Port.class).should().onlyDependOnClassesThat().resideInAPackage("java..")""",
            """classes().that().implement(com.example.infra.Port.class).or().haveSimpleName("Adapter").should().onlyDependOnClassesThat().resideInAPackage("java..")""",
            """classes().that().implement(com.example.infra.Port.class).and().haveSimpleName("Other").should().onlyDependOnClassesThat().resideInAPackage("java..")""",
            """classes().that().areAssignableTo(com.example.infra.Port.class).should().bePublic()""",
            """classes().that().haveSimpleName("Adapter").or().areAssignableTo(com.example.infra.Port.class).should().bePublic()""",
            """noClasses().that().implement(com.example.infra.Port.class).should().callMethod(com.example.infra.Infra.class, "run")""",
            """methods().that().areDeclaredInClassesThat().implement(com.example.infra.Port.class).should().bePublic()""",
            """methods().that().haveName("start").or().areDeclaredInClassesThat().implement(com.example.infra.Port.class).should().bePublic()""",
        )
        val unresolved = ExpectedErrors("a superclass that does not resolve", "GeneratedBase")
        val adapter = myFixture.configureByText(
            "Adapter.java",
            "package com.example.app; class Adapter extends GeneratedBase { void start() { com.example.infra.Infra.run(); } }",
        )

        assertEquals(listOf("rule4" to "Adapter", "rule7" to "start", "rule1" to "run"), warningsByRule(unresolved))
        assertEquals(setOf("rule0", "rule3", "rule5", "rule6"), withheld(adapter).mapTo(HashSet()) { it.first })

        val control = myFixture.configureByText(
            "PortAdapter.java",
            "package com.example.app; class PortAdapter extends GeneratedBase implements com.example.infra.Port { void start() { com.example.infra.Infra.run(); } }",
        )
        assertEquals(setOf("rule0", "rule1", "rule3", "rule4", "rule5", "rule6", "rule7"), warningsByRule(unresolved).mapTo(HashSet()) { it.first })
        assertEquals(emptySet<Pair<String, String>>(), withheld(control))
    }

    /**
     * javac puts a number into the full name of a local or anonymous class. A pattern that allows the name whatever the
     * number is neither warns nor withholds; one that the number decides withholds, and so does a name that is forbidden,
     * for want of a name to warn with. The class that the creation of a class inside another one names is `Rows$1Row$1`.
     */
    fun testNamePatternDecidesAnUnnamedTargetWhenItsNumberDoesNotMatter() {
        addRules(
            """classes().should().onlyDependOnClassesThat().haveNameMatching("com\\.example\\.app\\..*|java\\..*")""",
            """classes().should().onlyDependOnClassesThat().haveNameNotMatching(".*Repository")""",
            """classes().should().onlyDependOnClassesThat().doNotHaveFullyQualifiedName("com.example.infra.OldRepository")""",
            """classes().should().onlyDependOnClassesThat().haveNameNotMatching(".*\\$1(Row)?")""",
            """classes().should().onlyDependOnClassesThat().haveNameNotMatching(".*Row")""",
        )
        val file = myFixture.configureByText(
            "Rows.java",
            """
            package com.example.app;
            class Rows {
                static Object anonymous() { return new Object() { }; }
                static Object local() { class Row { Object part() { return new Object() { }; } } return new Row(); }
                com.example.infra.OldRepository control;
            }
            """.trimIndent(),
        )

        assertEquals(setOf("rule0" to "OldRepository", "rule1" to "OldRepository", "rule2" to "OldRepository"), warningsByRule().toSet())
        assertEquals(setOf("rule3" to "new", "rule3" to "Row", "rule4" to "Row"), withheld(file))
    }

    /**
     * Only the name and the package of a class of another JVM language are certain to be those of its class file, so a rule
     * on them warns and a rule on any other fact withholds the verdict instead of reporting a class that it may allow.
     */
    fun testTargetOfAnotherJvmLanguageIsDecidedByItsNameAndPackageOnly() {
        val declaringFile = myFixture.addFileToProject("com/example/kt/Foreign.kt", "package com.example.kt")
        val foreign = object : LightPsiClassBuilder(declaringFile, "Foreign") {
            override fun getQualifiedName(): String = "com.example.kt.Foreign"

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
                ): Array<PsiClass> = if (psiPackage.qualifiedName == "com.example.kt") arrayOf(foreign) else PsiClass.EMPTY_ARRAY
            },
            testRootDisposable,
        )
        addRules(
            """classes().that().resideInAPackage("..app..").should().onlyDependOnClassesThat().resideInAnyPackage("..app..", "java..")""",
            """classes().that().resideInAPackage("..app..").should().onlyDependOnClassesThat().haveSimpleNameNotEndingWith("Foreign")""",
            """classes().that().resideInAPackage("..app..").should().onlyDependOnClassesThat().resideOutsideOfPackage("..infra..")""",
            """classes().that().resideInAPackage("..app..").should().onlyDependOnClassesThat().areInterfaces()""",
        )
        val file = myFixture.configureByText("Uses.java", "package com.example.app; class Uses { com.example.kt.Foreign foreign; }")

        assertEquals(setOf("rule0" to "Foreign", "rule1" to "Foreign"), warningsByRule().toSet())
        assertEquals(setOf("rule3" to "Foreign"), withheld(file))
    }

    private fun addSource(name: String, declaration: String) {
        myFixture.addFileToProject("com/example/app/$name.java", "package com.example.app; $declaration")
    }

    /** Adds the rules file, with the rules [initializers] named `rule0`, `rule1`, and so on. */
    private fun addRules(vararg initializers: String) {
        myFixture.addFileToProject(
            "src/test/java/com/example/rules/ArchitectureRules.java",
            """
            package com.example.rules;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;
            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
            """.trimIndent() + initializers.withIndex().joinToString("") { (index, initializer) ->
                "\n    @ArchTest static final ArchRule rule$index = $initializer;"
            } + "\n}",
        )
    }

    /** The warnings of the configured file in document order, as the rule and the last name of the highlighted text. */
    private fun warningsByRule(expected: ExpectedErrors? = null): List<Pair<String, String>> = myFixture.checkedHighlighting(expected).archUnitLensWarningsByRule()
        .sortedBy { (_, info) -> info.startOffset }
        .map { (rule, info) -> rule to myFixture.file.text.substring(info.startOffset, info.endOffset).substringAfterLast('.') }

    /** The violations of [rule] in document order. */
    private fun violations(rule: String): List<String> = myFixture.checkedHighlighting().archUnitLensWarnings()
        .filter { violatedRuleNames(it.description) == listOf(rule) }
        .sortedBy { it.startOffset }
        .map { violationLine(it.description).orEmpty() }

    /** The withheld verdicts of [file], as the rule and the last name of the text of the element. */
    private fun withheld(file: PsiFile): Set<Pair<String, String>> {
        val withheld = WithheldVerdictCollector()
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, true)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, ClassHierarchySession(), withheld = withheld)
        PsiTreeUtil.processElements(file) { element ->
            element.accept(visitor)
            true
        }
        return withheld.found.mapTo(HashSet()) { it.ruleId.name to it.range.substring(file.text).substringAfterLast('.') }
    }

    private fun category(name: String): String = ArchUnitLensBundle.message("inspection.problem.dependency.$name")

    private companion object {
        const val ALLOWED = "resideInPackages(..domain.., java..)"

        /** A plain domain class with a dependency on `Infra` and two accesses to it. */
        val ORDER = """
            package com.example.domain;
            import com.example.infra.Infra;
            import java.util.*;
            import java.util.stream.Collectors;
            public class Order implements Comparable<Order> {
                private final long id;
                private final List<Line> lines = new ArrayList<>();
                private Status status = Status.OPEN;
                private int[] codes = {1, 2};
                private String[][] grid = new String[1][];
                private Map<String, List<? extends Number>> notes = new HashMap<>();
                Infra infra;
                public Order(long id) { this.id = id; }
                public Order copy() { Order other = new Order(id); other.lines.addAll(lines); return other; }
                public int total() { int sum = 0; for (Line line : lines) sum += line.quantity(); return sum + codes.length; }
                public String names() { return lines.stream().map(Line::toString).collect(Collectors.joining(",")); }
                public Object[] rows() { return grid.clone(); }
                public Class<?> type() { return int.class; }
                public boolean open() { switch (status) { case OPEN: return true; default: return false; } }
                public void close() { if (status == null) throw new IllegalStateException("closed"); infra.work(); Infra.run(); }
                @Override public int compareTo(Order other) { return Long.compare(id, other.id); }
                @Override public boolean equals(Object other) { return other instanceof Order order && order.id == id; }
                @Override public int hashCode() { return Objects.hash(id, status); }
                public enum Status { OPEN, CLOSED; Status next() { return values()[ordinal() + 1]; } }
            }
        """.trimIndent()
    }
}
