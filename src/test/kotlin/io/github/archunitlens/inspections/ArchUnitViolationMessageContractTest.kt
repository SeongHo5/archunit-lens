package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.LocalQuickFix
import com.intellij.codeInspection.ProblemDescriptorUtil
import com.intellij.codeInspection.ProblemHighlightType
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.assertSamplesCoverSealedLeaves
import io.github.archunitlens.inspections.quickfix.GoToArchRuleQuickFix
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ClassModifier
import io.github.archunitlens.rules.ClassPosition
import io.github.archunitlens.rules.ClassVisibility
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.DependencyEnd
import io.github.archunitlens.rules.DependencyKind
import io.github.archunitlens.rules.DependencyMode
import io.github.archunitlens.rules.LayerConstraint
import io.github.archunitlens.rules.LayerConventionRule
import io.github.archunitlens.rules.LayerDefinition
import io.github.archunitlens.rules.LayerDependencyScope
import io.github.archunitlens.rules.LayerRule
import io.github.archunitlens.rules.LiveArchRule
import io.github.archunitlens.rules.MemberConditionExpr
import io.github.archunitlens.rules.MemberConventionRule
import io.github.archunitlens.rules.MemberPredicateExpr
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.OnionParts
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.RuleModifier
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.rules.archUnitDescription
import io.github.archunitlens.rules.evaluator.ClassConditionViolation
import io.github.archunitlens.rules.evaluator.DependencyCategory
import io.github.archunitlens.rules.evaluator.MemberConditionViolation
import io.github.archunitlens.rules.suffixConventionRule
import io.github.archunitlens.unresolvedSourcePointer

/**
 * Pins that every violation node type maps to a resolvable bundle message. Concrete violation types are
 * enumerated from the sealed hierarchies, so a new violation without a sample fails the coverage check, and a
 * violation whose message key is missing from the bundle fails the rendering check.
 */
class ArchUnitViolationMessageContractTest : BasePlatformTestCase() {
    private val rule: LiveArchRule = suffixConventionRule(RuleId(null, RuleMemberKind.FIELD, "rule_name"), "..p..", "Suffix", unresolvedSourcePointer())

    /** The first line of every warning of [rule]: its name and what it requires, in ArchUnit's words. */
    private val expectedRuleLine: String
        get() = ArchUnitLensBundle.message(
            "inspection.problem.rule",
            "rule_name",
            "classes that reside in a package '..p..' should have simple name ending with 'Suffix'",
        )

    private val renderTarget by lazy { myFixture.configureByText("Rendered.java", "class Rendered {}") }

