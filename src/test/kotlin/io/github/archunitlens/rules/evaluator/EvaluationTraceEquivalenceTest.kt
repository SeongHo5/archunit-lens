package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiClass
import com.intellij.psi.PsiField
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.assertSamplesCoverSealedLeaves
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ClassModifier
import io.github.archunitlens.rules.ClassPosition
import io.github.archunitlens.rules.ClassVisibility
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.DependencyKind
import io.github.archunitlens.rules.DependencyMode
import io.github.archunitlens.rules.MemberConditionExpr
import io.github.archunitlens.rules.MemberConventionRule
import io.github.archunitlens.rules.MemberPredicateExpr
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.unresolvedSourcePointer
import java.io.File

/**
 * The verdict that an explanation shows is the verdict of the inspection (#181). For every leaf of the class and member
 * predicate and condition IR, and for `and` and `or`, evaluated on every class and member of existing fixtures, the
 * evaluation with an [EvaluationTrace] returns what the evaluation without one returns, and the step it records for
 * the root node has that verdict. The samples must cover every concrete IR type, so a new leaf fails here until it is
 * added. Every verdict, true, false, and unknown, must occur for each of the four IR kinds, so the comparison cannot
 * hold vacuously.
 */
class EvaluationTraceEquivalenceTest : BasePlatformTestCase() {
    fun testSamplesCoverEveryIrType() {
        assertSamplesCoverSealedLeaves(PredicateExpr::class.java, CLASS_PREDICATES)
        assertSamplesCoverSealedLeaves(ConditionExpr::class.java, CLASS_CONDITIONS)
        assertSamplesCoverSealedLeaves(MemberPredicateExpr::class.java, MEMBER_PREDICATES)
        assertSamplesCoverSealedLeaves(MemberConditionExpr::class.java, MEMBER_CONDITIONS)
    }

    fun testTraceVerdictEqualsRegularVerdictOnTheFixtures() {
        val classes = fixtureClasses()
        assertTrue("Too few fixture classes: ${classes.size}", classes.size > 20)
        val seen = mutableMapOf<String, MutableSet<StepVerdict>>()
        val failures = mutableListOf<String>()
        classes.forEach { aClass ->
            val packageName = (aClass.containingFile as PsiJavaFile).packageName
            CLASS_PREDICATES.forEach { predicate ->
                val regular = ClassSubjectEvaluator.matchesPredicate(aClass, packageName, predicate, ClassHierarchySession())
                val trace = EvaluationTrace()
                val traced = ClassSubjectEvaluator.matchesPredicate(aClass, packageName, predicate, ClassHierarchySession(), trace)
                val root = trace.steps.single()
                if (traced != regular || root.verdict != StepVerdict.of(regular) || root.kind != EvaluationStepKind.ClassPredicate(predicate)) {
                    failures += "${aClass.label()} predicate $predicate: regular $regular, traced $traced, step ${root.verdict}"
                }
                seen.getOrPut("class predicate", ::mutableSetOf) += root.verdict
                compareClassRule(aClass, packageName, classRule(predicate, ConditionExpr.BeInterfaces(required = true), RulePolarity.POSITIVE), failures)
            }
            CLASS_CONDITIONS.forEach { condition ->
                RulePolarity.entries.forEach { polarity ->
                    compareClassRule(aClass, packageName, classRule(PredicateExpr.All, condition, polarity), failures)
                        ?.let { seen.getOrPut("class condition", ::mutableSetOf) += it }
                }
            }
            members(aClass).forEach { member ->
                val subject = subjectOf(member)
                MEMBER_PREDICATES.forEach { predicate ->
                    compareMemberRule(member, packageName, memberRule(subject, predicate, MemberConditionExpr.BePrivate, RulePolarity.POSITIVE), failures)
                        .first?.let { seen.getOrPut("member predicate", ::mutableSetOf) += it }
                }
                MEMBER_CONDITIONS.forEach { condition ->
                    RulePolarity.entries.forEach { polarity ->
                        compareMemberRule(member, packageName, memberRule(subject, MemberPredicateExpr.All, condition, polarity), failures)
                            .second?.let { seen.getOrPut("member condition", ::mutableSetOf) += it }
                    }
                }
            }
        }
        assertTrue(failures.take(20).joinToString("\n"), failures.isEmpty())
        listOf("class predicate", "class condition", "member predicate", "member condition").forEach { kind ->
            assertEquals("Verdicts seen for $kind", StepVerdict.entries.toSet(), seen[kind].orEmpty())
        }
    }

