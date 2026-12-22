package io.github.archunitlens.rules.evaluator

import com.intellij.psi.CommonClassNames
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiCaseLabelElementList
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiCompiledElement
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiEnumConstant
import com.intellij.psi.PsiEnumConstantInitializer
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiField
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.PsiPrimitiveType
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiResourceExpression
import com.intellij.psi.PsiResourceListElement
import com.intellij.psi.PsiResourceVariable
import com.intellij.psi.PsiStatement
import com.intellij.psi.PsiType
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.impl.light.LightElement
import com.intellij.psi.impl.light.LightRecordCanonicalConstructor
import com.intellij.psi.util.InheritanceUtil
import com.intellij.psi.util.JavaPsiRecordUtil
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.PsiUtil
import com.intellij.psi.util.TypeConversionUtil
import com.intellij.util.JavaPsiConstructorUtil
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.erasedJvmTypeName
import io.github.archunitlens.rules.jvmBinaryName

/**
 * True when [this] reads [field] as a constant variable, which javac inlines so no field access reaches the class file.
 * Writes, including blank-final initialization, stay accesses.
 */
internal fun PsiReferenceExpression.isInlinedConstantRead(field: PsiField): Boolean = !PsiUtil.isAccessedForWriting(this) && field.isConstantVariable()

/**
 * JLS 4.12.4 constant variable: a `final` primitive or `String` field with a constant initializer.
 * `computeConstantValue()` alone also answers for enum constants, which javac never inlines.
 */
internal fun PsiField.isConstantVariable(): Boolean {
    if (this is PsiEnumConstant || !hasModifierProperty(PsiModifier.FINAL)) return false
    val fieldType = type
    val isPrimitiveOrString = fieldType is PsiPrimitiveType || fieldType.equalsToText(CommonClassNames.JAVA_LANG_STRING)
    return isPrimitiveOrString && computeConstantValue() != null
}

/**
 * True when [this] is a case label, which javac compiles into a synthetic switch-map class, or an annotation member
 * value, which the class file holds as a constant instead of a field access.
 */
internal fun PsiReferenceExpression.isCaseLabelOrAnnotationValue(): Boolean = PsiTreeUtil.getParentOfType(
    this,
    true,
    PsiCaseLabelElementList::class.java,
    PsiAnnotation::class.java,
    PsiStatement::class.java,
    PsiMember::class.java,
).let { it is PsiCaseLabelElementList || it is PsiAnnotation }

internal data class ResolvedFieldAccess(
    val ownerQualifiedName: String,
    val fieldName: String,
)

internal data class ResolvedMethodCall(
    val ownerQualifiedName: String,
    val methodName: String,
    val parameterTypeQualifiedNames: List<String>,
)

internal data class ResolvedConstructorCall(
    val ownerQualifiedName: String,
    val parameterTypeQualifiedNames: List<String>,
)

/**
 * Resolves prefiltered Java access candidates without retaining PSI.
 *
 * A resolved member normally proves name and signature identity. An implicit
 * default constructor instead requires an accessible resolved class with no
 * declared constructors. Source non-static member constructors include their
 * JVM enclosing-instance parameter; unprovable inner signatures fail closed.
 * Field and method owners come from [SymbolicAccessOwner], which follows
 * javac's recorded owner so inherited, overridden, and differently bounded
 * generic accesses differ from the exact owner named by the rule as they do in
 * ArchUnit.
 *
 * Of the calls that javac generates without an expression in the source (#139),
 * only those whose form does not depend on the javac version are resolved: the
 * implicit `super()` of a constructor, the superclass constructor call of an
 * anonymous class, and the `close()` of a try-with-resources resource. The
 * switch map of an enum `switch`, iterator calls of an enhanced `for`, boxing,
 * `assert`, and the other generated accesses are not evaluated.
 */
internal object ExactCodeAccessEvaluator {
    fun resolveFieldAccess(reference: PsiReferenceExpression): ResolvedFieldAccess? {
        val field = accessedField(reference) ?: return null
        // Constant-variable reads are inlined; assignments still represent field accesses.
        if (reference.isInlinedConstantRead(field)) return null
        if (reference.isCaseLabelOrAnnotationValue()) return null
        val ownerQualifiedName = SymbolicAccessOwner.of(reference, field).binaryNameOrNull ?: return null
        return ResolvedFieldAccess(ownerQualifiedName, field.name)
    }