    fun testEveryClassConditionViolationHasADistinctResolvedMessage() {
        val violations = listOf(
            ClassConditionViolation.MissingAnnotation("com.example.A"),
            ClassConditionViolation.ForbiddenAnnotation("com.example.A"),
            ClassConditionViolation.OutsidePackages(listOf("..p..")),
            ClassConditionViolation.InsidePackages(listOf("..p..")),
            ClassConditionViolation.MissingSuffix("Suffix"),
            ClassConditionViolation.ForbiddenSuffix("Suffix"),
            ClassConditionViolation.MissingSimpleName("Name"),
            ClassConditionViolation.ForbiddenSimpleName("Name"),
            ClassConditionViolation.MissingPrefix("Prefix"),
            ClassConditionViolation.ForbiddenPrefix("Prefix"),
            ClassConditionViolation.MissingInfix("Infix"),
            ClassConditionViolation.ForbiddenInfix("Infix"),
            ClassConditionViolation.MissingFullyQualifiedName("a.B"),
            ClassConditionViolation.ForbiddenFullyQualifiedName("a.B"),
            ClassConditionViolation.MissingNamePattern(".*B"),
            ClassConditionViolation.ForbiddenNamePattern(".*B"),
            ClassConditionViolation.MissingPosition(ClassPosition.TOP_LEVEL),
            ClassConditionViolation.ForbiddenPosition(ClassPosition.TOP_LEVEL),
            ClassConditionViolation.MissingPosition(ClassPosition.NESTED),
            ClassConditionViolation.ForbiddenPosition(ClassPosition.NESTED),
            ClassConditionViolation.MissingPosition(ClassPosition.MEMBER),
            ClassConditionViolation.ForbiddenPosition(ClassPosition.MEMBER),
            ClassConditionViolation.MissingPosition(ClassPosition.INNER),
            ClassConditionViolation.ForbiddenPosition(ClassPosition.INNER),
            ClassConditionViolation.MissingPosition(ClassPosition.ANONYMOUS),
            ClassConditionViolation.ForbiddenPosition(ClassPosition.ANONYMOUS),
            ClassConditionViolation.MissingPosition(ClassPosition.LOCAL),
            ClassConditionViolation.ForbiddenPosition(ClassPosition.LOCAL),
            ClassConditionViolation.MissingVisibility(ClassVisibility.PUBLIC),
            ClassConditionViolation.ForbiddenVisibility(ClassVisibility.PUBLIC),
            ClassConditionViolation.MissingVisibility(ClassVisibility.PROTECTED),
            ClassConditionViolation.ForbiddenVisibility(ClassVisibility.PROTECTED),
            ClassConditionViolation.MissingVisibility(ClassVisibility.PACKAGE_PRIVATE),
            ClassConditionViolation.ForbiddenVisibility(ClassVisibility.PACKAGE_PRIVATE),
            ClassConditionViolation.MissingVisibility(ClassVisibility.PRIVATE),
            ClassConditionViolation.ForbiddenVisibility(ClassVisibility.PRIVATE),
            ClassConditionViolation.MustBeInterface,
            ClassConditionViolation.MustNotBeInterface,
            ClassConditionViolation.MustBeEnum,
            ClassConditionViolation.MustNotBeEnum,
            ClassConditionViolation.MustBeRecord,
            ClassConditionViolation.MustNotBeRecord,
            ClassConditionViolation.MissingModifier(ClassModifier.FINAL),
            ClassConditionViolation.ForbiddenModifier(ClassModifier.FINAL),
            ClassConditionViolation.MissingMetaAnnotation("com.example.A"),
            ClassConditionViolation.ForbiddenMetaAnnotation("com.example.A"),
            ClassConditionViolation.MissingAssignableType("com.example.A"),
            ClassConditionViolation.ForbiddenAssignableType("com.example.A"),
            ClassConditionViolation.MissingAssignableFrom("com.example.A"),
            ClassConditionViolation.ForbiddenAssignableFrom("com.example.A"),
            ClassConditionViolation.MissingImplementation("com.example.A"),
            ClassConditionViolation.ForbiddenImplementation("com.example.A"),
            ClassConditionViolation.UnmetAlternatives(ConditionExpr.Or(ConditionExpr.BeInterfaces(true), ConditionExpr.BeEnums(true))),
            ClassConditionViolation.ForbiddenCondition(ConditionExpr.Or(ConditionExpr.BeInterfaces(true), ConditionExpr.BeEnums(true))),
        )
        assertSamplesCoverSealedLeaves(ClassConditionViolation::class.java, violations)

        assertDistinctResolvedMessages(violations.map { it to ArchUnitViolation.ClassConvention(rule, it) })
    }

    fun testEveryMemberConditionViolationHasADistinctResolvedMessage() {
        val violations = listOf(
            MemberConditionViolation.MustBePrivate,
            MemberConditionViolation.MustBeStatic,
            MemberConditionViolation.WrongRawReturnType("java.lang.String"),
            MemberConditionViolation.MissingAnnotation("com.example.A"),
            MemberConditionViolation.ForbiddenAnnotation("com.example.A"),
            MemberConditionViolation.ForbiddenMetaAnnotation("com.example.A"),
            MemberConditionViolation.RequiredModifier("final"),
            MemberConditionViolation.ForbiddenModifier("final"),
            MemberConditionViolation.RequiredName("name"),
            MemberConditionViolation.ForbiddenName("name"),
            MemberConditionViolation.RequiredNamePattern("n.*"),
            MemberConditionViolation.ForbiddenNamePattern("n.*"),
            MemberConditionViolation.UnmetAlternatives(MemberConditionExpr.Or(MemberConditionExpr.BeStatic, MemberConditionExpr.BePrivate)),
            MemberConditionViolation.ForbiddenCondition(MemberConditionExpr.BeStatic),
        )
        assertSamplesCoverSealedLeaves(MemberConditionViolation::class.java, violations)

        assertDistinctResolvedMessages(violations.map { it to ArchUnitViolation.MemberConvention(rule, it) })
    }

