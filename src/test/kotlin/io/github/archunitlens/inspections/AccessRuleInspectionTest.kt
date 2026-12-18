package io.github.archunitlens.inspections

import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations

/**
 * Issue #167: an `accessClassesThat()` rule counts the accesses of a class, field accesses, calls, and method and
 * constructor references, to the class that javac records as the owner of the member, the class itself included, and
 * no type that the class only names. The verdicts per class are compared with real ArchUnit in the `accessRule` oracle
 * scenarios; these tests pin which elements warn and what they say.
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
     * class names as well, such as its supertypes and the type of its field. The call of the constructor of `Base` from
     * the implicit `super()` is not synthesized (see the known differences of `accessRule/accessesOnly`).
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

        val warnings = myFixture.doHighlighting().archUnitLensWarningsByRule()
            .sortedBy { (_, info) -> info.startOffset }
            .map { (rule, info) -> rule to myFixture.file.text.substring(info.startOffset, info.endOffset) }
        assertEquals(
            listOf("rule0" to "this", "rule0" to "count", "rule0" to "helper", "rule0" to "OrderService", "rule0" to "helper"),
            warnings,
        )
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

        val warnings = myFixture.doHighlighting().archUnitLensWarningsByRule()
            .map { (rule, info) -> rule to myFixture.file.text.substring(info.startOffset, info.endOffset) }
        assertEquals(setOf("rule1" to "clone", "rule2" to "clone"), warnings.toSet())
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
    private fun warnings(): List<Pair<String, String>> = myFixture.doHighlighting().archUnitLensWarnings()
        .sortedBy { it.startOffset }
        .map { myFixture.file.text.substring(it.startOffset, it.endOffset) to violationLine(it.description).orEmpty() }

    /** The violation of an access of [category] to `Infra`, whose package matches `..infra..`. */
    private fun access(category: String): String = ArchUnitLensBundle.message(
        "inspection.problem.dependency",
        ArchUnitLensBundle.message("inspection.problem.dependency.$category"),
        "com.example.infra.Infra",
        "..infra..",
    )
}
