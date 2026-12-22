package io.github.archunitlens.rules

import com.intellij.psi.PsiJavaFile
import io.github.archunitlens.rules.UnsupportedCallKind.INCOMPLETE_CHAIN
import io.github.archunitlens.rules.UnsupportedCallKind.MISPLACED_RULE_MODIFIER
import io.github.archunitlens.rules.UnsupportedCallKind.UNKNOWN_METHOD
import io.github.archunitlens.rules.UnsupportedCallKind.UNSUPPORTED_AT_POSITION
import io.github.archunitlens.rules.UnsupportedCallKind.UNSUPPORTED_METHOD
import io.github.archunitlens.ui.RuleFileStatus

/**
 * What the parser reads from a `layeredArchitecture()` chain, which is live when it is read completely, the call that each
 * other chain names as the reason why it is metadata-only, and the entry points that begin a layer or onion rule.
 */
class LayerRuleParserTest : LayerRuleParserTestCase() {
    fun testReadsLayersConstraintsAndEveryDependencyScope() {
        val scopes = mapOf(
            "consideringAllDependencies()" to LayerDependencyScope.All,
            "consideringOnlyDependenciesInLayers()" to LayerDependencyScope.InLayers,
            "consideringOnlyDependenciesInAnyPackage(\"com.example..\")" to LayerDependencyScope.InAnyPackage(listOf("com.example..")),
            "consideringOnlyDependenciesInAnyPackage(\"com.example..\", \"..legacy..\")" to LayerDependencyScope.InAnyPackage(listOf("com.example..", "..legacy..")),
        )
        scopes.forEach { (call, scope) ->
            assertEquals(
                call,
                LayerRule(
                    scope,
                    layers = listOf(WEB, SERVICE, LayerDefinition("Data", listOf("..data..", "..jpa.."), optional = true)),
                    constraints = listOf(
                        LayerConstraint("Web", DependencyEnd.ORIGIN),
                        LayerConstraint("Service", DependencyEnd.ORIGIN, listOf("Web")),
                        LayerConstraint("Data", DependencyEnd.TARGET),
                        LayerConstraint("Web", DependencyEnd.TARGET, listOf("Service", "Data")),
                    ),
                ),
                layerRule(
                    "layeredArchitecture().$call.layer(\"Web\").definedBy(\"..web..\").layer(\"Service\").definedBy(\"..service..\")" +
                        ".optionalLayer(\"Data\").definedBy(\"..data..\", \"..jpa..\")" +
                        ".whereLayer(\"Web\").mayNotBeAccessedByAnyLayer()" +
                        ".whereLayer(\"Service\").mayOnlyBeAccessedByLayers(\"Web\")" +
                        ".whereLayer(\"Data\").mayNotAccessAnyLayer()" +
                        ".whereLayer(\"Web\").mayOnlyAccessLayers(\"Service\", \"Data\")",
                ),
            )
        }
    }

    /** A constant of a class counts as its value, as in the other rules (#171: seven of 31 surveyed layer rules use one). */
    fun testReadsConstantNamesAndPackageIdentifiers() {
        assertEquals(
            LayerRule(LayerDependencyScope.All, listOf(LayerDefinition("Service", listOf("com.example.service.."))), listOf(LayerConstraint("Service", DependencyEnd.ORIGIN))),
            layerRule("$ALL.layer(Names.SERVICE).definedBy(Names.ROOT + \".service..\").whereLayer(\"Serv\" + \"ice\").mayNotBeAccessedByAnyLayer()"),
        )
    }

    /** ArchUnit keeps the layers in a `LinkedHashMap` and the constraints in a set by identity, so only a layer is replaced. */
    fun testARedefinedLayerKeepsItsPlaceAndEveryConstraintOfALayerCounts() {
        assertEquals(
            LayerRule(
                LayerDependencyScope.All,
                listOf(LayerDefinition("Web", listOf("..rest..")), SERVICE),
                listOf(LayerConstraint("Web", DependencyEnd.ORIGIN), LayerConstraint("Web", DependencyEnd.ORIGIN), LayerConstraint("Web", DependencyEnd.TARGET, listOf("Service", "Service"))),
            ),
            layerRule(
                "$TWO_LAYERS.whereLayer(\"Web\").mayNotBeAccessedByAnyLayer().layer(\"Web\").definedBy(\"..rest..\")" +
                    ".whereLayer(\"Web\").mayNotBeAccessedByAnyLayer().whereLayer(\"Web\").mayOnlyAccessLayers(\"Service\", \"Service\")",
            ),
        )
    }