    /** A dependency and an access of the same category differ too: an access of a class to itself is no dependency (#167). */
    fun testEveryDependencyKindTargetAndCategoryHasADistinctResolvedMessage() {
        val predicate = PredicateExpr.HaveSimpleName("Target", true)
        val targets = listOf(
            DependencyTargetMatch.Package("..p.."),
            DependencyTargetMatch.Classes(predicate),
            DependencyTargetMatch.NotAllowed(predicate),
        )
        assertSamplesCoverSealedLeaves(DependencyTargetMatch::class.java, targets)
        assertDistinctResolvedMessages(
            DependencyKind.entries.flatMap { kind ->
                targets.flatMap { target ->
                    DependencyCategory.entries.map { category ->
                        Triple(kind, target, category) to ArchUnitViolation.ForbiddenDependency(rule, "com.example.Target", target, category, kind)
                    }
                }
            },
        )
    }

    /** The warning of a layer rule (#168) tells the kind of dependency, the layers of both classes, and each constraint apart. */
    fun testEveryLayerDependencyHasADistinctResolvedMessage() {
        val layers = listOf(emptySet(), setOf("Web"), setOf("Data"), setOf("Web", "Data"))
        val constraints = DependencyEnd.entries.flatMap { end ->
            listOf(emptyList(), listOf("Web"), listOf("Web", "Data")).map { listOf(LayerConstraint("Service", end, it)) }
        }
        fun violation(
            category: DependencyCategory = DependencyCategory.METHOD_CALL,
            origin: Set<String> = setOf("Web"),
            target: Set<String> = setOf("Service"),
            violated: List<LayerConstraint> = constraints.first(),
            switchMapClassOf: String? = null,
        ) = ArchUnitViolation.ForbiddenLayerDependency(rule, "com.example.Target", category, origin, target, violated, switchMapClassOf)

        assertDistinctResolvedMessages(DependencyCategory.entries.map { it to violation(category = it) })
        assertDistinctResolvedMessages(layers.flatMap { origin -> layers.map { target -> (origin to target) to violation(origin = origin, target = target) } })
        assertDistinctResolvedMessages((constraints + listOf(constraints.flatten())).map { it to violation(violated = it) })

        // The line about the class that javac writes for an enum switch follows the line about the dependency.
        val ofOuterClass = violation().renderedMessage().lines()
        val ofSwitchMapClass = listOf("Outer", "Other").map { violation(switchMapClassOf = it).renderedMessage().lines() }
        ofSwitchMapClass.forEach {
            assertEquals(ofOuterClass, it.dropLast(1))
            assertNoUnresolvedKey("switchMapClass", it.last())
        }
        assertEquals(ofSwitchMapClass.size, ofSwitchMapClass.map { it.last() }.distinct().size)
    }

    fun testEveryArchUnitViolationTypeResolvesItsMessage() {
        val violations = listOf(
            ArchUnitViolation.ForbiddenDependency(
                rule,
                "com.example.Target",
                DependencyTargetMatch.Package("..p.."),
                DependencyCategory.METHOD_CALL,
                DependencyKind.DEPEND_ON,
            ),
            ArchUnitViolation.ForbiddenLayerDependency(
                rule,
                "com.example.Target",
                DependencyCategory.METHOD_CALL,
                originLayers = emptySet(),
                targetLayers = setOf("Web"),
                constraints = listOf(LayerConstraint("Web", DependencyEnd.ORIGIN)),
            ),
            ArchUnitViolation.ClassConvention(rule, ClassConditionViolation.MustBeEnum),
            ArchUnitViolation.ForbiddenFieldAccess(rule, ConditionExpr.AccessField("com.example.A", "field")),
            ArchUnitViolation.ForbiddenMethodCall(
                rule,
                ConditionExpr.CallMethod("com.example.A", "method", listOf("java.lang.String")),
            ),
            ArchUnitViolation.ForbiddenConstructorCall(
                rule,
                ConditionExpr.CallConstructor("com.example.A", listOf("java.lang.String")),
            ),
            ArchUnitViolation.MemberConvention(rule, MemberConditionViolation.MustBeStatic),
            ArchUnitViolation.UndeclaredTarget(
                ArchUnitViolation.ClassConvention(rule, ClassConditionViolation.MissingSuffix("Suffix")),
                ViolationTarget.AnonymousClass("Runnable", "com.example.A"),
            ),
        )
        assertSamplesCoverSealedLeaves(ArchUnitViolation::class.java, violations)

        violations.forEach { violation ->
            val lines = violation.renderedMessage().lines()
            assertEquals("Rule line for $violation", expectedRuleLine, lines[0])
            // An undeclared target adds one line that names the target after the wrapped detail.
            val expectedLines = if (violation is ArchUnitViolation.UndeclaredTarget) 3 else 2
            assertEquals("Detail lines for $violation: $lines", expectedLines, lines.size)
            lines.drop(1).forEach { assertNoUnresolvedKey(violation, it) }
        }
    }

