package io.github.archunitlens.rules

import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiField
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.util.PsiUtil
import com.intellij.util.concurrency.annotations.RequiresReadLock

/** Package of ArchUnit's rule library; a `static final` field of one of its classes is a predefined rule. */
private const val ARCHUNIT_LIBRARY_PACKAGE = "com.tngtech.archunit.library"

/**
 * A field initializer that refers to the predefined rule [fieldName] of the ArchUnit library class [className], a JVM
 * binary name. [archUnit] is the release of the ArchUnit JAR that the reference resolves into, or `null` when it is
 * unknown, as for a source declaration or a JAR whose manifest names no release.
 */
internal data class PredefinedRuleReference(
    val className: String,
    val fieldName: String,
    val archUnit: ArchUnitVersion?,
) {
    /** The constant as `pkg.Class.FIELD`. */
    val constant: String
        get() = "$className.$fieldName"
}

/**
 * The definition of one predefined rule in the ArchUnit releases [since] to [until], as [rule] evaluates it. [description]
 * and [reason] are the texts of its `as(...)` and `because(...)`, which make up the rule text ArchUnit reports.
 */
internal class PredefinedRuleDefinition(
    val className: String,
    val fieldName: String,
    val since: ArchUnitVersion,
    val until: ArchUnitVersion,
    val description: String,
    val reason: String,
    private val rule: (ArchRuleSource) -> LiveArchRule,
) {
    /** The trailing modifiers of the definition, in the order ArchUnit applies them. */
    val modifiers: List<RuleModifier>
        get() = listOf(RuleModifier.As(description), RuleModifier.Because(reason))

    /** Whether ArchUnit [version] defines the rule this way; an unknown version is taken to be the reference version. */
    fun appliesTo(version: ArchUnitVersion?): Boolean = version == null || version in since..until

    /** The live rule that [source], whose initializer refers to this definition, is evaluated as. */
    fun liveRule(source: ArchRuleSource): LiveArchRule = rule(source)
}

/** What [PredefinedRuleCatalog.lookup] found for a predefined rule reference. */
internal sealed interface PredefinedRuleLookup {
    data class Evaluated(val definition: PredefinedRuleDefinition) : PredefinedRuleLookup

    data class NotEvaluated(val reason: UnsupportedReason.PredefinedRule) : PredefinedRuleLookup
}

/**
 * The predefined rules of ArchUnit (#169), such as `GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION`, that
 * ArchUnit Lens evaluates through the rule model, and the ArchUnit releases whose definition of each it knows.
 *
 * A predefined rule is a `static final` field of a class of ArchUnit's `com.tngtech.archunit.library` package or its
 * subpackages, recognized by the qualified name of the class it resolves to, never by the written name. Its meaning is
 * fixed by the ArchUnit release, so the table maps it to the rule its initializer builds in the releases it was checked
 * against; the initializer itself is not read. The definitions follow the ArchUnit reference version, 1.4.1, and were
 * compared with every release up to [VersionBehaviorTable.NEWEST_KNOWN_ARCHUNIT].
 *
 * A reference is evaluated only when the ArchUnit release it resolves into has the definition of the table, or when that
 * release is unknown. Any other predefined rule, and one whose release defines it otherwise or is not known to the table,
 * is listed as not evaluated.
 */
internal object PredefinedRuleCatalog {
    private const val GENERAL_CODING_RULES = "$ARCHUNIT_LIBRARY_PACKAGE.GeneralCodingRules"

    /**
     * `GeneralCodingRules.BE_ANNOTATED_WITH_AN_INJECTION_ANNOTATION` in ArchUnit 1.3.0 to 1.5.1. Releases before 1.3.0 do
     * not include the two `jakarta` annotations.
     */
    private val INJECTION_ANNOTATIONS = listOf(
        "org.springframework.beans.factory.annotation.Autowired",
        "org.springframework.beans.factory.annotation.Value",
        "com.google.inject.Inject",
        "javax.inject.Inject",
        "javax.annotation.Resource",
        "jakarta.inject.Inject",
        "jakarta.annotation.Resource",
    )

    /** The table; every entry ends at [VersionBehaviorTable.NEWEST_KNOWN_ARCHUNIT], which a test checks. */
    val definitions: List<PredefinedRuleDefinition> = listOf(
        PredefinedRuleDefinition(
            className = GENERAL_CODING_RULES,
            fieldName = "NO_CLASSES_SHOULD_USE_FIELD_INJECTION",
            since = ArchUnitVersion(1, 3, 0),
            until = ArchUnitVersion(1, 5, 1),
            description = "no classes should use field injection",
            reason = "field injection is considered harmful; use constructor injection or setter injection instead; " +
                "see https://stackoverflow.com/q/39890849 for detailed explanations",
        ) { source ->
            // noFields().should(BE_ANNOTATED_WITH_AN_INJECTION_ANNOTATION), whose condition joins the annotations with or().
            MemberConventionRule(
                id = source.id,
                subject = MemberSubjectKind.Fields,
                predicate = MemberPredicateExpr.All,
                condition = INJECTION_ANNOTATIONS
                    .map<String, MemberConditionExpr> { MemberConditionExpr.BeAnnotatedWith(it, metaAnnotated = false, required = true) }
                    .reduce(MemberConditionExpr::Or),
                polarity = RulePolarity.NEGATIVE,
                sourcePointer = source.fieldPointer,
                analyzeScope = source.analyzeScope,
            )
        },
    )

    private val definitionsByConstant = definitions.associateBy { it.className to it.fieldName }

    /** The definition of [reference] for its ArchUnit release, or the reason it is not evaluated. */
    fun lookup(reference: PredefinedRuleReference): PredefinedRuleLookup {
        val definition = definitionsByConstant[reference.className to reference.fieldName]
            ?: return PredefinedRuleLookup.NotEvaluated(UnsupportedReason.PredefinedRule(reference.constant))
        if (!definition.appliesTo(reference.archUnit)) {
            return PredefinedRuleLookup.NotEvaluated(UnsupportedReason.PredefinedRule(reference.constant, reference.archUnit))
        }
        return PredefinedRuleLookup.Evaluated(definition)
    }

    /** Whether [initializer] refers to a predefined rule of ArchUnit; see [referenceOf]. */
    @RequiresReadLock
    fun isPredefinedRule(initializer: PsiExpression): Boolean = predefinedRuleField(initializer) != null

    /**
     * The predefined rule that [initializer] refers to, with the ArchUnit release it resolves into; `null` when it is no
     * reference to a `static final` field of an ArchUnit library class, such as a constant of a user class of the same name.
     */
    @RequiresReadLock
    fun referenceOf(initializer: PsiExpression): PredefinedRuleReference? {
        val field = predefinedRuleField(initializer) ?: return null
        val className = field.containingClass?.jvmBinaryName ?: return null
        return PredefinedRuleReference(className, field.name, ProjectToolVersions.archUnitHolding(field))
    }

    private fun predefinedRuleField(initializer: PsiExpression): PsiField? {
        val reference = PsiUtil.skipParenthesizedExprDown(initializer) as? PsiReferenceExpression ?: return null
        val field = reference.resolve() as? PsiField ?: return null
        if (!field.hasModifierProperty(PsiModifier.STATIC) || !field.hasModifierProperty(PsiModifier.FINAL)) return null
        val owner = field.containingClass?.qualifiedName ?: return null
        return field.takeIf { owner.startsWith("$ARCHUNIT_LIBRARY_PACKAGE.") }
    }
}