    /** Compares the regular and the traced evaluation of [rule]; returns the verdict of the condition step, if any. */
    private fun compareClassRule(
        aClass: PsiClass,
        packageName: String,
        rule: ClassConventionRule,
        failures: MutableList<String>,
    ): StepVerdict? {
        val regularMatches = ClassSubjectEvaluator.matches(rule, aClass, packageName, ClassHierarchySession())
        val regularViolations = ClassSubjectEvaluator.violations(rule, aClass, packageName, ClassHierarchySession())
        val trace = EvaluationTrace()
        val tracedMatches = ClassSubjectEvaluator.matches(rule, aClass, packageName, ClassHierarchySession(), trace = trace)
        val tracedViolations = ClassSubjectEvaluator.violations(rule, aClass, packageName, ClassHierarchySession(), trace = trace)
        val selector = trace.steps.single { it.kind is EvaluationStepKind.ClassPredicate }
        val condition = trace.steps.singleOrNull { it.kind is EvaluationStepKind.ClassCondition }
        val problems = listOfNotNull(
            "matches $regularMatches, traced $tracedMatches".takeIf { regularMatches != tracedMatches },
            "violations $regularViolations, traced $tracedViolations".takeIf { regularViolations != tracedViolations },
            "selected but selector step ${selector.verdict}".takeIf { regularMatches != (selector.verdict == StepVerdict.TRUE) },
            "violations $regularViolations but condition step ${condition?.verdict}".takeIf {
                condition != null && regularViolations.isNotEmpty() != (condition.verdict == StepVerdict.FALSE)
            },
        )
        if (problems.isNotEmpty()) failures += "${aClass.label()} rule ${rule.predicate} / ${rule.condition} ${rule.polarity}: $problems"
        return condition?.verdict
    }

    /** Compares the regular and the traced evaluation of [rule]; returns the verdicts of the selector and condition steps. */
    private fun compareMemberRule(
        member: PsiMember,
        packageName: String,
        rule: MemberConventionRule,
        failures: MutableList<String>,
    ): Pair<StepVerdict?, StepVerdict?> {
        val regularMatches = MemberSubjectEvaluator.matches(rule, member, packageName)
        val regularViolations = MemberSubjectEvaluator.violations(rule, member)
        val trace = EvaluationTrace()
        val tracedMatches = MemberSubjectEvaluator.matches(
            rule,
            member,
            packageName,
            { aClass, classPackageName, predicate -> ClassSubjectEvaluator.matchesPredicate(aClass, classPackageName, predicate, ClassHierarchySession(), trace) },
            DeclarationAnnotationCache(),
            trace,
        )
        val tracedViolations = MemberSubjectEvaluator.violations(rule, member, DeclarationAnnotationCache(), trace)
        val selector = trace.steps.singleOrNull { it.kind is EvaluationStepKind.MemberPredicate }
        val condition = trace.steps.single { it.kind is EvaluationStepKind.MemberCondition }
        val violatedWhen = if (rule.polarity == RulePolarity.POSITIVE) StepVerdict.FALSE else StepVerdict.TRUE
        val problems = listOfNotNull(
            "matches $regularMatches, traced $tracedMatches".takeIf { regularMatches != tracedMatches },
            "violations $regularViolations, traced $tracedViolations".takeIf { regularViolations != tracedViolations },
            "selected but selector step ${selector?.verdict}".takeIf { selector != null && regularMatches != (selector.verdict == StepVerdict.TRUE) },
            "violations $regularViolations but condition step ${condition.verdict}".takeIf {
                regularViolations.isNotEmpty() != (condition.verdict == violatedWhen)
            },
        )
        if (problems.isNotEmpty()) failures += "${member.containingClass?.label()}.${member.name} rule ${rule.predicate} / ${rule.condition} ${rule.polarity}: $problems"
        return selector?.verdict to condition.verdict
    }

    /** Every class of the fixtures that the class and member rule tests evaluate. */
    private fun fixtureClasses(): List<PsiClass> = FIXTURE_DIRECTORIES.flatMap { directory ->
        File(directory).walkTopDown()
            .filter { it.isFile && it.extension == "java" && it.name != "ArchitectureRules.java" && it.name != "package-info.java" }
            .map { file ->
                val path = "src/main/java/${File(directory).name}/${file.relativeTo(File(directory)).invariantSeparatorsPath}"
                myFixture.addFileToProject(path, file.readText()).virtualFile
            }
            .toList()
    }.flatMap { virtualFile ->
        val file = PsiManager.getInstance(project).findFile(virtualFile) as PsiJavaFile
        PsiTreeUtil.collectElementsOfType(file, PsiClass::class.java).filterNot { it is PsiTypeParameter }
    }

