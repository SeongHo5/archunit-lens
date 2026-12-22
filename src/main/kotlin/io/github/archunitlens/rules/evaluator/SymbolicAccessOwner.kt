package io.github.archunitlens.rules.evaluator

import com.intellij.openapi.roots.ProjectRootModificationTracker
import com.intellij.openapi.util.Key
import com.intellij.psi.CommonClassNames
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.JavaRecursiveElementWalkingVisitor
import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiArrayType
import com.intellij.psi.PsiCapturedWildcardType
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassObjectAccessExpression
import com.intellij.psi.PsiClassOwner
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiEllipsisType
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiExpressionList
import com.intellij.psi.PsiExpressionStatement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiForeachStatementBase
import com.intellij.psi.PsiFunctionalExpression
import com.intellij.psi.PsiImportStaticStatement
import com.intellij.psi.PsiInstanceOfExpression
import com.intellij.psi.PsiIntersectionType
import com.intellij.psi.PsiLambdaExpression
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.PsiLocalVariable
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiMethodReferenceExpression
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.PsiParameter
import com.intellij.psi.PsiPatternVariable
import com.intellij.psi.PsiPrimitiveType
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiReturnStatement
import com.intellij.psi.PsiSuperExpression
import com.intellij.psi.PsiSwitchBlock
import com.intellij.psi.PsiSwitchExpression
import com.intellij.psi.PsiSwitchLabeledRuleStatement
import com.intellij.psi.PsiThisExpression
import com.intellij.psi.PsiType
import com.intellij.psi.PsiTypeCastExpression
import com.intellij.psi.PsiTypeElement
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.PsiVariable
import com.intellij.psi.PsiYieldStatement
import com.intellij.psi.infos.MethodCandidateInfo
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.InheritanceUtil
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.PsiTypesUtil
import com.intellij.psi.util.PsiUtil
import com.intellij.psi.util.TypeConversionUtil
import io.github.archunitlens.rules.ProjectToolVersions
import io.github.archunitlens.rules.VersionBehaviorTable
import io.github.archunitlens.rules.jvmBinaryName
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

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

    /**
     * A local or anonymous class, or a class nested in one, whose binary name javac numbers, so that only its
     * [declaration] is known. A rule that names an owner never matches it.
     */
    data class Unnamed(val declaration: PsiClass) : SymbolicOwner

    /** An erased array type of [dimensions] whose innermost component is an [Unnamed] class, [elementDeclaration]. */
    data class UnnamedArray(
        val elementDeclaration: PsiClass,
        val dimensions: Int,
    ) : SymbolicOwner

    /**
     * One of [candidates], at least two: javac records one of them, but which one depends on the javac version of a
     * module that has no known one, or on the order of an intersection that the PSI does not prove. A rule that names an
     * owner never matches it.
     */
    data class OneOf(val candidates: Set<SymbolicOwner>) : SymbolicOwner

    /** The owner cannot be proven, and neither can the classes it may be, so callers must fail closed. */
    data object Unknown : SymbolicOwner
}

/** The name exact access rules compare: a class binary name, an array type name, or `null` when unknown. */
internal val SymbolicOwner.binaryNameOrNull: String?
    get() = when (this) {
        is SymbolicOwner.Type -> binaryName
        is SymbolicOwner.Array -> typeName
        is SymbolicOwner.Unnamed, is SymbolicOwner.UnnamedArray, is SymbolicOwner.OneOf, SymbolicOwner.Unknown -> null
    }

