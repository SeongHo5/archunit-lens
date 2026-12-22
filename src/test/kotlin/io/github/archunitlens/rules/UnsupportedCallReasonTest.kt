package io.github.archunitlens.rules

import com.intellij.psi.PsiFile
import com.intellij.psi.PsiJavaFile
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
import io.github.archunitlens.ui.RuleFileStatus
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
            "no_classes_positive_condition" to ("noClasses().should().bePublic()" to LIVE),
            "no_classes_selector_and_positive_condition" to (
                "noClasses().that().resideInAPackage(\"..api..\").should().haveSimpleNameEndingWith(\"Impl\")" to LIVE
                ),
            "or_should_in_class_rule" to ("classes().should().bePublic().orShould().beInterfaces()" to LIVE),
            "methods_be_public" to ("methods().should().bePublic()" to LIVE),
            "fields_be_private" to ("fields().should().bePrivate()" to LIVE),
            "only_depend_on" to (
                "classes().that().resideInAPackage(\"..domain..\").should().onlyDependOnClassesThat().resideInAPackage(\"..domain..\")" to LIVE
                ),
            "no_classes_only_depend_on" to (
                "noClasses().should().onlyDependOnClassesThat().resideInAPackage(\"..domain..\")" to
                    call("onlyDependOnClassesThat", 2, UNSUPPORTED_POLARITY)
                ),
            "only_have_dependents" to (
                "classes().that().resideInAPackage(\"..domain..\").should().onlyHaveDependentClassesThat().resideInAPackage(\"..domain..\")" to
                    call("onlyHaveDependentClassesThat", 4, UNSUPPORTED_METHOD)
                ),
            "have_simple_name" to ("classes().that().haveSimpleName(\"Base\").should().bePublic()" to LIVE),
            "top_level_classes" to ("classes().that().areTopLevelClasses().should().bePublic()" to LIVE),
            "members_subject" to ("members().should().bePublic()" to LIVE),
            "code_units_subject" to ("codeUnits().should().bePublic()" to LIVE),
            "the_class_subject" to ("theClass(\"com.example.Base\").should().bePublic()" to LIVE),
            "only_final_fields" to ("classes().should().haveOnlyFinalFields()" to call("haveOnlyFinalFields", 2, UNSUPPORTED_METHOD)),
            "code_access_with_class_condition" to (
                "noClasses().should().accessField(Base.class, \"x\").andShould().bePublic()" to call("bePublic", 4, UNSUPPORTED_COMBINATION)
                ),
            "positive_dependency" to (
                "classes().should().dependOnClassesThat().resideInAPackage(\"..infra..\")" to call("dependOnClassesThat", 2, UNSUPPORTED_POLARITY)
                ),
            "class_predicate_in_member_rule" to (
                "methods().that().areInterfaces().should().beStatic()" to call("areInterfaces", 2, UNSUPPORTED_AT_POSITION)
                ),
            "no_should" to ("classes().that().areInterfaces()" to call("areInterfaces", 2, INCOMPLETE_CHAIN)),
            "no_classes_two_conditions" to ("noClasses().should().beAnnotatedWith(Marker.class).andShould().beAnnotatedWith(Marker.class)" to LIVE),
            "constructors_be_static" to ("constructors().should().beStatic()" to call("beStatic", 2, UNSUPPORTED_FOR_SUBJECT)),
            "members_be_static" to ("noMembers().should().beStatic()" to call("beStatic", 2, UNSUPPORTED_FOR_SUBJECT)),
            "code_units_be_static" to ("codeUnits().should().beStatic()" to call("beStatic", 2, UNSUPPORTED_FOR_SUBJECT)),
            "member_selector_two_connectives" to (
                "methods().that().arePublic().and().or().areStatic().should().beStatic()" to call("or", 4, UNSUPPORTED_COMBINATION)
                ),
            "positive_code_access" to ("classes().should().accessField(Base.class, \"x\")" to call("accessField", 2, UNSUPPORTED_POLARITY)),
            "no_classes_meta_annotation" to ("noClasses().should().notBeMetaAnnotatedWith(Marker.class)" to LIVE),
            "no_classes_any_package_selector" to ("noClasses().that().resideInAnyPackage(\"..a..\").should().beInterfaces()" to LIVE),
            "or_should_in_positive_member_rule" to ("methods().should().beStatic().orShould().haveName(\"x\")" to LIVE),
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

    /**
     * `theClass(...)` and `noClass(...)` select the class that a class literal or a String constant names (#159). A name
     * that Lens cannot tell or resolve leaves the rule out, because ArchUnit fails it as a whole for a class that is not
     * imported.
     */
    fun testASingleClassEntryPointIsEvaluatedForAClassThatItsArgumentNames() {
        myFixture.addFileToProject("com/example/Outer.java", "package com.example; public class Outer { static class Nested {} }")
        assertReasons(
            "no_class" to ("noClass(Base.class).should().bePublic()" to LIVE),
            "the_class" to ("theClass(Base.class).should().bePublic().orShould().beInterfaces()" to LIVE),
            "nested_class" to ("theClass(Outer.Nested.class).should().bePublic()" to LIVE),
            "nested_binary_name" to ("noClass(\"com.example.Outer\$Nested\").should().bePublic()" to LIVE),
            "prefixed" to ("priority(HIGH).theClass(Base.class).should().bePublic()" to LIVE),
            "code_access" to ("noClass(Base.class).should().accessField(Outer.class, \"x\")" to LIVE),
            "dependency" to ("noClass(Base.class).should().dependOnClassesThat().resideInAPackage(\"..infra..\")" to LIVE),
            "positive_dependency" to (
                "theClass(Base.class).should().dependOnClassesThat().resideInAPackage(\"..infra..\")" to call("dependOnClassesThat", 2, UNSUPPORTED_POLARITY)
                ),
            "only_dependency" to ("theClass(Base.class).should().onlyDependOnClassesThat().resideInAPackage(\"java..\")" to LIVE),
            "only_access" to ("theClass(Base.class).should().onlyAccessClassesThat().resideInAPackage(\"java..\")" to LIVE),
            "negative_only_dependency" to (
                "noClass(Base.class).should().onlyDependOnClassesThat().resideInAPackage(\"java..\")" to
                    call("onlyDependOnClassesThat", 2, UNSUPPORTED_POLARITY)
                ),
            "missing_class" to ("theClass(\"com.example.Missing\").should().bePublic()" to UnsupportedReason.UnresolvedSymbol("theClass", "com.example.Missing")),
            "canonical_name" to ("noClass(\"com.example.Outer.Nested\").should().bePublic()" to UnsupportedReason.UnresolvedSymbol("noClass", "com.example.Outer.Nested")),
            "computed_class" to (
                "theClass(new Base().getClass()).should().bePublic()" to UnsupportedReason.UnsupportedArgument("theClass", 0, "helper call")
                ),
        )
    }

    /**
     * A condition that is decided dependency by dependency or access by access has the polarity in which one match alone
     * violates the rule. No join makes it live in the other one, or next to another condition in its own (#159, #167).
     */
    fun testNoJoinMakesADependencyOrCodeAccessConditionLiveNextToAnotherCondition() {
        val access = "accessField(Base.class, \"x\")"
        val dependencies = mapOf(
            "dependOnClassesThat" to "noClasses",
            "accessClassesThat" to "noClasses",
            "onlyDependOnClassesThat" to "classes",
            "onlyAccessClassesThat" to "classes",
        )
        val target = "resideInAPackage(\"..infra..\")"
        assertReasons(
            *dependencies.flatMap { (method, liveSubject) ->
                listOf("classes", "noClasses").flatMap { subject ->
                    val alone = "$subject().should().$method().$target"
                    val blocked = { join: String ->
                        if (subject == liveSubject) call(join, 4, UNSUPPORTED_COMBINATION) else call(method, 2, UNSUPPORTED_POLARITY)
                    }
                    listOf("${subject}_$method" to (alone to if (subject == liveSubject) LIVE else call(method, 2, UNSUPPORTED_POLARITY))) +
                        listOf("andShould", "orShould").flatMap { join ->
                            listOf(
                                "${subject}_class_${join}_$method" to (
                                    "$subject().should().bePublic().$join().$method().$target" to call(method, 4, UNSUPPORTED_AT_POSITION)
                                    ),
                                "${subject}_${method}_${join}_class" to ("$alone.$join().bePublic()" to blocked(join)),
                                "${subject}_${method}_${join}_access" to ("$alone.$join().$access" to blocked(join)),
                            ) + dependencies.keys.map { second ->
                                "${subject}_${method}_${join}_$second" to ("$alone.$join().$second().$target" to blocked(join))
                            }
                        }
                }
            }.toTypedArray(),
            *listOf("classes", "noClasses").flatMap { subject ->
                listOf("andShould", "orShould").flatMap { join ->
                    val positive = subject == "classes"
                    listOf(
                        "${subject}_class_${join}_access" to ("$subject().should().bePublic().$join().$access" to call("bePublic", 2, UNSUPPORTED_COMBINATION)),
                        "${subject}_access_${join}_class" to (
                            "$subject().should().$access.$join().bePublic()" to
                                if (positive) call("accessField", 2, UNSUPPORTED_POLARITY) else call("bePublic", 4, UNSUPPORTED_COMBINATION)
                            ),
                    )
                }
            }.toTypedArray(),
            "control" to ("noClasses().should().$access" to LIVE),
        )
    }

    /**
     * The entry points of `ArchRuleDefinition` whose rules ArchUnit Lens does not evaluate name their transformer, which
     * is project code, and a `priority(...)` of another ArchUnit class is no prefix of a rule.
     */
    fun testEntryPointsWithoutAnEvaluatedPathNameTheirTransformer() {
        assertReasons(
            "all_subject" to ("all(null).should(null)" to UnsupportedReason.UnsupportedArgument("all", 0, "custom ClassesTransformer")),
            "no_subject" to ("no(null).should(null)" to UnsupportedReason.UnsupportedArgument("no", 0, "custom ClassesTransformer")),
            "prefixed_all_subject" to ("priority(HIGH).all(null).should(null)" to UnsupportedReason.UnsupportedArgument("all", 0, "custom ClassesTransformer")),
            "composite_rule_priority" to (
                "com.tngtech.archunit.lang.CompositeArchRule.priority(HIGH).of(classes().should().bePublic())" to
                    UnsupportedReason.UnsupportedEntryPoint("priority")
                ),
        )
    }

    /**
     * `priority(...)` before the entry point never changes the verdict (#159): each shape has with the prefix the
     * descriptor and the reason that it has without it, but the index of a blocking call, which counts the prefix as the
     * source does, so that the Rule Overview and the editor still find the call.
     */
    fun testThePriorityPrefixKeepsTheVerdictOfTheRuleWithoutIt() {
        val shapes = listOf(
            "classes().that().areInterfaces().should().bePublic()",
            "classes().should().bePublic().because(\"r\")",
            "noClasses().should().beAnnotatedWith(Marker.class)",
            "noClasses().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat().resideInAPackage(\"..infra..\")",
            "noClasses().should().accessField(Base.class, \"x\")",
            "classes().that().resideInAPackage(\"..domain..\").should().onlyDependOnClassesThat().resideInAPackage(\"..domain..\")",
            "classes().should().onlyAccessClassesThat().arePublic()",
            "noClasses().should().onlyDependOnClassesThat().arePublic()",
            "methods().should().beStatic()",
            "noMethods().should().bePublic()",
            "noFields().should().beFinal()",
            "constructors().should().bePrivate()",
            "classes().should().bePublic().orShould().beInterfaces()",
            "noClasses().should().bePublic()",
            "methods().should().bePublic()",
            "fields().should().bePrivate()",
            "theClass(Base.class).should().bePublic()",
            "all(null).should(null)",
            "classes().should().bePublic().because(\"r\").andShould().beInterfaces()",
            "noMethods().should().haveNameMatching(\"[\")",
            "classes().that().areInterfaces()",
            "classes().should(null)",
            // Not Java: an entry point that resolves to no ArchUnit method keeps its reason after the prefix too.
            "noFields(1).should().beFinal()",
            "theClass().should().bePublic()",
        )
        val (file, discoveries) = discover(
            shapes.flatMapIndexed { index, shape -> listOf("rule_$index" to shape, "prioritized_$index" to "priority(LOW).$shape") },
        )
        val fields = (file as PsiJavaFile).classes.single().fields.associateBy { it.name }
        val mismatches = shapes.indices.mapNotNull { index ->
            val plain = discoveries.getValue("rule_$index")
            val prioritized = discoveries.getValue("prioritized_$index")
            val reason = prioritized.unsupportedReason()
            val expectedReason = plain.unsupportedReason()?.let { if (it is UnsupportedReason.UnsupportedCall) it.copy(callIndex = it.callIndex + 1) else it }
            val unevaluatedCall = (reason as? UnsupportedReason.UnsupportedCall)?.let { blocking ->
                RuleFileStatus.unevaluatedCall(fields.getValue("prioritized_$index"), blocking)?.methodExpression?.referenceName
            }
            "${shapes[index]}: ${plain.summary()} became ${prioritized.summary()}".takeIf {
                plain.descriptor.comparable() != prioritized.descriptor.comparable() ||
                    plain.liveRule?.javaClass != prioritized.liveRule?.javaClass ||
                    reason != expectedReason ||
                    (reason is UnsupportedReason.UnsupportedCall && unevaluatedCall != reason.methodName) ||
                    plain.descriptor.priority != RulePriority.MEDIUM ||
                    prioritized.descriptor.priority != RulePriority.LOW
            }
        }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
        assertEquals(16, shapes.indices.count { discoveries.getValue("prioritized_$it").liveRule != null })
    }

    /** Issue #167: the polarity that a dependency condition takes is the one of the entry point after the prefix. */
    fun testOnlyConditionsAfterThePriorityPrefixAreLiveForClassesOnly() {
        assertReasons(
            "classes_only_depend_on" to (
                "priority(HIGH).classes().that().resideInAPackage(\"..domain..\").should().onlyDependOnClassesThat().resideInAPackage(\"..domain..\")" to LIVE
                ),
            "classes_only_access" to ("priority(HIGH).classes().should().onlyAccessClassesThat().arePublic()" to LIVE),
            "no_classes_only_depend_on" to (
                "priority(HIGH).noClasses().should().onlyDependOnClassesThat().resideInAPackage(\"..domain..\")" to
                    call("onlyDependOnClassesThat", 3, UNSUPPORTED_POLARITY)
                ),
            "no_classes_only_access" to (
                "priority(HIGH).noClasses().that().arePublic().should().onlyAccessClassesThat().arePublic()" to
                    call("onlyAccessClassesThat", 5, UNSUPPORTED_POLARITY)
                ),
        )
    }

    /** The priority of a rule whose prefix names no constant of ArchUnit's `Priority` is unknown, and the rule is still evaluated. */
    fun testAPriorityThatNamesNoConstantIsUnknown() {
        val (_, discoveries) = discover(
            listOf(
                "constant" to "priority(com.tngtech.archunit.lang.Priority.HIGH).classes().should().bePublic()",
                "parenthesized" to "priority((HIGH)).classes().should().bePublic()",
                "null_priority" to "priority(null).classes().should().bePublic()",
                "computed" to "priority(Priority.valueOf(\"LOW\")).classes().should().bePublic()",
            ),
        )
        assertEquals(
            mapOf("constant" to RulePriority.HIGH, "parenthesized" to RulePriority.HIGH, "null_priority" to null, "computed" to null),
            discoveries.mapValues { it.value.descriptor.priority },
        )
        assertTrue(discoveries.values.all { it.liveRule is ClassConventionRule })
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
        val (_, discoveries) = discover(shapes.map { (name, shape) -> name to shape.first })
        val mismatches = shapes.mapNotNull { (name, shape) ->
            val discovered = discoveries.getValue(name)
            val actual = discovered.unsupportedReason()
            val consistent = (discovered.liveRule != null) == (actual == null)
            "$name: expected ${shape.second ?: "live"}, actual ${actual ?: "live"}".takeIf { actual != shape.second || !consistent }
        }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    /** Discovers each rule of [rules], a field name and its initializer, in one file that imports `Priority` and its constants. */
    private fun discover(rules: List<Pair<String, String>>): Pair<PsiFile, Map<String, DiscoveredArchRule>> {
        val file = myFixture.addFileToProject(
            "com/example/Rules.java",
            buildString {
                appendLine("package com.example;")
                appendLine("import com.tngtech.archunit.junit.ArchTest;")
                appendLine("import com.tngtech.archunit.lang.ArchRule;")
                appendLine("import com.tngtech.archunit.lang.Priority;")
                appendLine("import static com.tngtech.archunit.lang.Priority.*;")
                appendLine("import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;")
                appendLine("class Rules {")
                rules.forEach { (name, initializer) -> appendLine("    @ArchTest static final ArchRule $name = $initializer;") }
                appendLine("}")
            },
        )
        val discoveries = ArchRuleSourceFinder.findInFile(file).associate { it.ruleName to ArchRuleParser.discover(it) }
        return file to rules.associate { (name, _) -> name to checkNotNull(discoveries[name]) { "$name was not discovered" } }
    }

    private fun DiscoveredArchRule.unsupportedReason(): UnsupportedReason? = (descriptor.supportStatus as? SupportStatus.Unsupported)?.reason

    private fun DiscoveredArchRule.summary(): String = "${unsupportedReason() ?: "live"} ${descriptor.comparable()}"

    /** What a `priority(...)` prefix must not change: every part of the descriptor but its source, reason index and priority. */
    private fun RuleDescriptor.comparable(): List<Any?> = listOf(subject, scope, predicate, condition, reason, polarity, ruleModifiers)

    private fun call(
        methodName: String,
        callIndex: Int,
        kind: UnsupportedCallKind,
    ): UnsupportedReason = UnsupportedReason.UnsupportedCall(methodName, callIndex, kind)

    private companion object {
        val LIVE: UnsupportedReason? = null
    }
}