    private fun members(aClass: PsiClass): List<PsiMember> = aClass.fields.toList() + aClass.methods + ImplicitMembers.of(aClass).map { it.member }

    private fun subjectOf(member: PsiMember): MemberSubjectKind = when {
        member is PsiField -> MemberSubjectKind.Fields
        member is PsiMethod && member.isConstructor -> MemberSubjectKind.Constructors
        else -> MemberSubjectKind.Methods
    }

    private fun PsiClass.label(): String = qualifiedName ?: name ?: "anonymous in ${containingFile.name}"

    private fun classRule(predicate: PredicateExpr, condition: ConditionExpr, polarity: RulePolarity) = ClassConventionRule(
        id = RuleId(null, RuleMemberKind.FIELD, "sample"),
        predicate = predicate,
        condition = condition,
        sourcePointer = unresolvedSourcePointer(),
        analyzeScope = AnalyzeScope.All,
        polarity = polarity,
    )

    private fun memberRule(
        subject: MemberSubjectKind,
        predicate: MemberPredicateExpr,
        condition: MemberConditionExpr,
        polarity: RulePolarity,
    ) = MemberConventionRule(
        id = RuleId(null, RuleMemberKind.FIELD, "sample"),
        subject = subject,
        predicate = predicate,
        condition = condition,
        polarity = polarity,
        sourcePointer = unresolvedSourcePointer(),
        analyzeScope = AnalyzeScope.All,
    )

