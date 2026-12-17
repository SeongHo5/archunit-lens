package io.github.archunitlens.rules

import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.RealJdkAndArchUnitProjectDescriptor
import io.github.archunitlens.addJavaFileAtPackagePath
import io.github.archunitlens.rules.UnsupportedCallKind.INCOMPLETE_CHAIN
import io.github.archunitlens.rules.UnsupportedCallKind.MISPLACED_RULE_MODIFIER
import io.github.archunitlens.rules.UnsupportedCallKind.UNKNOWN_METHOD
import io.github.archunitlens.rules.UnsupportedCallKind.UNSUPPORTED_AT_POSITION
import io.github.archunitlens.rules.UnsupportedCallKind.UNSUPPORTED_COMBINATION
import io.github.archunitlens.rules.UnsupportedCallKind.UNSUPPORTED_FOR_SUBJECT
import io.github.archunitlens.rules.UnsupportedCallKind.UNSUPPORTED_METHOD
import io.github.archunitlens.rules.UnsupportedCallKind.UNSUPPORTED_POLARITY
import io.github.archunitlens.ui.label
import java.nio.file.Path

/**
 * Pins, by value, the reason of each rule shape that used to end in the catch-all reason (#161): the call that blocks
 * evaluation, its index in the chain, and its kind, taken from the DSL specification rows where parsing stops. The
 * chains are compiled against the real ArchUnit JAR, so a method that the parser takes nowhere resolves to ArchUnit.
 */
class UnsupportedCallReasonTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkAndArchUnitProjectDescriptor

    override fun setUp() {
        super.setUp()
        listOf("ArchTest.java", "AnalyzeClasses.java").forEach { name ->
            myFixture.addJavaFileAtPackagePath(name, Path.of("src/test/testData/realLibrary/junit", name).toFile().readText())
        }
        myFixture.addFileToProject("com/example/Marker.java", "package com.example; public @interface Marker {}")
        myFixture.addFileToProject("com/example/Base.java", "package com.example; public class Base { int x; }")
    }

    /**
     * The shapes of the catch-all row of the issue's probe table, and the other catch-all cases. A shape that is
     * supported since the issue was filed is asserted live.
     */
    fun testEveryFormerCatchAllShapeNamesTheCallThatBlocksIt() {
        assertReasons(
            "allow_empty_should" to ("classes().that().areInterfaces().should().bePublic().allowEmptyShould(true)" to LIVE),
            "described_as" to ("classes().that().areInterfaces().should().bePublic().as(\"Interfaces are public\")" to LIVE),
            "no_classes_positive_condition" to ("noClasses().should().bePublic()" to call("bePublic", 2, UNSUPPORTED_POLARITY)),
            "no_classes_selector_and_positive_condition" to (
                "noClasses().that().resideInAPackage(\"..api..\").should().haveSimpleNameEndingWith(\"Impl\")" to
                    call("haveSimpleNameEndingWith", 4, UNSUPPORTED_POLARITY)
                ),
            "or_should_in_class_rule" to ("classes().should().bePublic().orShould().beInterfaces()" to call("orShould", 3, UNSUPPORTED_COMBINATION)),
            "methods_be_public" to ("methods().should().bePublic()" to call("bePublic", 2, UNSUPPORTED_POLARITY)),
            "fields_be_private" to ("fields().should().bePrivate()" to UnsupportedReason.UnsupportedEntryPoint("fields")),
            "only_depend_on" to (
                "classes().that().resideInAPackage(\"..domain..\").should().onlyDependOnClassesThat().resideInAPackage(\"..domain..\")" to
                    call("onlyDependOnClassesThat", 4, UNSUPPORTED_METHOD)
                ),
            "have_simple_name" to ("classes().that().haveSimpleName(\"Base\").should().bePublic()" to LIVE),
            "top_level_classes" to ("classes().that().areTopLevelClasses().should().bePublic()" to LIVE),
            "members_subject" to ("members().should().bePublic()" to UnsupportedReason.UnsupportedEntryPoint("members")),
            "code_units_subject" to ("codeUnits().should().bePublic()" to UnsupportedReason.UnsupportedEntryPoint("codeUnits")),
            "the_class_subject" to ("theClass(\"com.example.Base\").should().bePublic()" to UnsupportedReason.UnsupportedEntryPoint("theClass")),
            "only_final_fields" to ("classes().should().haveOnlyFinalFields()" to call("haveOnlyFinalFields", 2, UNSUPPORTED_METHOD)),
            "code_access_with_class_condition" to (
                "noClasses().should().accessField(Base.class, \"x\").andShould().bePublic()" to call("bePublic", 4, UNSUPPORTED_COMBINATION)
                ),
            "positive_dependency" to (
                "classes().should().dependOnClassesThat().resideInAPackage(\"..infra..\")" to call("dependOnClassesThat", 2, UNSUPPORTED_AT_POSITION)
                ),
            "class_predicate_in_member_rule" to (
                "methods().that().haveNameMatching(\"get.*\").should().beStatic()" to call("haveNameMatching", 2, UNSUPPORTED_AT_POSITION)
                ),
            "no_should" to ("classes().that().areInterfaces()" to call("areInterfaces", 2, INCOMPLETE_CHAIN)),
            "no_classes_two_conditions" to (
                "noClasses().should().beAnnotatedWith(Marker.class).andShould().beAnnotatedWith(Marker.class)" to
                    call("andShould", 3, UNSUPPORTED_COMBINATION)
                ),
            "constructors_be_static" to ("constructors().should().beStatic()" to call("beStatic", 2, UNSUPPORTED_FOR_SUBJECT)),
            "declaring_class_twice" to (
                "methods().that().areDeclaredInClassesThat().areInterfaces().and().areDeclaredInClassesThat().areEnums().should().beStatic()" to
                    call("areDeclaredInClassesThat", 5, UNSUPPORTED_COMBINATION)
                ),
            "positive_code_access" to ("classes().should().accessField(Base.class, \"x\")" to call("accessField", 2, UNSUPPORTED_POLARITY)),
            "no_classes_meta_annotation" to ("noClasses().should().notBeMetaAnnotatedWith(Marker.class)" to call("notBeMetaAnnotatedWith", 2, UNSUPPORTED_POLARITY)),
            "no_classes_any_package_selector" to (
                "noClasses().that().resideInAnyPackage(\"..a..\").should().beInterfaces()" to call("beInterfaces", 4, UNSUPPORTED_POLARITY)
                ),
            "or_should_in_positive_member_rule" to ("methods().should().beStatic().orShould().haveName(\"x\")" to call("orShould", 3, UNSUPPORTED_COMBINATION)),
            "code_access_where" to ("noClasses().should().callMethodWhere(null)" to call("callMethodWhere", 2, UNSUPPORTED_METHOD)),
            "unknown_method" to ("classes().should().bePublic().zzNoSuchMethod()" to call("zzNoSuchMethod", 3, UNKNOWN_METHOD)),
            "rule_modifier_before_another_call" to (
                "classes().should().bePublic().because(\"r\").andShould().beInterfaces()" to call("because", 3, MISPLACED_RULE_MODIFIER)
                ),
            "connective_at_the_end" to ("classes().that().areInterfaces().and().should().bePublic()" to call("and", 3, INCOMPLETE_CHAIN)),
        )
    }

    /**
     * The declaring-class predicates that no row after `areDeclaredInClassesThat()` takes, which used to name an
     * unresolved type only, now name the call whether its type resolves or not.
     */
    fun testADeclaringClassPredicateWithoutARowThereIsUnsupportedAtItsPosition() {
        assertReasons(
            "not_meta_annotated" to (
                "methods().that().areDeclaredInClassesThat().areNotMetaAnnotatedWith(\"com.example.Missing\").should().beStatic()" to
                    call("areNotMetaAnnotatedWith", 3, UNSUPPORTED_AT_POSITION)
                ),
            "not_assignable_to" to (
                "methods().that().areDeclaredInClassesThat().areNotAssignableTo(Base.class).should().beStatic()" to
                    call("areNotAssignableTo", 3, UNSUPPORTED_AT_POSITION)
                ),
            "do_not_implement" to (
                "methods().that().areDeclaredInClassesThat().doNotImplement(\"com.example.Missing\").should().beStatic()" to
                    call("doNotImplement", 3, UNSUPPORTED_AT_POSITION)
                ),
        )
    }

    /** The argument reader of the row names the argument it rejects, wherever the row is in the chain. */
    fun testTheArgumentReaderOfTheRowNamesTheRejectedArgument() {
        assertReasons(
            "implement_class" to (
                "classes().that().implement(Base.class).should().bePublic()" to
                    UnsupportedReason.UnsupportedArgument("implement", 0, "com.example.Base is not an interface")
                ),
            "unresolved_assignable_to" to (
                "classes().should().beAssignableTo(\"com.example.Missing\")" to UnsupportedReason.UnresolvedSymbol("beAssignableTo", "com.example.Missing")
                ),
            "invalid_member_name_pattern" to (
                "noMethods().should().haveNameMatching(\"[\")" to
                    UnsupportedReason.UnsupportedArgument("haveNameMatching", 0, "invalid regular expression: Unclosed character class")
                ),
            "member_annotation_not_found" to (
                "noFields().should().beAnnotatedWith(\"com.example.Missing\")" to UnsupportedReason.UnresolvedSymbol("beAnnotatedWith", "com.example.Missing")
                ),
        )
    }

    /** The Rule Overview text of a blocking call names the call and its kind. */
    fun testTheLabelNamesTheCallAndItsKind() {
        assertEquals(
            ArchUnitLensBundle.message("overview.unsupported.call.polarity", "bePublic"),
            call("bePublic", 2, UNSUPPORTED_POLARITY).label(),
        )
        assertTrue(call("bePublic", 2, UNSUPPORTED_POLARITY).label().contains("bePublic()"))
        val labels = UnsupportedCallKind.entries.map { call("m", 1, it).label() }
        assertEquals(labels.size, labels.toSet().size)
    }

    private fun assertReasons(vararg shapes: Pair<String, Pair<String, UnsupportedReason?>>) {
        val file = myFixture.addFileToProject(
            "com/example/Rules.java",
            buildString {
                appendLine("package com.example;")
                appendLine("import com.tngtech.archunit.junit.ArchTest;")
                appendLine("import com.tngtech.archunit.lang.ArchRule;")
                appendLine("import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;")
                appendLine("class Rules {")
                shapes.forEach { (name, shape) -> appendLine("    @ArchTest static final ArchRule $name = ${shape.first};") }
                appendLine("}")
            },
        )
        val discoveries = ArchRuleSourceFinder.findInFile(file).associate { it.ruleName to ArchRuleParser.discover(it) }
        val mismatches = shapes.mapNotNull { (name, shape) ->
            val discovered = checkNotNull(discoveries[name]) { "$name was not discovered" }
            val actual = (discovered.descriptor.supportStatus as? SupportStatus.Unsupported)?.reason
            val consistent = (discovered.liveRule != null) == (actual == null)
            "$name: expected ${shape.second ?: "live"}, actual ${actual ?: "live"}".takeIf { actual != shape.second || !consistent }
        }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    private fun call(
        methodName: String,
        callIndex: Int,
        kind: UnsupportedCallKind,
    ): UnsupportedReason = UnsupportedReason.UnsupportedCall(methodName, callIndex, kind)

    private companion object {
        val LIVE: UnsupportedReason? = null
    }
}
