package io.github.archunitlens.rules.evaluator

import io.github.archunitlens.rules.DependencyEnd
import io.github.archunitlens.rules.IgnoredLayerDependency
import io.github.archunitlens.rules.LayerConstraint
import io.github.archunitlens.rules.LayerDefinition
import io.github.archunitlens.rules.LayerDependencyScope
import io.github.archunitlens.rules.LayerRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The verdict of a layer rule on a dependency between two packages (#168), and which packages it concerns at all. The
 * `layerRule/scopes` scenario of the ArchUnit oracle compares the same verdicts with ArchUnit's.
 */
class LayerRuleEvaluatorTest {
    private val webIsNotAccessed = LayerConstraint("Web", DependencyEnd.ORIGIN)
    private val dataIsAccessedByService = LayerConstraint("Data", DependencyEnd.ORIGIN, listOf("Service"))
    private val dataAccessesNothing = LayerConstraint("Data", DependencyEnd.TARGET)
    private val webAccessesService = LayerConstraint("Web", DependencyEnd.TARGET, listOf("Service"))

    /** Each constraint with an allowed and a forbidden end, and the own layer, in the order of the rule. */
    @Test
    fun aDependencyViolatesTheConstraintsWhoseOtherEndIsNotAllowed() {
        val rule = rule(LayerDependencyScope.InLayers)

        assertEquals(listOf(dataIsAccessedByService, webAccessesService), rule.violations("com.web", "com.data"))
        assertEquals(emptyList<LayerConstraint>(), rule.violations("com.web", "com.service"))
        assertEquals(emptyList<LayerConstraint>(), rule.violations("com.service", "com.data"))
        assertEquals(listOf(webIsNotAccessed), rule.violations("com.service", "com.web"))
        assertEquals(listOf(webIsNotAccessed, dataAccessesNothing), rule.violations("com.data", "com.web"))
        listOf("com.web", "com.service", "com.data").forEach { assertEquals(emptyList<LayerConstraint>(), rule.violations(it, it)) }
    }

    /** A class of no layer is an end of a considered dependency only when the scope says so, on either side. */
    @Test
    fun theScopeDecidesAboutClassesInNoLayer() {
        val intoWeb = mapOf(
            LayerDependencyScope.InLayers to emptyList(),
            LayerDependencyScope.All to listOf(webIsNotAccessed),
            LayerDependencyScope.InAnyPackage(listOf("com..")) to listOf(webIsNotAccessed),
            LayerDependencyScope.InAnyPackage(listOf("com.web..")) to emptyList(),
        )
        assertEquals(intoWeb, intoWeb.mapValues { (scope, _) -> rule(scope).violations("com.util", "com.web") })

        val toJdk = mapOf(
            LayerDependencyScope.InLayers to emptyList(),
            LayerDependencyScope.All to listOf(dataAccessesNothing),
            LayerDependencyScope.InAnyPackage(listOf("com..")) to emptyList(),
            LayerDependencyScope.InAnyPackage(listOf("com..", "java..")) to listOf(dataAccessesNothing),
        )
        assertEquals(toJdk, toJdk.mapValues { (scope, _) -> rule(scope).violations("com.data", "java.util") })
        // The origin must be considered as well, also one in a layer.
        assertEquals(emptyList<LayerConstraint>(), rule(LayerDependencyScope.InAnyPackage(listOf("com.web.."))).violations("com.data", "com.web"))
    }

    /** A package without a constraint needs no look at its dependencies; that is never so where one can be violated. */
    @Test
    fun constraintsOnAPackageAreThoseThatItsDependenciesCanViolate() {
        val inLayers = rule(LayerDependencyScope.InLayers)
        assertEquals(listOf(webIsNotAccessed, dataAccessesNothing), inLayers.constraintsOn("com.data"))
        assertEquals(listOf(webIsNotAccessed), inLayers.constraintsOn("com.service"))
        assertEquals(emptyList<LayerConstraint>(), inLayers.constraintsOn("com.util"))
        assertEquals(listOf(webIsNotAccessed, dataIsAccessedByService), rule(LayerDependencyScope.All).constraintsOn("com.util"))
        assertEquals(emptyList<LayerConstraint>(), rule(LayerDependencyScope.All, listOf(dataAccessesNothing)).constraintsOn("com.util"))
        assertEquals(emptyList<LayerConstraint>(), rule(LayerDependencyScope.InAnyPackage(listOf("com.web.."))).constraintsOn("com.data"))

        val packages = listOf("com.web", "com.service", "com.data", "com.util", "java.util")
        listOf(LayerDependencyScope.InLayers, LayerDependencyScope.All, LayerDependencyScope.InAnyPackage(listOf("com.."))).map(::rule).forEach { rule ->
            packages.forEach { origin ->
                val violated = packages.flatMapTo(HashSet()) { rule.violations(origin, it) }
                assertTrue("$rule from $origin", rule.constraintsOn(origin).containsAll(violated))
            }
        }
    }

    /** Two layers may hold the same package; each is a layer of the class, and one that is allowed is enough. */
    @Test
    fun aClassIsInEveryLayerThatMatchesItsPackage() {
        val rule = LayerRule(
            LayerDependencyScope.InLayers,
            listOf(LayerDefinition("Core", listOf("..core..")), LayerDefinition("Api", listOf("..api..")), LayerDefinition("Web", listOf("..web.."))),
            listOf(LayerConstraint("Web", DependencyEnd.TARGET, listOf("Api")), LayerConstraint("Core", DependencyEnd.ORIGIN)),
        )
        assertEquals(LayerPlace(setOf("Core", "Api"), isConsidered = true), LayerRuleEvaluator.placeOf(rule, "com.core.api"))
        assertEquals(LayerPlace(emptySet(), isConsidered = false), LayerRuleEvaluator.placeOf(rule, "com.other"))
        assertEquals(listOf(rule.constraints[1]), rule.violations("com.web", "com.core.api"))
        assertEquals(rule.constraints, rule.violations("com.web", "com.core"))
        assertEquals(emptyList<LayerConstraint>(), rule.violations("com.core.api", "com.core"))
    }

    /** What decides whether the blind spots of the JDK classes that only javac names belong to a rule. */
    @Test
    fun aRuleMayForbidTheTargetsThatItConsidersAndNoConstraintAllows() {
        assertFalse(LayerRuleEvaluator.mayForbidTargetsIn(rule(LayerDependencyScope.InLayers), "java.lang"))
        assertTrue(LayerRuleEvaluator.mayForbidTargetsIn(rule(LayerDependencyScope.All), "java.lang"))
        assertFalse(LayerRuleEvaluator.mayForbidTargetsIn(rule(LayerDependencyScope.InAnyPackage(listOf("com.."))), "java.lang"))
        assertFalse(LayerRuleEvaluator.mayForbidTargetsIn(rule(LayerDependencyScope.All, listOf(webIsNotAccessed)), "java.lang"))
        val jdk = LayerDefinition("Jdk", listOf("java.."))
        val allowed = rule(LayerDependencyScope.All, listOf(LayerConstraint("Data", DependencyEnd.TARGET, listOf("Jdk"))))
        assertFalse(LayerRuleEvaluator.mayForbidTargetsIn(allowed.copy(layers = allowed.layers + jdk), "java.lang"))
    }

    /** Both names of one ignored dependency must match; a name with a number that javac assigns leaves the pair open. */
    @Test
    fun anIgnoredDependencyNamesBothClasses() {
        val rule = rule(LayerDependencyScope.All).copy(
            ignoredDependencies = listOf(IgnoredLayerDependency("com.web.A", "com.data.B"), IgnoredLayerDependency("com.web.A$1", "com.data.C")),
        )
        fun isIgnored(origin: BinaryNameShape?, target: BinaryNameShape?) = LayerRuleEvaluator.isIgnored(rule, origin, target)
        val anonymous = BinaryNameShape(listOf("com.web.A$", ""))

        assertEquals(true, isIgnored(named("com.web.A"), named("com.data.B")))
        assertEquals(false, isIgnored(named("com.web.A"), named("com.data.C")))
        assertEquals(false, isIgnored(named("com.data.B"), named("com.web.A")))
        assertEquals(null, isIgnored(anonymous, named("com.data.C")))
        assertEquals(false, isIgnored(anonymous, named("com.data.B")))
        assertEquals(null, isIgnored(named("com.web.A"), null))
        assertEquals(false, isIgnored(named("com.web.Other"), null))
        assertEquals(false, LayerRuleEvaluator.isIgnored(rule.copy(ignoredDependencies = emptyList()), null, null))
    }

    private fun rule(
        scope: LayerDependencyScope,
        constraints: List<LayerConstraint> = listOf(webIsNotAccessed, dataIsAccessedByService, dataAccessesNothing, webAccessesService),
    ) = LayerRule(
        scope,
        listOf(LayerDefinition("Web", listOf("..web..")), LayerDefinition("Service", listOf("..service..")), LayerDefinition("Data", listOf("..data.."))),
        constraints,
    )

    private fun LayerRule.violations(origin: String, target: String): List<LayerConstraint> = LayerRuleEvaluator.violatedConstraints(
        this,
        LayerRuleEvaluator.placeOf(this, origin),
        LayerRuleEvaluator.placeOf(this, target),
    )

    private fun LayerRule.constraintsOn(origin: String): List<LayerConstraint> = LayerRuleEvaluator.constraintsOn(this, LayerRuleEvaluator.placeOf(this, origin))

    private fun named(name: String) = BinaryNameShape(listOf(name))
}
