package io.github.archunitlens.rules

import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiConditionalExpression
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiField
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiTypeCastExpression
import com.intellij.psi.SmartPointerManager
import com.intellij.psi.util.InheritanceUtil
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.PsiUtil

/**
 * Finds the `@ArchTest` fields and methods of a Java file and tells the ones the conservative parser can read apart
 * from the ones that are only listed.
 */
object ArchRuleSourceFinder {
    /**
     * Lightweight prefilter for files that can contain `@ArchTest` members, including `@ArchTest ArchTests` fields.
     * The text check avoids walking PSI trees for ordinary Java files during project-level discovery; a file that
     * mentions `ArchTest` is a candidate only when it holds an annotation written as `ArchTest`, so a file that only
     * declares or imports the annotation is not. The precise checks stay in [findInFile].
     */
    fun mayContainArchRuleSources(file: PsiJavaFile): Boolean = file.text.contains(ARCH_TEST_SIMPLE_NAME) &&
        !PsiTreeUtil.processElements(file, PsiAnnotation::class.java) { it.nameReferenceElement?.referenceName != ARCH_TEST_SIMPLE_NAME }

    /**
     * Returns one source per `@ArchTest` field or method of [file] that does not carry `@ArchIgnore` itself, directly or
     * as a meta-annotation, in source order. A member of an `@ArchIgnore`d class is returned with
     * [ArchTestSource.declaringClassIgnored], because a test class that inherits or includes it still runs it.
     *
     * Only a `static final` field declared as `ArchRule` whose initializer is a method call chain becomes an
     * [ArchRuleSource]; every other shape becomes an [UnsupportedArchTestSource]. Those are reported only when the
     * annotation resolves to ArchUnit's `@ArchTest`, so an unresolved or unrelated annotation adds nothing beyond the
     * evaluable fields it was always read from.
     */
    fun findInFile(file: PsiFile): List<ArchTestSource> = PsiTreeUtil.findChildrenOfAnyType(file, PsiField::class.java, PsiMethod::class.java)
        .mapNotNull(::sourceOf)

    private fun sourceOf(member: PsiMember): ArchTestSource? {
        if (member is PsiMethod && member.isConstructor) return null
        val annotation = member.modifierList?.annotations?.firstOrNull { it.isArchTestAnnotation() } ?: return null
        val ignoreReader = ExecutionFactsReader()
        if (ignoreReader.isArchIgnored(member)) return null
        val name = member.name ?: return null
        val field = member as? PsiField
        val shape = field?.unsupportedShape() ?: UnsupportedDeclarationShape.ARCH_TEST_METHOD.takeIf { member is PsiMethod }
        val declaringClass = member.containingClass
        val analyzeScope = declaringClass?.analyzeScope() ?: AnalyzeScope.All
        val declaringClassName = declaringClass?.jvmBinaryName
        val declaringClassIgnored = declaringClass?.let(ignoreReader::isArchIgnored) == true
        if (field != null && shape == null) {
            return ArchRuleSource(
                ruleName = name,
                fieldPointer = SmartPointerManager.createPointer(field),
                initializer = field.initializer ?: return null,
                analyzeScope = analyzeScope,
                declaringClassName = declaringClassName,
                declaringClassIgnored = declaringClassIgnored,
            )
        }
        if (shape == null || !annotation.resolvesTo(ARCH_TEST_FQN)) return null
        return UnsupportedArchTestSource(
            ruleName = name,
            memberPointer = SmartPointerManager.createPointer(member),
            shape = shape,
            initializer = field?.initializer,
            analyzeScope = analyzeScope,
            declaringClassName = declaringClassName,
            memberKind = if (member is PsiMethod) RuleMemberKind.METHOD else RuleMemberKind.FIELD,
            declaringClassIgnored = declaringClassIgnored,
        )
    }