    fun testExactHandlerViolationsNameTheirRequirement() {
        val expectedDetails = listOf(
            ArchUnitViolation.ClassConvention(rule, ClassConditionViolation.MissingSuffix("Controller")) to
                ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Controller"),
            ArchUnitViolation.ClassConvention(rule, ClassConditionViolation.MustBeInterface) to
                ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface"),
            ArchUnitViolation.ClassConvention(rule, ClassConditionViolation.MissingAssignableType("com.example.QueryMapper")) to
                ArchUnitLensBundle.message("inspection.problem.class.assignableTo", "com.example.QueryMapper"),
            ArchUnitViolation.ClassConvention(rule, ClassConditionViolation.ForbiddenAnnotation("com.example.Service")) to
                ArchUnitLensBundle.message("inspection.problem.class.forbiddenAnnotation", "com.example.Service"),
            ArchUnitViolation.ClassConvention(rule, ClassConditionViolation.ForbiddenMetaAnnotation("com.example.Proxy")) to
                ArchUnitLensBundle.message("inspection.problem.class.forbiddenMetaAnnotation", "com.example.Proxy"),
            ArchUnitViolation.MemberConvention(rule, MemberConditionViolation.ForbiddenMetaAnnotation("com.example.Proxy")) to
                ArchUnitLensBundle.message("inspection.problem.member.forbiddenMetaAnnotation", "com.example.Proxy"),
        )

        expectedDetails.forEach { (violation, detail) ->
            assertEquals(
                violation.toString(),
                listOf(expectedRuleLine, detail),
                violation.renderedMessage().lines(),
            )
        }
    }

    fun testEveryViolationTargetAddsADistinctResolvedLineAfterTheWrappedDetail() {
        val targets = listOf(
            ViolationTarget.AnonymousClass("Runnable", "com.example.A"),
            ViolationTarget.AnonymousClassConstructor("Runnable", "com.example.A"),
            ViolationTarget.PackageInfo("com.example"),
            ViolationTarget.ImplicitMember("values()"),
            ViolationTarget.StaticInitializer,
        )
        assertSamplesCoverSealedLeaves(ViolationTarget::class.java, targets)

        val wrapped = ArchUnitViolation.MemberConvention(rule, MemberConditionViolation.MustBePrivate)
        val targetLines = targets.associateWith { target ->
            val lines = ArchUnitViolation.UndeclaredTarget(wrapped, target).renderedMessage().lines()
            assertEquals(wrapped.renderedMessage().lines(), lines.dropLast(1))
            assertNoUnresolvedKey(target, lines.last())
            lines.last()
        }
        assertEquals("Distinct targets share a message: $targetLines", targets.size, targetLines.values.toSet().size)
        assertTrue(ArchUnitViolation.UndeclaredTarget(wrapped, targets.first()).quickFixes().all { it is GoToArchRuleQuickFix })
    }

