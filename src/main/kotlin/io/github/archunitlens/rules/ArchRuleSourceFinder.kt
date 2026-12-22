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
import com.intellij.psi.PsiMethodCallExpression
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
     * Only a `static final` field declared as `ArchRule` whose initializer is a method call chain or a reference to a
     * predefined rule of ArchUnit ([PredefinedRuleCatalog]) becomes an [ArchRuleSource], and so does a `private` one declared
     * as the rule type of the entry point of `Architectures` that its chain begins with ([ArchitectureEntryPoint.ruleType])
     * when no other code uses it; every other shape becomes an [UnsupportedArchTestSource]. Those are reported only when the
     * annotation resolves to ArchUnit's `@ArchTest`, so an unresolved or unrelated annotation adds nothing beyond the
     * evaluable fields it was always read from. [scanFile] also counts the members that this leaves out.
     */
    fun findInFile(file: PsiFile): List<ArchTestSource> = scanFile(file).sources

    /** [findInFile] together with the count of each kind of `@ArchTest` member it leaves out. */
    internal fun scanFile(file: PsiFile): ArchTestScan {
        val results = PsiTreeUtil.findChildrenOfAnyType(file, PsiField::class.java, PsiMethod::class.java).mapNotNull(::scanMember)
        return ArchTestScan(
            sources = results.mapNotNull { (it as? MemberScan.Found)?.source },
            archIgnoredMembers = results.count { it == MemberScan.ArchIgnored },
            unresolvedAnnotationMembers = results.count { it == MemberScan.UnresolvedAnnotation },
        )
    }

    private fun scanMember(member: PsiMember): MemberScan? {
        if (member is PsiMethod && member.isConstructor) return null
        val annotation = member.modifierList?.annotations?.firstOrNull { it.isArchTestAnnotation() } ?: return null
        val ignoreReader = ExecutionFactsReader()
        if (ignoreReader.isArchIgnored(member)) return MemberScan.ArchIgnored
        val name = member.name ?: return null
        val field = member as? PsiField
        val shape = field?.unsupportedShape() ?: UnsupportedDeclarationShape.ARCH_TEST_METHOD.takeIf { member is PsiMethod }
        val declaringClass = member.containingClass
        val analyzeScope = declaringClass?.analyzeScope() ?: AnalyzeScope.All
        val id = RuleId(declaringClass?.jvmBinaryName, if (member is PsiMethod) RuleMemberKind.METHOD else RuleMemberKind.FIELD, name)
        val declaringClassIgnored = declaringClass?.let(ignoreReader::isArchIgnored) == true
        if (field != null && shape == null) {
            return MemberScan.Found(
                ArchRuleSource(
                    id = id,
                    fieldPointer = SmartPointerManager.createPointer(field),
                    initializer = field.initializer ?: return null,
                    analyzeScope = analyzeScope,
                    declaringClassIgnored = declaringClassIgnored,
                ),
            )
        }
        if (shape == null) return null
        if (!annotation.resolvesTo(ARCH_TEST_FQN)) return MemberScan.UnresolvedAnnotation
        return MemberScan.Found(
            UnsupportedArchTestSource(
                id = id,
                memberPointer = SmartPointerManager.createPointer(member),
                shape = shape,
                initializer = field?.initializer,
                analyzeScope = analyzeScope,
                declaringClassIgnored = declaringClassIgnored,
            ),
        )
    }

    private sealed interface MemberScan {
        data class Found(val source: ArchTestSource) : MemberScan

        /** The member carries `@ArchIgnore` itself, so ArchUnit does not run it. */
        data object ArchIgnored : MemberScan

        /** A form that is not evaluated, under an annotation that does not resolve to ArchUnit's `@ArchTest`; it cannot be listed. */
        data object UnresolvedAnnotation : MemberScan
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
            declaredType == DeclaredRuleType.ARCHITECTURE && mayBeUsedByOtherCode() -> UnsupportedDeclarationShape.SHARED_ARCHITECTURE
            else -> initializerShape(initializer)
        }
    }

    /**
     * Whether code outside the declaration of this field may use it. The calls of an `Architectures` rule change the object
     * they are called on, or one that shares its layers, and the class initialization runs all of them before ArchUnit
     * evaluates a rule. The initializer therefore tells the whole rule only when no other code can call them, and any use
     * counts, because the code that gets the object can do so.
     *
     * A field that is not `private` counts as used: only a search through the other files, in every language and repeated after
     * every change, could tell. Every use of a `private` field is in its top-level class, or in a method that an annotation
     * processor adds to it, such as the getter of Lombok's `@Getter`, which no reference in the file shows. A reference with
     * its name that does not resolve may be one.
     */
    private fun PsiField.mayBeUsedByOtherCode(): Boolean {
        if (!hasModifierProperty(PsiModifier.PRIVATE)) return true
        if (modifierList?.annotations.orEmpty().any { !it.isKnownToGenerateNoCode() }) return true
        val topLevelClass = PsiTreeUtil.getTopmostParentOfType(this, PsiClass::class.java) ?: return true
        return !PsiTreeUtil.processElements(topLevelClass, PsiReferenceExpression::class.java) { !it.mayReferTo(this) }
    }

    /**
     * Whether this annotation of a field is one of ArchUnit's JUnit support or of `java.lang`. Any other one may make an
     * annotation processor write code that uses the field, and so may one that does not resolve. The annotations of the class
     * do not matter: Lombok writes accessors for them only for fields that are not `static`, which are not evaluated.
     */
    private fun PsiAnnotation.isKnownToGenerateNoCode(): Boolean = isArchTestAnnotation() ||
        (nameReferenceElement?.resolve() as? PsiClass)?.let(PsiUtil::getPackageName) in PACKAGES_OF_INERT_ANNOTATIONS

    private fun PsiReferenceExpression.mayReferTo(field: PsiField): Boolean = referenceName == field.name &&
        parent !is PsiMethodCallExpression &&
        resolve().let { it == null || it == field }

    private fun initializerShape(initializer: PsiExpression?): UnsupportedDeclarationShape? {
        if (initializer == null) return UnsupportedDeclarationShape.NO_INITIALIZER
        return when (PsiUtil.skipParenthesizedExprDown(initializer)) {
            is PsiTypeCastExpression, is PsiConditionalExpression -> UnsupportedDeclarationShape.WRAPPED_INITIALIZER
            // A predefined rule of ArchUnit is read like a call chain; the parser decides whether it is evaluated.
            is PsiReferenceExpression -> UnsupportedDeclarationShape.REFERENCE_INITIALIZER.takeUnless { PredefinedRuleCatalog.isPredefinedRule(initializer) }
            else -> UnsupportedDeclarationShape.OTHER_INITIALIZER.takeIf { RawCallExtractor.callsWithSource(initializer).isEmpty() }
        }
    }

    /**
     * Classifies the declared type by its resolved class hierarchy, as ArchUnit assigns the field value to `ArchRule`
     * or `ArchTests`. A rule type of `Architectures` is told apart from the other subtypes of `ArchRule` when the initializer
     * is a chain of that type from the entry point that builds such a rule. A type that does not resolve counts as `ArchRule`
     * only when it is written as ArchUnit's `ArchRule`, as it always did.
     */
    private fun PsiField.declaredRuleType(): DeclaredRuleType {
        val declaredClass = (type as? PsiClassType)?.resolve()
            ?: return if (isWrittenAsArchRule()) DeclaredRuleType.ARCH_RULE else DeclaredRuleType.OTHER
        return when {
            declaredClass.qualifiedName == ARCH_RULE_FQN -> DeclaredRuleType.ARCH_RULE
            isInitializedWithEntryPointOf(declaredClass) -> DeclaredRuleType.ARCHITECTURE
            declaredClass.qualifiedName == ARCH_TESTS_FQN -> DeclaredRuleType.ARCH_TESTS
            InheritanceUtil.isInheritor(declaredClass, ARCH_RULE_FQN) -> DeclaredRuleType.ARCH_RULE_SUBTYPE
            else -> DeclaredRuleType.OTHER
        }
    }

    /**
     * Whether [ruleType] is a rule type of `Architectures` and the initializer begins with its entry point, by name, and has
     * that type. A chain that ends with `allowEmptyShould(...)` has the type `ArchRule`, and so has one that ends with
     * `because(...)`, except for an onion rule since ArchUnit 1.3.0; a field of [ruleType] with such an initializer does not
     * compile.
     */
    private fun PsiField.isInitializedWithEntryPointOf(ruleType: PsiClass): Boolean {
        val entryPoint = ARCHITECTURE_ENTRY_POINTS_BY_RULE_TYPE[ruleType.qualifiedName] ?: return false
        val chain = initializer ?: return false
        return RawCallExtractor.callsWithSource(chain).firstOrNull()?.first?.name == entryPoint.name &&
            (chain.type as? PsiClassType)?.resolve()?.qualifiedName == entryPoint.ruleType
    }

    private enum class DeclaredRuleType {
        ARCH_RULE,

        /** The rule type of the entry point of `Architectures` that the initializer begins with. */
        ARCHITECTURE,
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
    private val PACKAGES_OF_INERT_ANNOTATIONS = setOf("com.tngtech.archunit.junit", "java.lang")

    internal val ARCHITECTURE_ENTRY_POINTS_BY_RULE_TYPE: Map<String, ArchitectureEntryPoint> =
        ARCHUNIT_ENTRY_POINTS.filterIsInstance<ArchitectureEntryPoint>().associateBy { it.ruleType }
}

/**
 * What [ArchRuleSourceFinder.scanFile] found in one file: the [sources], and how many `@ArchTest` members it left out
 * because they carry `@ArchIgnore` themselves ([archIgnoredMembers]) or are in a form that is not evaluated under an
 * annotation that does not resolve to ArchUnit's `@ArchTest` ([unresolvedAnnotationMembers]).
 */
internal data class ArchTestScan(
    val sources: List<ArchTestSource>,
    val archIgnoredMembers: Int,
    val unresolvedAnnotationMembers: Int,
)
