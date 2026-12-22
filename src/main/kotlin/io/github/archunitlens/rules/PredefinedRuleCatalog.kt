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
 * The definition of one predefined rule in the ArchUnit releases [since] to [until], whose verdicts [rule] gives.
 * [description] and [reason] make up the rule text ArchUnit reports: the text of `because(...)`, and the description
 * before it, which the definition gives with `as(...)` or ArchUnit composes from the described condition.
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
    /** The [description] and the [reason] as the trailing modifiers that give them, in the order ArchUnit applies them. */
    val modifiers: List<RuleModifier>
        get() = listOf(RuleModifier.As(description), RuleModifier.Because(reason))

    /** Whether the table gives the verdicts of ArchUnit [version]; an unknown version is taken to be the reference version. */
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
 * ArchUnit Lens evaluates through the rule model, the ArchUnit releases whose definition of each it knows, and what the
 * rule model lacks for the others.
 *
 * A predefined rule is a `static final` field of a class of ArchUnit's `com.tngtech.archunit.library` package or its
 * subpackages, recognized by the qualified name of the class it resolves to, never by the written name. Its meaning is
 * fixed by the ArchUnit release, so the table maps it to the rule its initializer builds in the releases it was checked
 * against; the initializer itself is not read. The definitions follow the ArchUnit reference version, 1.4.1, and were
 * compared with every release up to [VersionBehaviorTable.NEWEST_KNOWN_ARCHUNIT].
 *
 * A reference is evaluated only when the ArchUnit release it resolves into has the definition of the table, or when that
 * release is unknown. One whose release defines it otherwise, reads other dependencies for it
 * ([VersionBehaviorTable.ArchUnitBehavior.DEPENDENCIES_AS_EVALUATED]), or is not known to the table is listed as not
 * evaluated, and so is a rule whose definition the rule model can express only in part: a rule is evaluated with the
 * exact meaning of its definition or not at all.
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

    /** The classes of `GeneralCodingRules.OLD_DATE_AND_TIME_CLASSES_SHOULD_NOT_BE_USED`, in the order it joins them. */
    private val OLD_DATE_AND_TIME_CLASSES = listOf(
        "java.sql.Date",
        "java.sql.Time",
        "java.sql.Timestamp",
        "java.util.Calendar",
        "java.util.Date",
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
        PredefinedRuleDefinition(
            className = GENERAL_CODING_RULES,
            fieldName = "NO_CLASSES_SHOULD_USE_JODATIME",
            // The releases from 0.10.0 on define it the same way, but read other dependencies.
            since = VersionBehaviorTable.ArchUnitBehavior.DEPENDENCIES_AS_EVALUATED.since,
            until = ArchUnitVersion(1, 5, 1),
            description = "no classes should use JodaTime",
            reason = "modern Java projects use the [java.time] API instead",
        ) { source ->
            // noClasses().should(dependOnClassesThat(resideInAPackage("org.joda.time"))), which leaves out the subpackages.
            source.noClassesDependOn(PredicateExpr.ResideInPackages(listOf("org.joda.time")))
        },
        PredefinedRuleDefinition(
            className = GENERAL_CODING_RULES,
            fieldName = "OLD_DATE_AND_TIME_CLASSES_SHOULD_NOT_BE_USED",
            since = ArchUnitVersion(1, 4, 0),
            until = ArchUnitVersion(1, 5, 1),
            description = "java.time API should be used",
            reason = "legacy date/time APIs have been replaced since Java 8 (JSR 310)",
        ) { source ->
            // noClasses().should().dependOnClassesThat().haveFullyQualifiedName(...) for each class, joined with orShould().
            source.noClassesDependOn(
                OLD_DATE_AND_TIME_CLASSES
                    .map<String, PredicateExpr> { PredicateExpr.HaveFullyQualifiedName(it, expected = true) }
                    .reduce(PredicateExpr::Or),
            )
        },
    )

    private val definitionsByConstant = definitions.associateBy { it.className to it.fieldName }

    /**
     * What the rule model lacks for the other predefined rules, by class and field name, in every ArchUnit release up to
     * [VersionBehaviorTable.NEWEST_KNOWN_ARCHUNIT] that defines them. `GeneralCodingRules` also has a method that returns a
     * predefined rule, `testClassesShouldResideInTheSamePackageAsImplementation()`; it is not a field, and its condition
     * compares the classes of the whole import, so the parser lists it as an unsupported entry point.
     */
    val gaps: Map<Pair<String, String>, PredefinedRuleGap> = mapOf(
        // callMethodWhere(target owner assignable to Throwable, named printStackTrace), next to System.out and System.err.
        (GENERAL_CODING_RULES to "NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS") to PredefinedRuleGap.SUPERTYPE_OF_CALLED_CLASS,
        // The constructors of Exception and RuntimeException are allowed in a class assignable to the same exception.
        (GENERAL_CODING_RULES to "NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS") to PredefinedRuleGap.SUPERTYPE_OF_CALLING_CLASS,
        // setFieldWhere(raw type of the target resides in "java.util.logging..").
        (GENERAL_CODING_RULES to "NO_CLASSES_SHOULD_USE_JAVA_UTIL_LOGGING") to PredefinedRuleGap.TYPE_OF_WRITTEN_FIELD,
        // callConstructor(AssertionError.class), which is the call that javac writes for `assert condition;`.
        (GENERAL_CODING_RULES to "ASSERTIONS_SHOULD_HAVE_DETAIL_MESSAGE") to PredefinedRuleGap.GENERATED_ASSERTION_ERROR,
        // accessTargetWhere(target annotated with Deprecated), next to a dependency on an annotated class.
        (GENERAL_CODING_RULES to "DEPRECATED_API_SHOULD_NOT_BE_USED") to PredefinedRuleGap.ANNOTATION_OF_ACCESSED_MEMBER,
        // dependOnUpperPackages(): the package of the target encloses that of the class.
        ("$ARCHUNIT_LIBRARY_PACKAGE.DependencyRules" to "NO_CLASSES_SHOULD_DEPEND_UPPER_PACKAGES") to PredefinedRuleGap.PACKAGE_OF_DEPENDENT_CLASS,
    )

    /** `noClasses().should(dependOnClassesThat(target))`. */
    private fun ArchRuleSource.noClassesDependOn(target: PredicateExpr) = ClassConventionRule(
        id = id,
        predicate = PredicateExpr.All,
        condition = ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, target),
        sourcePointer = fieldPointer,
        analyzeScope = analyzeScope,
        polarity = RulePolarity.NEGATIVE,
    )

    /** The definition of [reference] for its ArchUnit release, or the reason it is not evaluated. */
    fun lookup(reference: PredefinedRuleReference): PredefinedRuleLookup {
        val definition = definitionsByConstant[reference.className to reference.fieldName] ?: return notEvaluated(reference)
        if (!definition.appliesTo(reference.archUnit)) {
            return PredefinedRuleLookup.NotEvaluated(UnsupportedReason.PredefinedRule(reference.constant, reference.archUnit))
        }
        return PredefinedRuleLookup.Evaluated(definition)
    }

    /** Why a [reference] to a rule without a definition in the table is not evaluated; a later release may define it otherwise. */
    private fun notEvaluated(reference: PredefinedRuleReference): PredefinedRuleLookup.NotEvaluated {
        val gap = gaps[reference.className to reference.fieldName]
        val unknownRelease = reference.archUnit?.takeUnless(VersionBehaviorTable::isKnownArchUnit)
        return PredefinedRuleLookup.NotEvaluated(
            if (gap != null && unknownRelease != null) {
                UnsupportedReason.PredefinedRule(reference.constant, unknownDefinitionIn = unknownRelease)
            } else {
                UnsupportedReason.PredefinedRule(reference.constant, gap = gap)
            },
        )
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
