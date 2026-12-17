package io.github.archunitlens.rules.evaluator

import com.intellij.psi.CommonClassNames
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiCaseLabelElementList
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiCompiledElement
import com.intellij.psi.PsiEnumConstant
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.PsiPrimitiveType
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiStatement
import com.intellij.psi.PsiType
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.util.InheritanceUtil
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

    private fun PsiClass.canInstantiateAt(expression: PsiNewExpression): Boolean {
        if (hasModifierProperty(PsiModifier.ABSTRACT)) return false
        if (!PsiUtil.isInnerClass(this)) return true
        val enclosingClass = containingClass ?: return false
        val qualifier = expression.qualifier
            ?: return InheritanceUtil.hasEnclosingInstanceInScope(enclosingClass, expression, false, false)
        return qualifier.type.isEnclosingInstanceOf(enclosingClass)
    }

    private fun PsiClass.hasValidSuperEnclosingInstance(call: PsiMethodCallExpression): Boolean {
        if (!PsiUtil.isInnerClass(this)) return true
        val enclosingClass = containingClass ?: return false
        val qualifier = call.methodExpression.qualifierExpression
            ?: return InheritanceUtil.hasEnclosingInstanceInScope(enclosingClass, call, false, false)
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