/**
 * Computes the symbolic owner that javac records, which is the access target owner ArchUnit compares with the exact
 * owner named by a rule.
 *
 * Field accesses and method calls port javac's `Gen.binaryQualifier` and `Lower.access`:
 * - A qualified access records the erased static type of the qualifier, or the class named by a type qualifier.
 *   A qualifier of an intersection type, also through type variables, records the declaring class unless the
 *   erasure, which is the first bound, is a subtype of it. The order of the bounds is proven for these sources only:
 *   a cast keeps the written order, also of a bound that another bound extends; a type variable and the capture of
 *   `?` or `? super` keep the declared order; the capture of `? extends X` is X or the declared bound when one is a
 *   subtype of the other; and the other captures, like the result of a generic method call whose type variable no
 *   parameter constrains, are ordered by `Types.closureMin`: the class first, then the interfaces with the longest
 *   supertype path to `java.lang.Object`. Any other intersection, such as one inferred from an argument, may erase to
 *   any of its bounds, so the owner is known only if every bound records the same one, and else the ones they record
 *   are its candidates, as for interfaces that tie on that path, which javac 17 orders by the order in which it reads
 *   the names and later javac by the names. Every qualifier whose type is not read from a declaration also counts every
 *   bound written in a cast that may reach it, because javac keeps a bound that another bound extends, such as `Api` in
 *   `(Api & SubApi)`, where the PSI drops it. An array qualifier that such a cast may reach has no owner, because any
 *   written bound may erase its element type. The parameter of a lambda in the result of a switch expression is unknown
 *   in a file with such a cast.
 * - An unqualified access found in the current class records the current class.
 * - An unqualified static member found through an enclosing class records its declaring class; an instance
 *   member records the innermost enclosing class that has it.
 * - An unqualified static member found through a static import records the class named by the import.
 * - A member declared in `java.lang.Object` records `java.lang.Object`. On an interface site, javac 18 and later record the
 *   interface instead; the javac of the module that compiles the access decides, and an unknown one leaves both as
 *   candidates ([VersionBehaviorTable.JavacBehavior.INTERFACE_OWNS_OBJECT_METHOD]).
 * - An array-only member (`clone()`, `length`) records the array type.
 *
 * Method references record the method handle owner, which is the declaring class. javac instead desugars
 * `super::m`, array-only members, varargs-adapted references, protected methods declared in another package, and
 * references whose declaring class is inaccessible at the reference into a lambda whose call follows the
 * qualified-access rule; an unbound one has no owner when a cast to an intersection type may reach the context that its
 * function type is inferred from. A reference whose functional interface has an intersection or union parameter type is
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
        val qualifier = reference.qualifierExpression
        if (qualifier != null && (qualifier as? PsiReferenceExpression)?.resolve() !is PsiClass) {
            return qualifiedOwner(qualifier, declaringClass)
        }
        // The receiver of an unbound reference is the first parameter of its function type, which javac infers from the
        // context of the reference, so a written bound that the PSI drops may be its erasure.
        if (!member.hasModifierProperty(PsiModifier.STATIC) && reference.contextMayHaveWrittenBounds()) return SymbolicOwner.Unknown
        return siteOwner(siteType, declaringClass, reference)
    }

    private fun PsiMethodReferenceExpression.contextMayHaveWrittenBounds(): Boolean {
        val walks = IntersectionCastWalks.of(containingFile ?: return false) ?: return false
        val context = outermostContext() ?: return true
        return walks.writtenConjuncts(context)?.isNotEmpty() ?: true
    }

    private fun PsiElement.qualifierSiteType(): PsiType? = when (this) {
        is PsiTypeElement -> type
        is PsiReferenceExpression -> (resolve() as? PsiClass)?.let { JavaPsiFacade.getElementFactory(project).createType(it) } ?: type
        is PsiExpression -> type
        else -> null
    }?.let { TypeConversionUtil.erasure((it as? PsiEllipsisType)?.toArrayType() ?: it) }

    private fun qualifiedOwner(qualifier: PsiExpression, declaringClass: PsiClass): SymbolicOwner {
        val siteType = qualifier.qualifierSiteType() ?: return SymbolicOwner.Unknown
        val written = qualifier.writtenConjunctsReachingInferredType() ?: return SymbolicOwner.Unknown
        // javac erases the element type of an array as it erases any other type, so a written bound may be its erasure.
        if (siteType is PsiArrayType) return if (written.isEmpty()) siteOwner(siteType, declaringClass, qualifier) else SymbolicOwner.Unknown
        val erasures = if (written.isEmpty()) {
            qualifier.javacErasures() ?: return siteOwner(siteType, declaringClass, qualifier)
        } else {
            val inferred = qualifier.javacErasures() ?: setOfNotNull(PsiUtil.resolveClassInClassTypeOnly(siteType))
            if (inferred.isEmpty()) return SymbolicOwner.Unknown
            inferred + written.map { it.boundClass() ?: return SymbolicOwner.Unknown }
        }
        val owners = erasures.mapTo(LinkedHashSet()) { erasure ->
            // javac (TransTypes.visitSelect) casts such a qualifier to the declaring class when its erasure is not one.
            if (InheritanceUtil.isInheritorOrSelf(erasure, declaringClass, true)) {
                binaryQualifier(erasure, declaringClass, qualifier)
            } else {
                declaringClass.owner()
            }
        }
        return oneOf(owners)
    }

    /** The only one of [owners], or the candidates that they are; none, or one that is unknown, proves nothing. */
    private fun oneOf(owners: Set<SymbolicOwner>): SymbolicOwner {
        val candidates = owners.flatMapTo(LinkedHashSet()) { if (it is SymbolicOwner.OneOf) it.candidates else setOf(it) }
        if (candidates.isEmpty() || SymbolicOwner.Unknown in candidates) return SymbolicOwner.Unknown
        return candidates.singleOrNull() ?: SymbolicOwner.OneOf(candidates)
    }

    /**
     * The classes that javac may erase the type of this qualifier to, when the PSI type alone does not prove that
     * erasure: the type, with type variables replaced by their bounds as javac's `skipTypeVars` does, is an intersection
     * type, or a captured wildcard whose bound javac computes itself. Null when the PSI erasure is javac's. Several
     * classes mean that javac's order of the bounds is not proven, none that a bound does not resolve.
     */
    private fun PsiExpression.javacErasures(): Set<PsiClass>? {
        val expression = PsiUtil.skipParenthesizedExprDown(this) ?: return null
        expression.writtenIntersection()?.let { conjuncts -> return conjuncts.first().boundClass()?.let(::setOf).orEmpty() }
        var type: PsiType = expression.type ?: return null
        if (type is PsiIntersectionType && expression is PsiMethodCallExpression) {
            expression.boundsOfBoundInferredResult()?.let { return closureMinFirstBounds(it) }
        }
        var captured = false
        val seen = HashSet<PsiTypeParameter>()
        while (true) {
            when (type) {
                is PsiIntersectionType -> return everyConjunct(type.conjuncts.toList())
                is PsiCapturedWildcardType -> when (val bound = type.javacUpperBound()) {
                    is CaptureBound.Intersection -> return bound.firstBounds
                    is CaptureBound.Single -> {
                        type = bound.type
                        captured = true
                    }
                }
                else -> {
                    val resolved = (type as? PsiClassType)?.resolve() ?: return null
                    if (resolved !is PsiTypeParameter) return if (captured) setOf(resolved) else null
                    if (!seen.add(resolved)) return null
                    val bounds = resolved.extendsListTypes
                    if (bounds.size > 1) return declaredFirstBound(bounds.toList())
                    type = bounds.singleOrNull() ?: return null
                }
            }
        }
    }

    /**
     * The conjuncts, as written, of the intersection casts whose type may reach the type of this qualifier
     * ([IntersectionCastWalks]), or null when the qualifier reads an implicitly typed variable whose source is not
     * known. A qualifier whose type javac reads from a declaration has none. When the PSI infers a type from such a
     * cast, it drops a conjunct that another conjunct extends, while javac keeps every written conjunct, so any of
     * them may be the erasure.
     */
    private fun PsiExpression.writtenConjunctsReachingInferredType(): List<PsiType>? {
        val qualifier = PsiUtil.skipParenthesizedExprDown(this) ?: return emptyList()
        val walks = IntersectionCastWalks.of(qualifier.containingFile ?: return emptyList()) ?: return emptyList()
        if (qualifier.hasDeclaredType()) return emptyList()
        return walks.writtenConjuncts(qualifier)
    }

    /**
     * True when javac reads the type of this expression from a declaration, so that no cast elsewhere decides its
     * erasure: `this` and `super`, a literal or class literal, a `new` expression, a cast, a class name, a variable
     * with a written type (except a field whose type is a type variable or an array of one, which the qualifier of the
     * field instantiates), and a call of a method whose return type is neither. Any other expression, such as
     * an array access, an assignment, a conditional, or a `switch`, may have a type that javac infers.
     */
    private fun PsiExpression.hasDeclaredType(): Boolean = when (this) {
        is PsiThisExpression,
        is PsiSuperExpression,
        is PsiLiteralExpression,
        is PsiClassObjectAccessExpression,
        is PsiNewExpression,
        is PsiTypeCastExpression,
        -> true
        is PsiMethodCallExpression -> resolveMethod()?.returnType.let { it != null && !it.isTypeVariable() }
        is PsiReferenceExpression -> when (val target = resolve()) {
            is PsiClass -> true
            is PsiField -> !target.type.isTypeVariable()
            is PsiVariable -> !target.hasInferredType()
            else -> false
        }
        else -> false
    }

    /** True for a type variable and an array of one. */
    private fun PsiType.isTypeVariable(): Boolean = (deepComponentType as? PsiClassType)?.resolve() is PsiTypeParameter

    /**
     * The declared bounds of the type variable that this call of a generic method returns when javac infers it from those
     * bounds alone: the call has no type arguments, and no parameter, thrown type, or other type parameter bound of the
     * method mentions the type variable.
     */
    private fun PsiMethodCallExpression.boundsOfBoundInferredResult(): List<PsiClass>? {
        if (typeArguments.isNotEmpty()) return null
        val method = resolveMethod() ?: return null
        val result = (method.returnType as? PsiClassType)?.resolve() as? PsiTypeParameter ?: return null
        if (result.owner != method) return null
        val otherBounds = method.typeParameters.filter { it != result }.flatMap { it.extendsListTypes.asIterable() }
        val constraining = method.parameterList.parameters.map { it.type } + method.throwsList.referencedTypes + otherBounds
        if (constraining.any { PsiTypesUtil.mentionsTypeParameters(it, setOf(result)) }) return null
        return result.extendsListTypes.map { it.boundClass() ?: return null }
    }

    /**
     * Every conjunct of an intersection whose order no source proves, such as one inferred from an argument, a
     * conditional expression, or a lambda parameter: javac erases it to one of them.
     */
    private fun everyConjunct(conjuncts: List<PsiType>): Set<PsiClass> = conjuncts.mapTo(LinkedHashSet()) { it.boundClass() ?: return emptySet() }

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
                if (declared.size > 1) CaptureBound.Intersection(declaredFirstBound(declared)) else CaptureBound.Single(declared.single())
            else -> CaptureBound.Intersection(closureMinFirstBounds(listOf(wildcardClass) + declaredClasses))
        }
    }

    private fun declaredFirstBound(bounds: List<PsiType>): Set<PsiClass> = bounds.first().boundClass()?.let(::setOf).orEmpty()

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

    private fun siteOwner(
        siteType: PsiType,
        declaringClass: PsiClass,
        context: PsiElement,
    ): SymbolicOwner {
        if (siteType is PsiArrayType && !declaringClass.isJavaLangObject()) return typeOwner(siteType)
        if (siteType is PsiArrayType) return SymbolicOwner.Type(CommonClassNames.JAVA_LANG_OBJECT)
        val site = PsiUtil.resolveClassInClassTypeOnly(siteType) ?: return SymbolicOwner.Unknown
        return binaryQualifier(site, declaringClass, context)
    }

    private fun typeOwner(erasedType: PsiType): SymbolicOwner {
        if (erasedType !is PsiArrayType) {
            return PsiUtil.resolveClassInClassTypeOnly(erasedType)?.owner() ?: SymbolicOwner.Unknown
        }
        val component = erasedType.deepComponentType
        if (component is PsiPrimitiveType) return SymbolicOwner.Array(component.canonicalText, erasedType.arrayDimensions, primitiveElement = true)
        return when (val element = PsiUtil.resolveClassInClassTypeOnly(component)?.owner()) {
            is SymbolicOwner.Type -> SymbolicOwner.Array(element.binaryName, erasedType.arrayDimensions, primitiveElement = false)
            is SymbolicOwner.Unnamed -> SymbolicOwner.UnnamedArray(element.declaration, erasedType.arrayDimensions)
            else -> SymbolicOwner.Unknown
        }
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
            memberClass == currentClass -> binaryQualifier(currentClass, declaringClass, reference)
            isStatic -> declaringClass.owner()
            else -> binaryQualifier(memberClass, declaringClass, reference)
        }
    }

    /**
     * javac records `java.lang.Object` for an `Object` member on a class site. On an interface site, javac 18 and later
     * record the interface and earlier javac `java.lang.Object` (JDK-8272564), so the javac of the module that compiles
     * [context] decides, and an unknown javac leaves both as candidates (#142).
     */
    private fun binaryQualifier(
        site: PsiClass,
        declaringClass: PsiClass,
        context: PsiElement,
    ): SymbolicOwner {
        if (!declaringClass.isJavaLangObject()) return site.owner()
        if (!site.isInterface) return SymbolicOwner.Type(CommonClassNames.JAVA_LANG_OBJECT)
        return when (VersionBehaviorTable.JavacBehavior.INTERFACE_OWNS_OBJECT_METHOD.isPresentIn(ProjectToolVersions.javacOf(context))) {
            true -> site.owner()
            false -> SymbolicOwner.Type(CommonClassNames.JAVA_LANG_OBJECT)
            null -> oneOf(setOf(site.owner(), SymbolicOwner.Type(CommonClassNames.JAVA_LANG_OBJECT)))
        }
    }

    private fun PsiClass.owner(): SymbolicOwner = jvmBinaryName?.let(SymbolicOwner::Type)
        ?: SymbolicOwner.Unnamed(this).takeUnless { this is PsiTypeParameter }
        ?: SymbolicOwner.Unknown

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