    fun testReadsIgnoredDependenciesByBinaryName() {
        assertEquals(
            listOf(IgnoredLayerDependency("com.example.Order\$Line", "java.util.Map\$Entry"), IgnoredLayerDependency("com.example.Order\$Line", "java.lang.String")),
            layerRule(
                "$TWO_LAYERS.ignoreDependency(Order.Line.class, java.util.Map.Entry.class)" +
                    ".ignoreDependency(\"com.example.Order\$Line\", \"java.lang.String\")",
            ).ignoredDependencies,
        )
    }

    /**
     * `allowEmptyShould(b)` is `withOptionalLayers(b)`, and the last of them counts. `because(...)` fixes the description, so
     * a later call changes the setting but not the value that the description states.
     */
    fun testTheLastOptionalLayersFlagCountsAndTheReasonFixesTheDescribedOne() {
        val effectiveAndDescribed = mapOf(
            "" to (false to false),
            ".withOptionalLayers(true)" to (true to true),
            ".withOptionalLayers(true).withOptionalLayers(false)" to (false to false),
            ".allowEmptyShould(true)" to (true to true),
            ".withOptionalLayers(true).allowEmptyShould(false)" to (false to false),
            ".because(\"r\").allowEmptyShould(true)" to (true to false),
            ".withOptionalLayers(true).because(\"r\").allowEmptyShould(false)" to (false to true),
            ".allowEmptyShould(true).because(\"r\").allowEmptyShould(false)" to (false to true),
            ".because(\"a\").allowEmptyShould(true).because(\"b\")" to (true to false),
        )
        assertEquals(
            effectiveAndDescribed,
            effectiveAndDescribed.mapValues { (calls, _) -> layerRule("$TWO_LAYERS$calls").let { it.optionalLayers to it.describedAsOptional } },
        )
    }

    fun testTheTextsOfTheRuleAreTheOnesOfEveryRule() {
        val discovered = discover("rule" to "$TWO_LAYERS.as(\"Layers\").because(\"of the reason\")").second.getValue("rule")
        val described = discovered.descriptor
        assertEquals(listOf(RuleModifier.As("Layers"), RuleModifier.Because("of the reason")), described.ruleModifiers)
        assertEquals("of the reason", described.reason)
        assertEquals(SubjectKind.Layers, described.subject)
        assertEquals(LayerRule(LayerDependencyScope.All, listOf(WEB, SERVICE), emptyList()), described.layerRule)
        assertEquals(SupportStatus.Supported, described.supportStatus)
        val rule = discovered.liveRule as LayerConventionRule
        assertEquals("of the reason", rule.reason)
        assertEquals(RuleModifier.As("Layers"), rule.describedAs)
        assertEquals(described.layerRule, rule.layerRule)
        assertEquals(AnalyzeScope.Packages(listOf("com.example")), rule.analyzeScope)
        assertEquals(described.scope, rule.analyzeScope)
    }

