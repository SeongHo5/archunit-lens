package io.github.archunitlens.rules

import io.github.archunitlens.rules.UnsupportedCallKind.MISPLACED_RULE_MODIFIER
import io.github.archunitlens.rules.UnsupportedCallKind.UNKNOWN_METHOD
import io.github.archunitlens.rules.UnsupportedCallKind.UNSUPPORTED_AT_POSITION
import io.github.archunitlens.rules.UnsupportedCallKind.UNSUPPORTED_METHOD

/**
 * What the parser reads from an `onionArchitecture()` chain, as the layers that ArchUnit builds from its parts, and the call
 * that each other chain names as the reason why it is metadata-only.
 */
class OnionRuleParserTest : LayerRuleParserTestCase() {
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
}
