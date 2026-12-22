package io.github.archunitlens.rules

import com.intellij.openapi.components.service
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.addJavaFileAtPackagePath
import io.github.archunitlens.ui.ArchUnitLensRuleOverviewFormatter
import io.github.archunitlens.ui.RuleOverviewFilter
import io.github.archunitlens.ui.RuleOverviewItem
import io.github.archunitlens.ui.label
import java.nio.file.Path

/**
 * A field assigned a predefined rule of ArchUnit (#169) is discovered: a rule of [PredefinedRuleCatalog] is evaluated
 * through the rule model, any other is listed as an ArchUnit predefined rule that is not evaluated. The class is told by
 * its resolved qualified name, so a project class with the same names is a plain reference.
 */
class PredefinedRuleDiscoveryTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addArchUnitPredefinedRuleDeclarations()
        listOf("ArchTest.java", "AnalyzeClasses.java").forEach { name ->
            myFixture.addFileToProject("com/tngtech/archunit/junit/$name", Path.of(SUPPORT, name).toFile().readText())
        }
        myFixture.addJavaFileAtPackagePath("GeneralCodingRules.java", testData("ProjectGeneralCodingRules.java"))
        myFixture.addJavaFileAtPackagePath("PredefinedRules.java", testData("PredefinedRules.java"))
    }

    fun testMappedPredefinedRuleIsSupportedAndOthersAreListedWithTheirOwnReason() {
        addRules("NotEvaluatedPredefinedRules.java")
        val discoveries = discoveriesByName()
        fun gap(constant: String, gap: PredefinedRuleGap) = SupportStatus.Unsupported(UnsupportedReason.PredefinedRule("$LIBRARY.$constant", gap = gap))

        assertEquals(
            mapOf(
                "no_field_injection" to SupportStatus.Supported,
                "no_field_injection_static_import" to SupportStatus.Supported,
                "no_jodatime" to SupportStatus.Supported,
                "no_old_date_and_time" to SupportStatus.Supported,
                "no_upper_packages" to gap("DependencyRules.NO_CLASSES_SHOULD_DEPEND_UPPER_PACKAGES", PredefinedRuleGap.PACKAGE_OF_DEPENDENT_CLASS),
                "no_standard_streams" to gap("GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS", PredefinedRuleGap.SUPERTYPE_OF_CALLED_CLASS),
                "no_generic_exceptions" to gap("GeneralCodingRules.NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS", PredefinedRuleGap.SUPERTYPE_OF_CALLING_CLASS),
                "no_java_util_logging" to gap("GeneralCodingRules.NO_CLASSES_SHOULD_USE_JAVA_UTIL_LOGGING", PredefinedRuleGap.TYPE_OF_WRITTEN_FIELD),
                "assertions_with_message" to gap("GeneralCodingRules.ASSERTIONS_SHOULD_HAVE_DETAIL_MESSAGE", PredefinedRuleGap.GENERATED_ASSERTION_ERROR),
                "no_deprecated_api" to gap("GeneralCodingRules.DEPRECATED_API_SHOULD_NOT_BE_USED", PredefinedRuleGap.ANNOTATION_OF_ACCESSED_MEMBER),
                "same_names_in_project" to SupportStatus.Unsupported(
                    UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.REFERENCE_INITIALIZER),
                ),
            ),
            discoveries.mapValues { it.value.descriptor.supportStatus },
        )
        val live = setOf("no_field_injection", "no_field_injection_static_import", "no_jodatime", "no_old_date_and_time")
        assertEquals(live, discoveries.values.filter { it.liveRule != null }.map { it.ruleName }.toSet())
        (discoveries.keys - live).forEach { name ->
            assertEquals(name, SubjectKind.NotDetermined, discoveries.getValue(name).descriptor.subject)
        }
        assertEquals("$LIBRARY.GeneralCodingRules.NO_CLASSES_SHOULD_USE_JODATIME", discoveries.getValue("no_jodatime").descriptor.predefinedRule)
        assertEquals("$LIBRARY.DependencyRules.NO_CLASSES_SHOULD_DEPEND_UPPER_PACKAGES", discoveries.getValue("no_upper_packages").descriptor.predefinedRule)
        assertNull(discoveries.getValue("same_names_in_project").descriptor.predefinedRule)
    }

    /** Every constant of the stubs, which carry the names of ArchUnit 1.4.1, is evaluated or has the part the model lacks. */
    fun testTheCatalogHoldsEveryPredefinedRuleExactlyOnce() {
        val constants = listOf("GeneralCodingRules", "DependencyRules").flatMap { name ->
            val aClass = checkNotNull(JavaPsiFacade.getInstance(project).findClass("$LIBRARY.$name", GlobalSearchScope.allScope(project)))
            aClass.fields.filter { it.type.canonicalText == "com.tngtech.archunit.lang.ArchRule" }.map { "$LIBRARY.$name" to it.name }
        }

        assertEquals(9, constants.size)
        assertEquals(constants.toSet(), (PredefinedRuleCatalog.definitions.map { it.className to it.fieldName } + PredefinedRuleCatalog.gaps.keys).toSet())
        assertEquals(constants.size, PredefinedRuleCatalog.definitions.size + PredefinedRuleCatalog.gaps.size)
        assertEquals(PredefinedRuleGap.entries.toSet(), PredefinedRuleCatalog.gaps.values.toSet())
    }

    fun testDateRulesAreTheDependencyRulesOfArchUnitWithTheirRuleText() {
        val discoveries = discoveriesByName()
        fun rule(name: String) = discoveries.getValue(name).liveRule as ClassConventionRule
        fun dependsOn(target: PredicateExpr) = ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, target)

        val jodaTime = rule("no_jodatime")
        assertEquals(PredicateExpr.All, jodaTime.predicate)
        assertEquals(RulePolarity.NEGATIVE, jodaTime.polarity)
        assertEquals(dependsOn(PredicateExpr.ResideInPackages(listOf("org.joda.time"))), jodaTime.condition)
        assertEquals(ConditionEvidence.DEPENDENCY, jodaTime.conditionEvidence)
        assertEquals("no classes should use JodaTime", jodaTime.archUnitDescription())
        assertEquals("modern Java projects use the [java.time] API instead", jodaTime.reason)

        val oldDateAndTime = rule("no_old_date_and_time")
        assertEquals(PredicateExpr.All, oldDateAndTime.predicate)
        assertEquals(RulePolarity.NEGATIVE, oldDateAndTime.polarity)
        assertEquals(
            listOf("java.sql.Date", "java.sql.Time", "java.sql.Timestamp", "java.util.Calendar", "java.util.Date")
                .map { PredicateExpr.HaveFullyQualifiedName(it, expected = true) },
            (oldDateAndTime.condition as ConditionExpr.Dependency).target.orLeaves(),
        )
        assertEquals(dependsOn((oldDateAndTime.condition as ConditionExpr.Dependency).target), oldDateAndTime.condition)
        assertEquals(ConditionEvidence.DEPENDENCY, oldDateAndTime.conditionEvidence)
        assertEquals("java.time API should be used", oldDateAndTime.archUnitDescription())
        assertEquals("legacy date/time APIs have been replaced since Java 8 (JSR 310)", oldDateAndTime.reason)
        // The blind spots are those of the rule written out.
        val writtenOut = ClassConventionRule(jodaTime.id, PredicateExpr.All, jodaTime.condition, jodaTime.sourcePointer, polarity = RulePolarity.NEGATIVE)
        assertTrue(KnownBlindSpots.of(writtenOut).isNotEmpty())
        assertEquals(KnownBlindSpots.of(writtenOut), KnownBlindSpots.of(jodaTime))
        assertEquals(KnownBlindSpots.of(writtenOut), KnownBlindSpots.of(oldDateAndTime))
    }

    /** A field that ArchUnit Lens does not evaluate for its declaration still names the predefined rule it is assigned. */
    fun testAnUnsupportedDeclarationNamesItsPredefinedRule() {
        addRules("InstancePredefinedRules.java")
        val discoveries = discoveriesByName()
        val notStatic = SupportStatus.Unsupported(UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.NOT_STATIC))

        mapOf("instance_jodatime" to null, "instance_with_reason" to "we use java.time").forEach { (name, reason) ->
            val descriptor = discoveries.getValue(name).descriptor
            assertEquals(name, notStatic, descriptor.supportStatus)
            assertEquals(name, SubjectKind.NotDetermined, descriptor.subject)
            assertEquals(name, "$LIBRARY.GeneralCodingRules.NO_CLASSES_SHOULD_USE_JODATIME", descriptor.predefinedRule)
            assertEquals(name, reason, descriptor.reason)
        }
    }

    /** `because`, `as`, and `allowEmptyShould` on a constant change the rule text as on any other rule, never the rule. */
    fun testRuleModifiersOnAPredefinedRuleChangeOnlyItsText() {
        addRules("ModifiedPredefinedRules.java")
        val discoveries = discoveriesByName()
        fun text(name: String) = discoveries.getValue(name).liveRule?.let { it.archUnitDescription() to it.reason }
        fun condition(name: String) = (discoveries.getValue(name).liveRule as ClassConventionRule).condition

        assertEquals(
            "no classes should use JodaTime" to "modern Java projects use the [java.time] API instead, because the platform has a better API",
            text("another_reason"),
        )
        assertEquals(condition("no_jodatime"), condition("another_reason"))
        assertEquals("no legacy dates" to null, text("another_description"))
        assertEquals("no legacy dates" to "java.time replaces them", text("every_modifier"))
        assertEquals(condition("no_old_date_and_time"), condition("another_description"))
        assertEquals(condition("no_old_date_and_time"), condition("every_modifier"))
        assertEquals(
            listOf(
                RuleModifier.As("java.time API should be used"),
                RuleModifier.Because("legacy date/time APIs have been replaced since Java 8 (JSR 310)"),
                RuleModifier.Because("dropped"),
                RuleModifier.As("no legacy dates"),
                RuleModifier.Because("java.time replaces them"),
                RuleModifier.AllowEmptyShould(true),
            ),
            discoveries.getValue("every_modifier").descriptor.ruleModifiers,
        )

        val deprecated = "$LIBRARY.GeneralCodingRules.DEPRECATED_API_SHOULD_NOT_BE_USED"
        val notEvaluated = discoveries.getValue("not_evaluated")
        assertNull(notEvaluated.liveRule)
        assertEquals(deprecated, notEvaluated.descriptor.predefinedRule)
        assertEquals("we upgrade often", notEvaluated.descriptor.reason)
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.PredefinedRule(deprecated, gap = PredefinedRuleGap.ANNOTATION_OF_ACCESSED_MEMBER)),
            notEvaluated.descriptor.supportStatus,
        )
        assertEquals(SupportStatus.Unsupported(UnsupportedReason.InvalidArity("because", "1", 0)), discoveries.getValue("without_reason").descriptor.supportStatus)
        assertNull(discoveries.getValue("without_reason").liveRule)
        val sameNames = project.service<ArchRuleProjectService>().discoveries()
            .single { it.id.label == "ModifiedPredefinedRules.same_names_in_project" }
        assertEquals(SupportStatus.Unsupported(UnsupportedReason.UnsupportedEntryPoint("because")), sameNames.descriptor.supportStatus)
        assertNull(sameNames.descriptor.predefinedRule)
    }

    fun testFieldInjectionIsTheNoFieldsRuleOfArchUnitWithItsRuleText() {
        val discovery = project.service<ArchRuleProjectService>().discoveries().single { it.ruleName == "no_field_injection" }
        val rule = discovery.liveRule as MemberConventionRule
        val annotations = listOf(
            "org.springframework.beans.factory.annotation.Autowired",
            "org.springframework.beans.factory.annotation.Value",
            "com.google.inject.Inject",
            "javax.inject.Inject",
            "javax.annotation.Resource",
            "jakarta.inject.Inject",
            "jakarta.annotation.Resource",
        )

        assertEquals(MemberSubjectKind.Fields, rule.subject)
        assertEquals(MemberPredicateExpr.All, rule.predicate)
        assertEquals(RulePolarity.NEGATIVE, rule.polarity)
        assertEquals(annotations, rule.condition.orLeaves().map { (it as MemberConditionExpr.BeAnnotatedWith).qualifiedName })
        assertTrue(rule.condition.orLeaves().all { it is MemberConditionExpr.BeAnnotatedWith && it.required && !it.metaAnnotated })
        assertEquals(AnalyzeScope.Packages(listOf("com.example")), rule.analyzeScope)
        val reason = "field injection is considered harmful; use constructor injection or setter injection instead; " +
            "see https://stackoverflow.com/q/39890849 for detailed explanations"
        assertEquals(reason, rule.reason)
        assertEquals(reason, discovery.descriptor.reason)
        assertEquals(
            listOf(RuleModifier.As("no classes should use field injection"), RuleModifier.Because(reason)),
            discovery.descriptor.ruleModifiers,
        )
        assertEquals(SubjectKind.Fields, discovery.descriptor.subject)
        assertEquals(RulePolarity.NEGATIVE, discovery.descriptor.polarity)
    }

    fun testOverviewShowsTheDedicatedReasonForAPredefinedRuleThatIsNotEvaluated() {
        val service = project.service<ArchRuleProjectService>()
        val discoveries = service.discoveries()
        val text = ArchUnitLensRuleOverviewFormatter.render(discoveries.map { RuleOverviewItem(it, "PredefinedRules.java") }, service.scanMetrics())
        val label = ArchUnitLensBundle.message("overview.unsupported.predefinedRule")
        val upperPackages = UnsupportedReason.PredefinedRule("any", gap = PredefinedRuleGap.PACKAGE_OF_DEPENDENT_CLASS).label()

        assertEquals(label, UnsupportedReason.PredefinedRule("any").label())
        assertTrue(upperPackages, upperPackages.startsWith("$label: "))
        assertTrue(text, text.contains(ArchUnitLensBundle.message("overview.group.unsupported", upperPackages)))
        val details = ArchUnitLensRuleOverviewFormatter.renderDetails(
            RuleOverviewItem(discoveries.single { it.ruleName == "no_upper_packages" }, "PredefinedRules.java"),
            currentPackage = null,
        )
        assertTrue(details, details.contains(ArchUnitLensBundle.message("overview.status.unsupported", upperPackages)))
        assertTrue(details, details.contains("Predefined rule: $LIBRARY.DependencyRules.NO_CLASSES_SHOULD_DEPEND_UPPER_PACKAGES"))
        // Positive control: the evaluated predefined rule is listed as supported.
        val supported = ArchUnitLensRuleOverviewFormatter.renderDetails(
            RuleOverviewItem(discoveries.single { it.ruleName == "no_field_injection" }, "PredefinedRules.java"),
            currentPackage = null,
        )
        assertTrue(supported, supported.contains(ArchUnitLensBundle.message("overview.status.supported")))
        assertFalse(supported, supported.contains(label))
    }

    /** The details name the constant and the rule that it stands for, with the known blind spots of that rule. */
    fun testOverviewShowsWhatAnEvaluatedPredefinedRuleStandsFor() {
        val discoveries = discoveriesByName()
        fun details(name: String) = ArchUnitLensRuleOverviewFormatter
            .renderDetails(RuleOverviewItem(discoveries.getValue(name), "PredefinedRules.java"), currentPackage = null)

        val jodaTime = details("no_jodatime")
        listOf(
            "Predefined rule: $LIBRARY.GeneralCodingRules.NO_CLASSES_SHOULD_USE_JODATIME",
            "Predicate: all",
            "Condition: dependOnClassesThat(resideInPackages(org.joda.time))",
            "Reason: modern Java projects use the [java.time] API instead",
            "Known blind spots",
        ).forEach { assertTrue(jodaTime, jodaTime.contains(it)) }
        val oldDateAndTime = details("no_old_date_and_time")
        assertTrue(oldDateAndTime, oldDateAndTime.contains("Predefined rule: $LIBRARY.GeneralCodingRules.OLD_DATE_AND_TIME_CLASSES_SHOULD_NOT_BE_USED"))
        assertTrue(oldDateAndTime, oldDateAndTime.contains("OR haveFullyQualifiedName(java.util.Date))"))

        // A search for the constant finds the field whatever its own name is.
        val found = ArchUnitLensRuleOverviewFormatter.filteredDiscoveries(
            discoveries.values.map { RuleOverviewItem(it, "PredefinedRules.java") },
            RuleOverviewFilter(searchQuery = "should_use_jodatime"),
        )
        assertEquals(listOf("no_jodatime"), found.map { it.discovery.ruleName })
    }

    fun testLookupEvaluatesOnlyTheArchUnitReleasesWithTheDefinitionOfTheTable() {
        fun lookup(constant: String, version: ArchUnitVersion?) = PredefinedRuleCatalog.lookup(PredefinedRuleReference("$LIBRARY.GeneralCodingRules", constant, version))
        fun notEvaluated(constant: String, version: ArchUnitVersion? = null, gap: PredefinedRuleGap? = null) = PredefinedRuleLookup.NotEvaluated(UnsupportedReason.PredefinedRule("$LIBRARY.GeneralCodingRules.$constant", version, gap))

        // Before 1.3.0 field injection does not list the jakarta annotations, before 1.0.1 ArchUnit reads other dependencies
        // for the rule on Joda-Time, and before 1.4.0 the third rule did not exist.
        val firstRelease = mapOf(
            "NO_CLASSES_SHOULD_USE_FIELD_INJECTION" to (ArchUnitVersion(1, 3, 0) to ArchUnitVersion(1, 2, 2)),
            "NO_CLASSES_SHOULD_USE_JODATIME" to (ArchUnitVersion(1, 0, 1) to ArchUnitVersion(1, 0, 0)),
            "OLD_DATE_AND_TIME_CLASSES_SHOULD_NOT_BE_USED" to (ArchUnitVersion(1, 4, 0) to ArchUnitVersion(1, 3, 2)),
        )
        assertEquals(firstRelease.keys, PredefinedRuleCatalog.definitions.map { it.fieldName }.toSet())
        PredefinedRuleCatalog.definitions.forEach { definition ->
            val constant = definition.fieldName
            val (since, before) = firstRelease.getValue(constant)
            // An unknown release is taken to be the reference version, as everywhere else.
            listOf(null, since, ArchUnitVersion(1, 4, 1), ArchUnitVersion(1, 5, 1)).forEach { version ->
                assertEquals("$constant $version", PredefinedRuleLookup.Evaluated(definition), lookup(constant, version))
            }
            // A release after the newest known one is not known.
            listOf(before, ArchUnitVersion(1, 5, 2), ArchUnitVersion(2, 0, 0)).forEach { version ->
                assertEquals("$constant $version", notEvaluated(constant, version), lookup(constant, version))
            }
        }
        // What the model lacks is known of the known releases only, and nothing of a constant outside the table.
        val streams = "NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS"
        listOf(null, ArchUnitVersion(0, 23, 1), ArchUnitVersion(1, 5, 1)).forEach { version ->
            assertEquals("$version", notEvaluated(streams, gap = PredefinedRuleGap.SUPERTYPE_OF_CALLED_CLASS), lookup(streams, version))
        }
        assertEquals(notEvaluated(streams, ArchUnitVersion(1, 6, 0)), lookup(streams, ArchUnitVersion(1, 6, 0)))
        assertEquals(notEvaluated("A_RULE_OF_A_LATER_RELEASE"), lookup("A_RULE_OF_A_LATER_RELEASE", ArchUnitVersion(1, 6, 0)))
    }

    /** Raising the newest known ArchUnit means checking every definition against that release first. */
    fun testEveryDefinitionIsCheckedThroughTheNewestKnownArchUnit() {
        PredefinedRuleCatalog.definitions.forEach { definition ->
            assertEquals(definition.fieldName, VersionBehaviorTable.NEWEST_KNOWN_ARCHUNIT, definition.until)
            assertTrue(definition.fieldName, definition.since <= ArchUnitVersion(1, 4, 1))
        }
    }

    /** The "Predefined rules" table of `docs/rule-support-matrix.md` lists the rules of the catalog with their releases. */
    fun testTheSupportMatrixListsTheCatalog() {
        fun row(className: String, fieldName: String) = "${className.substringAfterLast('.')}.$fieldName"
        val rows = Path.of("docs/rule-support-matrix.md").toFile().readLines()
            .filter { it.startsWith("| `GeneralCodingRules.") || it.startsWith("| `DependencyRules.") }
            .map { line -> line.trim('|', ' ').split(" | ") }
            .associate { cells -> cells.first().trim('`') to (cells[1] to cells.last()) }

        assertEquals(
            PredefinedRuleCatalog.definitions.associate { row(it.className, it.fieldName) to ("Yes" to "${it.since} to ${it.until}") } +
                PredefinedRuleCatalog.gaps.keys.associate { (className, fieldName) -> row(className, fieldName) to ("No" to "Not evaluated") },
            rows.mapValues { (_, cells) -> cells.first to cells.second.substringBefore(" (") },
        )
    }

    private fun MemberConditionExpr.orLeaves(): List<MemberConditionExpr> = when (this) {
        is MemberConditionExpr.Or -> left.orLeaves() + right.orLeaves()
        else -> listOf(this)
    }

    private fun PredicateExpr.orLeaves(): List<PredicateExpr> = when (this) {
        is PredicateExpr.Or -> left.orLeaves() + right.orLeaves()
        else -> listOf(this)
    }

    /** The discoveries by field name; of two rule classes with a field of the same name, `PredefinedRules` counts. */
    private fun discoveriesByName(): Map<String, DiscoveredArchRule> = project.service<ArchRuleProjectService>().discoveries()
        .sortedBy { it.id.label.startsWith("PredefinedRules") }
        .associateBy { it.ruleName }

    private fun addRules(name: String) = myFixture.addJavaFileAtPackagePath(name, testData(name))

    private fun testData(name: String): String = Path.of("src/test/testData/predefinedRules", name).toFile().readText()

    private companion object {
        const val LIBRARY = "com.tngtech.archunit.library"
        const val SUPPORT = "src/test/testData/archunitOracle/support/com/tngtech/archunit/junit"
    }
}