    /** A part that is not statically known names its call, so the Rule Overview and the editor say what keeps the rule from being read. */
    fun testAnArgumentThatIsNotStaticallyKnownNamesItsCall() {
        assertReasons(
            "layer_name" to ("$ALL.layer(Names.mutable).definedBy(\"..a..\")" to argument("layer", 0, "dynamic reference", 2)),
            "layer_name_helper" to ("$ALL.layer(name()).definedBy(\"..a..\")" to argument("layer", 0, "helper call", 2)),
            "layer_predicate" to (
                "$TWO_LAYERS.layer(\"Data\").definedBy(com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage(\"..data..\"))" to
                    argument("definedBy", 0, "helper call", 7)
                ),
            "layer_predicate_lambda" to ("$TWO_LAYERS.layer(\"Data\").definedBy(PREDICATE)" to argument("definedBy", 0, "dynamic reference", 7)),
            "layer_package" to ("$ALL.layer(\"Web\").definedBy(\"..a..\", Names.mutable)" to argument("definedBy", 1, "dynamic reference", 3)),
            "layer_packages" to ("$ALL.layer(\"Web\").definedBy(new String[] {\"..a..\"})" to argument("definedBy", 0, "custom expression", 3)),
            "scope_package" to (
                "layeredArchitecture().consideringOnlyDependenciesInAnyPackage(\"..a..\", name())" to argument("consideringOnlyDependenciesInAnyPackage", 1, "helper call", 1)
                ),
            "constrained_layer" to ("$TWO_LAYERS.whereLayer(Names.mutable).mayNotAccessAnyLayer()" to argument("whereLayer", 0, "dynamic reference", 6)),
            "allowed_layer" to ("$TWO_LAYERS.whereLayer(\"Web\").mayOnlyAccessLayers(\"Service\", name())" to argument("mayOnlyAccessLayers", 1, "helper call", 7)),
            "optional_flag" to ("$TWO_LAYERS.withOptionalLayers(Names.OPTIONAL)" to argument("withOptionalLayers", 0, "dynamic reference", 6)),
            "empty_should_flag" to ("$TWO_LAYERS.because(\"r\").allowEmptyShould(Names.OPTIONAL)" to argument("allowEmptyShould", 0, "value not statically known", 7)),
            "ignored_predicates" to ("$TWO_LAYERS.ignoreDependency(PREDICATE, PREDICATE)" to argument("ignoreDependency", 0, "dynamic reference", 6)),
            "ignored_class" to (
                "$TWO_LAYERS.ignoreDependency(Order.class, Missing.class)" to UnsupportedReason.UnresolvedSymbol("ignoreDependency", "Missing", 6)
                ),
            "ignored_primitive" to ("$TWO_LAYERS.ignoreDependency(Order.class, int.class)" to argument("ignoreDependency", 1, "int is not a class", 6)),
        )
    }

    /** ArchUnit throws while it builds these rules, so the test class fails instead of checking anything. */
    fun testAChainThatArchUnitRejectsNamesItsCall() {
        assertReasons(
            "empty_name" to ("$ALL.layer(\"\").definedBy(\"..a..\")" to argument("layer", 0, "a layer name must not be empty", 2)),
            "unknown_layer" to ("$TWO_LAYERS.whereLayer(\"Data\").mayNotAccessAnyLayer()" to argument("whereLayer", 0, notDefined("Data"), 6)),
            "layer_defined_later" to (
                "$ALL.layer(\"Web\").definedBy(\"..a..\").whereLayer(\"Web\").mayOnlyAccessLayers(\"Service\").layer(\"Service\").definedBy(\"..b..\")" to
                    argument("mayOnlyAccessLayers", 0, notDefined("Service"), 5)
                ),
            "no_layer_names" to ("$TWO_LAYERS.whereLayer(\"Web\").mayOnlyBeAccessedByLayers()" to UnsupportedReason.InvalidArity("mayOnlyBeAccessedByLayers", "at least 1", 0, 7)),
            "invalid_identifier" to (
                "$TWO_LAYERS.layer(\"Data\").definedBy(\"..a..\", \"..b...c\")" to
                    argument("definedBy", 1, "invalid package identifier '..b...c': ${PackagePattern.invalidReason("..b...c")}", 7)
                ),
        )
    }

    /** ArchUnit accepts a rule without a layer or without a constraint; nothing can violate it. */
    fun testARuleWithoutLayersOrConstraintsIsLive() {
        assertEquals(LayerRule(LayerDependencyScope.All, emptyList(), emptyList()), layerRule(ALL))
        assertEquals(LayerRule(LayerDependencyScope.All, listOf(WEB, SERVICE), emptyList()), layerRule(TWO_LAYERS))
    }