    private companion object {
        val FIXTURE_DIRECTORIES = listOf(
            "src/test/testData/javaSources/classLeaves",
            "src/test/testData/javaSources/classConventions",
            "src/test/testData/javaSources/declarationAnnotations",
            "src/test/testData/javaSources/unresolvedFacts",
            "src/test/testData/implicitMembers",
        )

        const val MISSING = "com.example.missing.Missing"
        const val DEPRECATED = "java.lang.Deprecated"

        val CLASS_PREDICATES: List<PredicateExpr> = listOf(
            PredicateExpr.All,
            PredicateExpr.Leaf("customPredicate"),
            PredicateExpr.AreAnnotatedWith(DEPRECATED),
            PredicateExpr.AreNotAnnotatedWith(DEPRECATED),
            PredicateExpr.AreMetaAnnotatedWith("java.lang.annotation.Documented", expected = true),
            PredicateExpr.AreAssignableTo("java.lang.Object", expected = true),
            PredicateExpr.AreAssignableTo(MISSING, expected = false),
            PredicateExpr.Implement("java.lang.Runnable", expected = true),
            PredicateExpr.Implement(MISSING, expected = false),
            PredicateExpr.ResideInPackages(listOf("..example..")),
            PredicateExpr.ResideOutsideOfPackages(listOf("..example..")),
            PredicateExpr.HaveSimpleNameEndingWith("Service"),
            PredicateExpr.HaveSimpleNameNotEndingWith("Helper"),
            PredicateExpr.HaveSimpleName("Base", expected = true),
            PredicateExpr.HaveSimpleNameStartingWith("Order", expected = false),
            PredicateExpr.HaveSimpleNameContaining("e", expected = true),
            PredicateExpr.HaveFullyQualifiedName("com.example.Base", expected = true),
            PredicateExpr.HaveNameMatching(".*Port", expected = true),
            PredicateExpr.HavePosition(ClassPosition.NESTED, expected = true),
            PredicateExpr.HaveVisibility(ClassVisibility.PUBLIC, expected = true),
            PredicateExpr.HaveModifier(ClassModifier.FINAL, expected = false),
            PredicateExpr.AreAnnotations(expected = true),
            PredicateExpr.AreAssignableFrom(MISSING, expected = true),
            PredicateExpr.AreInterfaces(expected = true),
            PredicateExpr.AreEnums(expected = false),
            PredicateExpr.AreRecords(expected = true),
            PredicateExpr.And(PredicateExpr.AreInterfaces(expected = false), PredicateExpr.AreAssignableTo(MISSING, expected = false)),
            PredicateExpr.Or(PredicateExpr.AreInterfaces(expected = true), PredicateExpr.HaveSimpleNameEndingWith("Service")),
        )

        val CLASS_CONDITIONS: List<ConditionExpr> = listOf(
            ConditionExpr.Leaf("customCondition"),
            ConditionExpr.BeAnnotatedWith(DEPRECATED, required = true),
            ConditionExpr.ResideInPackages(listOf("..example..")),
            ConditionExpr.ResideOutsideOfPackages(listOf("..example..")),
            ConditionExpr.HaveSimpleNameEndingWith("Service", required = true),
            ConditionExpr.HaveSimpleName("Base", required = false),
            ConditionExpr.HaveSimpleNameStartingWith("Order", required = true),
            ConditionExpr.HaveSimpleNameContaining("e", required = false),
            ConditionExpr.HaveFullyQualifiedName("com.example.Base", required = true),
            ConditionExpr.HaveNameMatching(".*Port", required = false),
            ConditionExpr.HavePosition(ClassPosition.TOP_LEVEL, required = true),
            ConditionExpr.HaveVisibility(ClassVisibility.PUBLIC, required = true),
            ConditionExpr.BeInterfaces(required = false),
            ConditionExpr.BeEnums(required = false),
            ConditionExpr.BeRecords(required = false),
            ConditionExpr.HaveModifier(ClassModifier.ABSTRACT, required = false),
            ConditionExpr.BeMetaAnnotatedWith("java.lang.annotation.Documented", required = false),
            ConditionExpr.BeAssignableTo(MISSING, required = true),
            ConditionExpr.BeAssignableFrom(MISSING, required = false),
            ConditionExpr.Implement("java.lang.Runnable", required = false),
            ConditionExpr.AccessField("com.example.Holder", "state"),
            ConditionExpr.CallMethod("com.example.Holder", "call", emptyList()),
            ConditionExpr.CallConstructor("com.example.Holder", emptyList()),
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..infrastructure.."))),
            ConditionExpr.Dependency(DependencyKind.ACCESS, DependencyMode.ONLY, PredicateExpr.ResideInPackages(listOf("..infrastructure.."))),
            ConditionExpr.And(ConditionExpr.BeInterfaces(required = false), ConditionExpr.BeAssignableTo(MISSING, required = true)),
            ConditionExpr.Or(ConditionExpr.BeInterfaces(required = true), ConditionExpr.HaveSimpleNameEndingWith("Service", required = true)),
        )

        val MEMBER_PREDICATES: List<MemberPredicateExpr> = listOf(
            MemberPredicateExpr.All,
            MemberPredicateExpr.IsAnnotatedWith(DEPRECATED, metaAnnotated = false),
            MemberPredicateExpr.DeclaredInClasses(PredicateExpr.AreAssignableTo(MISSING, expected = false)),
            MemberPredicateExpr.And(MemberPredicateExpr.All, MemberPredicateExpr.DeclaredInClasses(PredicateExpr.AreInterfaces(expected = true))),
            MemberPredicateExpr.Or(
                MemberPredicateExpr.IsAnnotatedWith(DEPRECATED, metaAnnotated = true),
                MemberPredicateExpr.DeclaredInClasses(PredicateExpr.AreEnums(expected = true)),
            ),
            MemberPredicateExpr.IsAnnotatedWith(DEPRECATED, metaAnnotated = false, required = false),
            MemberPredicateExpr.DeclaredIn("com.example.Holder", required = false),
            MemberPredicateExpr.HaveModifier("package-private", required = true),
            MemberPredicateExpr.HaveName("<init>", required = true),
            MemberPredicateExpr.HaveNameMatching("get.*", required = false),
            MemberPredicateExpr.HaveNameStartingWith("ru", required = true),
            MemberPredicateExpr.HaveNameContaining("u", required = false),
            MemberPredicateExpr.HaveNameEndingWith("n", required = true),
            MemberPredicateExpr.HaveRawReturnType(MISSING, required = false),
            MemberPredicateExpr.HaveRawParameterTypes(emptyList(), required = true),
            MemberPredicateExpr.HaveRawType("java.lang.String", required = false),
        )

        val MEMBER_CONDITIONS: List<MemberConditionExpr> = listOf(
            MemberConditionExpr.BePrivate,
            MemberConditionExpr.BeStatic,
            MemberConditionExpr.HaveRawReturnType("java.lang.String"),
            MemberConditionExpr.BeAnnotatedWith(DEPRECATED, metaAnnotated = false, required = false),
            MemberConditionExpr.HaveModifier("final", required = true),
            MemberConditionExpr.HaveName("run", required = false),
            MemberConditionExpr.HaveNameMatching("get.*", required = true),
            MemberConditionExpr.And(MemberConditionExpr.BePrivate, MemberConditionExpr.HaveRawReturnType(MISSING)),
            MemberConditionExpr.Or(MemberConditionExpr.BeStatic, MemberConditionExpr.HaveName("run", required = true)),
        )
    }
}