/**
 * The casts to an intersection type that may reach the types javac infers in one file.
 *
 * javac infers the type of an expression from the expression itself and from the sources of the implicitly typed
 * variables it reads: an initializer, an iterated value, an `instanceof` operand, a `switch` selector, or the
 * expression around a lambda. All of them are in the file of the expression, so a file without a cast to an
 * intersection type has nothing to walk, which [of] decides once per file content. In a file with such a cast, each
 * qualifier and each source is walked once until the PSI changes; [walkedQualifiers] and [walkedSources] count the
 * walks.
 */
internal class IntersectionCastWalks private constructor() {
    /** The intersection casts in the subtree of one walked element and the sources of the variables it reads. */
    private class Found(val casts: Set<PsiTypeCastExpression>, val sources: Set<PsiElement>, val provable: Boolean)

    /** The intersection casts that reach an element through any number of sources. */
    private class Reach(val casts: Set<PsiTypeCastExpression>, val provable: Boolean)

    /** [lowestOpen] is the depth of the shallowest source that was still open, so the result of every deeper one is partial. */
    private class PartialReach(val reach: Reach, val lowestOpen: Int)

    private val found = ConcurrentHashMap<PsiElement, Found>()
    private val reaches = ConcurrentHashMap<PsiElement, Reach>()
    private val qualifierWalks = AtomicInteger()
    private val sourceWalks = AtomicInteger()

