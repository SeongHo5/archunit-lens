package io.github.archunitlens.rules

import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiArrayAccessExpression
import com.intellij.psi.PsiArrayType
import com.intellij.psi.PsiClassObjectAccessExpression
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiLambdaExpression
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.PsiParenthesizedExpression
import com.intellij.psi.PsiPrimitiveType
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiType
import com.intellij.psi.util.TypeConversionUtil

/**
 * A single static ArchUnit DSL method call extracted from a PSI initializer.
 */
data class RawCall(
    val name: String,
    val arguments: List<RawArgument>,
) {
    val stringArgs: List<String>
        get() = arguments.filterIsInstance<RawArgument.StringLiteral>().map { it.value }

    val classLiteralArgs: List<String>
        get() = arguments.filterIsInstance<RawArgument.ClassLiteral>().map { it.canonicalName }
}

/** Ordered, PSI-free argument fact retained for fail-closed rule parsing. */
sealed interface RawArgument {
    val position: Int

    /**
     * A String argument whose value is known without running code: a string literal, or a compile-time constant
     * expression (JLS 15.29) such as a `static final String` field of any class or a concatenation of constants,
     * marked [fromConstant]. Both are read the same way wherever a DSL method expects a String.
     */
    data class StringLiteral(
        override val position: Int,
        val value: String,
        val fromConstant: Boolean = false,
    ) : RawArgument

    /** [resolvedQualifiedName] is the JVM binary name of the resolved type (`pkg.Outer$Nested`, `int[]`). */
    data class ClassLiteral(
        override val position: Int,
        val canonicalName: String,
        val resolvedQualifiedName: String? = null,
    ) : RawArgument

    data class Reference(
        override val position: Int,
        val text: String,
    ) : RawArgument

    data class NestedCall(
        override val position: Int,
        val methodName: String?,
    ) : RawArgument

    data class Lambda(
        override val position: Int,
    ) : RawArgument

    data class CustomExpression(
        override val position: Int,
        val text: String,
    ) : RawArgument
}

/** What this argument is, for an [UnsupportedReason.UnsupportedArgument]. */
internal fun RawArgument.kindName(): String = when (this) {
    is RawArgument.StringLiteral -> if (fromConstant) "string constant" else "string literal"
    is RawArgument.ClassLiteral -> "class literal"
    is RawArgument.Reference -> "dynamic reference"
    is RawArgument.NestedCall -> "helper call"
    is RawArgument.Lambda -> "lambda"
    is RawArgument.CustomExpression -> "custom expression"
}

/**
 * Extracts ArchUnit DSL calls in source order without executing user code.
 */
object RawCallExtractor {
    /** The package of every ArchUnit class, which tells an unsupported ArchUnit method from an unknown one. */
    private const val ARCHUNIT_PACKAGE_PREFIX = "com.tngtech.archunit."

    /**
     * Whether [call] resolves to exactly one valid static method of the ArchUnit class that owns the entry point of its
     * name ([DslEntryPoint.owner]).
     */
    internal fun isArchUnitEntryPoint(call: PsiMethodCallExpression): Boolean {
        val owner = ARCHUNIT_ENTRY_POINTS_BY_NAME[call.methodExpression.referenceName]?.owner ?: return false
        val method = call.uniqueMethod() ?: return false
        return method.hasModifierProperty(PsiModifier.STATIC) && method.containingClass?.qualifiedName == owner.qualifiedName
    }

    /**
     * Whether [call] resolves to exactly one valid instance method of `ArchRuleDefinition.Creator`, the object that
     * `priority(...)` returns, whose entry points begin a rule as the static methods of the same name do.
     */
    internal fun isArchUnitCreatorEntryPoint(call: PsiMethodCallExpression): Boolean = call.uniqueMethod()?.let { method ->
        !method.hasModifierProperty(PsiModifier.STATIC) &&
            method.containingClass?.qualifiedName == "${EntryPointOwner.ARCH_RULE_DEFINITION.qualifiedName}.Creator"
    } == true

    /** Whether [call] may resolve to a method of any ArchUnit class. */
    internal fun resolvesToArchUnitMethod(call: PsiMethodCallExpression): Boolean = call.methodExpression.multiResolve(false).any { result ->
        (result.element as? PsiMethod)?.containingClass?.qualifiedName?.startsWith(ARCHUNIT_PACKAGE_PREFIX) == true
    }

    private fun PsiMethodCallExpression.uniqueMethod(): PsiMethod? {
        val result = methodExpression.multiResolve(false).singleOrNull() ?: return null
        if (!result.isValidResult) return null
        return result.element as? PsiMethod
    }

    /**
     * Returns extracted calls with their short-lived PSI source for parser-only
     * literal resolution. Callers must not retain the PSI half in rule metadata.
     */
    internal fun callsWithSource(expression: PsiExpression): List<Pair<RawCall, PsiMethodCallExpression>> {
        val calls = mutableListOf<RawCall>()
        val sourceCalls = mutableListOf<PsiMethodCallExpression>()
        var current = expression.unwrapped() as? PsiMethodCallExpression
        while (current != null) {
            current.methodExpression.referenceName?.let { methodName ->
                calls += RawCall(
                    name = methodName,
                    arguments = current.argumentList.expressions.mapIndexed { index, argument ->
                        argument.toRawArgument(index)
                    },
                )
                sourceCalls += current
            }
            current = current.methodExpression.qualifierExpression?.unwrapped() as? PsiMethodCallExpression
        }
        return calls.asReversed().zip(sourceCalls.asReversed())
    }

    private fun PsiExpression.toRawArgument(position: Int): RawArgument = when (this) {
        is PsiLiteralExpression -> (value as? String)
            ?.let { RawArgument.StringLiteral(position, it) }
            ?: RawArgument.CustomExpression(position, text)
        is PsiClassObjectAccessExpression -> RawArgument.ClassLiteral(
            position,
            operand.type.canonicalText,
            operand.type.resolvedClassLiteralName(),
        )
        is PsiMethodCallExpression -> RawArgument.NestedCall(position, methodExpression.referenceName)
        is PsiLambdaExpression -> RawArgument.Lambda(position)
        is PsiNewExpression -> RawArgument.CustomExpression(position, text)
        is PsiArrayAccessExpression -> RawArgument.Reference(position, text)
        else -> constantString()?.let { RawArgument.StringLiteral(position, it, fromConstant = true) }
            ?: if (this is PsiReferenceExpression) RawArgument.Reference(position, text) else RawArgument.CustomExpression(position, text)
    }

    /**
     * The value javac inlines for a compile-time constant String expression, read from PSI without running code; `null`
     * for any other expression, such as a non-`final` field or a `final` field with a non-constant initializer.
     */
    private fun PsiExpression.constantString(): String? = JavaPsiFacade.getInstance(project)
        .constantEvaluationHelper
        .computeConstantExpression(this) as? String

    private fun PsiExpression.unwrapped(): PsiExpression = when (this) {
        is PsiParenthesizedExpression -> expression?.unwrapped() ?: this
        else -> this
    }

    private fun PsiType.resolvedClassLiteralName(): String? = when (this) {
        is PsiPrimitiveType -> canonicalText
        is PsiArrayType -> componentType.resolvedClassLiteralName()?.plus("[]")
        else -> (TypeConversionUtil.erasure(this) as? PsiClassType)?.resolve()?.jvmBinaryName
    }
}
