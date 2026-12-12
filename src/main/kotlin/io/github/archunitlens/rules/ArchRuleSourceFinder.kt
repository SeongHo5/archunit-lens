package io.github.archunitlens.rules

import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiAnnotationMemberValue
import com.intellij.psi.PsiArrayInitializerMemberValue
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassObjectAccessExpression
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiConditionalExpression
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiField
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiImportStatement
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
    fun mayContainArchRuleSources(file: PsiJavaFile): Boolean = file.text.contains(ARCH_TEST_NAME) &&
        !PsiTreeUtil.processElements(file, PsiAnnotation::class.java) { it.nameReferenceElement?.referenceName != ARCH_TEST_NAME }

    /**
     * Returns one source per `@ArchTest` field or method of [file] that is not `@ArchIgnore`d, in source order.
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
        if (member.isArchIgnored()) return null
        val name = member.name ?: return null
        val field = member as? PsiField
        val shape = field?.unsupportedShape() ?: UnsupportedDeclarationShape.ARCH_TEST_METHOD.takeIf { member is PsiMethod }
        val analyzeScope = member.containingClass?.analyzeScope() ?: AnalyzeScope.All
        if (field != null && shape == null) {
            return ArchRuleSource(
                ruleName = name,
                fieldPointer = SmartPointerManager.createPointer(field),
                initializer = field.initializer ?: return null,
                analyzeScope = analyzeScope,
            )
        }
        if (shape == null || !annotation.resolvesTo(ARCH_TEST_FQN)) return null
        return UnsupportedArchTestSource(
            ruleName = name,
            memberPointer = SmartPointerManager.createPointer(member),
            shape = shape,
            initializer = field?.initializer,
            analyzeScope = analyzeScope,
        )
    }

    /** The first shape in [UnsupportedDeclarationShape] order that keeps this field from being evaluated, or `null`. */
    private fun PsiField.unsupportedShape(): UnsupportedDeclarationShape? {
        val declaredType = declaredRuleType()
        return when {
            declaredType == DeclaredRuleType.ARCH_TESTS -> UnsupportedDeclarationShape.RULE_LIBRARY_INCLUSION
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

    private fun PsiMember.isArchIgnored(): Boolean = modifierList?.annotations?.any { it.isArchIgnoreAnnotation() } == true ||
        containingClass?.modifierList?.annotations?.any { it.isArchIgnoreAnnotation() } == true

    private fun PsiAnnotation.isArchIgnoreAnnotation(): Boolean = resolvesTo(ARCH_IGNORE_FQN)

    private fun PsiAnnotation.resolvesTo(annotationQualifiedName: String): Boolean {
        val reference = nameReferenceElement ?: return false
        if (reference.referenceName != annotationQualifiedName.substringAfterLast('.')) return false
        val annotationClass = reference.resolve() as? PsiClass ?: return false
        return annotationClass.isAnnotationType && annotationClass.qualifiedName == annotationQualifiedName
    }

    /** Recognizes `@ArchTest` by its resolved or written name; [sourceOf] requires resolution for unsupported shapes. */
    private fun PsiAnnotation.isArchTestAnnotation(): Boolean {
        val name = qualifiedName ?: text.removePrefix("@").substringBefore("(")
        return name == ARCH_TEST_FQN || (name == ARCH_TEST_NAME && containingJavaFile().imports(ARCH_TEST_FQN))
    }

    private fun PsiAnnotation.isAnalyzeClassesAnnotation(): Boolean {
        val name = qualifiedName ?: text.removePrefix("@").substringBefore("(")
        return name == ANALYZE_CLASSES_FQN || (name == "AnalyzeClasses" && containingJavaFile().imports(ANALYZE_CLASSES_FQN))
    }

    private fun PsiClass.analyzeScope(): AnalyzeScope {
        val annotation = modifierList?.annotations?.firstOrNull { it.isAnalyzeClassesAnnotation() }
            ?: return AnalyzeScope.All
        val attributes = annotation.parameterList.attributes
        if (attributes.any { it.name !in ANALYZE_CLASSES_ATTRIBUTES || it.value == null } || attributes.map { it.name }.distinct().size != attributes.size) {
            return AnalyzeScope.Unknown
        }
        if (listOf("locations", "importOptions", "classes").any { !annotation.hasEmptyAttribute(it) }) {
            return AnalyzeScope.Unknown
        }
        val wholeClasspath = annotation.findDeclaredAttributeValue("wholeClasspath")
        if (wholeClasspath != null && wholeClasspath.constantValue() != false) return AnalyzeScope.Unknown

        val packages = annotation.packageValues("packages") { it.constantValue() as? String }
            ?: return AnalyzeScope.Unknown
        val packagesOf = annotation.packageValues("packagesOf") { value ->
            val classLiteral = value as? PsiClassObjectAccessExpression ?: return@packageValues null
            val packageClass = PsiUtil.resolveClassInClassTypeOnly(classLiteral.operand.type) ?: return@packageValues null
            (packageClass.containingFile as? PsiJavaFile)?.packageName
        } ?: return AnalyzeScope.Unknown
        val configured = (packages + packagesOf).distinct()
        val packageNames = configured.ifEmpty {
            listOf((containingFile as? PsiJavaFile)?.packageName ?: return AnalyzeScope.Unknown)
        }
        return AnalyzeScope.Packages(packageNames)
    }

    private fun PsiAnnotation.hasEmptyAttribute(name: String): Boolean {
        val value = findDeclaredAttributeValue(name) ?: return true
        return value is PsiArrayInitializerMemberValue && value.initializers.isEmpty()
    }

    private fun PsiAnnotation.packageValues(
        name: String,
        extract: (PsiAnnotationMemberValue) -> String?,
    ): List<String>? {
        val value = findDeclaredAttributeValue(name) ?: return emptyList()
        val values = if (value is PsiArrayInitializerMemberValue) value.initializers.toList() else listOf(value)
        return values.map { extract(it) ?: return null }
    }

    private fun PsiAnnotationMemberValue.constantValue(): Any? = (this as? PsiExpression)?.let {
        JavaPsiFacade.getInstance(project).constantEvaluationHelper.computeConstantExpression(it)
    }

    private fun PsiField.isWrittenAsArchRule(): Boolean {
        val typeText = type.canonicalText
        return typeText == ARCH_RULE_FQN || (typeText == "ArchRule" && containingJavaFile().imports(ARCH_RULE_FQN))
    }

    private fun PsiAnnotation.containingJavaFile(): PsiJavaFile? = containingFile as? PsiJavaFile

    private fun PsiField.containingJavaFile(): PsiJavaFile? = containingFile as? PsiJavaFile

    private fun PsiJavaFile?.imports(qualifiedName: String): Boolean = this?.importList
        ?.allImportStatements
        ?.filterIsInstance<PsiImportStatement>()
        ?.any { it.qualifiedName == qualifiedName } == true

    private val ANALYZE_CLASSES_ATTRIBUTES = setOf("packages", "packagesOf", "locations", "importOptions", "wholeClasspath", "cacheMode", "classes")

    private const val ARCH_IGNORE_FQN = "com.tngtech.archunit.junit.ArchIgnore"
    private const val ARCH_TEST_FQN = "com.tngtech.archunit.junit.ArchTest"
    private const val ARCH_TEST_NAME = "ArchTest"
    private const val ARCH_RULE_FQN = "com.tngtech.archunit.lang.ArchRule"
    private const val ARCH_TESTS_FQN = "com.tngtech.archunit.junit.ArchTests"
    private const val ANALYZE_CLASSES_FQN = "com.tngtech.archunit.junit.AnalyzeClasses"
}