    val walkedQualifiers: Int
        get() = qualifierWalks.get()

    val walkedSources: Int
        get() = sourceWalks.get()

    /**
     * The written conjuncts of the intersection casts that reach [qualifier], an expression or the context of a function
     * type, or null when it reads an implicitly typed variable whose source is not known.
     */
    fun writtenConjuncts(qualifier: PsiElement): List<PsiType>? {
        val reach = reach(qualifier, HashMap(), qualifierWalks).reach
        if (!reach.provable) return null
        return reach.casts.flatMap { it.writtenIntersection().orEmpty() }
    }

    private fun reach(element: PsiElement, open: MutableMap<PsiElement, Int>, walks: AtomicInteger): PartialReach {
        reaches[element]?.let { return PartialReach(it, Int.MAX_VALUE) }
        open[element]?.let { return PartialReach(Reach(emptySet(), true), it) }
        val depth = open.size
        open[element] = depth
        val own = found[element] ?: walk(element).also {
            walks.incrementAndGet()
            found.putIfAbsent(element, it)
        }
        val casts = LinkedHashSet(own.casts)
        var provable = own.provable
        var lowestOpen = Int.MAX_VALUE
        own.sources.forEach { source ->
            val reached = reach(source, open, sourceWalks)
            casts += reached.reach.casts
            provable = provable && reached.reach.provable
            lowestOpen = minOf(lowestOpen, reached.lowestOpen)
        }
        open.remove(element)
        val reach = Reach(casts, provable)
        if (lowestOpen < depth) return PartialReach(reach, lowestOpen)
        reaches.putIfAbsent(element, reach)
        return PartialReach(reach, Int.MAX_VALUE)
    }