    /**
     * Rules that report the same detail on the same element share one warning: a line that names every rule in
     * order and states what it requires, the detail once, the reason of each rule that has one, each shared corrective fix once, and the
     * navigation to every rule. A group of one rule keeps the message and fixes of its violation.
     */
    fun testViolationsOfSeveralRulesWithTheSameDetailShareOneMessage() {
        fun suffixRule(name: String, reason: String?) = suffixConventionRule(RuleId(null, RuleMemberKind.FIELD, name), "..p..", "Suffix", unresolvedSourcePointer(), reason)
        fun missingSuffix(rule: LiveArchRule) = ArchUnitViolation.ClassConvention(rule, ClassConditionViolation.MissingSuffix("Suffix"), canAppendSuffix = true)
        val second = missingSuffix(suffixRule("rule_b", "keep names uniform"))
        val first = missingSuffix(suffixRule("rule_a", null))
        val third = missingSuffix(suffixRule("rule_c", "ADR #12"))
        val group = listOf(second, first, third)

        val requirement = first.rule.requirementMessage()
        assertEquals(
            listOf(
                ArchUnitLensBundle.message("inspection.problem.rule", "rule_a", requirement),
                ArchUnitLensBundle.message("inspection.problem.rule", "rule_b", requirement),
                ArchUnitLensBundle.message("inspection.problem.rule", "rule_c", requirement),
                ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Suffix"),
                ArchUnitLensBundle.message("inspection.problem.reason.named", "rule_b", "keep names uniform"),
                ArchUnitLensBundle.message("inspection.problem.reason.named", "rule_c", "ADR #12"),
            ),
            render(group.problemMessage()).lines(),
        )
        assertEquals(
            listOf(
                ArchUnitLensBundle.message("quickfix.appendSuffix.name", "Suffix"),
                ArchUnitLensBundle.message("quickfix.goto.name", "rule_a"),
                ArchUnitLensBundle.message("quickfix.goto.name", "rule_b"),
                ArchUnitLensBundle.message("quickfix.goto.name", "rule_c"),
            ),
            group.quickFixes().map { it.name },
        )
        // A shared warning keeps the identifier check of the suffix rename.
        assertEquals(
            listOf("rule_a", "rule_b", "rule_c").map { ArchUnitLensBundle.message("quickfix.goto.name", it) },
            group.map { it.copy(canAppendSuffix = false) }.quickFixes().map { it.name },
        )

        // A corrective fix that not every rule of the warning offers is left out.
        val prefixAndSuffixRule = ClassConventionRule(
            id = RuleId(null, RuleMemberKind.FIELD, "rule_d"),
            predicate = PredicateExpr.All,
            condition = ConditionExpr.And(
                ConditionExpr.HaveSimpleNameStartingWith("Order", required = true),
                ConditionExpr.HaveSimpleNameEndingWith("Suffix", required = true),
            ),
            sourcePointer = unresolvedSourcePointer(),
        )
        val mixed = listOf(first, missingSuffix(prefixAndSuffixRule))
        assertEquals(
            listOf(ArchUnitLensBundle.message("quickfix.goto.name", "rule_a"), ArchUnitLensBundle.message("quickfix.goto.name", "rule_d")),
            mixed.quickFixes().map { it.name },
        )

        assertEquals(second.problemMessage(), listOf(second, second).problemMessage())
        assertEquals(second.quickFixes().map { it.name }, listOf(second, second).quickFixes().map { it.name })
    }

