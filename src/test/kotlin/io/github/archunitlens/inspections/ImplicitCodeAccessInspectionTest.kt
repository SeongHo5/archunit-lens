package io.github.archunitlens.inspections

import com.intellij.openapi.util.TextRange
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.checkedHighlighting
import java.nio.file.Path

/**
 * Issue #139: exact code access rules evaluate the calls that javac generates in a form that does not depend on its
 * version: the implicit `super()` of a constructor, the superclass constructor call of an anonymous class, and the
 * `close()` of a try-with-resources resource. The calls of an enum `switch` are not evaluated.
 *
 * Every warned line of the fixtures ends with a comment that names it; a warning is identified by its rule and that name.
 */
class ImplicitCodeAccessInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        listOf("Base", "Parent", "Guarded", "Hidden", "Varargs", "Res", "SubRes", "Color", "Util", "Task").forEach { name ->
            // The path matches the package, so that a class resolves the classes of its own package.
            myFixture.addFileToProject("com/example/lib/$name.java", testData("lib/$name.java"))
        }
    }

    /**
     * A class without a constructor warns on its name, and a constructor without `this(...)` or `super(...)` on its name.
     * The call goes to the constructor of the superclass without parameters, declared or implicit, with the enclosing
     * instance of an inner superclass; rules that report it share one warning. A delegating constructor, a call that javac
     * rejects, and a superclass with varargs constructors only give no warning.
     */
    fun testImplicitSuperCallsWarnOnTheClassOrConstructorName() {
        addRules("superCallRules.java")
        configure("ImplicitSuper.java")

        assertEquals(
            listOf(
                "no_Base_constructor" to "generated-constructor",
                "no_Base_constructor_again" to "generated-constructor",
                "no_Base_constructor" to "constructor-without-super",
                "no_Base_constructor_again" to "constructor-without-super",
                "no_Base_constructor" to "delegated-to",
                "no_Base_constructor_again" to "delegated-to",
                "no_Base_constructor" to "explicit-super",
                "no_Base_constructor_again" to "explicit-super",
                "no_Parent_constructor" to "declared-no-argument-constructor",
                "no_Parent_String_constructor" to "explicit-super-with-argument",
                "no_Guarded_constructor" to "protected-constructor-in-other-package",
                "no_Inner_constructor" to "inner-superclass",
                "no_Inner_constructor" to "inner-superclass-constructor",
            ),
            warnings(),
        )
        assertOneWarningPerElementAndRequirement(myFixture.checkedHighlighting(EXPECTED_ERRORS[myFixture.file.name]))
        assertEquals(
            "Rules that report the same call on the same name share one warning",
            listOf("Child", "ConstructorWithoutSuper", "Delegating", "super"),
            myFixture.checkedHighlighting(EXPECTED_ERRORS[myFixture.file.name]).archUnitLensWarnings()
                .filter { violatedRuleNames(it.description) == listOf("no_Base_constructor", "no_Base_constructor_again") }
                .map { myFixture.editor.document.getText(TextRange(it.startOffset, it.endOffset)) },
        )
    }

    /**
     * The constructor of an enum calls `Enum(String, int)` and the canonical constructor of a record `Record()`, whether
     * javac generates it or it is written, and a class without a written superclass calls `Object()`. The selector of a
     * rule is evaluated on the class whose constructor holds the call.
     */
    fun testEnumRecordAndObjectSuperclassConstructors() {
        addRules("superCallRules.java")
        configure("EnumsAndRecords.java")
        assertEquals(
            listOf(
                "no_Enum_constructor" to "enum-generated-constructor",
                "no_Enum_constructor" to "enum-constructor",
                "no_Enum_constructor" to "enum-with-constant-body",
                "no_Record_constructor" to "record-generated-canonical-constructor",
                "no_Record_constructor" to "record-compact-constructor",
                "no_Record_constructor" to "record-explicit-canonical-constructor",
                "no_Record_constructor" to "record-generated-canonical-next-to-delegating",
            ),
            warnings(),
        )

        configure("Objects.java")
        assertEquals(
            listOf(
                "no_Object_constructor" to "object-subclass-constructor",
                "no_Object_constructor" to "object-subclass",
                "no_Base_constructor" to "base-subclass",
                "no_Base_constructor_again" to "base-subclass",
            ),
            warnings(),
        )

        configure("Selected.java")
        assertEquals(
            listOf(
                "domain_must_not_construct_Base" to "domain-child",
                "no_Base_constructor" to "domain-child",
                "no_Base_constructor_again" to "domain-child",
            ),
            warnings(),
        )
    }

    /**
     * An anonymous class calls the constructor of its base class that the arguments select, with the enclosing instance of
     * an inner base class, or `Object()` for an interface, and the warning is on the base type reference. A local class
     * that captures a variable calls the superclass constructor without parameters. A creation that javac rejects gives
     * no warning.
     */
    fun testAnonymousClassCreationWarnsOnTheBaseTypeReference() {
        addRules("anonymousRules.java")
        configure("Anonymous.java")

        assertEquals(
            listOf(
                "no_Thread_constructor" to "thread",
                "no_Thread_String_constructor" to "named-thread",
                "no_Base_constructor" to "implicit-default-constructor",
                "no_Task_constructor" to "protected-abstract",
                "anonymous_must_not_call_Object_constructor" to "interface",
                "no_Inner_constructor" to "qualified-inner",
                "no_Inner_constructor" to "unqualified-inner",
                "no_Thread_constructor" to "local-class",
            ),
            warnings(),
        )
        assertEquals(
            "The warning of an anonymous class is on its base type reference",
            setOf("Thread", "Base", "Task", "Runnable", "Inner"),
            myFixture.checkedHighlighting(EXPECTED_ERRORS[myFixture.file.name]).archUnitLensWarnings()
                .mapTo(HashSet()) { myFixture.editor.document.getText(TextRange(it.startOffset, it.endOffset)) } - "Worker",
        )
    }

    /**
     * try-with-resources calls `close()` on the erased static type of each resource, also of a variable or field named
     * as resource, or on `AutoCloseable` when that erasure is not one. The warning is on the resource. A resource in code
     * that javac removes for a constant condition gives no warning.
     */
    fun testTryWithResourcesWarnsOnEachResource() {
        addRules("resourceRules.java")
        configure("Resources.java")

        assertEquals(
            listOf(
                "no_Res_close" to "single",
                "no_Res_close" to "multiple-first",
                "no_SubRes_close" to "multiple-second",
                "no_Res_close" to "local-reference",
                "no_SubRes_close" to "field-reference",
                "no_AutoCloseable_close" to "auto-closeable",
                "no_SubRes_close" to "inferred",
                "no_SubRes_close" to "type-variable",
                "no_AutoCloseable_close" to "intersection-bound",
                "no_Res_close" to "explicit",
            ),
            warnings(),
        )
    }

    /**
     * The policy for an enum `switch` (#139): javac reads the constants of its case labels and calls `values()` and
     * `ordinal()` in a synthetic switch map class whose form depends on the javac version, so neither a case label nor
     * the `switch` gives a warning. The same accesses written in the source warn.
     */
    fun testEnumSwitchCaseLabelsGiveNoWarning() {
        addRules("enumSwitchRules.java")
        configure("EnumSwitch.java")

        assertEquals(
            listOf("no_RED" to "read", "no_ordinal" to "ordinal", "no_values" to "values"),
            warnings(),
        )
    }

    /**
     * An `andShould()` rule combines the calls javac generates with the written accesses of the same class. The arguments
     * of `new Base(args) { }` belong to the class around the anonymous class, also through another anonymous class
     * creation, and not to the anonymous class.
     */
    fun testAggregateRulesAttributeGeneratedCallsAndAnonymousClassArguments() {
        addRules("argumentRules.java")
        configure("AnonymousArguments.java")

        assertEquals(
            listOf(
                "no_value_and_other" to "enclosing-other",
                "no_value_and_other" to "enclosing-value",
                "no_value_and_other" to "nested-other",
                "no_value_and_other" to "nested-value",
                "no_Base_constructor_and_value" to "anonymous-base",
                "no_Base_constructor_and_value" to "anonymous-value",
                "no_Base_constructor_and_value" to "generated-base",
                "no_Base_constructor_and_value" to "generated-value",
                "no_Base_constructor_and_value" to "argument-base",
                "no_Base_constructor_and_value" to "argument-value",
            ),
            warnings(),
        )
    }

    private fun addRules(name: String) {
        myFixture.addFileToProject("src/test/java/com/example/ArchitectureRules.java", testData(name))
    }

    private fun configure(name: String) {
        myFixture.configureByText(name, testData(name))
    }

    /**
     * The warnings in source order, and by rule on one element, each as its rule and the name in the comment at the end
     * of its line.
     */
    private fun warnings(): List<Pair<String, String>> {
        val document = myFixture.editor.document
        return myFixture.checkedHighlighting(EXPECTED_ERRORS[myFixture.file.name])
            .archUnitLensWarningsByRule()
            .sortedWith(compareBy({ (_, info) -> info.startOffset }, { (rule, _) -> rule }))
            .map { (rule, info) ->
                val line = document.getLineNumber(info.startOffset)
                val lineText = document.getText(TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line)))
                rule to lineText.substringAfter("// ", missingDelimiterValue = "?").trim()
            }
    }

    private fun testData(name: String): String = Path.of("src/test/testData/codeAccess/implicitCalls", name).toFile().readText()
}

private val EXPECTED_ERRORS = mapOf(
    "Anonymous.java" to ExpectedErrors("constructor calls that javac rejects", "new Inner(3)", "new Base(1)"),
    "ImplicitSuper.java" to ExpectedErrors("superclass constructors that a subclass cannot call", "StaticInnerChild extends Inner", "HiddenChild extends Hidden"),
)