    fun resolveMethodCall(call: PsiMethodCallExpression): ResolvedMethodCall? {
        val method = calledMethod(call)?.takeUnless(PsiMethod::isConstructor) ?: return null
        val ownerQualifiedName = SymbolicAccessOwner.of(call.methodExpression, method).binaryNameOrNull ?: return null
        return ResolvedMethodCall(
            ownerQualifiedName = ownerQualifiedName,
            methodName = method.name,
            parameterTypeQualifiedNames = method.rawParameterTypeQualifiedNames(),
        )
    }

    fun resolveNewExpression(expression: PsiNewExpression): ResolvedConstructorCall? {
        val (targetClass, constructor) = expression.checkedConstructor() ?: return null
        val ownerQualifiedName = if (constructor == null) targetClass.jvmBinaryName else expression.type?.erasedJvmTypeName()
        val parameterTypes = targetClass.constructorParameterTypeQualifiedNames(constructor) ?: return null
        return ResolvedConstructorCall(ownerQualifiedName ?: return null, parameterTypes)
    }

    fun resolveExplicitConstructorCall(call: PsiMethodCallExpression): ResolvedConstructorCall? {
        val (targetClass, constructor) = call.checkedConstructor() ?: return null
        val ownerQualifiedName = if (call.methodExpression.referenceName == "this") {
            PsiTreeUtil.getParentOfType(call, PsiClass::class.java)?.jvmBinaryName
        } else {
            targetClass.jvmBinaryName
        } ?: return null
        val parameterTypes = targetClass.constructorParameterTypeQualifiedNames(constructor) ?: return null
        return ResolvedConstructorCall(ownerQualifiedName, parameterTypes)
    }

    /**
     * The simple name of the class whose constructor the `super()` call that javac inserts into a constructor of
     * [aClass] runs, read from the source without resolving anything, so that a caller can drop [aClass] before
     * [resolveGeneratedConstructorSuperCall] or [resolveImplicitSuperCall] resolves it. For an anonymous class, the
     * simple name of its base type, which is an interface when its constructor calls `Object()` instead.
     */
    fun implicitSuperClassName(aClass: PsiClass): String? = when {
        aClass is PsiAnonymousClass -> aClass.baseClassReference.referenceName
        aClass.isEnum -> "Enum"
        aClass.isRecord -> "Record"
        else -> aClass.extendsList?.referenceElements?.let { references ->
            if (references.isEmpty()) "Object" else references.singleOrNull()?.referenceName
        }
    }

    /**
     * The `super()` call of the constructor that javac generates for [aClass] (JLS 8.8.9, 8.9.2, 8.10.4), or `null`
     * when [aClass] declares the constructors that run, or the call is known not to compile. A record declares the
     * constructor only with an explicit or compact canonical constructor; any other of its constructors must delegate.
     *
     * A constructor that a compiler plugin such as Lombok adds, which the IDE shows as a light method without source, counts
     * as well when no written constructor calls the superclass. Its body is not known, so a superclass with more than one
     * constructor gives `null`: Lombok's `@SuperBuilder` calls one with a parameter.
     */
    fun resolveGeneratedConstructorSuperCall(aClass: PsiClass): ResolvedConstructorCall? {
        val place = aClass.generatedConstructorPlace() ?: return null
        if (aClass.constructors.isNotEmpty() && (aClass.superClass?.constructors?.size ?: 0) > 1) return null
        return aClass.implicitSuperCall(place)
    }

    /**
     * The class whose constructor the call of [resolveGeneratedConstructorSuperCall] runs, through the same checks but
     * without its signature, so that a superclass whose constructor takes varargs or synthetic parameters counts.
     */
    fun generatedConstructorSuperClass(aClass: PsiClass): PsiClass? = aClass.generatedConstructorPlace()?.let { aClass.implicitSuperClass(it) }

    /**
     * The place of a constructor of this class that has no source and calls the superclass, or `null` when none is known
     * to: the one that javac generates, or a light one when every written constructor delegates with `this(...)`. A
     * light constructor might delegate too, but javac rejects a cycle, so one of them ends at the superclass.
     */
    private fun PsiClass.generatedConstructorPlace(): PsiElement? {
        if (this is PsiAnonymousClass || this is PsiTypeParameter || isInterface) return null
        val constructors = constructors
        val generated = when {
            isRecord -> constructors.any { it is LightRecordCanonicalConstructor }
            constructors.isEmpty() -> true
            else -> constructors.any { it is LightElement } && constructors.all { it is LightElement || it.delegatesToThis() }
        }
        return if (generated) nameIdentifier else null
    }

