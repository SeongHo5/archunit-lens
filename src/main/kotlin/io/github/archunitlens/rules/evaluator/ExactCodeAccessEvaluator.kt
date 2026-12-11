package io.github.archunitlens.rules.evaluator

import com.intellij.psi.CommonClassNames
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiCaseLabelElementList
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiCompiledElement
import com.intellij.psi.PsiEllipsisType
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
        val field = reference.resolve() as? PsiField ?: return null
        // Constant-variable reads are inlined; assignments still represent field accesses.
        if (reference.isInlinedConstantRead(field)) return null
        // Case labels are compiled into a synthetic switch-map class and annotation values are not accesses.
        if (reference.isCaseLabelOrAnnotationValue()) return null
        val ownerQualifiedName = SymbolicAccessOwner.of(reference, field).qualifiedNameOrNull ?: return null
        return ResolvedFieldAccess(ownerQualifiedName, field.name)
    }

    private fun PsiReferenceExpression.isCaseLabelOrAnnotationValue(): Boolean = PsiTreeUtil.getParentOfType(
        this,
        true,
        PsiCaseLabelElementList::class.java,
        PsiAnnotation::class.java,
        PsiStatement::class.java,
        PsiMember::class.java,
    ).let { it is PsiCaseLabelElementList || it is PsiAnnotation }

    fun resolveMethodCall(call: PsiMethodCallExpression): ResolvedMethodCall? {
        val method = call.resolveMethod()?.takeUnless(PsiMethod::isConstructor) ?: return null
        val ownerQualifiedName = SymbolicAccessOwner.of(call.methodExpression, method).qualifiedNameOrNull ?: return null
        return ResolvedMethodCall(
            ownerQualifiedName = ownerQualifiedName,
            methodName = method.name,
            parameterTypeQualifiedNames = method.rawParameterTypeQualifiedNames(),
        )
    }

    fun resolveNewExpression(expression: PsiNewExpression): ResolvedConstructorCall? {
        if (expression.anonymousClass != null) return null
        val constructor = expression.resolveConstructor()
        if (constructor != null) {
            val ownerQualifiedName = expression.type?.erasureText() ?: return null
            val targetClass = constructor.containingClass ?: return null
            if (PsiUtil.isInnerClass(targetClass) && !targetClass.canInstantiateAt(expression)) return null
            val parameterTypes = targetClass.constructorParameterTypeQualifiedNames(constructor) ?: return null
            return ResolvedConstructorCall(ownerQualifiedName, parameterTypes)
        }
        return expression.resolveImplicitDefaultConstructor()
    }

    fun resolveExplicitConstructorCall(call: PsiMethodCallExpression): ResolvedConstructorCall? {
        val referenceName = call.methodExpression.referenceName
        if (referenceName != "this" && referenceName != "super") return null
        val constructor = call.resolveMethod()?.takeIf(PsiMethod::isConstructor)
        if (constructor == null) return call.resolveImplicitDefaultSuperConstructor(referenceName)
        val ownerQualifiedName = if (referenceName == "this") {
            PsiTreeUtil.getParentOfType(call, PsiClass::class.java)?.qualifiedName
        } else {
            constructor.containingClass?.qualifiedName
        } ?: return null
        val targetClass = constructor.containingClass ?: return null
        if (referenceName == "super" && !targetClass.hasValidSuperEnclosingInstance(call)) return null
        val parameterTypes = targetClass.constructorParameterTypeQualifiedNames(constructor) ?: return null
        return ResolvedConstructorCall(ownerQualifiedName, parameterTypes)
    }

    fun matches(condition: ConditionExpr.AccessField, access: ResolvedFieldAccess): Boolean = condition.ownerQualifiedName == access.ownerQualifiedName &&
        condition.fieldName == access.fieldName

    fun matches(condition: ConditionExpr.CallMethod, call: ResolvedMethodCall): Boolean = condition.ownerQualifiedName == call.ownerQualifiedName &&
        condition.methodName == call.methodName &&
        condition.parameterTypeQualifiedNames == call.parameterTypeQualifiedNames

    fun matches(condition: ConditionExpr.CallConstructor, call: ResolvedConstructorCall): Boolean = condition.ownerQualifiedName == call.ownerQualifiedName &&
        condition.parameterTypeQualifiedNames == call.parameterTypeQualifiedNames

    private fun PsiNewExpression.resolveImplicitDefaultConstructor(): ResolvedConstructorCall? {
        if (!hasEmptyCompleteArgumentList()) return null
        val classResult = classReference?.advancedResolve(false) ?: return null
        if (!classResult.isValidResult || !classResult.isAccessible) return null
        val targetClass = classResult.element as? PsiClass ?: return null
        if (!targetClass.hasImplicitDefaultConstructor() || !targetClass.canInstantiateAt(this)) return null
        val parameterTypes = targetClass.constructorParameterTypeQualifiedNames() ?: return null
        return ResolvedConstructorCall(targetClass.qualifiedName ?: return null, parameterTypes)
    }

    private fun PsiMethodCallExpression.resolveImplicitDefaultSuperConstructor(
        referenceName: String,
    ): ResolvedConstructorCall? {
        if (referenceName != "super" || !hasEmptyCompleteArgumentList()) return null
        val enclosingConstructor = PsiTreeUtil.getParentOfType(this, PsiMethod::class.java) ?: return null
        if (!enclosingConstructor.isConstructor ||
            JavaPsiConstructorUtil.findThisOrSuperCallInConstructor(enclosingConstructor) != this
        ) {
            return null
        }
        val sourceClass = enclosingConstructor.containingClass?.takeUnless { it.isEnum || it.isRecord } ?: return null
        val targetClass = sourceClass.accessibleDirectSuperClass() ?: return null
        if (!targetClass.hasImplicitDefaultConstructor() || !targetClass.hasValidSuperEnclosingInstance(this)) return null
        val parameterTypes = targetClass.constructorParameterTypeQualifiedNames() ?: return null
        return ResolvedConstructorCall(targetClass.qualifiedName ?: return null, parameterTypes)
    }

    private fun com.intellij.psi.PsiCall.hasEmptyCompleteArgumentList(): Boolean {
        if (PsiTreeUtil.findChildOfType(this, PsiErrorElement::class.java) != null) return false
        return argumentList?.expressions?.isEmpty() == true
    }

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
        if (qualifiedName == null) return null
        val sourceParameters = constructor?.rawParameterTypeQualifiedNames().orEmpty()
        if (!PsiUtil.isInnerClass(this)) return sourceParameters
        // Compiled PSI may hide or expose synthetic parameters; source alone cannot prove that shape.
        if (this is PsiCompiledElement || containingFile !is PsiJavaFile) return null
        val enclosingType = containingClass?.qualifiedName ?: return null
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
        parameter.type.erasureText()
    }

    private fun PsiType.erasureText(): String {
        val arrayType = (this as? PsiEllipsisType)?.toArrayType() ?: this
        return TypeConversionUtil.erasure(arrayType).canonicalText
    }
}
