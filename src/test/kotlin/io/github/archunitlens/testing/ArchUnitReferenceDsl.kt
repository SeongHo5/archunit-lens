package io.github.archunitlens.testing

import com.intellij.openapi.project.Project
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiType
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.TypeConversionUtil

/**
 * Reads the DSL vocabulary of the ArchUnit reference version as compiled PSI from the JAR that the `test` task attaches
 * (see `RealJdkAndArchUnitProjectDescriptor`). Methods include inherited ones, as a user's chain sees them.
 */
class ArchUnitReferenceDsl(private val project: Project) {
    /** Method names of the interfaces of `com.tngtech.archunit.lang.syntax.elements` named by [simpleNames]. */
    fun methodNames(vararg simpleNames: String): Set<String> = simpleNames.flatMap { simpleName ->
        namesOf(referenceClass("$ELEMENTS_PACKAGE.$simpleName"))
    }.toSet()

    /** Public static methods of `ArchRuleDefinition`, the entry points of a rule chain. */
    fun entryPointNames(): Set<String> = entryPoints().keys

    /** The public static methods of `ArchRuleDefinition`, the entry points of a rule chain, by name. */
    fun entryPoints(): Map<String, EntryPointSignature> = signaturesOf(ARCH_RULE_DEFINITION, static = true)

    /** The public instance methods of `ArchRuleDefinition.Creator`, which `priority(...)` returns, by name. */
    fun creatorEntryPoints(): Map<String, EntryPointSignature> = signaturesOf("$ARCH_RULE_DEFINITION.Creator", static = false)

    private fun signaturesOf(
        qualifiedName: String,
        static: Boolean,
    ): Map<String, EntryPointSignature> = referenceClass(qualifiedName)
        .methods
        .filter { it.hasModifierProperty(PsiModifier.STATIC) == static && it.hasModifierProperty(PsiModifier.PUBLIC) && !it.isConstructor }
        .groupBy { it.name }
        .mapValues { (name, overloads) ->
            val returnTypes = overloads.map { checkNotNull(returnedClass(it.returnType)?.name) { "$name returns no class" } }.toSet()
            EntryPointSignature(
                returnType = returnTypes.single(),
                parameterTypes = overloads.map { method ->
                    method.parameterList.parameters.map { TypeConversionUtil.erasure(it.type).canonicalText }
                }.toSet(),
            )
        }

    /**
     * The methods of one name of an entry point class: the simple name of the class that they return, such as
     * `GivenClasses`, and the qualified names of the erased parameter types of each overload.
     */
    data class EntryPointSignature(
        val returnType: String,
        val parameterTypes: Set<List<String>>,
    )

    /**
     * The simple names of the types that `that()` and `should()` return after the entry point [entryPoint], such as
     * `CodeUnitsThat` and `CodeUnitsShould` for `constructors()`, which inherits both methods from `GivenCodeUnits`.
     */
    fun subjectTypes(entryPoint: String): Pair<String, String> {
        val entryMethod = referenceClass(ARCH_RULE_DEFINITION).findMethodsByName(entryPoint, false).single { it.parameterList.parametersCount == 0 }
        val given = checkNotNull(returnedClass(entryMethod.returnType)) { "$entryPoint() returns no class" }
        return returnedTypeName(given, "that") to returnedTypeName(given, "should")
    }

    /** The return type of the no-argument [methodName] of [owner] that overrides every other one [owner] inherits. */
    private fun returnedTypeName(owner: PsiClass, methodName: String): String {
        val candidates = owner.findMethodsByName(methodName, true).filter { it.parameterList.parametersCount == 0 }
        val mostDerived = candidates.single { candidate ->
            candidates.all { other -> other === candidate || candidate.containingClass!!.isInheritor(other.containingClass!!, true) }
        }
        return checkNotNull(returnedClass(mostDerived.returnType)?.name) { "${owner.name}.$methodName() returns no class" }
    }

    private fun returnedClass(type: PsiType?): PsiClass? = (type as? PsiClassType)?.resolve()

    /**
     * Every method name that can appear in a rule chain: the entry points, all types of the `syntax.elements` package,
     * and the rule, condition and predicate types that chains end in, combine with, or take as arguments.
     */
    fun allChainMethodNames(): Set<String> {
        val elementsPackage = checkNotNull(JavaPsiFacade.getInstance(project).findPackage(ELEMENTS_PACKAGE)) {
            "$ELEMENTS_PACKAGE is not in the attached ArchUnit JAR"
        }
        val elements = elementsPackage.getClasses(GlobalSearchScope.allScope(project)).flatMap { namesOf(it) }
        val others = CHAIN_TYPES.flatMap { namesOf(referenceClass(it)) }
        return (elements + others).toSet() + entryPointNames()
    }

    private fun namesOf(psiClass: PsiClass): List<String> = psiClass.allMethods
        .filter { it.containingClass?.qualifiedName != "java.lang.Object" }
        .map { it.name }

    private fun referenceClass(qualifiedName: String): PsiClass = checkNotNull(
        JavaPsiFacade.getInstance(project).findClass(qualifiedName, GlobalSearchScope.allScope(project)),
    ) { "$qualifiedName is not in the attached ArchUnit JAR" }

    private companion object {
        const val ELEMENTS_PACKAGE = "com.tngtech.archunit.lang.syntax.elements"
        const val ARCH_RULE_DEFINITION = "com.tngtech.archunit.lang.syntax.ArchRuleDefinition"
        val CHAIN_TYPES = listOf(
            "com.tngtech.archunit.lang.ArchRule",
            "com.tngtech.archunit.base.DescribedPredicate",
            "com.tngtech.archunit.lang.ArchCondition",
            "com.tngtech.archunit.lang.conditions.ArchConditions",
            "com.tngtech.archunit.lang.conditions.ArchPredicates",
            "com.tngtech.archunit.core.domain.JavaClass.Predicates",
            "com.tngtech.archunit.core.domain.JavaAccess.Predicates",
            "com.tngtech.archunit.core.domain.JavaCall.Predicates",
            "com.tngtech.archunit.core.domain.JavaCodeUnit.Predicates",
            "com.tngtech.archunit.core.domain.properties.HasName.Predicates",
            "com.tngtech.archunit.core.domain.properties.HasOwner.Predicates",
            "com.tngtech.archunit.core.domain.properties.HasParameterTypes.Predicates",
            "com.tngtech.archunit.library.dependencies.SlicesRuleDefinition",
        )
    }
}
