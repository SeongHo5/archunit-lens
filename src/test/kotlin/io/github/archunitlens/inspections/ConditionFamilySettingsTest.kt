package io.github.archunitlens.inspections

import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.settings.ArchUnitLensSettingsState
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pins the family verdict of class rule conditions for every combination of the rule family settings: a condition tree
 * is enabled only while the family of each of its leaves is on, whether the leaves are joined by `andShould()` or
 * `orShould()`. It is a unit table because no live rule reaches the `orShould()` branch until `orShould()` of class
 * conventions is evaluated (#159); `RuleFamilySettingsInspectionTest` covers the live `andShould()` case.
 */
class ConditionFamilySettingsTest {
    @Test
    fun conditionTreeIsEnabledOnlyWhileTheFamilyOfEachLeafIsOn() {
        val leaves = mapOf(
            Family.CLASS_NAMING to ConditionExpr.HaveSimpleNameEndingWith("Port", required = true),
            Family.ANNOTATION to ConditionExpr.BeAnnotatedWith("com.example.Entity", required = false),
            Family.INTERFACE to ConditionExpr.BeInterfaces(required = true),
            Family.DEPENDENCY to ConditionExpr.AccessField("com.example.Util", "state"),
        )
        val trees = leaves.entries.flatMap { (leftFamily, left) ->
            leaves.entries.filter { it.key != leftFamily }.flatMap { (rightFamily, right) ->
                listOf(
                    "and" to ConditionExpr.And(left, right),
                    "or" to ConditionExpr.Or(left, right),
                ).map { (operator, tree) -> Triple("$leftFamily $operator $rightFamily", setOf(leftFamily, rightFamily), tree) }
            }
        } + leaves.map { (family, leaf) -> Triple(family.name, setOf(family), leaf) }

        Family.entries.toSet().subsets().forEach { off ->
            val state = ArchUnitLensSettingsState().also { state -> off.forEach { it.disable(state) } }
            trees.forEach { (name, families, tree) ->
                assertEquals("$name with $off off", (families intersect off).isEmpty(), tree.isEnabledBy(state))
            }
        }
    }

    private fun <T> Set<T>.subsets(): List<Set<T>> = fold(listOf(emptySet())) { subsets, element -> subsets + subsets.map { it + element } }

    private enum class Family(val disable: (ArchUnitLensSettingsState) -> Unit) {
        CLASS_NAMING({ it.classNamingRulesEnabled = false }),
        ANNOTATION({ it.annotationRulesEnabled = false }),
        INTERFACE({ it.interfaceRulesEnabled = false }),
        DEPENDENCY({ it.dependencyRulesEnabled = false }),
    }
}
