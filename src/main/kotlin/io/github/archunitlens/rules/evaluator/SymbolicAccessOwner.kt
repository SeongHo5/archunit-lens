package io.github.archunitlens.rules.evaluator

import com.intellij.psi.CommonClassNames
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiArrayType
import com.intellij.psi.PsiCapturedWildcardType
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassOwner
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiEllipsisType
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiImportStaticStatement
import com.intellij.psi.PsiIntersectionType
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiMethodReferenceExpression
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiPrimitiveType
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiSuperExpression
import com.intellij.psi.PsiType
import com.intellij.psi.PsiTypeCastExpression
import com.intellij.psi.PsiTypeElement
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.infos.MethodCandidateInfo
import com.intellij.psi.util.InheritanceUtil
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.PsiUtil
import com.intellij.psi.util.TypeConversionUtil
import io.github.archunitlens.rules.jvmBinaryName

/**
 * Symbolic owner of a field access, method call, or method/constructor reference as javac records it.
 */
internal sealed interface SymbolicOwner {
    /** A class or interface, named by its JVM binary name (`pkg.Outer$Nested`). */
    data class Type(val binaryName: String) : SymbolicOwner

    /**
     * An erased array type. [elementTypeName] is the innermost component as a primitive keyword ([primitiveElement])
     * or a JVM binary name, and [dimensions] is the array depth.
     */
    data class Array(
        val elementTypeName: String,
        val dimensions: Int,
        val primitiveElement: Boolean,
    ) : SymbolicOwner {
        /** The type name in the form exact access rules store for array parameter types, such as `pkg.Outer$Nested[]` or `int[][]`. */
        val typeName: String
            get() = elementTypeName + "[]".repeat(dimensions)
    }

    /** The owner cannot be proven, so callers must fail closed. */
    data object Unknown : SymbolicOwner
}

/** The name exact access rules compare: a class binary name, an array type name, or `null` when unknown. */
internal val SymbolicOwner.binaryNameOrNull: String?
    get() = when (this) {
        is SymbolicOwner.Type -> binaryName
        is SymbolicOwner.Array -> typeName
        SymbolicOwner.Unknown -> null
    }

/**
 * Computes the symbolic owner that javac records, which is the access target owner ArchUnit compares with the exact
 * owner named by a rule.
 *
 * Field accesses and method calls port javac's `Gen.binaryQualifier` and `Lower.access`:
 * - A qualified access records the erased static type of the qualifier, or the class named by a type qualifier.
 *   A qualifier of an intersection type, also through type variables, records the declaring class unless the
 *   erasure, which is the first bound, is a subtype of it. The order of the bounds depends on where the intersection
 *   comes from: a type variable and the capture of `?` or `? super` keep the declared order, a cast keeps the
 *   written order, and the capture of `? extends X` is X or the declared bound when one is a subtype of the other.
 *   javac orders the other captures and the intersections it infers for a method call by `Types.closureMin`: the
 *   class first, then the interfaces with the longest supertype path to `java.lang.Object`. When interfaces tie on
 *   that path, because javac 17 breaks the tie by the order in which it reads the names and later javac by the names,
 *   or when the PSI does not tell where an intersection comes from, the owner is known only if every candidate order
 *   records the same one.
 * - An unqualified access found in the current class records the current class.
 * - An unqualified static member found through an enclosing class records its declaring class; an instance
 *   member records the innermost enclosing class that has it.
 * - An unqualified static member found through a static import records the class named by the import.
 * - A member declared in `java.lang.Object` records `java.lang.Object` unless the recorded site is an interface.
 * - An array-only member (`clone()`, `length`) records the array type.
 *
 * Method references record the method handle owner, which is the declaring class. javac instead desugars
 * `super::m`, array-only members, varargs-adapted references, protected methods declared in another package, and
 * references whose declaring class is inaccessible at the reference into a lambda whose call follows the
 * qualified-access rule. A reference whose functional interface has an intersection or union parameter type is
 * desugared too; javac 17 and 21 cast the erased receiver to the declaring class, which stays the recorded owner, while
 * javac 25 records the erasure of the type variable (#142).
 * Constructor references record the constructed class or array type.
 *
 * Owners are JVM binary names, matching the names rules store. Anonymous and local class binary names depend on
 * javac attribution order, so such owners stay unknown.
 */
