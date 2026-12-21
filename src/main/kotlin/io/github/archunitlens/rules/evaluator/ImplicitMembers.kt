package io.github.archunitlens.rules.evaluator

import com.intellij.psi.CommonClassNames
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiEnumConstantInitializer
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiType
import com.intellij.psi.PsiTypes
import com.intellij.psi.impl.light.LightMethodBuilder
import com.intellij.psi.impl.light.LightRecordCanonicalConstructor
import com.intellij.psi.impl.light.LightRecordField
import com.intellij.psi.impl.light.LightRecordMethod
import com.intellij.psi.util.PsiUtil

/**
 * A member that the Java Language Specification mandates without a source declaration, as javac writes it into
 * the class file, or the static initializer of a class with `static` blocks. [member] is light PSI that carries the
 * mandated name, modifiers, and types, so member rules evaluate it like a declared member; [anchor] is the source
 * element a warning is reported on, and [signature] names the member in that warning.
 *
 * [signature] and the parameters of [member] are the source-level form (`InnerOne()`, `Kind()`). They omit the
 * parameters javac adds to the JVM descriptor, such as the outer instance of an inner class constructor
 * (`<init>(WithLambda)`) or the name and ordinal of an enum constructor (`<init>(String, int)`).
 */
internal data class ImplicitMember(
    val member: PsiMember,
    val anchor: PsiElement,
    val signature: String,
)

/**
 * Synthesizes the mandated members and the static initializer of one class:
 * - the default constructor of a named ordinary class, local ones included, with the access of the class (JLS 8.8.9),
 *   except a `private` one inside a local or anonymous class: when a nest mate calls it, javac below bytecode target
 *   11 drops `private`, and the target is not known (#325);
 * - the constructor of an anonymous class (JLS 15.9.5.1), which javac generates without an access modifier. The
 *   class body of an enum constant gets none: javac makes its constructor private for bytecode target 11 and later
 *   but package-private below, and the target is not known (#325);
 * - the private constructor, `values()`, and `valueOf(String)` of an enum (JLS 8.9.2, 8.9.3);
 * - the canonical constructor with the access of the record, the accessors, the `private final` component
 *   fields, and `public final` `equals(Object)`, `hashCode()`, and `toString()` of a record (JLS 8.10.3, 8.10.4);
 * - the static initializer `<clinit>()` of a class with `static` blocks, one however many blocks it has, which is
 *   `static` without an access modifier. ArchUnit counts it as a code unit only. javac also writes one for a `static`
 *   field whose initializer is no constant, for an enum, and for an `assert` statement; those have no source element
 *   of their own and are not synthesized (#159).
 *
 * An explicit declaration replaces its mandated member. Compiler-synthesized members (`$values()`, `$VALUES`,
 * `this$0`, bridge methods, lambda methods, accessors for nest members) depend on the javac implementation and are not
 * synthesized. The parameters of a local or anonymous class constructor (captured variables, the outer instance,
 * the arguments of the superclass constructor) depend on javac as well and are left out.
 */
internal object ImplicitMembers {
    fun of(aClass: PsiClass): List<ImplicitMember> = when {
        aClass is PsiAnonymousClass -> listOfNotNull(anonymousConstructor(aClass), staticInitializer(aClass))
        aClass.name == null || aClass.nameIdentifier == null -> emptyList()
        aClass.isRecord -> recordMembers(aClass) + listOfNotNull(staticInitializer(aClass))
        aClass.isEnum -> enumMembers(aClass) + listOfNotNull(staticInitializer(aClass))
        aClass.isInterface || aClass.isAnnotationType -> emptyList()
        else -> listOfNotNull(defaultConstructor(aClass), staticInitializer(aClass))
    }

    /** The static initializer, reported on the `static` keyword of the first `static` block; `null` without a block. */
    private fun staticInitializer(aClass: PsiClass): ImplicitMember? {
        val block = aClass.initializers.firstOrNull { it.hasModifierProperty(PsiModifier.STATIC) } ?: return null
        val initializer = aClass.methodBuilder(STATIC_INITIALIZER_NAME, PsiTypes.voidType(), PsiModifier.STATIC)
        return ImplicitMember(initializer, block.modifierList ?: block, "$STATIC_INITIALIZER_NAME()")
    }

    private fun defaultConstructor(aClass: PsiClass): ImplicitMember? {
        if (aClass.constructors.isNotEmpty()) return null
        val access = aClass.accessModifier()
        if (access == PsiModifier.PRIVATE && aClass.isInsideLocalOrAnonymousClass()) return null
        val constructor = aClass.constructorBuilder()
        access?.let(constructor::addModifier)
        return ImplicitMember(constructor, aClass.nameIdentifier ?: return null, "${aClass.name}()")
    }

    private fun anonymousConstructor(aClass: PsiAnonymousClass): ImplicitMember? {
        if (aClass is PsiEnumConstantInitializer) return null
        val anchor = anonymousClassAnchor(aClass) ?: return null
        val typeName = aClass.baseClassType.className ?: return null
        val constructor = LightMethodBuilder(aClass.manager, typeName)
            .setConstructor(true)
            .setContainingClass(aClass)
            .also { it.navigationElement = aClass }
        return ImplicitMember(constructor, anchor, "$typeName()")
    }