    /**
     * The requirement of ArchUnit Lens, which a warning shows when a node of the rule has no ArchUnit wording, and in Korean
     * on a line of its own, follows the frame of ArchUnit's rule description for every subject and polarity: the subject,
     * `that` and the predicate unless the rule selects everything, `should` and the condition, each in DSL notation.
     */
    fun testLensRequirementNamesSubjectPolarityPredicateAndConditionInDslNotation() {
        fun subject(name: String) = ArchUnitLensBundle.message("inspection.problem.requirement.subject.$name")
        val pointer = unresolvedSourcePointer()
        val id = RuleId(null, RuleMemberKind.FIELD, "rule")
        val cases = listOf(
            ClassConventionRule(id, PredicateExpr.All, ConditionExpr.BeInterfaces(required = true), pointer) to
                ArchUnitLensBundle.message("inspection.problem.requirement.all", subject("classes"), "beInterfaces"),
            ClassConventionRule(
                id,
                PredicateExpr.ResideInPackages(listOf("..domain..")),
                ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..adapter..", "..web.."))),
                pointer,
                polarity = RulePolarity.NEGATIVE,
            ) to ArchUnitLensBundle.message(
                "inspection.problem.requirement.noneSelected",
                subject("classes"),
                "resideInPackages(..domain..)",
                "dependOnClassesThat(resideInPackages(..adapter.., ..web..))",
            ),
            ClassConventionRule(
                id,
                PredicateExpr.ResideInPackages(listOf("..domain..")),
                ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ONLY, PredicateExpr.ResideInPackages(listOf("..domain..", "java.."))),
                pointer,
            ) to ArchUnitLensBundle.message(
                "inspection.problem.requirement.selected",
                subject("classes"),
                "resideInPackages(..domain..)",
                "onlyDependOnClassesThat(resideInPackages(..domain.., java..))",
            ),
            ClassConventionRule(id, PredicateExpr.All, ConditionExpr.AccessField("com.example.A", "field"), pointer, polarity = RulePolarity.NEGATIVE) to
                ArchUnitLensBundle.message("inspection.problem.requirement.none", subject("classes"), "accessField(com.example.A.field)"),
            MemberConventionRule(
                id = id,
                subject = MemberSubjectKind.Methods,
                predicate = MemberPredicateExpr.DeclaredInClasses(PredicateExpr.AreInterfaces(expected = true)),
                condition = MemberConditionExpr.BeStatic,
                sourcePointer = pointer,
            ) to ArchUnitLensBundle.message(
                "inspection.problem.requirement.selected",
                subject("methods"),
                "areDeclaredInClassesThat(areInterfaces)",
                "beStatic",
            ),
            MemberConventionRule(
                id = id,
                subject = MemberSubjectKind.Constructors,
                predicate = MemberPredicateExpr.All,
                condition = MemberConditionExpr.BePrivate,
                sourcePointer = pointer,
            ) to ArchUnitLensBundle.message("inspection.problem.requirement.all", subject("constructors"), "bePrivate"),
            MemberConventionRule(
                id = id,
                subject = MemberSubjectKind.Fields,
                predicate = MemberPredicateExpr.All,
                condition = MemberConditionExpr.HaveName("legacy", required = true),
                polarity = RulePolarity.NEGATIVE,
                sourcePointer = pointer,
            ) to ArchUnitLensBundle.message("inspection.problem.requirement.none", subject("fields"), "haveName(legacy)"),
            MemberConventionRule(
                id = id,
                subject = MemberSubjectKind.Members,
                predicate = MemberPredicateExpr.All,
                condition = MemberConditionExpr.HaveName("legacy", required = false),
                sourcePointer = pointer,
            ) to ArchUnitLensBundle.message("inspection.problem.requirement.all", subject("members"), "notHaveName(legacy)"),
            MemberConventionRule(
                id = id,
                subject = MemberSubjectKind.CodeUnits,
                predicate = MemberPredicateExpr.HaveModifier("public", required = true),
                condition = MemberConditionExpr.HaveRawReturnType("java.lang.Object"),
                polarity = RulePolarity.NEGATIVE,
                sourcePointer = pointer,
            ) to ArchUnitLensBundle.message(
                "inspection.problem.requirement.noneSelected",
                subject("codeUnits"),
                "arePublic",
                "haveRawReturnType(java.lang.Object)",
            ),
        )