internal object SymbolicAccessOwner {
    /**
     * Returns the symbolic owner of [reference] resolved to [member]. [member] is the resolved field or method, or
     * for a constructor reference the resolved constructor or class (`null` for an array constructor reference).
     */
    fun of(reference: PsiReferenceExpression, member: PsiMember?): SymbolicOwner {
        if (reference is PsiMethodReferenceExpression) return methodReferenceOwner(reference, member)
        val declaringClass = member?.containingClass ?: return SymbolicOwner.Unknown
        val qualifier = reference.qualifierExpression
            ?: return unqualifiedOwner(reference, declaringClass, member.hasModifierProperty(PsiModifier.STATIC))
        return qualifiedOwner(qualifier, declaringClass)
    }

    private fun methodReferenceOwner(reference: PsiMethodReferenceExpression, member: PsiMember?): SymbolicOwner {
        val siteType = reference.qualifier?.qualifierSiteType() ?: return SymbolicOwner.Unknown
        if (reference.isConstructor) return typeOwner(siteType)
        if (member == null) return SymbolicOwner.Unknown
        val declaringClass = member.containingClass ?: return SymbolicOwner.Unknown
        val desugaredToLambda = reference.qualifier is PsiSuperExpression ||
            siteType is PsiArrayType ||
            (reference.advancedResolve(false) as? MethodCandidateInfo)?.isVarargs == true ||
            (member.hasModifierProperty(PsiModifier.PROTECTED) && declaringClass.packageName() != reference.packageName()) ||
            !JavaPsiFacade.getInstance(reference.project).resolveHelper.isAccessible(declaringClass, reference, null)
        if (!desugaredToLambda) return declaringClass.owner()
        return siteOwner(siteType, declaringClass)
    }

    private fun PsiElement.qualifierSiteType(): PsiType? = when (this) {
        is PsiTypeElement -> type
        is PsiReferenceExpression -> (resolve() as? PsiClass)?.let { JavaPsiFacade.getElementFactory(project).createType(it) } ?: type
        is PsiExpression -> type
        else -> null
    }?.let { TypeConversionUtil.erasure((it as? PsiEllipsisType)?.toArrayType() ?: it) }

    private fun qualifiedOwner(qualifier: PsiExpression, declaringClass: PsiClass): SymbolicOwner {
        val siteType = qualifier.qualifierSiteType() ?: return SymbolicOwner.Unknown
        val firstBounds = qualifier.intersectionFirstBounds() ?: return siteOwner(siteType, declaringClass)
        val owners = firstBounds.mapTo(HashSet()) { firstBound ->
            // javac (TransTypes.visitSelect) casts such a qualifier to the declaring class when its erasure is not one.
            if (InheritanceUtil.isInheritorOrSelf(firstBound, declaringClass, true)) {
                binaryQualifier(firstBound, declaringClass)
            } else {
                declaringClass.owner()
            }
        }
        return owners.singleOrNull() ?: SymbolicOwner.Unknown
    }

    /**
     * The classes of the bounds that javac may erase the type of this qualifier to when that type, with type variables
     * replaced by their bounds as javac's `skipTypeVars` does, is an intersection type; null when it is not one. Several
     * classes mean that javac's order is not known, none that a bound does not resolve.
     */
    private fun PsiExpression.intersectionFirstBounds(): Set<PsiClass>? {
        var type: PsiType = this.type ?: return null
        if (type is PsiIntersectionType) return ownIntersectionFirstBounds(type)
        val seen = HashSet<PsiTypeParameter>()
        while (true) {
            when (type) {
                is PsiIntersectionType -> return candidateFirstBounds(type.conjuncts.toList())
                is PsiCapturedWildcardType -> when (val bound = type.javacUpperBound()) {
                    is CaptureBound.Intersection -> return bound.firstBounds
                    is CaptureBound.Single -> type = bound.type
                }
                else -> {
                    val typeParameter = (type as? PsiClassType)?.resolve() as? PsiTypeParameter ?: return null
                    if (!seen.add(typeParameter)) return null
                    val bounds = typeParameter.extendsListTypes
                    if (bounds.size > 1) return declaredFirstBound(bounds.toList())
                    type = bounds.singleOrNull() ?: return null
                }
            }
        }
    }