    private fun PsiMethod.delegatesToThis(): Boolean = JavaPsiConstructorUtil.findThisOrSuperCallInConstructor(this)?.methodExpression?.referenceName == "this"

    /**
     * The `super()` call that javac inserts into [constructor] because it neither delegates with `this(...)` nor calls
     * `super(...)` (JLS 8.8.7), or `null` when it does, or the call is known not to compile.
     */
    fun resolveImplicitSuperCall(constructor: PsiMethod): ResolvedConstructorCall? = constructor.implicitSuperCallPlace()?.let { constructor.containingClass?.implicitSuperCall(it) }

    /** The class whose constructor the call of [resolveImplicitSuperCall] runs, as [generatedConstructorSuperClass]. */
    fun implicitSuperClass(constructor: PsiMethod): PsiClass? = constructor.implicitSuperCallPlace()?.let { constructor.containingClass?.implicitSuperClass(it) }

    /** The body of this constructor when javac inserts a `super()` call into it, or `null`. */
    private fun PsiMethod.implicitSuperCallPlace(): PsiElement? {
        if (!isConstructor || !isPhysical) return null
        val body = body ?: return null
        val aClass = containingClass?.takeUnless { it is PsiAnonymousClass || it.isInterface } ?: return null
        if (JavaPsiConstructorUtil.findThisOrSuperCallInConstructor(this) != null) return null
        // Any constructor of a record but the canonical or compact one must delegate, so javac rejects it without this(...).
        if (aClass.isRecord && !JavaPsiRecordUtil.isCanonicalConstructor(this)) return null
        return body
    }

    /**
     * The superclass constructor call of the constructor that javac generates for the anonymous class [aClass] (JLS
     * 15.9.5.1): the constructor of its base class that the arguments of the creation select, or `Object()` for an
     * interface. `null` for the body of an enum constant, whose constructor call depends on the bytecode target (#325),
     * and for a creation that is known not to compile.
     */
    fun resolveAnonymousSuperCall(aClass: PsiAnonymousClass): ResolvedConstructorCall? {
        val (baseClass, constructor) = aClass.checkedBaseConstructor() ?: return null
        if (baseClass.isInterface) return ResolvedConstructorCall(CommonClassNames.JAVA_LANG_OBJECT, emptyList())
        val parameterTypes = baseClass.constructorParameterTypeQualifiedNames(constructor) ?: return null
        return ResolvedConstructorCall(baseClass.jvmBinaryName ?: return null, parameterTypes)
    }

    /**
     * The class whose constructor the constructor of the anonymous class [aClass] calls, through the checks of
     * [resolveAnonymousSuperCall] but without its signature, so that the body of an enum constant, which calls a
     * constructor of its enum whatever the bytecode target, counts.
     */
    fun anonymousSuperClass(aClass: PsiAnonymousClass): PsiClass? {
        if (aClass is PsiEnumConstantInitializer) return aClass.enumConstant.containingClass
        val (baseClass, _) = aClass.checkedBaseConstructor() ?: return null
        // An anonymous class of an interface extends Object.
        return if (baseClass.isInterface) aClass.superClass else baseClass
    }

    /**
     * The base type of this anonymous class and the declared constructor that its creation selects, which is `null` for an
     * implicit default constructor and for an interface, or `null` when the creation is known not to compile.
     */
    private fun PsiAnonymousClass.checkedBaseConstructor(): Pair<PsiClass, PsiMethod?>? {
        if (this is PsiEnumConstantInitializer) return null
        val expression = parent as? PsiNewExpression ?: return null
        val baseResult = baseClassReference.advancedResolve(false)
        if (!baseResult.isValidResult || !baseResult.isAccessible) return null
        val baseClass = (baseResult.element as? PsiClass)?.takeUnless { it is PsiTypeParameter } ?: return null
        if (baseClass.isInterface) return if (expression.hasEmptyCompleteArgumentList()) baseClass to null else null
        if (!baseClass.isExtendable()) return null
        val constructor = expression.resolveConstructor()?.takeIf { it.ownerDeclaresConstructors() }
        if (constructor == null) {
            if (baseClass.constructors.isNotEmpty() || !expression.hasEmptyCompleteArgumentList()) return null
        } else if (!expression.resolveMethodGenerics().isValidResult || constructor.containingClass != baseClass) {
            return null
        }
        if (!baseClass.hasEnclosingInstanceAt(expression, expression.qualifier)) return null
        return baseClass to constructor
    }

