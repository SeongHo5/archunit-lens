package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiClass
import io.github.archunitlens.rules.ClassModifier
import io.github.archunitlens.rules.ClassPosition
import io.github.archunitlens.rules.ClassVisibility
import io.github.archunitlens.rules.PredicateExpr

/**
 * The class facts of an array type, which ArchUnit 1.4.1 does not import from a class file but stubs
 * (`ImportedClasses.stubClassOf`): it is named by its descriptor (`[Lpkg.Outer$Inner;`, `[I`), has the simple name that
 * ArchUnit cuts from its type name (`Inner[]`, `int[]`), takes the visibility of its element class, `public` for a
 * primitive one, and is `abstract` and `final`. It is top-level, has no supertype, interface, or annotation, and is of
 * no class kind, so it is assignable to no class that a rule names.
 */
internal object ArrayTypeFacts {
    private val PRIMITIVE_DESCRIPTORS = mapOf(
        "boolean" to "Z",
        "byte" to "B",
        "char" to "C",
        "short" to "S",
        "int" to "I",
        "long" to "J",
        "float" to "F",
        "double" to "D",
    )

    /**
     * Whether [predicate] selects the array type [typeName], its element name followed by `[]` per dimension
     * (`pkg.Outer$Inner[]`, `int[][]`), in [packageName]. [elementVisibility] gives the visibility of a class element,
     * `null` when its class does not decide it; it is read only by a leaf on the visibility.
     */
    fun matches(
        typeName: String,
        packageName: String,
        predicate: PredicateExpr,
        elementVisibility: () -> ClassVisibility?,
    ): Boolean? {
        val visibility by lazy(LazyThreadSafetyMode.NONE) {
            if (elementName(typeName) in PRIMITIVE_DESCRIPTORS) ClassVisibility.PUBLIC else elementVisibility()
        }
        return value(typeName, packageName, predicate) { visibility }
    }

    /** The element name of the array type [typeName]: a JVM binary name or a primitive keyword. */
    fun elementName(typeName: String): String = typeName.substringBefore("[]")

    /** The visibility of [aClass] as ArchUnit reads it, or `null` when the class does not decide it. */
    fun visibilityOf(aClass: PsiClass): ClassVisibility? {
        if (ClassFactSource.of(aClass) == ClassFactSource.FOREIGN) return null
        var visibility: ClassVisibility? = null
        for (candidate in ClassVisibility.entries) {
            when (ClassDeclarationFacts.hasVisibility(aClass, candidate)) {
                true -> visibility = candidate
                false -> Unit
                null -> return null
            }
        }
        return visibility
    }

    private fun value(
        typeName: String,
        packageName: String,
        predicate: PredicateExpr,
        visibility: () -> ClassVisibility?,
    ): Boolean? = when (predicate) {
        PredicateExpr.All -> true
        is PredicateExpr.Leaf -> null
        is PredicateExpr.AreAnnotatedWith -> false
        is PredicateExpr.AreNotAnnotatedWith -> true
        is PredicateExpr.AreMetaAnnotatedWith -> !predicate.expected
        is PredicateExpr.AreAssignableTo -> !predicate.expected
        is PredicateExpr.AreAssignableFrom -> !predicate.expected
        is PredicateExpr.Implement -> !predicate.expected
        is PredicateExpr.AreAnnotations -> !predicate.expected
        is PredicateExpr.AreInterfaces -> !predicate.expected
        is PredicateExpr.AreEnums -> !predicate.expected
        is PredicateExpr.AreRecords -> !predicate.expected
        is PredicateExpr.ResideInPackages -> predicate.compiledPatterns.any { it.matches(packageName) }
        is PredicateExpr.ResideOutsideOfPackages -> predicate.compiledPatterns.none { it.matches(packageName) }
        is PredicateExpr.HaveSimpleNameEndingWith -> simpleName(typeName).endsWith(predicate.suffix)
        is PredicateExpr.HaveSimpleNameNotEndingWith -> !simpleName(typeName).endsWith(predicate.suffix)
        is PredicateExpr.HaveSimpleName -> (simpleName(typeName) == predicate.name) == predicate.expected
        is PredicateExpr.HaveSimpleNameStartingWith -> simpleName(typeName).startsWith(predicate.prefix) == predicate.expected
        is PredicateExpr.HaveSimpleNameContaining -> simpleName(typeName).contains(predicate.infix) == predicate.expected
        is PredicateExpr.HaveFullyQualifiedName -> (descriptorName(typeName) == predicate.name) == predicate.expected
        is PredicateExpr.HaveNameMatching -> predicate.compiledPattern.matches(descriptorName(typeName)) == predicate.expected
        is PredicateExpr.HavePosition -> (predicate.position == ClassPosition.TOP_LEVEL) == predicate.expected
        is PredicateExpr.HaveVisibility -> visibility()?.let { (it == predicate.visibility) == predicate.expected }
        is PredicateExpr.HaveModifier -> modifier(predicate.modifier, visibility)?.let { it == predicate.expected }
        is PredicateExpr.And -> {
            val left = value(typeName, packageName, predicate.left, visibility) ?: return null
            val right = value(typeName, packageName, predicate.right, visibility) ?: return null
            left && right
        }
        is PredicateExpr.Or -> {
            val left = value(typeName, packageName, predicate.left, visibility) ?: return null
            val right = value(typeName, packageName, predicate.right, visibility) ?: return null
            left || right
        }
    }

    private fun modifier(
        modifier: ClassModifier,
        visibility: () -> ClassVisibility?,
    ): Boolean? = when (modifier) {
        ClassModifier.ABSTRACT, ClassModifier.FINAL -> true
        ClassModifier.STATIC, ClassModifier.SYNTHETIC -> false
        ClassModifier.PUBLIC -> visibility()?.let { it == ClassVisibility.PUBLIC }
        ClassModifier.PROTECTED -> visibility()?.let { it == ClassVisibility.PROTECTED }
        ClassModifier.PRIVATE -> visibility()?.let { it == ClassVisibility.PRIVATE }
    }

    /** ArchUnit's `Formatters.ensureSimpleName` of the type name: after the last `.` and `$`, from an identifier start. */
    private fun simpleName(typeName: String): String {
        val candidate = typeName.substringAfterLast('.').substringAfterLast('$')
        val start = candidate.indexOfFirst(Character::isJavaIdentifierStart)
        return if (start < 0) "" else candidate.substring(start)
    }

    /** The name of the array class, as `Class.getName()` gives it with `.` separators: `[Lpkg.Outer$Inner;`, `[[I`. */
    private fun descriptorName(typeName: String): String {
        val element = elementName(typeName)
        val dimensions = (typeName.length - element.length) / 2
        return "[".repeat(dimensions) + (PRIMITIVE_DESCRIPTORS[element] ?: "L$element;")
    }
}