    /**
     * javac keeps the written order of a cast and orders the intersection it infers for a method call by
     * `Types.closureMin`. Elsewhere, such as for a `var` initialized by a cast, the PSI does not tell the source.
     */
    private fun PsiExpression.ownIntersectionFirstBounds(type: PsiIntersectionType): Set<PsiClass> {
        when (val expression = PsiUtil.skipParenthesizedExprDown(this)) {
            is PsiTypeCastExpression -> {
                val writtenFirst = expression.castType?.let { PsiTreeUtil.getChildOfType(it, PsiTypeElement::class.java) }
                return writtenFirst?.type?.boundClass()?.let(::setOf).orEmpty()
            }
            is PsiMethodCallExpression -> return closureMinFirstBounds(type.conjuncts.map { it.boundClass() ?: return emptySet() })
            else -> return candidateFirstBounds(type.conjuncts.toList())
        }
    }

    /** The upper bound of a captured wildcard as javac's `Types.capture` gives it: one type, or an intersection with these first bounds. */
    private sealed interface CaptureBound {
        class Single(val type: PsiType) : CaptureBound

        class Intersection(val firstBounds: Set<PsiClass>) : CaptureBound
    }

    /**
     * For `?` and `? super`, javac takes the declared bound of the type parameter in its order; for `? extends X`,
     * `glb(X, declared bound)`, which is X or the declared bound when one is a subtype of the other and the bounds
     * ordered by `Types.closureMin` otherwise. The PSI lists the wildcard bound first, so its upper bound only serves
     * where it does not name the type parameter or a bound is a type variable.
     */
    private fun PsiCapturedWildcardType.javacUpperBound(): CaptureBound {
        val declared = typeParameter?.extendsListTypes?.toList() ?: return CaptureBound.Single(upperBound)
        val wildcardBound = wildcard.takeIf { it.isExtends }?.bound
        if (wildcardBound == null) {
            return if (declared.size > 1) CaptureBound.Intersection(declaredFirstBound(declared)) else CaptureBound.Single(upperBound)
        }
        if (declared.isEmpty()) return CaptureBound.Single(upperBound)
        val wildcardClass = wildcardBound.boundClass() ?: return CaptureBound.Single(upperBound)
        val declaredClasses = declared.map { it.boundClass() ?: return CaptureBound.Single(upperBound) }
        return when {
            declaredClasses.all { InheritanceUtil.isInheritorOrSelf(wildcardClass, it, true) } -> CaptureBound.Single(wildcardBound)
            wildcardClass.isJavaLangObject() || declaredClasses.any { InheritanceUtil.isInheritorOrSelf(it, wildcardClass, true) } ->
                if (declared.size > 1) CaptureBound.Intersection(declaredFirstBound(declared)) else CaptureBound.Single(upperBound)
            else -> CaptureBound.Intersection(closureMinFirstBounds(listOf(wildcardClass) + declaredClasses))
        }
    }

    private fun declaredFirstBound(bounds: List<PsiType>): Set<PsiClass> = bounds.first().boundClass()?.let(::setOf).orEmpty()

    /** The first bounds of the order the PSI lists and of the order of `Types.closureMin`, for an intersection whose source is not known. */
    private fun candidateFirstBounds(conjuncts: List<PsiType>): Set<PsiClass> {
        val classes = conjuncts.map { it.boundClass() ?: return emptySet() }
        return closureMinFirstBounds(classes) + classes.first()
    }

    /**
     * The first bounds of javac's `Types.closureMin` order of [bounds]: the class, else the interfaces with the longest
     * supertype path, of which there are several when they tie.
     */
    private fun closureMinFirstBounds(bounds: List<PsiClass>): Set<PsiClass> {
        val minimal = bounds.filterNot { bound -> bound.isJavaLangObject() || bounds.any { it != bound && it.isInheritor(bound, true) } }
        minimal.firstOrNull { !it.isInterface }?.let { return setOf(it) }
        val ranks = HashMap<PsiClass, Int>()
        val ranked = minimal.associateWith { it.javacRank(ranks, HashSet()) ?: return emptySet() }
        val highest = ranked.values.maxOrNull() ?: return emptySet()
        return ranked.filterValues { it == highest }.keys
    }

    private fun PsiType.boundClass(): PsiClass? = PsiUtil.resolveClassInClassTypeOnly(this)?.takeUnless { it is PsiTypeParameter }