    /**
     * The `close()` call that javac (`Lower.makeTwrTry`) generates for [resource] of a try-with-resources statement,
     * on the erased static type of the resource, or on `AutoCloseable` when that erasure is not one, as for a type
     * variable whose first bound is not. `null` when javac's erasure is not proven, as for an intersection type that
     * `var` infers, or the resource is known not to compile.
     */
    fun resolveResourceClose(resource: PsiResourceListElement): ResolvedMethodCall? {
        val type = when (resource) {
            is PsiResourceVariable -> resource.type
            is PsiResourceExpression -> resource.expression.type
            else -> null
        } as? PsiClassType ?: return null
        if (type.resolve()?.isAutoCloseable() != true) return null
        val erasure = PsiUtil.resolveClassInClassTypeOnly(TypeConversionUtil.erasure(type)) ?: return null
        val owner = if (erasure.isAutoCloseable()) erasure.jvmBinaryName else CommonClassNames.JAVA_LANG_AUTO_CLOSEABLE
        return ResolvedMethodCall(owner ?: return null, "close", emptyList())
    }

    private fun PsiClass.isAutoCloseable(): Boolean = qualifiedName == CommonClassNames.JAVA_LANG_AUTO_CLOSEABLE ||
        InheritanceUtil.isInheritor(this, true, CommonClassNames.JAVA_LANG_AUTO_CLOSEABLE)

    /**
     * The class whose constructor [expression] calls, through the same checks as [resolveNewExpression] but without
     * its signature, or `null` for an anonymous class or a call that is known not to compile.
     */
    fun constructedClass(expression: PsiNewExpression): PsiClass? = expression.checkedConstructor()?.first

    /**
     * The class whose constructor the `this(...)` or `super(...)` call [call] runs, through the same checks as
     * [resolveExplicitConstructorCall] but without its signature, or `null` for any other call or a call that is known
     * not to compile.
     */
    fun constructedClass(call: PsiMethodCallExpression): PsiClass? = call.checkedConstructor()?.first

    /**
     * The field [reference] accesses, or `null` when the access does not compile: the platform also resolves an
     * inaccessible field and an instance field named from a static context, which javac rejects (#299).
     */
    fun accessedField(reference: PsiReferenceExpression): PsiField? = (reference.resolve() as? PsiField)?.takeIf {
        reference.advancedResolve(false).isValidResult
    }

    /**
     * The method [call] calls, or `null` when the call does not compile: the platform also resolves a call to its best
     * candidate when the arguments fit no method or the method is inaccessible or needs an instance (#299).
     */
    fun calledMethod(call: PsiMethodCallExpression): PsiMethod? = call.resolveMethod()?.takeIf { call.resolveMethodGenerics().isValidResult }

    fun matches(condition: ConditionExpr.AccessField, access: ResolvedFieldAccess): Boolean = condition.ownerQualifiedName == access.ownerQualifiedName &&
        condition.fieldName == access.fieldName

    fun matches(condition: ConditionExpr.CallMethod, call: ResolvedMethodCall): Boolean = condition.ownerQualifiedName == call.ownerQualifiedName &&
        condition.methodName == call.methodName &&
        condition.parameterTypeQualifiedNames == call.parameterTypeQualifiedNames

    fun matches(condition: ConditionExpr.CallConstructor, call: ResolvedConstructorCall): Boolean = condition.ownerQualifiedName == call.ownerQualifiedName &&
        condition.parameterTypeQualifiedNames == call.parameterTypeQualifiedNames

    /**
     * The created class and the declared constructor the call resolves to, which is `null` for an implicit default
     * constructor, or `null` when the call is known not to compile. A call of an implicit default constructor is checked
     * for its arguments, an abstract class, and access. A call of a declared constructor must be a valid resolve result,
     * which the platform also returns for arguments that fit no constructor and for an inaccessible one (#299), and the
     * class must be instantiable there: not abstract, and with the enclosing instance of an inner class.
     */
    private fun PsiNewExpression.checkedConstructor(): Pair<PsiClass, PsiMethod?>? {
        if (anonymousClass != null) return null
        val constructor = resolveConstructor()?.takeIf { it.ownerDeclaresConstructors() }
            ?: return implicitDefaultConstructorClass()?.let { it to null }
        if (!resolveMethodGenerics().isValidResult) return null
        val targetClass = constructor.containingClass ?: return null
        if (!targetClass.canInstantiateAt(this)) return null
        return targetClass to constructor
    }