    fun testACallWithoutARowAndAnIncompleteChainNameTheCall() {
        assertReasons(
            "contained" to ("$TWO_LAYERS.ensureAllClassesAreContainedInArchitecture()" to call("ensureAllClassesAreContainedInArchitecture", 6, UNSUPPORTED_METHOD)),
            "contained_ignoring" to (
                "$TWO_LAYERS.ensureAllClassesAreContainedInArchitectureIgnoring(\"..c..\").because(\"r\")" to
                    call("ensureAllClassesAreContainedInArchitectureIgnoring", 6, UNSUPPORTED_METHOD)
                ),
            "described_before_a_layer" to ("$ALL.as(\"Layers\").layer(\"Web\").definedBy(\"..a..\")" to call("as", 2, MISPLACED_RULE_MODIFIER)),
            // Not Java: the editor shows such a chain while it is written.
            "no_scope" to ("layeredArchitecture()" to call("layeredArchitecture", 0, INCOMPLETE_CHAIN)),
            "no_scope_before_a_layer" to ("layeredArchitecture().layer(\"Web\").definedBy(\"..a..\")" to call("layer", 1, UNSUPPORTED_AT_POSITION)),
            "no_packages" to ("$ALL.layer(\"Web\")" to call("layer", 2, INCOMPLETE_CHAIN)),
            "no_constraint" to ("$TWO_LAYERS.whereLayer(\"Web\")" to call("whereLayer", 6, INCOMPLETE_CHAIN)),
            "misspelled" to ("$TWO_LAYERS.whereLayers(\"Web\")" to call("whereLayers", 6, UNKNOWN_METHOD)),
        )
    }

    /** A chain repeats the same calls, so the reason finds its call by the index and not by the first call of the name. */
    fun testTheReasonFindsItsCallAmongCallsOfTheSameName() {
        val (file, discoveries) = discover(
            "second_layer" to "$ALL.layer(\"Web\").definedBy(\"..a..\").layer(\"Data\").definedBy(name())",
            "second_constraint" to "$TWO_LAYERS.whereLayer(\"Web\").mayNotAccessAnyLayer().whereLayer(\"Gone\").mayNotAccessAnyLayer()",
            "no_names" to "$TWO_LAYERS.whereLayer(\"Web\").mayOnlyAccessLayers(\"Web\").whereLayer(\"Web\").mayOnlyAccessLayers()",
            "missing_class" to "$TWO_LAYERS.ignoreDependency(Order.class, Order.class).ignoreDependency(Order.class, Missing.class)",
            "flag_after_the_reason" to "$TWO_LAYERS.because(\"r\").allowEmptyShould(true).allowEmptyShould(Names.OPTIONAL)",
        )
        val fields = (file as PsiJavaFile).classes.first { it.name == "Rules" }.fields.associateBy { it.name }
        assertEquals(
            mapOf(
                "second_layer" to "(name())",
                "second_constraint" to "(\"Gone\")",
                "no_names" to "()",
                "missing_class" to "(Order.class, Missing.class)",
                "flag_after_the_reason" to "(Names.OPTIONAL)",
            ),
            discoveries.mapValues { (name, discovered) ->
                RuleFileStatus.unevaluatedCall(fields.getValue(name), checkNotNull(discovered.unsupportedReason()))?.argumentList?.text
            },
        )
    }

