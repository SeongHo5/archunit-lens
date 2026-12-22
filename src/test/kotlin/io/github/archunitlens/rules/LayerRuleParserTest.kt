package io.github.archunitlens.rules

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.RealJdkAndArchUnitProjectDescriptor
import io.github.archunitlens.addJavaFileAtPackagePath
import io.github.archunitlens.rules.UnsupportedCallKind.INCOMPLETE_CHAIN
import io.github.archunitlens.rules.UnsupportedCallKind.MISPLACED_RULE_MODIFIER
import io.github.archunitlens.rules.UnsupportedCallKind.UNKNOWN_METHOD
import io.github.archunitlens.rules.UnsupportedCallKind.UNSUPPORTED_AT_POSITION
import io.github.archunitlens.rules.UnsupportedCallKind.UNSUPPORTED_METHOD
import io.github.archunitlens.ui.RuleFileStatus
import java.nio.file.Path

/**
 * What the parser reads from a `layeredArchitecture()` or `onionArchitecture()` chain, which is live when it is read
 * completely, and the call that each other chain names as the reason why it is metadata-only. The chains resolve against the
 * real ArchUnit JAR.
 */
class LayerRuleParserTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkAndArchUnitProjectDescriptor

    override fun setUp() {
        super.setUp()
        listOf("ArchTest.java", "AnalyzeClasses.java").forEach { name ->
            myFixture.addJavaFileAtPackagePath(name, Path.of("src/test/testData/realLibrary/junit", name).toFile().readText())
        }
        myFixture.addFileToProject("com/example/Order.java", "package com.example; public class Order { public static class Line {} }")
        myFixture.addFileToProject(
            "com/example/Names.java",
            "package com.example; public class Names { public static final String SERVICE = \"Service\"; static final String ROOT = \"com.example\"; " +
                "static String mutable = \"Service\"; static final boolean OPTIONAL = true; }",
        )
    }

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

    /** ArchUnit evaluates an onion architecture as the layered one that it builds from the parts, with these names. */
    fun testReadsAnOnionArchitectureAsTheLayersThatArchUnitBuildsFromItsParts() {
        val inner = listOf("domain service", "application service", "adapter")
        val expected = LayerRule(
            LayerDependencyScope.All,
            layers = listOf(
                LayerDefinition("domain model", listOf("..model..", "..shared..")),
                LayerDefinition("domain service", listOf("..service..")),
                LayerDefinition("application service", listOf("..application..")),
                LayerDefinition("adapter", listOf("..rest..", "..web..", "..jpa..")),
                LayerDefinition("rest adapter", listOf("..rest..", "..web..")),
                LayerDefinition("data access adapter", listOf("..jpa..")),
            ),
            constraints = listOf(
                LayerConstraint("domain model", DependencyEnd.ORIGIN, inner),
                LayerConstraint("domain service", DependencyEnd.ORIGIN, inner.drop(1)),
                LayerConstraint("application service", DependencyEnd.ORIGIN, inner.drop(2)),
                LayerConstraint("rest adapter", DependencyEnd.ORIGIN),
                LayerConstraint("data access adapter", DependencyEnd.ORIGIN),
            ),
            onionParts = OnionParts(
                listOf("..model..", "..shared.."),
                listOf("..service.."),
                listOf("..application.."),
                mapOf("rest" to listOf("..rest..", "..web.."), "data access" to listOf("..jpa..")),
            ),
        )
        val adapters = ".adapter(\"rest\", \"..rest..\", \"..web..\").adapter(\"data access\", \"..jpa..\")"
        assertEquals(
            expected,
            layerRule("$ONION.domainModels(\"..model..\", \"..shared..\").domainServices(\"..service..\").applicationServices(\"..application..\")$adapters"),
        )
        assertEquals(
            "the order of the calls does not matter",
            expected,
            layerRule("$ONION$adapters.applicationServices(\"..application..\").domainServices(\"..service..\").domainModels(\"..model..\", \"..shared..\")"),
        )
    }

    /** ArchUnit appends the word to the name of every adapter, so one that is named like another part is a layer of its own. */
    fun testAnAdapterNamedLikeAnotherPartIsALayerOfItsOwn() {
        val rule = layerRule("$ONION.domainModels(\"..model..\").adapter(\"domain model\", \"..web..\").adapter(\"adapter\", \"..jpa..\")")
        assertEquals(
            mapOf(
                "domain model" to listOf("..model.."),
                "domain service" to emptyList(),
                "application service" to emptyList(),
                "adapter" to listOf("..web..", "..jpa.."),
                "domain model adapter" to listOf("..web.."),
                "adapter adapter" to listOf("..jpa.."),
            ),
            rule.layers.associate { it.name to it.patterns },
        )
        assertEquals(
            listOf(
                LayerConstraint("domain model", DependencyEnd.ORIGIN, listOf("domain service", "application service", "adapter")),
                LayerConstraint("domain model adapter", DependencyEnd.ORIGIN),
                LayerConstraint("adapter adapter", DependencyEnd.ORIGIN),
            ),
            rule.constraints,
        )
    }

    /** The builder keeps the last definition of a part, and an adapter that is defined again keeps its first place. */
    fun testTheLastDefinitionOfAnOnionPartCounts() {
        val rule = layerRule(
            "$ONION.domainModels(\"..old..\").adapter(\"rest\", \"..old..\").domainServices(\"..old..\").applicationServices(\"..old..\")" +
                ".adapter(\"jpa\", \"..jpa..\").adapter(\"rest\", \"..rest..\").domainModels(\"..model..\").domainServices(\"..service..\").applicationServices()",
        )
        assertEquals(OnionParts(listOf("..model.."), listOf("..service.."), emptyList(), mapOf("rest" to listOf("..rest.."), "jpa" to listOf("..jpa.."))), rule.onionParts)
        assertEquals(listOf("domain model", "domain service", "application service", "adapter", "rest adapter", "jpa adapter"), rule.layers.map { it.name })
        assertEquals(listOf("..rest..", "..jpa.."), rule.layers.single { it.name == "adapter" }.patterns)
    }

    /**
     * A part that no call defines and one without a package identifier are layers without a class: ArchUnit requires both of
     * them to have one, and no dependency can violate a constraint on them.
     */
    fun testAnOnionPartWithoutPackagesIsAnEmptyLayerWithoutAConstraint() {
        val parts = mapOf(
            ONION to OnionParts(),
            "$ONION.domainServices().applicationServices().adapter(\"rest\")" to
                OnionParts(domainServices = emptyList(), applicationServices = emptyList(), adapters = mapOf("rest" to emptyList())),
            "$ONION.domainModels(\"..model..\").adapter(\"\", \"..rest..\")" to OnionParts(listOf("..model.."), adapters = mapOf("" to listOf("..rest.."))),
        )
        val rules = parts.mapValues { (chain, _) -> layerRule(chain) }

        assertEquals(parts, rules.mapValues { (_, rule) -> rule.onionParts })
        assertEquals(
            listOf(emptyList(), emptyList(), listOf("domain model", " adapter")),
            rules.values.map { rule -> rule.constraints.map { it.layer } },
        )
        val adapterLayers = listOf(emptyList(), listOf("rest adapter"), listOf(" adapter"))
        assertEquals(
            adapterLayers.map { listOf("domain model", "domain service", "application service", "adapter") + it },
            rules.values.map { rule -> rule.layers.map { it.name } },
        )
        assertTrue(rules.values.all { rule -> rule.layers.none { it.optional } && !rule.optionalLayers })
    }

    fun testReadsTheSettingsAndTextsOfAnOnionArchitecture() {
        val discovered = discover(
            "rule" to "$ONION.withOptionalLayers(true).ignoreDependency(Order.Line.class, Order.class).domainModels(Names.ROOT + \".model..\")" +
                ".ignoreDependency(\"a.A\", \"b.B\").as(\"Onion\").because(\"r\")",
        ).second.getValue("rule")
        val rule = discovered.liveRule as LayerConventionRule
        assertEquals(SubjectKind.Layers, discovered.descriptor.subject)
        assertEquals("r", rule.reason)
        assertEquals(RuleModifier.As("Onion"), rule.describedAs)
        assertEquals(listOf("com.example.model.."), rule.layerRule.onionParts?.domainModels)
        assertEquals(
            listOf(IgnoredLayerDependency("com.example.Order\$Line", "com.example.Order"), IgnoredLayerDependency("a.A", "b.B")),
            rule.layerRule.ignoredDependencies,
        )
        assertTrue(rule.layerRule.optionalLayers)
    }

    /**
     * The optional layers of an onion rule in an unknown ArchUnit, in a current one, in one before 1.3.0, whose `as(...)` and
     * `because(...)` return a copy without them, and in the description. An unknown ArchUnit has them only when every one does.
     * A layered rule has one value in every ArchUnit.
     */
    fun testAnOlderArchUnitLosesTheOptionalLayersOfADescribedOnionArchitecture() {
        val versions = listOf(null, "1.5.1", "1.3.0", "1.2.2", "1.0.1").map(ArchUnitVersion::parse)
        fun optional(chain: String) = layerRule(chain).let { rule -> versions.map(rule::isOptionalWith).joinToString("") { if (it) "x" else "-" } to rule.describedAsOptional }
        val expected = mapOf(
            "" to ("-----" to false),
            ".withOptionalLayers(true)" to ("xxxxx" to true),
            ".allowEmptyShould(true)" to ("xxxxx" to true),
            ".withOptionalLayers(true).as(\"Onion\")" to ("-xx--" to true),
            ".withOptionalLayers(true).because(\"r\")" to ("-xx--" to true),
            ".allowEmptyShould(true).because(\"r\")" to ("-xx--" to true),
            ".withOptionalLayers(true).because(\"r\").allowEmptyShould(true)" to ("xxxxx" to true),
            ".because(\"r\").allowEmptyShould(true)" to ("xxxxx" to false),
            ".because(\"r\").allowEmptyShould(true).because(\"s\")" to ("-xx--" to false),
            ".withOptionalLayers(true).because(\"r\").allowEmptyShould(false)" to ("-----" to true),
        )
        assertEquals(expected, expected.mapValues { (calls, _) -> optional("$ONION.domainModels(\"..model..\")$calls") })
        assertEquals("xxxxx" to true, optional("$TWO_LAYERS.withOptionalLayers(true).because(\"r\")"))
    }

    fun testAnOnionArchitectureThatIsNotReadNamesItsCall() {
        assertReasons(
            "predicate" to ("$ONION.domainModels(PREDICATE)" to argument("domainModels", 0, "dynamic reference", 1)),
            "service_predicate" to (
                "$ONION.domainServices(com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage(\"..a..\"))" to argument("domainServices", 0, "helper call", 1)
                ),
            "part_package" to ("$ONION.domainModels(\"..a..\").applicationServices(\"..b..\", Names.mutable)" to argument("applicationServices", 1, "dynamic reference", 2)),
            "package_array" to ("$ONION.domainModels(new String[] {\"..a..\"})" to argument("domainModels", 0, "custom expression", 1)),
            "invalid_identifier" to (
                "$ONION.domainModels(\"..b...c\")" to
                    argument("domainModels", 0, "invalid package identifier '..b...c': ${PackagePattern.invalidReason("..b...c")}", 1)
                ),
            "adapter_name" to ("$ONION.adapter(name(), \"..a..\")" to argument("adapter", 0, "helper call", 1)),
            "adapter_package" to ("$ONION.adapter(\"rest\", \"..a..\").adapter(\"jpa\", \"..b..\", name())" to argument("adapter", 2, "helper call", 2)),
            "adapter_predicate" to ("$ONION.adapter(\"rest\", PREDICATE)" to argument("adapter", 1, "dynamic reference", 1)),
            "optional_flag" to ("$ONION.withOptionalLayers(Names.OPTIONAL)" to argument("withOptionalLayers", 0, "dynamic reference", 1)),
            "empty_should_flag" to ("$ONION.allowEmptyShould(Names.OPTIONAL)" to argument("allowEmptyShould", 0, "value not statically known", 1)),
            "ignored_predicates" to ("$ONION.ignoreDependency(PREDICATE, PREDICATE)" to argument("ignoreDependency", 0, "dynamic reference", 1)),
            "contained" to ("$ONION.ensureAllClassesAreContainedInArchitecture()" to call("ensureAllClassesAreContainedInArchitecture", 1, UNSUPPORTED_METHOD)),
            "contained_ignoring" to (
                "$ONION.domainModels(\"..a..\").ensureAllClassesAreContainedInArchitectureIgnoring(\"..c..\").because(\"r\")" to
                    call("ensureAllClassesAreContainedInArchitectureIgnoring", 2, UNSUPPORTED_METHOD)
                ),
            "described_before_a_part" to ("$ONION.as(\"Onion\").domainModels(\"..a..\")" to call("as", 1, MISPLACED_RULE_MODIFIER)),
            "reason_before_a_part" to ("$ONION.domainModels(\"..a..\").because(\"r\").domainServices(\"..b..\")" to call("because", 2, MISPLACED_RULE_MODIFIER)),
            // Not Java: the editor shows such a chain while it is written.
            "no_adapter_name" to ("$ONION.adapter()" to UnsupportedReason.InvalidArity("adapter", "at least 1", 0, 1)),
            "a_call_of_the_other_architecture" to ("$ONION.layer(\"Web\").definedBy(\"..a..\")" to call("layer", 1, UNSUPPORTED_AT_POSITION)),
            "a_part_of_the_other_architecture" to ("$ALL.domainModels(\"..a..\")" to call("domainModels", 2, UNSUPPORTED_AT_POSITION)),
            "misspelled" to ("$ONION.domainModel(\"..a..\")" to call("domainModel", 1, UNKNOWN_METHOD)),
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

    /**
     * `Architectures` declares its own rule types, which a field may name instead of `ArchRule` when its chain begins with
     * the entry point of that type and has that type to its end, and when nothing else uses the field. Any other chain does not compile, such as one that ends with
     * `because(...)` or `allowEmptyShould(...)`, which return `ArchRule`, and stays a field of an `ArchRule` subtype. Since
     * ArchUnit 1.3.0, the `because(...)` of an onion architecture returns its own type.
     */
    fun testAFieldMayDeclareTheRuleTypesOfArchitectures() {
        val file = rulesFile(
            """
                static final com.tngtech.archunit.library.Architectures.LayeredArchitecture layered = $TWO_LAYERS;
                @ArchTest private static final com.tngtech.archunit.library.Architectures.LayeredArchitecture typed = $TWO_LAYERS;
                @ArchTest private static final com.tngtech.archunit.library.Architectures.OnionArchitecture onion = $ONION;
                @ArchTest private static final com.tngtech.archunit.library.Architectures.OnionArchitecture onion_with_reason = $ONION.domainModels("..a..").as("Onion").because("r");
                @ArchTest static final com.tngtech.archunit.library.Architectures.OnionArchitecture onion_with_empty_should = $ONION.allowEmptyShould(true);
                @ArchTest static final com.tngtech.archunit.library.Architectures.OnionArchitecture layered_onion = $TWO_LAYERS;
                @ArchTest private static final com.tngtech.archunit.library.Architectures.OnionArchitecture onion_not_read = $ONION.ensureAllClassesAreContainedInArchitecture();
                @ArchTest static final ArchRule onion_rule = $ONION.domainModels("..a..").allowEmptyShould(true);
                @ArchTest static final com.tngtech.archunit.lang.syntax.elements.ClassesShouldConjunction subtype = com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes().should().bePublic();
                @ArchTest static final LayeredArchitecture project_type = null;
                @ArchTest static com.tngtech.archunit.library.Architectures.LayeredArchitecture not_final = $TWO_LAYERS;
                @ArchTest static final com.tngtech.archunit.library.Architectures.LayeredArchitecture reference = layered;
                @ArchTest private static final com.tngtech.archunit.library.Architectures.LayeredArchitecture parenthesized = ($TWO_LAYERS);
                @ArchTest static final com.tngtech.archunit.library.Architectures.LayeredArchitecture other_architecture = com.tngtech.archunit.library.Architectures.onionArchitecture();
                @ArchTest static final com.tngtech.archunit.library.Architectures.LayeredArchitecture class_rule = $NO_CLASSES_RULE;
                @ArchTest static final com.tngtech.archunit.library.Architectures.OnionArchitecture onion_class_rule = $NO_CLASSES_RULE;
                @ArchTest static final com.tngtech.archunit.library.Architectures.LayeredArchitecture not_initialized;
                @ArchTest private static final com.tngtech.archunit.library.Architectures.LayeredArchitecture described = $TWO_LAYERS.as("Layers");
                @ArchTest static final com.tngtech.archunit.library.Architectures.LayeredArchitecture with_reason = $TWO_LAYERS.because("r");
                @ArchTest static final com.tngtech.archunit.library.Architectures.LayeredArchitecture with_empty_should = $TWO_LAYERS.allowEmptyShould(true);
                @ArchTest static final ArchRule rule_with_reason = $TWO_LAYERS.because("r").allowEmptyShould(true);
                @ArchTest static final ArchRule live_control = $NO_CLASSES_RULE;
            """.trimIndent(),
            LAYERED_IMPORT,
            "interface LayeredArchitecture extends ArchRule {}",
        )
        val discoveries = ArchRuleSourceFinder.findInFile(file).associate { it.ruleName to checkNotNull(ArchRuleParser.discover(it)) }
        assertEquals(
            mapOf(
                "typed" to null,
                "onion" to null,
                "onion_with_reason" to null,
                "onion_with_empty_should" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "layered_onion" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "onion_not_read" to call("ensureAllClassesAreContainedInArchitecture", 1, UNSUPPORTED_METHOD),
                "onion_rule" to null,
                "subtype" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "project_type" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "not_final" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.NOT_FINAL),
                "reference" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "parenthesized" to null,
                "other_architecture" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "class_rule" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "onion_class_rule" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "not_initialized" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "described" to null,
                "with_reason" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "with_empty_should" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "rule_with_reason" to null,
                "live_control" to null,
            ),
            discoveries.mapValues { (_, rule) -> rule.unsupportedReason() },
        )
        assertEquals(
            setOf("typed", "onion", "onion_with_reason", "onion_rule", "parenthesized", "described", "rule_with_reason", "live_control"),
            discoveries.filterValues { it.liveRule != null }.keys,
        )
    }

    /**
     * The calls of the rule types of `Architectures` change the object of the field, or share its layers with the copy that they
     * return, whichever code makes them. A field of such a type is evaluated only when it is `private` and nothing else uses it;
     * the rule of the code that uses it begins with no entry point and is not evaluated either.
     */
    fun testAnArchitectureFieldThatOtherCodeCanChangeIsNotEvaluated() {
        val layeredType = "com.tngtech.archunit.library.Architectures.LayeredArchitecture"
        val onionType = "com.tngtech.archunit.library.Architectures.OnionArchitecture"
        val onion = "$ONION.domainModels(\"..model..\").adapter(\"web\", \"..web..\").withOptionalLayers(true)"
        val file = rulesFile(
            """
                @ArchTest static final $onionType onion = $onion;
                @ArchTest static final ArchRule tolerant = onion.ignoreDependency("com.example.model.Order", "com.example.web.Page");
                @ArchTest private static final $onionType copied_onion = $onion;
                @ArchTest static final ArchRule tolerant_copy = copied_onion.as("copy").ignoreDependency("com.example.model.Order", "com.example.web.Page");
                @ArchTest private static final $layeredType layered = $TWO_LAYERS;
                @ArchTest static final ArchRule redefined = Rules.layered.layer("Web").definedBy("..other..");
                @ArchTest private static final $onionType aliased = $onion;
                @ArchTest static final ArchRule alias = aliased;
                @ArchTest private static final $onionType passed = $onion;
                static { change(passed); }
                static void change($onionType architecture) { architecture.withOptionalLayers(false); }
                @ArchTest private static final $onionType returned = $onion;
                static $onionType shared() { return returned; }
                @ArchTest static final ArchRule from_a_helper = shared().adapter("web", "..other..");
                @ArchTest private static final $onionType used_by_a_nested_class = $onion;
                static class Nested { static { used_by_a_nested_class.domainModels("..other.."); } }
                @ArchTest private static final $onionType maybe_used = $onion;
                static { Missing.maybe_used.domainModels("..other.."); }
                @ArchTest static void in_a_local_variable(com.tngtech.archunit.core.domain.JavaClasses classes) {
                    $onionType architecture = $onion; architecture.ignoreDependency("a.A", "b.B"); architecture.check(classes);
                }

                @ArchTest static final $onionType not_private = $onion;
                @ArchTest protected static final $layeredType not_private_layers = $TWO_LAYERS;

                @ArchTest private static final $onionType unused = $onion;
                @ArchTest private static final $layeredType unused_layers = $TWO_LAYERS;
                @ArchTest private static final $onionType same_name = $onion;
                static void same_name(String[] same_name) { same_name.clone(); same_name(null); }
                @ArchTest static final ArchRule rule = $onion;
                @ArchTest static final ArchRule used_rule = $onion;
                static ArchRule copy() { return used_rule; }
            """.trimIndent(),
            LAYERED_IMPORT,
        )
        val discoveries = ArchRuleSourceFinder.findInFile(file).associate { it.ruleName to checkNotNull(ArchRuleParser.discover(it)) }

        val shared = UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.SHARED_ARCHITECTURE)
        assertEquals(
            mapOf(
                "onion" to shared,
                "tolerant" to UnsupportedReason.UnsupportedEntryPoint("ignoreDependency"),
                "copied_onion" to shared,
                "tolerant_copy" to UnsupportedReason.UnsupportedEntryPoint("as"),
                "layered" to shared,
                "redefined" to UnsupportedReason.UnsupportedEntryPoint("layer"),
                "aliased" to shared,
                "alias" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.REFERENCE_INITIALIZER),
                "passed" to shared,
                "returned" to shared,
                "from_a_helper" to UnsupportedReason.UnsupportedEntryPoint("shared"),
                "used_by_a_nested_class" to shared,
                "maybe_used" to shared,
                "in_a_local_variable" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_TEST_METHOD),
                "not_private" to shared,
                "not_private_layers" to shared,
                "unused" to null,
                "unused_layers" to null,
                "same_name" to null,
                "rule" to null,
                "used_rule" to null,
            ),
            discoveries.mapValues { (_, rule) -> rule.unsupportedReason() },
        )
        assertEquals(
            setOf("unused", "unused_layers", "same_name", "rule", "used_rule"),
            discoveries.filterValues { it.liveRule != null }.keys,
        )
    }

    /**
     * An annotation processor such as Lombok writes code that no reference in the file shows: `@Getter` gives a `private static`
     * field a getter that other classes can call. Only the annotations of ArchUnit and of `java.lang` are known to do nothing.
     * The same annotations change nothing for a field declared as `ArchRule`.
     */
    fun testAnArchitectureFieldWhoseAnnotationMayGenerateCodeIsNotEvaluated() {
        myFixture.addJavaFileAtPackagePath("Getter.java", "package lombok; public @interface Getter {}")
        myFixture.addJavaFileAtPackagePath("Data.java", "package lombok; public @interface Data {}")
        myFixture.addJavaFileAtPackagePath("ArchTag.java", "package com.tngtech.archunit.junit; public @interface ArchTag { String value(); }")
        myFixture.addJavaFileAtPackagePath("Marked.java", "package com.example; public @interface Marked {}")
        val layeredType = "com.tngtech.archunit.library.Architectures.LayeredArchitecture"
        val onionType = "com.tngtech.archunit.library.Architectures.OnionArchitecture"
        val onion = "$ONION.domainModels(\"..model..\").adapter(\"web\", \"..web..\").withOptionalLayers(true)"
        val file = rulesFile(
            """
                @ArchTest @lombok.Getter private static final $onionType getter = $onion;
                @lombok.Getter @ArchTest private static final $layeredType layered_getter = $TWO_LAYERS;
                @ArchTest @missing.Getter private static final $onionType unresolved = $onion;
                @ArchTest @Missing private static final $onionType unresolved_simple_name = $onion;
                @ArchTest @Marked private static final $onionType of_the_project = $onion;
                @ArchTest @Deprecated @lombok.Getter private static final $onionType second_annotation = $onion;

                @ArchTest private static final $onionType control = $onion;
                @com.tngtech.archunit.junit.ArchTest private static final $layeredType layered_control = $TWO_LAYERS;
                @ArchTest @com.tngtech.archunit.junit.ArchTag("onion") @Deprecated @SuppressWarnings("unused") private static final $onionType harmless = $onion;
                @ArchTest @lombok.Getter private static final ArchRule rule = $onion;
            """.trimIndent(),
            LAYERED_IMPORT,
            "@lombok.Data @Missing class Generated { @ArchTest private static final $onionType static_field = $onion; @ArchTest private final $onionType instance_field = $onion; }",
        )
        val discoveries = ArchRuleSourceFinder.findInFile(file).associate { it.ruleName to checkNotNull(ArchRuleParser.discover(it)) }

        val shared = UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.SHARED_ARCHITECTURE)
        assertEquals(
            mapOf(
                "getter" to shared,
                "layered_getter" to shared,
                "unresolved" to shared,
                "unresolved_simple_name" to shared,
                "of_the_project" to shared,
                "second_annotation" to shared,
                "control" to null,
                "layered_control" to null,
                "harmless" to null,
                "rule" to null,
                // Lombok writes an accessor for an annotation of the class only for an instance field, which is never evaluated.
                "static_field" to null,
                "instance_field" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.NOT_STATIC),
            ),
            discoveries.mapValues { (_, rule) -> rule.unsupportedReason() },
        )
        assertEquals(
            setOf("control", "layered_control", "harmless", "rule", "static_field"),
            discoveries.filterValues { it.liveRule != null }.keys,
        )
    }

    /** An unresolved `@ArchTest` marks a `private` architecture field as it marks an `ArchRule` field: it is known by its import. */
    fun testAnUnresolvedArchTestKeepsAnArchitectureFieldEvaluated() {
        val onionType = "com.tngtech.archunit.library.Architectures.OnionArchitecture"
        val file = rulesFile(
            """
                @ArchTest private static final $onionType typed = $ONION.domainModels("..model..");
                @ArchTest @lombok.Getter private static final $onionType getter = $ONION.domainModels("..model..");
                @ArchTest static final ArchRule rule = $ONION.domainModels("..model..");
            """.trimIndent(),
            LAYERED_IMPORT,
        )
        val archTest = checkNotNull(JavaPsiFacade.getInstance(project).findClass(ARCH_TEST_FQN, file.resolveScope))
        WriteCommandAction.runWriteCommandAction(project) { archTest.containingFile.delete() }
        assertNull(JavaPsiFacade.getInstance(project).findClass(ARCH_TEST_FQN, file.resolveScope))

        val scan = ArchRuleSourceFinder.scanFile(file)
        assertEquals(listOf("typed", "rule"), scan.sources.map { it.ruleName })
        assertTrue(scan.sources.all { it is ArchRuleSource })
        assertEquals(1, scan.unresolvedAnnotationMembers)
    }

    /** The members of a class that `ArchTests.in(...)` includes are read where they are declared, so the same fields are evaluated. */
    fun testAnIncludedArchitectureFieldFollowsTheSameRule() {
        myFixture.addFileToProject(
            "com/tngtech/archunit/junit/ArchTests.java",
            "package com.tngtech.archunit.junit; public final class ArchTests { public static ArchTests in(Class<?> definition) { return null; } }",
        )
        val type = "com.tngtech.archunit.library.Architectures.OnionArchitecture"
        myFixture.addFileToProject(
            "com/example/SharedRules.java",
            """
                package com.example;
                import com.tngtech.archunit.junit.ArchTest;
                class SharedRules {
                    @ArchTest static final $type reachable = $ONION.domainModels("..model..");
                    @ArchTest private static final $type unused = $ONION.domainModels("..model..");
                }
            """.trimIndent(),
        )
        rulesFile("@ArchTest static final com.tngtech.archunit.junit.ArchTests included = com.tngtech.archunit.junit.ArchTests.in(SharedRules.class);", "")

        val rules = project.service<ArchRuleProjectService>().discoveries().filter { it.id.declaringClass == "com.example.SharedRules" }

        assertEquals(
            mapOf("reachable" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.SHARED_ARCHITECTURE), "unused" to null),
            rules.associate { it.ruleName to it.unsupportedReason() },
        )
        assertEquals("The test class that includes them runs both", listOf(1, 1), rules.map { it.executionPaths.size })
    }

    private fun layerRule(initializer: String): LayerRule {
        val discovered = discover("rule" to initializer).second.getValue("rule")
        assertNull(initializer, discovered.unsupportedReason())
        val rule = discovered.liveRule as? LayerConventionRule ?: error("$initializer is no live layer rule: $discovered")
        assertEquals(rule.layerRule, discovered.descriptor.layerRule)
        return rule.layerRule
    }

    /** Each rule has its reason and no layer rule, and is not live. */
    private fun assertReasons(vararg shapes: Pair<String, Pair<String, UnsupportedReason>>) {
        val discoveries = discover(*shapes.map { (name, shape) -> name to shape.first }.toTypedArray()).second
        val mismatches = shapes.mapNotNull { (name, shape) ->
            val discovered = discoveries.getValue(name)
            val actual = discovered.unsupportedReason()
            val consistent = discovered.liveRule == null && discovered.descriptor.layerRule == null
            "$name: expected ${shape.second}, actual $actual (${discovered.descriptor.layerRule})".takeIf { actual != shape.second || !consistent }
        }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    private fun discover(vararg rules: Pair<String, String>): Pair<PsiFile, Map<String, DiscoveredArchRule>> = discover(
        rules.toList(),
        LAYERED_IMPORT,
        "static String name() { return \"Name\"; } static final com.tngtech.archunit.base.DescribedPredicate<com.tngtech.archunit.core.domain.JavaClass> PREDICATE = null;",
    )

    private fun discover(
        rules: List<Pair<String, String>>,
        imports: String,
        members: String,
    ): Pair<PsiFile, Map<String, DiscoveredArchRule>> {
        val file = rulesFile(rules.joinToString("\n") { (name, initializer) -> "@ArchTest static final ArchRule $name = $initializer;" } + "\n" + members, imports)
        val discoveries = ArchRuleSourceFinder.findInFile(file).associate { it.ruleName to ArchRuleParser.discover(it) }
        return file to rules.associate { (name, _) -> name to checkNotNull(discoveries[name]) { "$name was not discovered" } }
    }

    private fun rulesFile(
        members: String,
        imports: String,
        otherClass: String = "",
    ): PsiFile = myFixture.configureByText(
        "Rules.java",
        """
            package com.example;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            $imports
            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class Rules {
            $members
            }
            $otherClass
        """.trimIndent(),
    )

    private fun DiscoveredArchRule.unsupportedReason(): UnsupportedReason? = (descriptor.supportStatus as? SupportStatus.Unsupported)?.reason

    private fun argument(
        methodName: String,
        position: Int,
        kind: String,
        callIndex: Int,
    ): UnsupportedReason = UnsupportedReason.UnsupportedArgument(methodName, position, kind, callIndex)

    private fun call(
        methodName: String,
        callIndex: Int,
        kind: UnsupportedCallKind,
    ): UnsupportedReason = UnsupportedReason.UnsupportedCall(methodName, callIndex, kind)

    private fun notDefined(layer: String): String = "no layer named '$layer' is defined before this call"

    private companion object {
        const val LAYERED_IMPORT = "import static com.tngtech.archunit.library.Architectures.layeredArchitecture;"
        const val ALL = "layeredArchitecture().consideringAllDependencies()"
        const val ONION = "com.tngtech.archunit.library.Architectures.onionArchitecture()"
        const val TWO_LAYERS = "$ALL.layer(\"Web\").definedBy(\"..web..\").layer(\"Service\").definedBy(\"..service..\")"
        const val NO_CLASSES_RULE = "com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses().should().dependOnClassesThat().resideInAPackage(\"..web..\")"
        const val HELPER_CLASS = "public class Architectures { public static com.tngtech.archunit.library.Architectures.LayeredArchitecture.DependencySettings layeredArchitecture() " +
            "{ return com.tngtech.archunit.library.Architectures.layeredArchitecture(); } }"
        val WEB = LayerDefinition("Web", listOf("..web.."))
        val SERVICE = LayerDefinition("Service", listOf("..service.."))
    }
}