    /** The class whose constructor this `this(...)` or `super(...)` call runs, with the constructor and the checks as in [PsiNewExpression.checkedConstructor]. */
    private fun PsiMethodCallExpression.checkedConstructor(): Pair<PsiClass, PsiMethod?>? {
        val referenceName = methodExpression.referenceName
        if (referenceName != "this" && referenceName != "super") return null
        val constructor = resolveMethod()?.takeIf { it.isConstructor && it.ownerDeclaresConstructors() }
            ?: return implicitDefaultSuperConstructorClass(referenceName)?.let { it to null }
        if (!resolveMethodGenerics().isValidResult) return null
        val targetClass = constructor.containingClass ?: return null
        if (referenceName == "super" && !targetClass.hasValidSuperEnclosingInstance(this)) return null
        return targetClass to constructor
    }

    private fun PsiNewExpression.implicitDefaultConstructorClass(): PsiClass? {
        if (!hasEmptyCompleteArgumentList()) return null
        val classResult = classReference?.advancedResolve(false) ?: return null
        if (!classResult.isValidResult || !classResult.isAccessible) return null
        val targetClass = classResult.element as? PsiClass ?: return null
        return targetClass.takeIf { it.hasImplicitDefaultConstructor() && it.canInstantiateAt(this) }
    }

    private fun PsiMethodCallExpression.implicitDefaultSuperConstructorClass(referenceName: String): PsiClass? {
        if (referenceName != "super" || !hasEmptyCompleteArgumentList()) return null
        val enclosingConstructor = PsiTreeUtil.getParentOfType(this, PsiMethod::class.java) ?: return null
        if (!enclosingConstructor.isConstructor ||
            JavaPsiConstructorUtil.findThisOrSuperCallInConstructor(enclosingConstructor) != this
        ) {
            return null
        }
        val sourceClass = enclosingConstructor.containingClass?.takeUnless { it.isEnum || it.isRecord } ?: return null
        val targetClass = sourceClass.accessibleDirectSuperClass() ?: return null
        return targetClass.takeIf { it.hasImplicitDefaultConstructor() && it.hasValidSuperEnclosingInstance(this) }
    }

    private fun com.intellij.psi.PsiCall.hasEmptyCompleteArgumentList(): Boolean {
        if (PsiTreeUtil.findChildOfType(this, PsiErrorElement::class.java) != null) return false
        return argumentList?.expressions?.isEmpty() == true
    }

    /**
     * True when the class of [this] has constructors of its own. From IntelliJ IDEA 2025.3 the platform resolves a
     * constructor call of a class without constructors to a synthesized default constructor whatever the arguments,
     * the accessibility, or the abstractness of the class, so such a result proves nothing and the call takes the
     * checked implicit default constructor path instead. The canonical constructor of a record is one of the
     * record's constructors and stays trusted.
     */
    private fun PsiMethod.ownerDeclaresConstructors(): Boolean = containingClass?.constructors?.isNotEmpty() == true

    private fun PsiClass.hasImplicitDefaultConstructor(): Boolean = constructors.isEmpty() &&
        this !is PsiTypeParameter &&
        !isInterface &&
        !isAnnotationType &&
        !isEnum &&
        !isRecord

    /**
     * The `super()` call that javac inserts at [place], in the constructor of [this] that delegates to no other: the
     * fixed `Enum(String, int)` of an enum and `Record()` of a record, otherwise the constructor of the direct
     * superclass without parameters. A superclass whose only constructors take varargs gives `null`, like any call that
     * is known not to compile: an inaccessible constructor, a superclass that cannot be extended, or a missing
     * enclosing instance of an inner superclass.
     */
    private fun PsiClass.implicitSuperCall(place: PsiElement): ResolvedConstructorCall? {
        if (isEnum) return ResolvedConstructorCall(CommonClassNames.JAVA_LANG_ENUM, listOf(CommonClassNames.JAVA_LANG_STRING, "int"))
        if (isRecord) return ResolvedConstructorCall(CommonClassNames.JAVA_LANG_RECORD, emptyList())
        val superClass = extendedSuperClassAt(place) ?: return null
        val superConstructors = superClass.constructors
        val constructor = if (superConstructors.isEmpty()) {
            null
        } else {
            superConstructors.singleOrNull { it.parameterList.isEmpty }?.takeIf { it.isAccessibleAt(place) } ?: return null
        }
        val parameterTypes = superClass.constructorParameterTypeQualifiedNames(constructor) ?: return null
        return ResolvedConstructorCall(superClass.jvmBinaryName ?: return null, parameterTypes)
    }