    private fun walk(root: PsiElement): Found {
        val casts = LinkedHashSet<PsiTypeCastExpression>()
        val sources = LinkedHashSet<PsiElement>()
        var provable = true
        root.accept(object : JavaRecursiveElementWalkingVisitor() {
            override fun visitElement(element: PsiElement) {
                val known = if (element === root) null else found[element]
                if (known == null) {
                    super.visitElement(element)
                } else {
                    casts += known.casts
                    sources += known.sources
                    provable = provable && known.provable
                }
            }

            override fun visitTypeCastExpression(expression: PsiTypeCastExpression) {
                super.visitTypeCastExpression(expression)
                if (expression.isIntersectionCast()) casts += expression
            }

            override fun visitReferenceExpression(expression: PsiReferenceExpression) {
                super.visitReferenceExpression(expression)
                if (expression.parent is PsiMethodCallExpression) return
                val variable = expression.resolve() as? PsiVariable ?: return
                if (!variable.hasInferredType()) return
                val source = variable.inferenceSource()
                if (source == null) {
                    provable = false
                } else if (source !== root) {
                    sources += source
                }
            }
        })
        return Found(casts, sources, provable)
    }

    companion object {
        private val CONTAINS_INTERSECTION_CAST = Key.create<CachedValue<Boolean>>("archUnitLens.containsIntersectionCast")
        private val WALKS = Key.create<CachedValue<IntersectionCastWalks>>("archUnitLens.intersectionCastWalks")

        /** The walks of [file], or null when it contains no cast to an intersection type. */
        fun of(file: PsiFile): IntersectionCastWalks? {
            val containsCast = CachedValuesManager.getCachedValue(file, CONTAINS_INTERSECTION_CAST) {
                CachedValueProvider.Result.create(file.containsIntersectionCast(), file)
            }
            if (!containsCast) return null
            // A walk resolves references, whose targets can change with any other file or with the project roots.
            return CachedValuesManager.getCachedValue(file, WALKS) {
                CachedValueProvider.Result.create(
                    IntersectionCastWalks(),
                    PsiModificationTracker.getInstance(file.project),
                    ProjectRootModificationTracker.getInstance(file.project),
                )
            }
        }

        private fun PsiFile.containsIntersectionCast(): Boolean {
            var found = false
            accept(object : JavaRecursiveElementWalkingVisitor() {
                override fun visitTypeCastExpression(expression: PsiTypeCastExpression) {
                    if (expression.isIntersectionCast()) {
                        found = true
                        stopWalking()
                    } else {
                        super.visitTypeCastExpression(expression)
                    }
                }
            })
            return found
        }
    }
}