        cases.forEach { (rule, requirement) -> assertEquals(rule.toString(), requirement, rule.lensRequirementMessage()) }
    }

    /**
     * The requirement line is ArchUnit's rule description when every node of the rule has ArchUnit wording, the text of a
     * literal `as(...)` whatever the nodes, and the requirement of ArchUnit Lens otherwise. In English no second requirement
     * line follows.
     */
    fun testRequirementLineIsTheArchUnitDescriptionWhenEveryNodeHasItsWording() {
        val pointer = unresolvedSourcePointer()
        val id = RuleId(null, RuleMemberKind.FIELD, "rule")
        val worded = ClassConventionRule(
            id,
            PredicateExpr.ResideInPackages(listOf("..domain..")),
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..adapter.."), packageList = true)),
            pointer,
            reason = "keep the domain pure",
            polarity = RulePolarity.NEGATIVE,
        )
        val arrayParameter = ClassConventionRule(
            id,
            PredicateExpr.All,
            ConditionExpr.CallMethod("com.example.Api", "find", listOf("java.lang.String[]")),
            pointer,
            polarity = RulePolarity.NEGATIVE,
        )
        val lensFrame = "no classes should 'callMethod(com.example.Api.find(java.lang.String[]))'"
        val cases = listOf(
            worded to "no classes that reside in a package '..domain..' should depend on classes that reside in any package ['..adapter..']",
            worded.copy(describedAs = RuleModifier.As("the domain stays pure")) to "the domain stays pure",
            arrayParameter to lensFrame,
            arrayParameter.copy(describedAs = RuleModifier.As("no finder calls")) to "no finder calls",
            arrayParameter.copy(describedAs = RuleModifier.As(null)) to lensFrame,
        )

        cases.forEach { (rule, requirement) ->
            assertEquals(rule.toString(), requirement, rule.requirementMessage())
            assertEquals(rule.toString(), listOf(ArchUnitLensBundle.message("inspection.problem.rule", "rule", requirement)), rule.ruleLines("rule"))
        }

        // A language whose bundle asks for it (Korean) adds the requirement of ArchUnit Lens after ArchUnit's English one,
        // and only after it: the requirement line of a rule without ArchUnit wording is already that requirement.
        assertEquals(
            listOf(
                ArchUnitLensBundle.message("inspection.problem.rule", "rule", worded.requirementMessage()),
                worded.lensRequirementMessage(),
            ),
            worded.ruleLines("rule", localizedLine = true),
        )
        assertEquals(listOf(ArchUnitLensBundle.message("inspection.problem.rule", "rule", lensFrame)), arrayParameter.ruleLines("rule", localizedLine = true))
    }

    /**
     * ArchUnit describes a layer rule with one line per layer and constraint, so its requirement line is only the start, or
     * the text of a literal `as(...)`; the violation names the constraints.
     */
    fun testRequirementLineOfALayerRuleIsTheStartOfItsDescription() {
        val layerRule = LayerRule(LayerDependencyScope.InLayers, listOf(LayerDefinition("Web", listOf("..web.."))), listOf(LayerConstraint("Web", DependencyEnd.ORIGIN)))
        val rule = LayerConventionRule(RuleId(null, RuleMemberKind.FIELD, "rule"), layerRule, unresolvedSourcePointer())
        val headline = "Layered architecture considering only dependencies in layers"

        assertEquals(headline, rule.requirementMessage())
        assertTrue(checkNotNull(rule.archUnitDescription()).startsWith(headline))
        assertEquals("the layers", rule.copy(describedAs = RuleModifier.As("the layers")).requirementMessage())
        val lensRequirement = ArchUnitLensBundle.message("inspection.problem.requirement.layers", "consideringOnlyDependenciesInLayers")
        assertEquals(lensRequirement, rule.copy(describedAs = RuleModifier.As(null)).requirementMessage())
        assertEquals(listOf(lensRequirement), rule.ruleLines("rule", localizedLine = true).drop(1))

        val onion = rule.copy(layerRule = LayerRule.ofOnion(OnionParts(domainModels = listOf("..model..")), emptyList(), optionalLayers = false))
        assertEquals("Onion architecture", onion.requirementMessage())
        assertTrue(checkNotNull(onion.archUnitDescription()).startsWith("Onion architecture"))
        val onionRequirement = ArchUnitLensBundle.message("inspection.problem.requirement.onion")
        assertEquals(onionRequirement, onion.copy(describedAs = RuleModifier.As(null)).requirementMessage())
        assertEquals(listOf(onionRequirement), onion.ruleLines("rule", localizedLine = true).drop(1))
    }

    private fun assertDistinctResolvedMessages(violations: List<Pair<Any, ArchUnitViolation>>) {
        val detailLines = violations.associate { (detail, violation) ->
            val lines = violation.renderedMessage().lines()
            assertTrue("No detail message for $detail: $lines", lines.size >= 2)
            assertNoUnresolvedKey(detail, lines[1])
            detail to lines[1]
        }
        val duplicates = detailLines.entries.groupBy({ it.value }, { it.key }).filterValues { it.size > 1 }
        assertTrue("Distinct violations share a message: $duplicates", duplicates.isEmpty())
    }

    /** Message as the platform displays it, so samples with template markers are compared by what users see. */
    private fun ArchUnitViolation.renderedMessage(): String = render(problemMessage())

    private fun render(template: String): String {
        val element = renderTarget
        val descriptor = InspectionManager.getInstance(project).createProblemDescriptor(
            element,
            template,
            null as LocalQuickFix?,
            ProblemHighlightType.GENERIC_ERROR_OR_WARNING,
            true,
        )
        return ProblemDescriptorUtil.renderDescriptionMessage(descriptor, element)
    }

    private fun assertNoUnresolvedKey(subject: Any, message: String) {
        assertFalse("Blank message for $subject", message.isBlank())
        assertFalse("Unresolved bundle key in message for $subject: '$message'", message.contains("!inspection."))
    }
}
