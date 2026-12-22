package io.github.archunitlens.rules

import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.testing.ArchUnitReferenceDsl
import io.github.archunitlens.testing.RealJdkAndArchUnitProjectDescriptor

/**
 * Checks [LAYER_CHAIN_METHODS] against the `Architectures` class of the ArchUnit reference version: every row is a method
 * of its type with the parameters of its argument kind and its return type, and every other public method or overload of
 * those types is listed in [NOT_READ], so a method that ArchUnit adds or that a row leaves out does not go unnoticed.
 */
class LayerRuleSpecReferenceTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkAndArchUnitProjectDescriptor

    fun testEveryRowAndEveryMethodWithoutARowMatchesTheReference() {
        assertEquals(emptyList<String>(), differences(LAYER_CHAIN_METHODS, NOT_READ))
    }

    fun testReportsARowThatDiffersFromTheReferenceAndAMethodThatNoRowReads() {
        val architecture = LayerChainType.LAYERED_ARCHITECTURE
        val rows = LAYER_CHAIN_METHODS.filterNot { it.on == architecture && it.name in setOf("optionalLayer", "whereLayer", "withOptionalLayers") } +
            LayerChainMethod(architecture, "whereLayer", LayerArguments.DefinedLayer, architecture) {} +
            LayerChainMethod(architecture, "withOptionalLayers", LayerArguments.None, architecture) {} +
            LayerChainMethod(architecture, "definedBy", LayerArguments.PackageIdentifiers, architecture) {}
        assertEquals(
            listOf(
                "LAYERED_ARCHITECTURE.definedBy[java.lang.String...]: ArchUnit does not declare it",
                "LAYERED_ARCHITECTURE.optionalLayer[java.lang.String]: neither read nor listed as not read",
                "LAYERED_ARCHITECTURE.whereLayer[java.lang.String]: returns LAYER_DEPENDENCY_SPECIFICATION, not LAYERED_ARCHITECTURE",
                "LAYERED_ARCHITECTURE.withOptionalLayers[]: ArchUnit does not declare it",
                "LAYERED_ARCHITECTURE.withOptionalLayers[boolean]: neither read nor listed as not read",
            ),
            differences(rows, NOT_READ),
        )
        assertEquals(
            listOf("LAYER_DEFINITION.definedBy[java.lang.Integer]: ArchUnit does not declare it"),
            differences(LAYER_CHAIN_METHODS, NOT_READ + "LAYER_DEFINITION.definedBy[java.lang.Integer]"),
        )
    }

    /** How [rows] and [notRead] differ from the public methods that the reference declares, one sorted line per difference. */
    private fun differences(
        rows: List<LayerChainMethod<*>>,
        notRead: Set<String>,
    ): List<String> {
        val reference = ArchUnitReferenceDsl(project)
        val declared = LayerChainType.entries.flatMap { type ->
            reference.declaredMethods(type.qualifiedName).map { "$type.${it.name}${it.parameterTypes}" to it.returnType }
        }.toMap()
        val read = rows.flatMap { row -> parameterTypes(row).map { "${row.on}.${row.name}$it" to row.returns } }.toMap()
        val differences = mutableListOf<String>()
        (declared.keys - read.keys - notRead).mapTo(differences) { "$it: neither read nor listed as not read" }
        ((read.keys + notRead) - declared.keys).mapTo(differences) { "$it: ArchUnit does not declare it" }
        read.filterKeys { it in declared }.forEach { (method, returns) ->
            val returned = LayerChainType.entries.singleOrNull { it.qualifiedName == declared[method] }
            if (returned != returns) differences += "$method: returns $returned, not $returns"
        }
        return differences.sorted()
    }

    /** The parameter types of each overload that [row] reads. */
    private fun parameterTypes(row: LayerChainMethod<*>): List<List<String>> = when (row.arguments) {
        LayerArguments.None -> listOf(emptyList())
        LayerArguments.NewLayer, LayerArguments.DefinedLayer -> listOf(listOf(STRING))
        LayerArguments.DefinedLayers -> listOf(listOf("$STRING..."))
        // The scope method takes its first package identifier apart, so that a call without one does not compile.
        LayerArguments.PackageIdentifiers -> listOf(if (row.on == LayerChainType.DEPENDENCY_SETTINGS) listOf(STRING, "$STRING...") else listOf("$STRING..."))
        LayerArguments.PartIdentifiers -> listOf(listOf("$STRING..."))
        LayerArguments.NamedPart -> listOf(listOf(STRING, "$STRING..."))
        LayerArguments.Flag -> listOf(listOf("boolean"))
        LayerArguments.OriginAndTarget -> listOf(listOf("java.lang.Class", "java.lang.Class"), listOf(STRING, STRING))
    }

    private companion object {
        const val STRING = "java.lang.String"
        const val PREDICATE = "com.tngtech.archunit.base.DescribedPredicate"

        /** The public methods without a row: predicates, the containment check, the rule modifiers, and what is no part of a chain. */
        val NOT_READ = setOf(
            "LAYER_DEFINITION.definedBy[$PREDICATE]",
            "LAYER_DEFINITION.toString[]",
            "LAYER_DEPENDENCY_SPECIFICATION.toString[]",
            "LAYERED_ARCHITECTURE.ignoreDependency[$PREDICATE, $PREDICATE]",
            "LAYERED_ARCHITECTURE.ensureAllClassesAreContainedInArchitecture[]",
            "LAYERED_ARCHITECTURE.ensureAllClassesAreContainedInArchitectureIgnoring[$STRING...]",
            "LAYERED_ARCHITECTURE.ensureAllClassesAreContainedInArchitectureIgnoring[$PREDICATE]",
            "LAYERED_ARCHITECTURE.as[$STRING]",
            "LAYERED_ARCHITECTURE.because[$STRING]",
            "LAYERED_ARCHITECTURE.allowEmptyShould[boolean]",
            "LAYERED_ARCHITECTURE.check[com.tngtech.archunit.core.domain.JavaClasses]",
            "LAYERED_ARCHITECTURE.evaluate[com.tngtech.archunit.core.domain.JavaClasses]",
            "LAYERED_ARCHITECTURE.getDescription[]",
            "LAYERED_ARCHITECTURE.toString[]",
            "ONION_ARCHITECTURE.domainModels[$PREDICATE]",
            "ONION_ARCHITECTURE.domainServices[$PREDICATE]",
            "ONION_ARCHITECTURE.applicationServices[$PREDICATE]",
            "ONION_ARCHITECTURE.adapter[$STRING, $PREDICATE]",
            "ONION_ARCHITECTURE.ignoreDependency[$PREDICATE, $PREDICATE]",
            "ONION_ARCHITECTURE.ensureAllClassesAreContainedInArchitecture[]",
            "ONION_ARCHITECTURE.ensureAllClassesAreContainedInArchitectureIgnoring[$STRING...]",
            "ONION_ARCHITECTURE.ensureAllClassesAreContainedInArchitectureIgnoring[$PREDICATE]",
            "ONION_ARCHITECTURE.as[$STRING]",
            "ONION_ARCHITECTURE.because[$STRING]",
            "ONION_ARCHITECTURE.allowEmptyShould[boolean]",
            "ONION_ARCHITECTURE.check[com.tngtech.archunit.core.domain.JavaClasses]",
            "ONION_ARCHITECTURE.evaluate[com.tngtech.archunit.core.domain.JavaClasses]",
            "ONION_ARCHITECTURE.getDescription[]",
            "ONION_ARCHITECTURE.toString[]",
        )
    }
}