/** The conjuncts of the intersection type that this expression casts to, in the written order, or null for any other expression. */
private fun PsiExpression.writtenIntersection(): List<PsiType>? {
    val castType = (this as? PsiTypeCastExpression)?.castType ?: return null
    return PsiTreeUtil.getChildrenOfTypeAsList(castType, PsiTypeElement::class.java).takeIf { it.size > 1 }?.map { it.type }
}

private fun PsiTypeCastExpression.isIntersectionCast(): Boolean = castType?.let { PsiTreeUtil.getChildrenOfTypeAsList(it, PsiTypeElement::class.java).size > 1 } == true

/** True for a `var` variable and a lambda parameter without a declared type. */
private fun PsiVariable.hasInferredType(): Boolean = this !is PsiField && typeElement?.isInferredType != false

/** The code that an implicitly typed variable takes its type from, or null when it is not known. */
private fun PsiVariable.inferenceSource(): PsiElement? = when (this) {
    is PsiLocalVariable -> initializer
    is PsiPatternVariable -> PsiTreeUtil.getParentOfType(this, PsiInstanceOfExpression::class.java)?.operand
        ?: PsiTreeUtil.getParentOfType(this, PsiSwitchBlock::class.java)?.expression
    is PsiParameter -> when (val scope = declarationScope) {
        is PsiForeachStatementBase -> scope.iteratedValue
        is PsiLambdaExpression -> scope.outermostContext()
        else -> null
    }
    else -> null
}

/**
 * The expression that contains this lambda or method reference and that is not itself part of an expression, such as
 * the call it is passed to; for one that a lambda returns, the one that contains the returning lambda. Null for one in
 * the result of a switch expression, given by a switch rule or `yield`: the IDE does not type the parameters of its
 * function type as javac does when the switch expression is an argument of a generic call, so no source of that type
 * is proven.
 */
private fun PsiFunctionalExpression.outermostContext(): PsiElement? {
    var outermost: PsiElement = this
    while (true) {
        outermost = when (val parent = outermost.parent) {
            is PsiExpression, is PsiExpressionList -> parent
            is PsiReturnStatement -> PsiTreeUtil.getParentOfType(parent, PsiLambdaExpression::class.java, true, PsiMember::class.java) ?: break
            is PsiYieldStatement, is PsiExpressionStatement -> if (parent.isSwitchExpressionResult()) return null else break
            else -> break
        }
    }
    return outermost
}

/** True for a `yield` statement and for the statement of a switch rule that give the result of a switch expression. */
private fun PsiElement.isSwitchExpressionResult(): Boolean = when (this) {
    is PsiYieldStatement -> findEnclosingExpression() != null
    is PsiExpressionStatement -> (parent as? PsiSwitchLabeledRuleStatement)?.enclosingSwitchBlock is PsiSwitchExpression
    else -> false
}
