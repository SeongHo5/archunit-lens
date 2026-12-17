package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiArrayType
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiEllipsisType
import com.intellij.psi.PsiField
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiPrimitiveType
import com.intellij.psi.PsiType
import com.intellij.psi.util.JavaPsiRecordUtil
import com.intellij.psi.util.PsiUtil
import com.intellij.psi.util.TypeConversionUtil
import io.github.archunitlens.rules.jvmBinaryName

/**
 * The declaration facts of a member that member predicates and member conditions both read, so a selector and a
 * condition of one fact always agree. They read declaration PSI only, including the light PSI of [ImplicitMembers]. A
 * function returns `null` when the fact is not determined from source, which keeps the verdict unknown.
 */
internal object MemberDeclarationFacts {
    /** `package-private`, the absence of `public`, `protected`, and `private`, as a member modifier. */
    const val PACKAGE_PRIVATE = "package-private"

    private const val CONSTRUCTOR_NAME = "<init>"

    private const val VOID = "void"

    /** Whether [member] has [modifier], a Java keyword or [PACKAGE_PRIVATE], with the modifiers Java implies. */
    fun hasModifier(member: PsiMember, modifier: String): Boolean = if (modifier == PACKAGE_PRIVATE) {
        listOf(PsiModifier.PUBLIC, PsiModifier.PROTECTED, PsiModifier.PRIVATE).none(member::hasModifierProperty)
    } else {
        member.hasModifierProperty(modifier)
    }

    /** The name that ArchUnit reads: `<init>` for every constructor. */
    fun name(member: PsiMember): String? = if (member is PsiMethod && member.isConstructor) CONSTRUCTOR_NAME else member.name

    /**
     * Whether the raw return type of [member] is the class [qualifiedName]. A constructor returns `void`, and a primitive
     * or array return type is never a class. `null` for a field, and for a class type that does not resolve to a named
     * class, such as an unresolved class or a type variable.
     */
    fun hasRawReturnType(member: PsiMember, qualifiedName: String): Boolean? {
        val method = member as? PsiMethod ?: return null
        if (method.isConstructor) return qualifiedName == VOID
        val returnType = method.returnType ?: return null
        val resolved = (returnType as? PsiClassType)?.rawType()?.resolve()?.jvmBinaryName
        if (returnType is PsiClassType && resolved == null) return null
        return resolved == qualifiedName
    }

    /**
     * The raw parameter types of [member] as its JVM descriptor lists them, each as [rawTypeName] writes it, with `null`
     * for a type that does not resolve. `null` for a field, and for a constructor whose descriptor has parameters that the
     * source does not show: of an enum, of an inner, local, or anonymous class (the outer instance and captured values),
     * and a compact record constructor, which declares no parameter list.
     */
    fun rawParameterTypes(member: PsiMember): List<String?>? {
        val method = member as? PsiMethod ?: return null
        if (method.isConstructor) {
            val owner = method.containingClass ?: return null
            val hiddenParameters = owner.isEnum ||
                PsiUtil.isLocalOrAnonymousClass(owner) ||
                PsiUtil.isInnerClass(owner) ||
                JavaPsiRecordUtil.isCompactConstructor(method)
            if (hiddenParameters) return null
        }
        return method.parameterList.parameters.map { it.type.rawTypeName() }
    }

    /** The raw type of the field [member], as [rawTypeName] writes it; `null` for another member or an unresolved type. */
    fun rawFieldType(member: PsiMember): String? = (member as? PsiField)?.type?.rawTypeName()

    /** The JVM binary name of the class that declares [member]; `null` for a local or anonymous class, or none. */
    fun declaringClassName(member: PsiMember): String? = member.containingClass?.jvmBinaryName

    /**
     * The erasure of this type as a raw type name: a primitive keyword, a class binary name, or an element name followed
     * by `[]` per array dimension; a variable arity parameter is an array. `null` when a class does not resolve or has no
     * stable binary name.
     */
    private fun PsiType.rawTypeName(): String? = when (val erased = TypeConversionUtil.erasure((this as? PsiEllipsisType)?.toArrayType() ?: this)) {
        is PsiPrimitiveType -> erased.canonicalText
        is PsiArrayType -> erased.componentType.rawTypeName()?.plus("[]")
        is PsiClassType -> erased.resolve()?.jvmBinaryName
        else -> null
    }
}