    /** The element a warning about [aClass] is reported on: the base type reference as written, or the class body. */
    fun anonymousClassAnchor(aClass: PsiAnonymousClass): PsiElement? = if (aClass is PsiEnumConstantInitializer) {
        aClass.lBrace
    } else {
        aClass.baseClassReference.takeIf { it.isPhysical } ?: aClass.lBrace
    }

    private fun enumMembers(aClass: PsiClass): List<ImplicitMember> {
        val anchor = aClass.nameIdentifier ?: return emptyList()
        val enumType = JavaPsiFacade.getElementFactory(aClass.project).createType(aClass)
        val stringType = PsiType.getJavaLangString(aClass.manager, aClass.resolveScope)
        val constructor = if (aClass.constructors.isEmpty()) {
            ImplicitMember(aClass.constructorBuilder().addModifier(PsiModifier.PRIVATE), anchor, "${aClass.name}()")
        } else {
            null
        }
        val values = aClass.methodBuilder("values", enumType.createArrayType(), PsiModifier.PUBLIC, PsiModifier.STATIC)
        val valueOf = aClass.methodBuilder("valueOf", enumType, PsiModifier.PUBLIC, PsiModifier.STATIC)
            .addParameter("name", stringType)
        return listOfNotNull(
            constructor,
            ImplicitMember(values, anchor, "values()"),
            ImplicitMember(valueOf, anchor, "valueOf(String)"),
        )
    }

    private fun recordMembers(aClass: PsiClass): List<ImplicitMember> {
        val headerAnchor = aClass.recordHeader ?: aClass.nameIdentifier ?: return emptyList()
        val constructors = aClass.constructors.filterIsInstance<LightRecordCanonicalConstructor>().map { constructor ->
            val parameterTypes = constructor.parameterList.parameters.joinToString { it.type.presentableText }
            ImplicitMember(constructor, headerAnchor, "${aClass.name}($parameterTypes)")
        }
        val fields = aClass.fields.filterIsInstance<LightRecordField>().map { field ->
            ImplicitMember(field, field.recordComponent.nameIdentifier ?: headerAnchor, field.name)
        }
        val accessors = aClass.methods.filterIsInstance<LightRecordMethod>().map { accessor ->
            ImplicitMember(accessor, accessor.recordComponent.nameIdentifier ?: headerAnchor, "${accessor.name}()")
        }
        val objectType = PsiType.getJavaLangObject(aClass.manager, aClass.resolveScope)
        val objectMethods = listOfNotNull(
            aClass.objectMethod("equals", PsiTypes.booleanType(), objectType)?.let { ImplicitMember(it, headerAnchor, "equals(Object)") },
            aClass.objectMethod("hashCode", PsiTypes.intType(), null)?.let { ImplicitMember(it, headerAnchor, "hashCode()") },
            aClass.objectMethod("toString", PsiType.getJavaLangString(aClass.manager, aClass.resolveScope), null)
                ?.let { ImplicitMember(it, headerAnchor, "toString()") },
        )
        return constructors + fields + accessors + objectMethods
    }

    /** The mandated `public final` method [name], or `null` when the record declares a method with its signature. */
    private fun PsiClass.objectMethod(name: String, returnType: PsiType, parameterType: PsiType?): PsiMethod? {
        val declared = findMethodsByName(name, false).any { method ->
            val parameters = method.parameterList.parameters
            if (parameterType == null) {
                parameters.isEmpty()
            } else {
                parameters.size == 1 && parameters.single().type.equalsToText(CommonClassNames.JAVA_LANG_OBJECT)
            }
        }
        if (declared) return null
        val method = methodBuilder(name, returnType, PsiModifier.PUBLIC, PsiModifier.FINAL)
        if (parameterType != null) method.addParameter("o", parameterType)
        return method
    }

    private fun PsiClass.constructorBuilder(): LightMethodBuilder = LightMethodBuilder(manager, name)
        .setConstructor(true)
        .setContainingClass(this)
        .also { it.navigationElement = this }

    private fun PsiClass.methodBuilder(name: String, returnType: PsiType, vararg modifiers: String): LightMethodBuilder = LightMethodBuilder(manager, name)
        .setContainingClass(this)
        .setMethodReturnType(returnType)
        .setModifiers(*modifiers)
        .also { it.navigationElement = this }

    private fun PsiClass.isInsideLocalOrAnonymousClass(): Boolean = generateSequence(containingClass) { it.containingClass }
        .any(PsiUtil::isLocalOrAnonymousClass)

    /** The access modifier of this class, or `null` for package access. */
    private fun PsiClass.accessModifier(): String? = listOf(PsiModifier.PUBLIC, PsiModifier.PROTECTED, PsiModifier.PRIVATE)
        .firstOrNull(::hasModifierProperty)
}