    /** javac's `Types.rank`: the length of the longest supertype path to `java.lang.Object`, or null when a supertype does not resolve. */
    private fun PsiClass.javacRank(ranks: MutableMap<PsiClass, Int>, visiting: MutableSet<PsiClass>): Int? {
        if (isJavaLangObject()) return 0
        ranks[this]?.let { return it }
        if (!visiting.add(this)) return null
        var longest = 0
        for (superType in superTypes) {
            longest = maxOf(longest, superType.resolve()?.javacRank(ranks, visiting) ?: return null)
        }
        visiting.remove(this)
        return (longest + 1).also { ranks[this] = it }
    }

    private fun siteOwner(siteType: PsiType, declaringClass: PsiClass): SymbolicOwner {
        if (siteType is PsiArrayType && !declaringClass.isJavaLangObject()) return typeOwner(siteType)
        if (siteType is PsiArrayType) return SymbolicOwner.Type(CommonClassNames.JAVA_LANG_OBJECT)
        val site = PsiUtil.resolveClassInClassTypeOnly(siteType) ?: return SymbolicOwner.Unknown
        return binaryQualifier(site, declaringClass)
    }

    private fun typeOwner(erasedType: PsiType): SymbolicOwner {
        if (erasedType !is PsiArrayType) {
            return PsiUtil.resolveClassInClassTypeOnly(erasedType)?.owner() ?: SymbolicOwner.Unknown
        }
        val component = erasedType.deepComponentType
        val elementTypeName = if (component is PsiPrimitiveType) {
            component.canonicalText
        } else {
            PsiUtil.resolveClassInClassTypeOnly(component)?.jvmBinaryName ?: return SymbolicOwner.Unknown
        }
        return SymbolicOwner.Array(elementTypeName, erasedType.arrayDimensions, component is PsiPrimitiveType)
    }

    private fun unqualifiedOwner(
        reference: PsiReferenceExpression,
        declaringClass: PsiClass,
        isStatic: Boolean,
    ): SymbolicOwner {
        val resolveScope = reference.advancedResolve(false).currentFileResolveScope
        if (resolveScope is PsiImportStaticStatement) return resolveScope.resolveTargetClass()?.owner() ?: SymbolicOwner.Unknown
        val currentClass = reference.enclosingClass() ?: return SymbolicOwner.Unknown
        val memberClass = resolveScope as? PsiClass
            ?: lexicalClasses(currentClass).firstOrNull { InheritanceUtil.isInheritorOrSelf(it, declaringClass, true) }
            ?: return SymbolicOwner.Unknown
        return when {
            memberClass == currentClass -> binaryQualifier(currentClass, declaringClass)
            isStatic -> declaringClass.owner()
            else -> binaryQualifier(memberClass, declaringClass)
        }
    }

    /**
     * javac 18+ records an interface site for `Object` members (JDK-8272564); javac 17 and earlier record
     * `java.lang.Object`. Interface sites keep the newer behavior until the compiler version is known (#142).
     */
    private fun binaryQualifier(site: PsiClass, declaringClass: PsiClass): SymbolicOwner = if (declaringClass.isJavaLangObject() && !site.isInterface) {
        SymbolicOwner.Type(CommonClassNames.JAVA_LANG_OBJECT)
    } else {
        site.owner()
    }

    private fun PsiClass.owner(): SymbolicOwner = jvmBinaryName?.let(SymbolicOwner::Type) ?: SymbolicOwner.Unknown

    private fun PsiElement.packageName(): String? = (containingFile as? PsiClassOwner)?.packageName

    private fun PsiElement.enclosingClass(): PsiClass? {
        var candidate = PsiTreeUtil.getParentOfType(this, PsiClass::class.java)
        // Anonymous class constructor arguments are evaluated in the enclosing class.
        while (candidate is PsiAnonymousClass && PsiTreeUtil.isAncestor(candidate.argumentList, this, false)) {
            candidate = PsiTreeUtil.getParentOfType(candidate, PsiClass::class.java)
        }
        return candidate
    }

    private fun lexicalClasses(innermost: PsiClass): Sequence<PsiClass> = generateSequence(innermost) { lexicalOwner ->
        PsiTreeUtil.getParentOfType(lexicalOwner, PsiClass::class.java, true)
    }

    private fun PsiClass.isJavaLangObject(): Boolean = qualifiedName == CommonClassNames.JAVA_LANG_OBJECT
}