    /** The first shape in [UnsupportedDeclarationShape] order that keeps this field from being evaluated, or `null`. */
    private fun PsiField.unsupportedShape(): UnsupportedDeclarationShape? {
        val declaredType = declaredRuleType()
        return when {
            declaredType == DeclaredRuleType.ARCH_TESTS -> when (initializer?.let(::archTestsInclusionTarget)) {
                is InclusionTarget.Resolved -> UnsupportedDeclarationShape.RULE_LIBRARY_INCLUSION
                else -> UnsupportedDeclarationShape.UNRESOLVED_RULE_LIBRARY_INCLUSION
            }
            declaredType == DeclaredRuleType.OTHER -> UnsupportedDeclarationShape.NOT_AN_ARCH_RULE_TYPE
            !hasModifierProperty(PsiModifier.STATIC) -> UnsupportedDeclarationShape.NOT_STATIC
            !hasModifierProperty(PsiModifier.FINAL) -> UnsupportedDeclarationShape.NOT_FINAL
            declaredType == DeclaredRuleType.ARCH_RULE_SUBTYPE -> UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE
            else -> initializerShape(initializer)
        }
    }

    private fun initializerShape(initializer: PsiExpression?): UnsupportedDeclarationShape? {
        if (initializer == null) return UnsupportedDeclarationShape.NO_INITIALIZER
        return when (PsiUtil.skipParenthesizedExprDown(initializer)) {
            is PsiTypeCastExpression, is PsiConditionalExpression -> UnsupportedDeclarationShape.WRAPPED_INITIALIZER
            is PsiReferenceExpression -> UnsupportedDeclarationShape.REFERENCE_INITIALIZER
            else -> UnsupportedDeclarationShape.OTHER_INITIALIZER.takeIf { RawCallExtractor.callsWithSource(initializer).isEmpty() }
        }
    }

    /**
     * Classifies the declared type by its resolved class hierarchy, as ArchUnit assigns the field value to `ArchRule`
     * or `ArchTests`. A type that does not resolve counts as `ArchRule` only when it is written as ArchUnit's
     * `ArchRule`, as it always did.
     */
    private fun PsiField.declaredRuleType(): DeclaredRuleType {
        val declaredClass = (type as? PsiClassType)?.resolve()
            ?: return if (isWrittenAsArchRule()) DeclaredRuleType.ARCH_RULE else DeclaredRuleType.OTHER
        return when {
            declaredClass.qualifiedName == ARCH_RULE_FQN -> DeclaredRuleType.ARCH_RULE
            declaredClass.qualifiedName == ARCH_TESTS_FQN -> DeclaredRuleType.ARCH_TESTS
            InheritanceUtil.isInheritor(declaredClass, ARCH_RULE_FQN) -> DeclaredRuleType.ARCH_RULE_SUBTYPE
            else -> DeclaredRuleType.OTHER
        }
    }

    private enum class DeclaredRuleType {
        ARCH_RULE,
        ARCH_RULE_SUBTYPE,
        ARCH_TESTS,
        OTHER,
    }

    private fun PsiAnnotation.resolvesTo(annotationQualifiedName: String): Boolean {
        val reference = nameReferenceElement ?: return false
        if (reference.referenceName != annotationQualifiedName.substringAfterLast('.')) return false
        val annotationClass = reference.resolve() as? PsiClass ?: return false
        return annotationClass.isAnnotationType && annotationClass.qualifiedName == annotationQualifiedName
    }

    /**
     * Scope of the `@AnalyzeClasses` placed directly on this class, or [AnalyzeScope.All] without one. Project discovery
     * replaces it with the effective scope of the rule's execution paths.
     */
    private fun PsiClass.analyzeScope(): AnalyzeScope {
        val annotation = modifierList?.annotations?.firstOrNull { it.isAnalyzeClassesAnnotation() } ?: return AnalyzeScope.All
        val packageName = (containingFile as? PsiJavaFile)?.packageName ?: return AnalyzeScope.Unknown
        return annotation.analyzeScopeTemplate().resolveFor(packageName)
    }

    private fun PsiField.isWrittenAsArchRule(): Boolean {
        val typeText = type.canonicalText
        return typeText == ARCH_RULE_FQN || (typeText == "ArchRule" && containingJavaFile().imports(ARCH_RULE_FQN))
    }

    private fun PsiField.containingJavaFile(): PsiJavaFile? = containingFile as? PsiJavaFile

    private const val ARCH_RULE_FQN = "com.tngtech.archunit.lang.ArchRule"
}