    /**
     * The class whose constructor the call of [implicitSuperCall] runs. Which constructor it is does not matter here, so
     * one that takes only varargs counts as well.
     */
    private fun PsiClass.implicitSuperClass(place: PsiElement): PsiClass? {
        if (isEnum || isRecord) return superClass
        val superClass = extendedSuperClassAt(place) ?: return null
        val superConstructors = superClass.constructors
        val callable = superConstructors.isEmpty() ||
            superConstructors.any { (it.parameterList.isEmpty || (it.isVarArgs && it.parameterList.parametersCount == 1)) && it.isAccessibleAt(place) }
        return superClass.takeIf { callable }
    }

    /** The direct superclass of [this], when a class can extend it and [place] provides its enclosing instance, if any. */
    private fun PsiClass.extendedSuperClassAt(place: PsiElement): PsiClass? = accessibleDirectSuperClass()
        ?.takeIf { it.isExtendable() && it.hasEnclosingInstanceAt(place, qualifier = null) }

    private fun PsiMethod.isAccessibleAt(place: PsiElement): Boolean = JavaPsiFacade.getInstance(project).resolveHelper.isAccessible(this, place, null)

    /** True when a class can extend [this]: an ordinary class that is not `final`. */
    private fun PsiClass.isExtendable(): Boolean = this !is PsiTypeParameter &&
        !isInterface &&
        !isEnum &&
        !isRecord &&
        !hasModifierProperty(PsiModifier.FINAL)

    private fun PsiClass.canInstantiateAt(expression: PsiNewExpression): Boolean = !hasModifierProperty(PsiModifier.ABSTRACT) &&
        hasEnclosingInstanceAt(expression, expression.qualifier)

    private fun PsiClass.hasValidSuperEnclosingInstance(call: PsiMethodCallExpression): Boolean = hasEnclosingInstanceAt(call, call.methodExpression.qualifierExpression)

    /**
     * True when the constructor of [this] can be called at [place]: it is no inner class, or [qualifier] or, without
     * one, an enclosing class of [place] provides its enclosing instance.
     */
    private fun PsiClass.hasEnclosingInstanceAt(place: PsiElement, qualifier: PsiExpression?): Boolean {
        if (!PsiUtil.isInnerClass(this)) return true
        val enclosingClass = containingClass ?: return false
        if (qualifier == null) return InheritanceUtil.hasEnclosingInstanceInScope(enclosingClass, place, false, false)
        return qualifier.type.isEnclosingInstanceOf(enclosingClass)
    }

    private fun PsiType?.isEnclosingInstanceOf(enclosingClass: PsiClass): Boolean {
        val qualifierClass = this?.let { PsiUtil.resolveClassInType(TypeConversionUtil.erasure(it)) } ?: return false
        return InheritanceUtil.isInheritorOrSelf(qualifierClass, enclosingClass, true)
    }

    private fun PsiClass.constructorParameterTypeQualifiedNames(constructor: PsiMethod? = null): List<String>? {
        if (jvmBinaryName == null) return null
        val sourceParameters = constructor?.rawParameterTypeQualifiedNames().orEmpty()
        if (!PsiUtil.isInnerClass(this)) return sourceParameters
        // Compiled PSI may hide or expose synthetic parameters; source alone cannot prove that shape.
        if (this is PsiCompiledElement || containingFile !is PsiJavaFile) return null
        val enclosingType = containingClass?.jvmBinaryName ?: return null
        return listOf(enclosingType) + sourceParameters
    }

    private fun PsiClass.accessibleDirectSuperClass(): PsiClass? {
        val explicitSuperReferences = extendsList?.referenceElements.orEmpty()
        if (explicitSuperReferences.isEmpty()) {
            return superClass?.takeIf { it.qualifiedName == "java.lang.Object" }
        }
        val result = explicitSuperReferences.singleOrNull()?.advancedResolve(false) ?: return null
        if (!result.isValidResult || !result.isAccessible) return null
        return result.element as? PsiClass
    }

    private fun PsiMethod.rawParameterTypeQualifiedNames(): List<String> = parameterList.parameters.map { parameter ->
        parameter.type.erasedJvmTypeName()
    }
}
