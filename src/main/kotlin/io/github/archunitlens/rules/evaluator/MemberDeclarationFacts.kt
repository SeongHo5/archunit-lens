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
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.jvmBinaryName

/** The name of the static initializer in a class file, which no declared method can have. */
internal const val STATIC_INITIALIZER_NAME = "<clinit>"

/**
 * Whether [member] is one of the members that a rule of this subject selects from, as ArchUnit collects them
 * (`JavaClass.getMembers()`, `getCodeUnits()`): a static initializer is a code unit, but neither a member nor a method.
 */
internal fun MemberSubjectKind.includes(member: PsiMember): Boolean = when (this) {
    MemberSubjectKind.Members -> member is PsiField || (member is PsiMethod && !member.isStaticInitializer)
    MemberSubjectKind.Fields -> member is PsiField
    MemberSubjectKind.CodeUnits -> member is PsiMethod
    MemberSubjectKind.Methods -> member is PsiMethod && !member.isConstructor && !member.isStaticInitializer
    MemberSubjectKind.Constructors -> member is PsiMethod && member.isConstructor
}

/** Whether this is the light method that [ImplicitMembers] builds for the static initializer of a class. */
internal val PsiMethod.isStaticInitializer: Boolean
    get() = !isConstructor && name == STATIC_INITIALIZER_NAME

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

    private val ACCESS_MODIFIERS = listOf(PsiModifier.PUBLIC, PsiModifier.PROTECTED, PsiModifier.PRIVATE)

    /**
     * Whether [member] has [modifier], a Java keyword or [PACKAGE_PRIVATE], with the modifiers Java implies. `null` for
     * `private` and [PACKAGE_PRIVATE] of a constructor that javac may write without its `private` ([mayLosePrivate]).
     */
    fun hasModifier(member: PsiMember, modifier: String): Boolean? = when {
        (modifier == PsiModifier.PRIVATE || modifier == PACKAGE_PRIVATE) && member.mayLosePrivate() -> null
        modifier == PACKAGE_PRIVATE -> ACCESS_MODIFIERS.none(member::hasModifierProperty)
        else -> member.hasModifierProperty(modifier)
    }

    /**
     * Whether this is a `private` constructor of a local or anonymous class or of a class nested in one, explicit or
     * default. When a nest mate calls it, javac below bytecode target 11 relaxes it to package access
     * (`Lower.needsPrivateAccess`), and the target is not known (#325). A class that needs Java 16 there, which is an
     * enum, a record, or an interface, or a class nested in one, has a newer target.
     */
    private fun PsiMember.mayLosePrivate(): Boolean {
        if (this !is PsiMethod || !isConstructor || !hasModifierProperty(PsiModifier.PRIVATE)) return false
        val classes = generateSequence(containingClass) { it.containingClass }
        return classes.any(PsiUtil::isLocalOrAnonymousClass) && classes.none { it.isEnum || it.isRecord || it.isInterface }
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