    /** Only the static method of ArchUnit's `Architectures` begins a layer rule, however the source names it (#84). */
    fun testOnlyTheEntryPointOfArchUnitBeginsALayerRule() {
        myFixture.addFileToProject("com/example/other/Architectures.java", "package com.example.other; $HELPER_CLASS")
        myFixture.addFileToProject("com/example/other/ArchRuleDefinition.java", "package com.example.other; ${HELPER_CLASS.replace("class Architectures", "class ArchRuleDefinition")}")
        val chain = "layeredArchitecture().consideringAllDependencies().layer(\"Web\").definedBy(\"..web..\")"

        fun ruleWith(
            imports: String,
            initializer: String,
            members: String = "",
        ): DiscoveredArchRule = discover(listOf("rule" to initializer), imports, members).second.getValue("rule")

        fun reasonWith(
            imports: String,
            initializer: String,
            members: String = "",
        ): UnsupportedReason? = ruleWith(imports, initializer, members).unsupportedReason()

        val own = mapOf(
            "explicit import" to ruleWith("import static com.tngtech.archunit.library.Architectures.layeredArchitecture;", chain),
            "import on demand" to ruleWith("import static com.tngtech.archunit.library.Architectures.*;", chain),
            "qualified" to ruleWith("import com.tngtech.archunit.library.Architectures;", "Architectures.$chain"),
            "fully qualified" to ruleWith("", "com.tngtech.archunit.library.Architectures.$chain"),
        )
        assertEquals(own.mapValues { true }, own.mapValues { (_, rule) -> rule.liveRule is LayerConventionRule })
        val onion = ruleWith("import static com.tngtech.archunit.library.Architectures.*;", "onionArchitecture().domainModels(\"..a..\")")
        assertNotNull((onion.liveRule as? LayerConventionRule)?.layerRule?.onionParts)

        val foreign = mapOf(
            "helper of the class" to reasonWith(
                "import com.tngtech.archunit.library.Architectures;",
                chain,
                "static Architectures.LayeredArchitecture.DependencySettings layeredArchitecture() { return Architectures.layeredArchitecture(); }",
            ),
            "explicit import of a helper" to reasonWith("import static com.example.other.Architectures.layeredArchitecture;", chain),
            "helper class of the same name" to reasonWith("import com.example.other.Architectures;", "Architectures.$chain"),
            "helper class named as the other owner" to reasonWith("import com.example.other.ArchRuleDefinition;", "ArchRuleDefinition.$chain"),
            "ambiguous imports on demand" to reasonWith(
                "import static com.tngtech.archunit.library.Architectures.*; import static com.example.other.Architectures.*;",
                chain,
            ),
            "unresolved" to reasonWith("", chain),
        )
        assertEquals(foreign.mapValues { UnsupportedReason.UnsupportedEntryPoint("layeredArchitecture") }, foreign)

        // The helper is not measured by the parameters of ArchUnit's method, and its rule is not shown as one about layers.
        val helpers = discover(
            listOf("layered" to "layeredArchitecture(\"com.acme\")", "onion" to "onionArchitecture(\"com.acme\").because(\"r\")", "own_shape" to chain),
            "",
            "static ArchRule layeredArchitecture(String root) { return null; } static ArchRule onionArchitecture(String root) { return null; }",
        ).second.mapValues { (_, rule) -> rule.descriptor.subject to rule.unsupportedReason() }
        assertEquals(
            mapOf(
                "layered" to (SubjectKind.CustomTransformer("layeredArchitecture") to UnsupportedReason.UnsupportedEntryPoint("layeredArchitecture")),
                "onion" to (SubjectKind.CustomTransformer("onionArchitecture") to UnsupportedReason.UnsupportedEntryPoint("onionArchitecture")),
                "own_shape" to (SubjectKind.CustomTransformer("layeredArchitecture") to UnsupportedReason.UnsupportedEntryPoint("layeredArchitecture")),
            ),
            helpers,
        )

        // A helper that returns ArchUnit's type can have added parts, whichever type the field names.
        val onionHelper = rulesFile(
            """
                static com.tngtech.archunit.library.Architectures.OnionArchitecture onionArchitecture() { return $ONION.adapter("web", "..web.."); }
                @ArchTest static final ArchRule rule = onionArchitecture().domainModels("..model..");
                @ArchTest private static final com.tngtech.archunit.library.Architectures.OnionArchitecture typed = onionArchitecture().domainModels("..model..");
            """.trimIndent(),
            "",
        )
        val helperReason = UnsupportedReason.UnsupportedEntryPoint("onionArchitecture")
        assertEquals(
            mapOf("rule" to helperReason, "typed" to helperReason),
            ArchRuleSourceFinder.findInFile(onionHelper).associate { it.ruleName to ArchRuleParser.discover(it)?.unsupportedReason() },
        )

        // Not Java: the Creator that priority(...) returns declares no layeredArchitecture().
        val prioritized = "com.tngtech.archunit.lang.syntax.ArchRuleDefinition.priority(com.tngtech.archunit.lang.Priority.HIGH).$chain"
        assertEquals(UnsupportedReason.UnsupportedEntryPoint("priority"), reasonWith("", prioritized))
    }

    private fun notDefined(layer: String): String = "no layer named '$layer' is defined before this call"

    private companion object {
        const val HELPER_CLASS = "public class Architectures { public static com.tngtech.archunit.library.Architectures.LayeredArchitecture.DependencySettings layeredArchitecture() " +
            "{ return com.tngtech.archunit.library.Architectures.layeredArchitecture(); } }"
        val WEB = LayerDefinition("Web", listOf("..web.."))
        val SERVICE = LayerDefinition("Service", listOf("..service.."))
    }
}
