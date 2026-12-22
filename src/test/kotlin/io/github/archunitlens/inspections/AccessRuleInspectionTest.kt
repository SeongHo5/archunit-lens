package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.psi.PsiFile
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
 * Issue #167: an `accessClassesThat()` rule counts the accesses of a class, field accesses, calls, and method and
 * constructor references, to the class that javac records as the owner of the member, the class itself and the accesses
 * that javac generates included, and no type that the class only names. The verdicts per class are compared with real
 * ArchUnit in the `accessRule` oracle scenarios; these tests pin which elements warn and what they say.
 */
class AccessRuleInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        mapOf(
            "Infra" to "public class Infra { public static int value; public static void run() {} public void work() {} }",
            "Base" to "public class Base {}",
            "Port" to "public interface Port {}",
            "Legacy" to "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Legacy {}",
        ).forEach { (name, body) -> myFixture.addFileToProject("com/example/infra/$name.java", "package com.example.infra; $body") }
    }

    /**
     * An access rule warns on the accesses only; a dependency rule with the same target warns on the types that the
     * class names as well, such as its supertypes and the type of its field. The implicit `super()` calls the constructor
     * of `Base`, which only the access rule reports on the class name: the `extends` clause gives the dependency.
     */
    fun testAccessRuleWarnsOnAccessesAndNotOnTypesThatCodeOnlyNames() {
        addRules(
            """noClasses().that().resideInAPackage("..app..").should().accessClassesThat().resideInAPackage("..infra..")""",
            """noClasses().that().resideInAPackage("..dep..").should().dependOnClassesThat().resideInAPackage("..infra..")""",
        )
        fun source(packageName: String) = """
            package $packageName;
            import com.example.infra.*;
            @Legacy
            class Uses extends Base implements Port {
                Infra field;
                Infra convert(Infra input) { return input; }
                boolean check(Object value) { return value instanceof Infra; }
                Class<?> type() { return Infra.class; }
                void access(Infra infra) {
                    Infra.run();
                    infra.work();
                    int value = Infra.value;
                    new Infra();
                    Runnable reference = Infra::run;
                }
            }
        """.trimIndent()
        myFixture.configureByText("AppUses.java", source("com.example.app"))

        assertEquals(
            listOf(
                "Uses" to access("constructorCall", "com.example.infra.Base"),
                "run" to access("methodCall"),
                "work" to access("methodCall"),
                "value" to access("fieldAccess"),
                "Infra" to access("constructorCall"),
                "run" to access("methodReference"),
            ),
            warnings(),
        )

        myFixture.configureByText("DepUses.java", source("com.example.dep"))

        assertEquals(
            listOf("Legacy", "Base", "Port", "Infra", "Infra", "Infra", "Infra", "Infra", "Infra", "run", "work", "value", "Infra", "run"),
            warnings().map { it.first },
        )
    }

    /** ArchUnit counts the accesses of a class to its own members, but reads no dependency of a class on itself. */
    fun testAccessOfAClassToItselfCountsForAnAccessRuleOnly() {
        addRules(
            """noClasses().that().haveSimpleNameEndingWith("Service").should().accessClassesThat().haveSimpleNameEndingWith("Service")""",
            """noClasses().that().haveSimpleNameEndingWith("Service").should().dependOnClassesThat().haveSimpleNameEndingWith("Service")""",
        )
        myFixture.configureByText(
            "OrderService.java",
            """
            package com.example.app;
            class OrderService {
                int count;
                OrderService() { this(1); }
                OrderService(int count) { }
                int read() { return count; }
                void run() { helper(); }
                private void helper() { }
                static OrderService create() { return new OrderService(); }
                Runnable reference() { return this::helper; }
            }
            """.trimIndent(),
        )

        assertEquals(
            listOf("rule0" to "this", "rule0" to "count", "rule0" to "helper", "rule0" to "OrderService", "rule0" to "helper"),
            warningsByRule(),
        )
    }

    /**
     * An access rule counts the superclass constructor call that javac inserts, on the anchors of a `callConstructor`
     * rule: the class name for a constructor without a declaration, the constructor name for one without `this(...)` or
     * `super(...)`, the base type of an anonymous class, and the brace of an enum constant body. A constructor that takes
     * only varargs counts as well. A dependency rule reports the written type of the same class only.
     */
    fun testImplicitSuperCallIsAnAccessButNoFurtherDependency() {
        myFixture.addFileToProject("com/example/infra/VarargsBase.java", "package com.example.infra; public class VarargsBase { public VarargsBase(int... values) {} }")
        addRules(
            """noClasses().should().accessClassesThat().resideInAPackage("..infra..")""",
            """noClasses().should().dependOnClassesThat().resideInAPackage("..infra..")""",
            """noClasses().should().accessClassesThat().haveSimpleName("Modes")""",
            """noClasses().should().accessClassesThat().haveFullyQualifiedName("java.lang.Object")""",
        )
        myFixture.configureByText(
            "Children.java",
            """
            package com.example.app;
            import com.example.infra.*;
            class Generated extends Base { }
            class Written extends Base {
                Written() { }
                Written(int value) { this(); }
                Written(long value) { super(); }
            }
            class Varargs extends VarargsBase { }
            class Anonymous extends Base {
                Anonymous() { super(); }
                Object base() { return new Base() { }; }
                Object port() { return new Port() { }; }
            }
            enum Modes { PLAIN, BODY { } }
            interface Untouched { }
            """.trimIndent(),
        )

        val warnings = warningsByRule().groupBy({ it.first }, { it.second })
        assertEquals(listOf("Generated", "Written", "super", "Varargs", "super", "Base"), warnings["rule0"])
        assertEquals(listOf("Base", "Base", "super", "VarargsBase", "Base", "super", "Base", "Port"), warnings["rule1"])
        assertEquals(listOf("Modes", "PLAIN", "BODY", "{"), warnings["rule2"])
        assertEquals(listOf("Port"), warnings["rule3"])
    }

    /**
     * The static initializer of the enum stores a constant with a body in its field, so that access belongs to the enum. The
     * rule is the only one, because the body, which it does not select, is read for every rule once another selects it.
     */
    fun testStoreOfAnEnumConstantWithABodyIsAnAccessOfTheEnum() {
        addRules("""noClasses().that().haveSimpleName("Modes").should().accessClassesThat().haveSimpleName("Modes")""")
        myFixture.configureByText("Modes.java", "package com.example.app; enum Modes { PLAIN, BODY { } }")

        assertEquals(listOf("rule0" to "Modes", "rule0" to "PLAIN", "rule0" to "BODY"), warningsByRule())
    }

    /** The body of an enum constant accesses the enum only with the call of its superclass constructor. */
    fun testBodyOfAnEnumConstantAccessesTheEnumWithItsConstructorCallOnly() {
        addRules("""noClasses().that().areAnonymousClasses().should().accessClassesThat().haveSimpleName("Modes")""")
        myFixture.configureByText("Modes.java", "package com.example.app; enum Modes { PLAIN, BODY { } }")

        assertEquals(listOf("rule0" to "{"), warningsByRule())
    }

    /**
     * javac writes accesses of a class to its own fields and constructors for an enum, a record, and a field initialized in
     * its declaration, except a `static` constant, which is no write. A dependency rule counts none of them.
     */
    fun testGeneratedAccessOfAClassToItselfIsAnAccessOnItsDeclaration() {
        addRules(
            """noClasses().should().accessClassesThat().haveSimpleNameEndingWith("Service")""",
            """noClasses().should().dependOnClassesThat().haveSimpleNameEndingWith("Service")""",
        )
        myFixture.configureByText(
            "Services.java",
            """
            package com.example.app;
            enum ModeService { PLAIN }
            record PointService(int x, int y) { }
            record CompactService(int z) { CompactService { } public int z() { return 0; } }
            record WrittenService(int unread) { WrittenService(int unread) { this.unread = unread; } public int unread() { return 0; } }
            class FieldService {
                static final int MAX = 1;
                static final String NAME = "name";
                static final Object LOCK = new Object();
                static int next = 1;
                final int first = 1;
                int plain;
            }
            interface ConstantService { int MIN = 1; Object MONITOR = new Object(); }
            """.trimIndent(),
        )

        assertEquals(
            listOf("ModeService", "PLAIN", "x", "y", "z", "unread", "LOCK", "next", "first", "MONITOR").map { "rule0" to it },
            warningsByRule(),
        )
        assertEquals(
            ArchUnitLensBundle.message(
                "inspection.problem.accessToClasses",
                ArchUnitLensBundle.message("inspection.problem.dependency.fieldAccess"),
                "com.example.app.ModeService",
                "haveSimpleNameEndingWith(Service)",
            ),
            warnings().first().second,
        )
    }

    /**
     * javac 17 records `Object` and later javac the interface as the owner of `port.hashCode()`, so with a JDK of an unknown
     * version the verdict of a rule is withheld when it bans either (#182), and a rule that bans neither is decided. The
     * call of `Infra.run()` is the positive control.
     */
    fun testAccessWithSeveralPossibleOwnersIsWithheldByTheRulesThatDoNotExcludeAll() {
        addRules(
            """noClasses().should().accessClassesThat().resideInAPackage("..infra..")""",
            """noClasses().should().accessClassesThat().haveSimpleName("Object")""",
            """noClasses().should().accessClassesThat().haveSimpleName("Missing")""",
        )
        val file = myFixture.configureByText(
            "Hashes.java",
            """
            package com.example.app;
            import com.example.infra.*;
            interface Hashes {
                static int hash(Port port) {
                    Infra.run();
                    return port.hashCode();
                }
            }
            """.trimIndent(),
        )

        assertEquals(listOf("rule0" to "run", "rule0" to "hashCode"), warningsByRule())
        assertEquals(emptySet<Pair<String, String>>(), withheld(file))
        module.withSdk(registerTestJdk(testRootDisposable, "JDK unknown (test)", "unknown")) {
            assertEquals(listOf("rule0" to "run"), warningsByRule())
            assertEquals(setOf("rule0" to "hashCode", "rule1" to "hashCode"), withheld(file))
        }
    }

    /**
     * No class is known to own a call on the parameter of a lambda in the result of a `switch` expression in a file with
     * a cast to an intersection type, so every access rule withholds its verdict; a dependency rule keeps silent. A
     * reference that does not resolve is no access.
     */
    fun testAccessWithoutAKnownOwnerIsWithheldByEveryAccessRule() {
        addRules(
            """noClasses().should().accessClassesThat().haveSimpleName("Missing")""",
            """noClasses().should().dependOnClassesThat().haveSimpleName("Missing")""",
        )
        val file = myFixture.configureByText(
            "Lambdas.java",
            """
            package com.example.app;
            import java.util.function.Consumer;
            interface Lambdas {
                interface Api { void call(); }
                interface SubApi extends Api { }
                static Object cast(Object value) { return (Api & SubApi) value; }
                static Consumer<SubApi> choose(int mode) {
                    return switch (mode) {
                        case 0 -> api -> api.call();
                        default -> null;
                    };
                }
                static void unresolved() { missing.call(); Runnable reference = Missing::call; }
            }
            """.trimIndent(),
        )

        assertEquals(emptyList<Pair<String, String>>(), warningsByRule(ExpectedErrors("accesses without a known owner", "missing", "Missing")))
        assertEquals(setOf("rule0" to "call"), withheld(file))
        assertEquals(1, withheldSites(file))
    }

    /**
     * A call of `clone()` on an array accesses the array type; ArchUnit reads a dependency on its element class from the
     * call as well, which an access rule does not count.
     */
    fun testArrayOwnerIsTheAccessTargetAndItsElementOnlyADependency() {
        myFixture.addFileToProject("com/example/app/Holder.java", "package com.example.app; class Holder { static com.example.infra.Infra[] items; }")
        addRules(
            """noClasses().that().haveSimpleName("Cloner").should().accessClassesThat().haveSimpleName("Infra")""",
            """noClasses().that().haveSimpleName("Cloner").should().accessClassesThat().haveSimpleName("Infra[]")""",
            """noClasses().that().haveSimpleName("Cloner").should().dependOnClassesThat().haveSimpleName("Infra")""",
        )
        myFixture.configureByText("Cloner.java", "package com.example.app; class Cloner { Object copy() { return Holder.items.clone(); } }")

        assertEquals(setOf("rule1" to "clone", "rule2" to "clone"), warningsByRule().toSet())
    }

    /**
     * An array of a local class has no name to warn with, but it has a simple name and a package, so an access to it, by
     * `clone()` in the source or in the `values()` of a local enum, is withheld only when the target may select it.
     */
    fun testArrayOfALocalClassIsDecidedByItsSimpleNameAndPackage() {
        addRules(
            """noClasses().should().accessClassesThat().haveSimpleNameEndingWith("Repository")""",
            """noClasses().should().accessClassesThat().resideInAPackage("..infra..")""",
            """noClasses().should().accessClassesThat().haveSimpleName("State[]")""",
            """noClasses().should().accessClassesThat().haveSimpleName("Row[]")""",
            """noClasses().should().accessClassesThat().haveSimpleName("Row[][]")""",
            """noClasses().should().dependOnClassesThat().haveSimpleName("Row[]")""",
        )
        val file = myFixture.configureByText(
            "Rows.java",
            """
            package com.example.app;
            import com.example.infra.*;
            class Rows {
                void enums() { enum State { ON } }
                Object rows() {
                    record Row(int x) { }
                    Row[] rows = { };
                    rows.clone();
                    Row[][] grid = { };
                    java.util.function.IntFunction<Row[]> create = Row[]::new;
                    return grid.clone();
                }
                void control() { Infra.run(); }
            }
            """.trimIndent(),
        )

        assertEquals(listOf("rule1" to "run"), warningsByRule())
        assertEquals(setOf("rule2" to "State", "rule3" to "clone", "rule4" to "clone", "rule5" to "clone"), withheld(file))
    }

    /** Adds the rules file, with the rules [initializers] named `rule0`, `rule1`, and so on. */
    private fun addRules(vararg initializers: String) {
        myFixture.addFileToProject(
            "src/test/java/com/example/rules/ArchitectureRules.java",
            """
            package com.example.rules;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
            """.trimIndent() + initializers.withIndex().joinToString("") { (index, initializer) ->
                "\n    @ArchTest static final ArchRule rule$index = $initializer;"
            } + "\n}",
        )
    }

    /** The warnings of the configured file in document order, as the highlighted text and the violation. */
    private fun warnings(): List<Pair<String, String>> = myFixture.checkedHighlighting().archUnitLensWarnings()
        .sortedBy { it.startOffset }
        .map { myFixture.file.text.substring(it.startOffset, it.endOffset) to violationLine(it.description).orEmpty() }

    /** The warnings of the configured file in document order, as the rule and the highlighted text. */
    private fun warningsByRule(expected: ExpectedErrors? = null): List<Pair<String, String>> = myFixture.checkedHighlighting(expected).archUnitLensWarningsByRule()
        .sortedBy { (_, info) -> info.startOffset }
        .map { (rule, info) -> rule to myFixture.file.text.substring(info.startOffset, info.endOffset) }

    /** The withheld verdicts of [file], as the rule and the text of the element. */
    private fun withheld(file: PsiFile): Set<Pair<String, String>> = withheldVerdicts(file).mapTo(HashSet()) { it.ruleId.name to it.range.substring(file.text) }

    private fun withheldSites(file: PsiFile): Int = withheldVerdicts(file).size

    private fun withheldVerdicts(file: PsiFile): Collection<WithheldSite> {
        val withheld = WithheldVerdictCollector()
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, true)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, ClassHierarchySession(), withheld = withheld)
        PsiTreeUtil.processElements(file) { element ->
            element.accept(visitor)
            true
        }
        return withheld.found
    }

    /** The violation of an access of [category] to [target], whose package matches `..infra..`. */
    private fun access(category: String, target: String = "com.example.infra.Infra"): String = ArchUnitLensBundle.message(
        "inspection.problem.access",
        ArchUnitLensBundle.message("inspection.problem.dependency.$category"),
        target,
        "..infra..",
    )
}
