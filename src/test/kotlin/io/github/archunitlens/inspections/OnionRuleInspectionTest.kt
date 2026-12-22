package io.github.archunitlens.inspections

import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.testing.testData

/**
 * An `onionArchitecture()` rule warns as the layer rule that ArchUnit builds from its parts. The verdicts per class are
 * compared with real ArchUnit in the `onionRule` oracle scenarios; these tests pin where a warning is, what it says, and
 * which verdicts are withheld.
 */
class OnionRuleInspectionTest : LayerRuleInspectionTestCase() {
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
        myFixture.addFileToProject("src/test/java/com/example/rules/SharedRules.java", testData("javaSources/onionRules/SharedRules.java"))
        configure("model", "class Order { com.example.web.Page page; }")

        assertEquals(listOf("own_chain" to "Page", "unused" to "Page"), warningsByRule())
    }

    /**
     * Lombok gives `exposed` a getter, through which any class can relax the rule. Nothing in the rule file shows that, so a
     * warning would be a false positive. The same field without the annotation warns.
     */
    fun testAnOnionArchitectureWithAGeneratedGetterDoesNotWarn() {
        myFixture.addFileToProject("lombok/Getter.java", "package lombok; public @interface Getter {}")
        myFixture.addFileToProject("src/test/java/com/example/rules/ExposedRules.java", testData("javaSources/onionRules/ExposedRules.java"))
        configure("model", "class Order { com.example.web.Page page; }")

        assertEquals(listOf("hidden" to "Page"), warningsByRule())
    }

    /** An onion rule with the domain model `..data..`, the domain services `..service..`, and the calls [calls]. */
    private fun onion(calls: String): String = "onionArchitecture().domainModels(\"..data..\").domainServices(\"..service..\")$calls"
}
